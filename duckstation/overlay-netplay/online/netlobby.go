// PS1App netplay lobby server (phase 1) — single binary, Go stdlib only.
//
// TCP :8100 — newline-delimited JSON (lobby, auth, rooms, chat).
// UDP 20000+ — one relay port per started room; raw datagrams (ENet/NPL1)
//              fanned out to all other known member endpoints.
//
// Design notes:
//  - Accounts (username unique + salted sha256 password) persist in users.json.
//  - Rooms live in memory only; room codes are 5 chars from an unambiguous set.
//  - Host migration: owner leaves/disconnects -> next member becomes host.
//  - Relay learns member NAT endpoints from observed datagrams (no identity
//    needed; fan-out to "all others" is correct for 2..N players — the same
//    semantics as the proven BlueStacks relayW).
//  - Room ping (room list) = current host's ping to the server.
package main

import (
	"bufio"
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"log"
	"net"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

const (
	tcpPort       = 8100
	udpRoomBase   = 20000
	udpRoomMax    = 20999
	maxCapacity   = 2 // player slots (core MAX_PLAYERS is 2 for now; raise together)
	maxSpectators = 4
	codeAlphabet  = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
	codeLen       = 5
	minProtoVer   = 1
)

var publicIP = flag.String("ip", "188.213.196.103", "public IP advertised to clients")
var dataPath = flag.String("users", "/var/lib/ps1netlobby/users.json", "users json file")

var palette = []string{
	"#4FC3F7", "#FFB74D", "#81C784", "#E57373", "#BA68C8",
	"#FFF176", "#4DB6AC", "#F06292", "#AED581", "#FF8A65",
}

// Pre-defined security questions (index 0, 1, 2).
var secQuestions = []string{
	"نام اولین حیوان خانگی شما چه بود؟",
	"نام مدرسه ابتدایی شما چیست؟",
	"نام شهر متولد شما کجاست؟",
}

// ---------------------------------------------------------------- users

type User struct {
	Username string `json:"username"`
	Display  string `json:"display"`
	Salt     string `json:"salt"`
	Hash     string `json:"hash"`
	SecQ     string `json:"secq,omitempty"`
	SecA     string `json:"seca,omitempty"` // hashed normalized answer
	Token    string `json:"token,omitempty"`
	// social graph (all omitempty: old users.json files stay valid)
	Friends  []string `json:"friends,omitempty"`
	Incoming []string `json:"incoming,omitempty"` // requests TO me
	Outgoing []string `json:"outgoing,omitempty"` // requests FROM me
	Blocked  []string `json:"blocked,omitempty"`  // users I blocked
	Offline  []DM     `json:"offline,omitempty"`  // undelivered private messages
}

// DM is a private message stored while the recipient is offline.
type DM struct {
	From    string `json:"from"`
	Display string `json:"display"`
	Text    string `json:"text"`
	Ts      int64  `json:"ts"`
}

var (
	gMu      sync.Mutex
	gUsers   map[string]*User
	gRooms   map[string]*Room
	gOnline  map[string]*Client    // username -> active logged-in connection
	gClients map[*Client]time.Time // every live connection -> last message time
	gRegRate map[string][]time.Time
)

func loadUsers() {
	gUsers = make(map[string]*User)
	b, err := os.ReadFile(*dataPath)
	if err != nil {
		return
	}
	_ = json.Unmarshal(b, &gUsers)
	log.Printf("loaded %d users", len(gUsers))
}

func saveUsers() {
	b, err := json.MarshalIndent(gUsers, "", " ")
	if err != nil {
		return
	}
	dir := filepath.Dir(*dataPath)
	_ = os.MkdirAll(dir, 0755)
	tmp := *dataPath + ".tmp"
	if err := os.WriteFile(tmp, b, 0600); err != nil {
		log.Printf("saveUsers: %v", err)
		return
	}
	_ = os.Rename(tmp, *dataPath)
	_ = os.WriteFile(*dataPath+".bak", b, 0600) // rolling backup copy
}

func randomHex(n int) string {
	b := make([]byte, n)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func hashPass(salt, pass string) string {
	h := sha256.Sum256([]byte(salt + ":" + pass))
	return hex.EncodeToString(h[:])
}

func colorFor(username string) int {
	var f uint32 = 2166136261
	for i := 0; i < len(username); i++ {
		f ^= uint32(username[i])
		f *= 16777619
	}
	return int(f) % len(palette)
}

// ---------------------------------------------------------------- rooms

// rejoinGrace: how long a disconnected member keeps their room seat.
const rejoinGrace = 2 * time.Minute


// epEntry tracks one relay endpoint and its last-seen time.
type epEntry struct {
	addr *net.UDPAddr
	last time.Time
}

type Member struct {
	Username string
	Display  string
	Color    int
	Role     string // "player" or "spectator"
	Ready    bool
	Ping     int
	Cl       *Client

	// Rejoin grace window: while the client socket is gone the member stays
	// in the room so a reconnecting player can land right back in it.
	OfflineSince time.Time
	NeedRejoin   bool
}

func (m *Member) isPlayer() bool { return m.Role != "spectator" }

type Room struct {
	Code      string
	Private   bool
	PassSalt  string
	PassHash  string
	Game      string
	Capacity  int
	Started   bool
	// SpectAllowed: whether spectators may watch this room (creation option).
	SpectAllowed bool
	// PromoteReqs: usernames of spectators asking the host to make them players.
	PromoteReqs []string
	Owner     *Member
	Members   []*Member
	RelayPort int
	ChatLog   []map[string]interface{}
	conn      *net.UDPConn

	epMu  sync.Mutex
	eps   map[string]*epEntry
}

func (r *Room) hostPing() int {
	if r.Owner != nil {
		return r.Owner.Ping
	}
	return -1
}

func (r *Room) playerCount() int {
	n := 0
	for _, m := range r.Members {
		if m.isPlayer() {
			n++
		}
	}
	return n
}

func (r *Room) spectatorCount() int {
	return len(r.Members) - r.playerCount()
}

func (r *Room) entry() map[string]interface{} {
	return map[string]interface{}{
		"code":     r.Code,
		"owner":    r.Owner.Display,
		"ouser":    r.Owner.Username,
		"priv":     r.Private,
		"game":     r.Game,
		"cap":      r.Capacity,
		"count":    r.playerCount(),
		"spec":     r.spectatorCount(),
		"ping":     r.hostPing(),
		"started":  r.Started,
		"spect_ok": r.SpectAllowed,
	}
}

func (r *Room) stateJSON() map[string]interface{} {
	ms := make([]map[string]interface{}, 0, len(r.Members))
	for _, m := range r.Members {
		ms = append(ms, map[string]interface{}{
			"username": m.Username,
			"display":  m.Display,
			"color":    m.Color,
			"role":     m.Role,
			"ready":    m.Ready,
			"ping":     m.Ping,
			"host":     m == r.Owner,
			"offline":  m.Cl == nil,
			"rejoin":   m.NeedRejoin,
		})
	}
	return map[string]interface{}{
		"op":     "room_state",
		"code":   r.Code,
		"priv":   r.Private,
		"game":   r.Game,
		"cap":    r.Capacity,
		"started": r.Started,
		"spect_ok": r.SpectAllowed,
		"preqs":    r.PromoteReqs,
		"members": ms,
	}
}

func (r *Room) broadcast(v interface{}) {
	// Caller MUST hold gMu (all message handlers do). sync.Mutex is not
	// reentrant — taking it here deadlocked the whole server on the first
	// room broadcast.
	r.broadcastLocked(v)
}

func (r *Room) broadcastLocked(v interface{}) {
	b, err := json.Marshal(v)
	if err != nil {
		return
	}
	b = append(b, '\n')
	for _, m := range r.Members {
		if m.Cl != nil {
			m.Cl.writeRaw(b)
		}
	}
}

func (r *Room) broadcastState() { r.broadcast(r.stateJSON()) }

func (r *Room) readyCount() int {
	n := 0
	for _, m := range r.Members {
		if m.isPlayer() && m.Ready {
			n++
		}
	}
	return n
}

// wireRole reports the role a client should use for game_start: the room owner
// must boot as host, everyone else joins (player/spectator).
func wireRole(r *Room, m *Member) string {
	if m == r.Owner {
		return "host"
	}
	return m.Role
}

func (r *Room) removeMember(m *Member) {
	for i, x := range r.Members {
		if x == m {
			r.Members = append(r.Members[:i], r.Members[i+1:]...)
			break
		}
	}
	if m == r.Owner {
		// host migration prefers the next PLAYER; falls back to any member
		r.Owner = nil
		for _, x := range r.Members {
			if x.isPlayer() {
				r.Owner = x
				x.Ready = true
				break
			}
		}
		if r.Owner == nil && len(r.Members) > 0 {
			r.Owner = r.Members[0]
		}
	}
}

func (r *Room) openRelay() error {
	if r.conn != nil {
		return nil
	}
	for port := udpRoomBase; port <= udpRoomMax; port++ {
		la := &net.UDPAddr{IP: net.IPv4zero, Port: port}
		c, err := net.ListenUDP("udp", la)
		if err != nil {
			continue
		}
		r.conn = c
		r.RelayPort = port
		break
	}
	if r.conn == nil {
		return fmt.Errorf("no free relay port")
	}
	r.eps = make(map[string]*epEntry)
	go r.relayLoop()
	go r.expiryLoop()
	log.Printf("room %s relay on udp/%d", r.Code, r.RelayPort)
	return nil
}

func (r *Room) closeRelay() {
	if r.conn != nil {
		log.Printf("room %s relay closed", r.Code)
		_ = r.conn.Close()
		r.conn = nil
	}
}

func (r *Room) relayLoop() {
	buf := make([]byte, 65536)
	for {
		n, from, err := r.conn.ReadFromUDP(buf)
		if err != nil {
			return // room closed
		}
		key := from.String()
		r.epMu.Lock()
		e, ok := r.eps[key]
		now := time.Now()
		if !ok || now.Sub(e.last) > 8*time.Second {
			if !ok {
				// PS1App diagnostics: first datagram from each device - proves
				// whether that phone can actually reach the relay over UDP
				log.Printf("room %s relay endpoint #%d %s", r.Code, len(r.eps)+1, key)
			}
			e = &epEntry{addr: from, last: now}
			r.eps[key] = e
		} else {
			e.last = now
		}
		// fast path: the classic two-player session forwards straight to the
		// single other endpoint - no map iteration per datagram.
		var direct *net.UDPAddr
		if len(r.eps) == 2 {
			for k, a := range r.eps {
				if k != key {
					direct = a.addr
				}
			}
		}
		r.epMu.Unlock()
		if direct != nil {
			_, _ = r.conn.WriteToUDP(buf[:n], direct)
			continue
		}
		// fallback (3+ endpoints): forward to every other known endpoint
		r.epMu.Lock()
		others := make([]*net.UDPAddr, 0, len(r.eps))
		for k, a := range r.eps {
			if k != key {
				others = append(others, a.addr)
			}
		}
		r.epMu.Unlock()
		for _, a := range others {
			_, _ = r.conn.WriteToUDP(buf[:n], a)
		}
	}
}

func (r *Room) expiryLoop() {
	t := time.NewTicker(15 * time.Second)
	defer t.Stop()
	for range t.C {
		if r.conn == nil {
			return
		}
		r.epMu.Lock()
		now := time.Now()
		for k, e := range r.eps {
			if now.Sub(e.last) > 60*time.Second {
				delete(r.eps, k)
			}
		}
		r.epMu.Unlock()
	}
}

// ---------------------------------------------------------------- client

type Client struct {
	conn net.Conn
	wmu  sync.Mutex
	IP   string
	User *User
	Room *Room
	Memb *Member

	dmTimes []time.Time // DM flood guard (caller holds gMu)
}

func (c *Client) writeRaw(b []byte) {
	c.wmu.Lock()
	defer c.wmu.Unlock()
	_ = c.conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	_, _ = c.conn.Write(b)
}

func (c *Client) send(v interface{}) {
	b, err := json.Marshal(v)
	if err != nil {
		return
	}
	c.writeRaw(append(b, '\n'))
}

func (c *Client) sendError(msg string) {
	c.send(map[string]interface{}{"op": "error", "msg": msg})
}

// ---------------------------------------------------------------- handlers

func handleLine(c *Client, line []byte) {
	var m map[string]interface{}
	if err := json.Unmarshal(line, &m); err != nil {
		return
	}
	op, _ := m["op"].(string)
	gMu.Lock()
	defer gMu.Unlock()
	gClients[c] = time.Now()
	switch op {
	case "register":
		opRegister(c, m)
	case "login":
		opLogin(c, m)
	case "resume":
		opResume(c, m)
	case "list":
		opList(c, m)
	case "create":
		opCreate(c, m)
	case "join":
		opJoin(c, m)
	case "leave":
		opLeave(c)
	case "exitgame":
		opExitGame(c)
	case "ready":
		opReady(c, m)
	case "chat":
		opChat(c, m)
	case "kick":
		opKick(c, m)
	case "promote":
		opPromote(c, m)
	case "close":
		opClose(c)
	case "start":
		opStart(c)
	case "rejoin":
		opRejoin(c)
	case "promote_request":
		opPromoteRequest(c)
	case "make_host":
		opMakeHost(c, m)
	case "report_ping":
		opReportPing(c, m)
	case "ping":
		t, _ := m["t"].(float64)
		c.send(map[string]interface{}{"op": "pong", "t": t})
	case "secq_get":
		opSecQGet(c, m)
	case "reset_pass":
		opResetPass(c, m)
	case "friends":
		opFriendsList(c)
	case "friend_add":
		opFriendAdd(c, m)
	case "friend_accept":
		opFriendAccept(c, m)
	case "friend_deny":
		opFriendDeny(c, m)
	case "friend_cancel":
		opFriendCancel(c, m)
	case "friend_remove":
		opFriendRemove(c, m)
	case "friend_block":
		opFriendBlock(c, m)
	case "friend_unblock":
		opFriendUnblock(c, m)
	case "msg":
		opMsg(c, m)
	case "join_friend":
		opJoinFriend(c, m)
	case "invite":
		opInvite(c, m)
	default:
		c.sendError("دستور ناشناخته")
	}
}

// ---------------------------------------------------------------- auth helpers

func checkVer(c *Client, m map[string]interface{}) bool {
	vf, _ := m["ver"].(float64)
	if int(vf) < minProtoVer {
		c.send(map[string]interface{}{"op": "need_update"})
		return false
	}
	return true
}

// kickOldSessions enforces the single-session policy: the newest login wins
// and the older connection is dropped (its defer cleans up room membership).
func kickOldSessions(c *Client, u *User) {
	if old, ok := gOnline[u.Username]; ok && old != c {
		old.send(map[string]interface{}{"op": "session_kicked"})
		_ = old.conn.Close()
	}
	gOnline[u.Username] = c
}

func normAnswer(s string) string {
	return strings.Join(strings.Fields(strings.ToLower(strings.TrimSpace(s))), " ")
}

// regAllowed caps registrations per IP (anti-spam baseline).
func regAllowed(ip string) bool {
	now := time.Now()
	keep := gRegRate[ip][:0]
	for _, t := range gRegRate[ip] {
		if now.Sub(t) < time.Hour {
			keep = append(keep, t)
		}
	}
	gRegRate[ip] = keep
	if len(keep) >= 5 {
		return false
	}
	gRegRate[ip] = append(gRegRate[ip], now)
	return true
}

func opRegister(c *Client, m map[string]interface{}) {
	if c.User != nil {
		c.sendError("قبلاً وارد شده‌ای")
		return
	}
	if !checkVer(c, m) {
		return
	}
	if !regAllowed(c.IP) {
		c.sendError("تعداد ثبت‌نام از این آدرس زیاد است؛ کمی بعد دوباره تلاش کن")
		return
	}
	u, _ := m["username"].(string)
	u = strings.ToLower(strings.TrimSpace(u))
	d, _ := m["display"].(string)
	d = strings.TrimSpace(d)
	p, _ := m["password"].(string)
	sqIdx, _ := m["secq_index"].(float64)
	sa, _ := m["seca"].(string)
	if len(u) < 3 || len(u) > 16 || !validUsername(u) {
		c.sendError("یوزرنیم: ۳ تا ۱۶ کاراکتر انگلیسی/عدد/زیرخط")
		return
	}
	if d == "" || len(d) > 24 {
		c.sendError("اسم نمایشی نامعتبر است")
		return
	}
	if len(p) < 4 {
		c.sendError("رمز باید حداقل ۴ کاراکتر باشد")
		return
	}
	if sqIdx < 0 || sqIdx >= float64(len(secQuestions)) {
		c.sendError("سؤال امنیتی نامعتبر است")
		return
	}
	if len(normAnswer(sa)) < 2 {
		c.sendError("پاسخ سؤال امنیتی نامعتبر است")
		return
	}
	if _, exists := gUsers[u]; exists {
		c.sendError("این یوزرنیم قبلاً گرفته شده")
		return
	}
	salt := randomHex(8)
	sq := secQuestions[int(sqIdx)]
	usr := &User{Username: u, Display: d, Salt: salt, Hash: hashPass(salt, p),
		SecQ: sq, SecA: hashPass(salt, normAnswer(sa)), Token: randomHex(24)}
	gUsers[u] = usr
	saveUsers()
	c.User = usr
	c.send(map[string]interface{}{"op": "auth_ok", "token": usr.Token, "username": u, "display": d})
	kickOldSessions(c, usr)
	deliverOffline(c, usr)
	pushPresence(usr)
	log.Printf("registered %s", u)
}

func validUsername(u string) bool {
	for i := 0; i < len(u); i++ {
		ch := u[i]
		if !(ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9' || ch == '_') {
			return false
		}
	}
	return true
}

// ---------------------------------------------------------------- friends

func strHas(list []string, s string) bool {
	for _, x := range list {
		if x == s {
			return true
		}
	}
	return false
}

func strAdd(list []string, s string) []string {
	if !strHas(list, s) {
		list = append(list, s)
	}
	return list
}

func strDel(list []string, s string) []string {
	out := list[:0]
	for _, x := range list {
		if x != s {
			out = append(out, x)
		}
	}
	return out
}

// presenceOf describes a user's live state for the friends list.
// states: off / online / room (in a lobby) / playing (game started).
// Caller holds gMu.
func presenceOf(username string) map[string]interface{} {
	p := map[string]interface{}{"state": "off"}
	if cl, ok := gOnline[username]; ok && cl.User != nil {
		p["state"] = "online"
		if cl.Room != nil {
			p["state"] = "room"
			if cl.Room.Started {
				p["state"] = "playing"
			}
			p["game"] = cl.Room.Game
			p["code"] = cl.Room.Code
			p["priv"] = cl.Room.Private
			p["started"] = cl.Room.Started
		}
	}
	return p
}

// pushPresence tells all online friends of u about u's current state.
// Caller holds gMu.
func pushPresence(u *User) {
	if u == nil {
		return
	}
	for _, fn := range u.Friends {
		if fcl, ok := gOnline[fn]; ok && fcl.User != nil {
			fcl.send(map[string]interface{}{
				"op":       "friend_update",
				"username": u.Username,
				"display":  u.Display,
				"presence": presenceOf(u.Username),
			})
		}
	}
}

// bumpRoomPresence pushes presence of every room member (their friends see
// the change). Caller holds gMu.
func bumpRoomPresence(r *Room) {
	for _, m := range r.Members {
		if u, ok := gUsers[m.Username]; ok {
			pushPresence(u)
		}
	}
}

// deliverOffline sends DMs that piled up while the user was away.
// Caller holds gMu.
func deliverOffline(c *Client, u *User) {
	if len(u.Offline) == 0 {
		return
	}
	for _, d := range u.Offline {
		c.send(map[string]interface{}{"op": "dm", "from": d.Display, "from_user": d.From,
			"color": colorFor(d.From), "text": d.Text, "ts": d.Ts, "offline": true})
	}
	u.Offline = nil
	saveUsers()
}

func friendBrief(username string) map[string]interface{} {
	b := map[string]interface{}{"username": username}
	if u, ok := gUsers[username]; ok {
		b["display"] = u.Display
	} else {
		b["display"] = username
	}
	b["color"] = colorFor(username)
	return b
}

func opFriendsList(c *Client) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	fl := make([]map[string]interface{}, 0)
	for _, fn := range c.User.Friends {
		b := friendBrief(fn)
		for k, v := range presenceOf(fn) {
			b[k] = v
		}
		fl = append(fl, b)
	}
	in := make([]map[string]interface{}, 0)
	for _, fn := range c.User.Incoming {
		in = append(in, friendBrief(fn))
	}
	out := make([]string, 0, len(c.User.Outgoing))
	out = append(out, c.User.Outgoing...)
	bl := make([]map[string]interface{}, 0)
	for _, bn := range c.User.Blocked {
		bl = append(bl, friendBrief(bn))
	}
	c.send(map[string]interface{}{
		"op": "friends", "friends": fl, "incoming": in,
		"outgoing": out, "blocked": bl,
	})
}

func opFriendAdd(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	if tu == "" || tu == c.User.Username {
		c.sendError("یوزرنیم دوست را وارد کن")
		return
	}
	tu2, ok := gUsers[tu]
	if !ok {
		c.sendError("کاربری با این یوزرنیم پیدا نشد")
		return
	}
	if strHas(c.User.Blocked, tu) {
		c.sendError("او در لیست بلاک توست؛ اول رفع بلاک کن")
		return
	}
	if strHas(tu2.Blocked, c.User.Username) {
		c.sendError("ارسال درخواست ممکن نیست")
		return // do not reveal blocks
	}
	if strHas(c.User.Friends, tu) {
		c.sendError("قبلاً دوست هستید")
		return
	}
	// mutual add -> instant friendship
	if strHas(c.User.Incoming, tu) {
		opFriendAccept(c, m)
		return
	}
	if strHas(tu2.Incoming, c.User.Username) {
		c.sendError("درخواست قبلاً فرستاده شده؛ منتظر پاسخ بمان")
		return
	}
	if len(tu2.Incoming) >= 50 {
		c.sendError("صندوق درخواست‌های او پر است")
		return
	}
	tu2.Incoming = strAdd(tu2.Incoming, c.User.Username)
	c.User.Outgoing = strAdd(c.User.Outgoing, tu)
	saveUsers()
	if tcl, ok := gOnline[tu]; ok {
		tcl.send(map[string]interface{}{"op": "friend_req", "from": c.User.Username,
			"display": c.User.Display, "color": colorFor(c.User.Username)})
	}
	log.Printf("friend req %s -> %s", c.User.Username, tu)
}

func opFriendAccept(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	tu2, ok := gUsers[tu]
	if !ok {
		c.sendError("کاربر پیدا نشد")
		return
	}
	if !strHas(c.User.Incoming, tu) {
		c.sendError("درخواستی از این کاربر نداری")
		return
	}
	c.User.Incoming = strDel(c.User.Incoming, tu)
	c.User.Friends = strAdd(c.User.Friends, tu)
	tu2.Outgoing = strDel(tu2.Outgoing, c.User.Username)
	tu2.Friends = strAdd(tu2.Friends, c.User.Username)
	saveUsers()
	c.send(map[string]interface{}{"op": "friend_added", "username": tu, "display": tu2.Display})
	if tcl, ok := gOnline[tu]; ok {
		tcl.send(map[string]interface{}{"op": "friend_added", "username": c.User.Username, "display": c.User.Display})
	}
	pushPresence(c.User)
	pushPresence(tu2)
	log.Printf("friends: %s + %s", c.User.Username, tu)
}

func opFriendDeny(c *Client, m map[string]interface{}) {
	if c.User == nil {
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	c.User.Incoming = strDel(c.User.Incoming, tu)
	if tu2, ok := gUsers[tu]; ok {
		tu2.Outgoing = strDel(tu2.Outgoing, c.User.Username)
	}
	saveUsers()
}

func opFriendCancel(c *Client, m map[string]interface{}) {
	if c.User == nil {
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	c.User.Outgoing = strDel(c.User.Outgoing, tu)
	if tu2, ok := gUsers[tu]; ok {
		tu2.Incoming = strDel(tu2.Incoming, c.User.Username)
	}
	saveUsers()
}

func opFriendRemove(c *Client, m map[string]interface{}) {
	if c.User == nil {
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	c.User.Friends = strDel(c.User.Friends, tu)
	if tu2, ok := gUsers[tu]; ok {
		tu2.Friends = strDel(tu2.Friends, c.User.Username)
	}
	saveUsers()
	// both lists change: ping both sides' friends
	pushPresence(c.User)
	if tu2, ok := gUsers[tu]; ok {
		pushPresence(tu2)
	}
}

func opFriendBlock(c *Client, m map[string]interface{}) {
	if c.User == nil {
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	if tu == c.User.Username {
		return
	}
	c.User.Blocked = strAdd(c.User.Blocked, tu)
	c.User.Friends = strDel(c.User.Friends, tu)
	c.User.Incoming = strDel(c.User.Incoming, tu)
	c.User.Outgoing = strDel(c.User.Outgoing, tu)
	if tu2, ok := gUsers[tu]; ok {
		tu2.Friends = strDel(tu2.Friends, c.User.Username)
		tu2.Incoming = strDel(tu2.Incoming, c.User.Username)
		tu2.Outgoing = strDel(tu2.Outgoing, c.User.Username)
	}
	saveUsers()
	pushPresence(c.User)
	if tu2, ok := gUsers[tu]; ok {
		pushPresence(tu2)
	}
}

func opFriendUnblock(c *Client, m map[string]interface{}) {
	if c.User == nil {
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	c.User.Blocked = strDel(c.User.Blocked, tu)
	saveUsers()
}

func opMsg(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	to, _ := m["to"].(string)
	to = strings.ToLower(strings.TrimSpace(to))
	text, _ := m["text"].(string)
	text = strings.TrimSpace(text)
	if text == "" || len(text) > 500 || to == "" || to == c.User.Username {
		return
	}
	tu2, ok := gUsers[to]
	if !ok {
		c.sendError("کاربر پیدا نشد")
		return
	}
	if !strHas(c.User.Friends, to) {
		c.sendError("پیام خصوصی فقط بین دوستان است")
		return
	}
	if strHas(c.User.Blocked, to) || strHas(tu2.Blocked, c.User.Username) {
		c.sendError("ارسال پیام ممکن نیست")
		return
	}
	// flood guard: 30 DMs / 10s per connection
	now := time.Now()
	keep := c.dmTimes[:0]
	for _, t := range c.dmTimes {
		if now.Sub(t) < 10*time.Second {
			keep = append(keep, t)
		}
	}
	c.dmTimes = keep
	if len(keep) >= 30 {
		c.sendError("کمی آرام‌تر پیام بفرست")
		return
	}
	c.dmTimes = append(c.dmTimes, now)

	msg := map[string]interface{}{"op": "dm", "from": c.User.Display, "from_user": c.User.Username,
		"color": colorFor(c.User.Username), "text": text, "ts": now.Unix()}
	if tcl, ok := gOnline[to]; ok {
		tcl.send(msg)
		c.send(map[string]interface{}{"op": "dm_sent", "to": to})
	} else {
		tu2.Offline = append(tu2.Offline, DM{From: c.User.Username, Display: c.User.Display,
			Text: text, Ts: now.Unix()})
		if len(tu2.Offline) > 50 {
			tu2.Offline = tu2.Offline[len(tu2.Offline)-50:]
		}
		saveUsers()
		c.send(map[string]interface{}{"op": "dm_sent", "to": to, "offline": true})
	}
}

// opJoinFriend returns the room info of a friend so the client can run its
// normal join flow (password prompt / player-vs-spectator choice).
func opJoinFriend(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	tu2, ok := gUsers[tu]
	if !ok || !strHas(c.User.Friends, tu) {
		c.sendError("فقط می‌توانی به بازی دوستانت بپیوندی")
		return
	}
	if tcl, ok := gOnline[tu]; ok && tcl.Room != nil {
		r := tcl.Room
		c.send(map[string]interface{}{"op": "join_ok", "code": r.Code, "priv": r.Private,
			"started": r.Started, "game": r.Game, "count": r.playerCount(), "cap": r.Capacity,
			"spec": r.spectatorCount(), "friend": tu2.Display})
		return
	}
	c.sendError("دوستت الان در اتاقی نیست")
}

func opInvite(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	if c.Room == nil {
		c.sendError("تو در اتاقی نیستی")
		return
	}
	to, _ := m["to"].(string)
	to = strings.ToLower(strings.TrimSpace(to))
	if _, ok := gUsers[to]; !ok || !strHas(c.User.Friends, to) {
		c.sendError("فقط می‌توانی دوستانت را دعوت کنی")
		return
	}
	if tcl, ok := gOnline[to]; ok {
		tcl.send(map[string]interface{}{"op": "room_invite", "from": c.User.Username,
			"from_display": c.User.Display, "code": c.Room.Code, "game": c.Room.Game,
			"priv": c.Room.Private, "started": c.Room.Started,
			"count": c.Room.playerCount(), "cap": c.Room.Capacity})
		c.send(map[string]interface{}{"op": "invite_sent", "to": to})
	} else {
		c.sendError("دوستت آنلاین نیست")
	}
}

func opLogin(c *Client, m map[string]interface{}) {
	if c.User != nil {
		c.sendError("قبلاً وارد شده‌ای")
		return
	}
	if !checkVer(c, m) {
		return
	}
	u, _ := m["username"].(string)
	u = strings.ToLower(strings.TrimSpace(u))
	p, _ := m["password"].(string)
	usr, ok := gUsers[u]
	if !ok {
		log.Printf("login: user %q not found", u)
		c.sendError("یوزرنیم یا رمز اشتباه است")
		return
	}
	if usr.Hash != hashPass(usr.Salt, p) {
		log.Printf("login: hash mismatch for %q", u)
		c.sendError("یوزرنیم یا رمز اشتباه است")
		return
	}
	usr.Token = randomHex(24)
	saveUsers()
	c.User = usr
	c.send(map[string]interface{}{"op": "auth_ok", "token": usr.Token, "username": u, "display": usr.Display})
	kickOldSessions(c, usr)
	deliverOffline(c, usr)
	pushPresence(usr)
	reattachRoom(c)
}

func opResume(c *Client, m map[string]interface{}) {
	if c.User != nil {
		return
	}
	if !checkVer(c, m) {
		return
	}
	tk, _ := m["token"].(string)
	if tk == "" {
		return
	}
	for _, usr := range gUsers {
		if usr.Token == tk {
			c.User = usr
			c.send(map[string]interface{}{"op": "auth_ok", "token": tk, "username": usr.Username, "display": usr.Display})
			deliverOffline(c, usr)
			pushPresence(usr)
			reattachRoom(c)
			return
		}
	}
	c.send(map[string]interface{}{"op": "auth_expired"})
}

// reattachRoom puts a returning user straight back into their room seat
// (the rejoin grace window keeps the seat alive after a disconnect).
func reattachRoom(c *Client) {
	if c.Room != nil || c.User == nil {
		return
	}
	for _, r := range gRooms {
		for _, m := range r.Members {
			if m.Username == c.User.Username {
				m.Cl = c
				m.Ping = -1
				c.Room = r
				c.Memb = m
				c.send(r.stateJSON())
				if len(r.ChatLog) > 0 {
					c.send(map[string]interface{}{"op": "chat_history", "msgs": r.ChatLog})
				}
				roomSysMsg(r, "«"+c.User.Display+"» به اتاق برگشت")
				r.broadcastState()
				pushPresence(c.User)
				log.Printf("%s reattached to room %s", c.User.Username, r.Code)
				return
			}
		}
	}
}

// rejoinSweeper ejects members whose grace window expired.
func rejoinSweeper() {
	for range time.Tick(15 * time.Second) {
		gMu.Lock()
		now := time.Now()
		for _, r := range gRooms {
			changed := false
			for i := 0; i < len(r.Members); {
				m := r.Members[i]
				if m.Cl == nil && !m.OfflineSince.IsZero() && now.Sub(m.OfflineSince) > rejoinGrace {
					roomSysMsg(r, "«"+m.Display+"» از اتاق حذف شد")
					r.clearPromoteReq(m.Username)
					r.removeMember(m)
					changed = true // removeMember shifted the slice; do not advance
				} else {
					i++
				}
			}
			if len(r.Members) == 0 {
				deleteRoom(r)
			} else if changed {
				r.broadcastState()
			}
		}
		gMu.Unlock()
	}
}

func opList(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	q, _ := m["search"].(string)
	q = strings.ToLower(strings.TrimSpace(q))
	rooms := make([]map[string]interface{}, 0)
	for _, r := range gRooms {
		if q != "" {
			match := strings.EqualFold(r.Code, q) ||
				strings.HasPrefix(strings.ToLower(r.Owner.Username), q) ||
				strings.Contains(strings.ToLower(r.Owner.Display), q) ||
				strings.Contains(strings.ToLower(r.Game), q)
			if !match {
				continue
			}
		}
		rooms = append(rooms, r.entry())
	}
	c.send(map[string]interface{}{"op": "room_list", "rooms": rooms})
}

func opCreate(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	if c.Room != nil {
		c.sendError("داخل یک اتاق هستی؛ اول خارج شو")
		return
	}
	priv, _ := m["priv"].(bool)
	pass, _ := m["password"].(string)
	game, _ := m["game"].(string)
	game = strings.TrimSpace(game)
	// spectator admission defaults to allowed when the client does not say
	spectRaw, hasSpect := m["spect"]
	spectOK := !hasSpect || spectRaw == nil || spectRaw.(bool)
	if len(game) > 60 {
		game = game[:60]
	}
	capf, _ := m["capacity"].(float64)
	cap := int(capf)
	if cap < 2 {
		cap = 2
	}
	if cap > maxCapacity {
		cap = maxCapacity
	}
	// one room per owner
	for _, r := range gRooms {
		if r.Owner != nil && r.Owner.Username == c.User.Username {
			c.sendError("تو قبلاً یک اتاق ساختی")
			return
		}
	}
	code := newRoomCode()
	r := &Room{Code: code, Private: priv, Capacity: cap, Game: game, SpectAllowed: spectOK}
	if priv && pass != "" {
		r.PassSalt = randomHex(8)
		r.PassHash = hashPass(r.PassSalt, pass)
	}
	memb := &Member{Username: c.User.Username, Display: c.User.Display, Color: colorFor(c.User.Username), Role: "player", Ready: true, Ping: -1, Cl: c}
	r.Members = append(r.Members, memb)
	r.Owner = memb
	c.Room = r
	c.Memb = memb
	gRooms[code] = r
	c.send(r.stateJSON())
	pushPresence(c.User)
	log.Printf("room %s created by %s (priv=%v cap=%d)", code, c.User.Username, priv, cap)
}

func newRoomCode() string {
	for {
		b := make([]byte, codeLen)
		_, _ = rand.Read(b)
		s := make([]byte, codeLen)
		for i := 0; i < codeLen; i++ {
			s[i] = codeAlphabet[int(b[i])%len(codeAlphabet)]
		}
		code := string(s)
		if _, taken := gRooms[code]; !taken {
			return code
		}
	}
}

func opJoin(c *Client, m map[string]interface{}) {
	if c.User == nil {
		c.sendError("اول وارد شو")
		return
	}
	if c.Room != nil {
		c.sendError("داخل یک اتاق هستی؛ اول خارج شو")
		return
	}
	code, _ := m["code"].(string)
	code = strings.ToUpper(strings.TrimSpace(code))
	pass, _ := m["password"].(string)
	role, _ := m["role"].(string)
	if role != "spectator" {
		role = "player"
	}
	r, ok := gRooms[code]
	if !ok {
		c.sendError("اتاقی با این کد پیدا نشد")
		return
	}
	if r.PassHash != "" && r.PassHash != hashPass(r.PassSalt, pass) {
		c.sendError("رمز اتاق اشتباه است")
		return
	}
	for _, x := range r.Members {
		if x.Username == c.User.Username {
			if x.Cl == nil {
				// offline member returning through a fresh join: take the slot back
				x.Cl = c
				x.Ping = -1
				c.Room = r
				c.Memb = x
				c.send(r.stateJSON())
				if len(r.ChatLog) > 0 {
					c.send(map[string]interface{}{"op": "chat_history", "msgs": r.ChatLog})
				}
				r.broadcastState()
				pushPresence(c.User)
				log.Printf("%s took back their slot in room %s", c.User.Username, code)
				return
			}
			c.sendError("تو داخل این اتاق هستی")
			return
		}
	}
	// Spectators are disabled for now (user request).
	if role == "spectator" {
		c.sendError("تماشاگر فعلاً غیرفعال است")
		return
	}
	if r.playerCount() >= r.Capacity || r.playerCount() >= maxCapacity {
		c.sendError("ظرفیت بازیکنان پر است")
		return
	}
	memb := &Member{Username: c.User.Username, Display: c.User.Display, Color: colorFor(c.User.Username), Role: role, Ready: false, Ping: -1, Cl: c}
	r.Members = append(r.Members, memb)
	c.Room = r
	c.Memb = memb
	c.send(r.stateJSON())
	if len(r.ChatLog) > 0 {
		c.send(map[string]interface{}{"op": "chat_history", "msgs": r.ChatLog})
	}
	if r.Started {
		c.send(map[string]interface{}{"op": "game_start", "ip": *publicIP, "port": r.RelayPort, "role": wireRole(r, memb)})
	}
	roomSysMsg(r, "«"+c.User.Display+"» وارد اتاق شد")
	r.broadcastState()
	pushPresence(c.User)
	log.Printf("%s joined room %s", c.User.Username, code)
}

func opLeave(c *Client) {
	if c.Room == nil {
		return
	}
	r := c.Room
	roomSysMsg(r, "«"+c.User.Display+"» از اتاق خارج شد")
	r.clearPromoteReq(c.User.Username)
	r.removeMember(c.Memb)
	c.Room = nil
	c.Memb = nil
	c.send(map[string]interface{}{"op": "left_room"})
	if len(r.Members) == 0 {
		deleteRoom(r)
	} else {
		r.broadcastState()
	}
	pushPresence(c.User)
}

func deleteRoom(r *Room) {
	// notify then drop
	for _, m := range r.Members {
		if m.Cl != nil {
			m.Cl.send(map[string]interface{}{"op": "room_closed"})
		}
		m.Cl.Room = nil
		m.Cl.Memb = nil
	}
	r.closeRelay()
	delete(gRooms, r.Code)
	log.Printf("room %s deleted", r.Code)
	// every member just left the room — their friends should see it
	bumpRoomPresence(r)
}

func opReady(c *Client, m map[string]interface{}) {
	if c.Room == nil {
		return
	}
	if !c.Memb.isPlayer() {
		c.sendError("تماشاگر نیاز به آماده‌شدن ندارد")
		return
	}
	v, _ := m["v"].(bool)
	c.Memb.Ready = v
	c.Room.broadcastState()
}

// opPromote turns a spectator into a player (host only). Requires a free
// player slot. If the game already started, the promoted member receives a
// fresh game_start and rejoins as a player (core does the state transfer).
func opPromote(c *Client, m map[string]interface{}) {
	if c.Room == nil || c.Memb != c.Room.Owner {
		c.sendError("فقط میزبان می‌تواند ارتقا بدهد")
		return
	}
	tu, _ := m["username"].(string)
	r := c.Room
	for _, x := range r.Members {
		if x.Username == tu {
			if x.isPlayer() {
				c.sendError("او قبلاً بازیکن است")
				return
			}
			if r.playerCount() >= r.Capacity || r.playerCount() >= maxCapacity {
				c.sendError("جای خالی برای بازیکن نیست")
				return
			}
			x.Role = "player"
			x.Ready = false
			r.clearPromoteReq(tu)
			roomSysMsg(r, "«"+x.Display+"» بازیکن شد")
			if r.Started && x.Cl != nil {
				x.Cl.send(map[string]interface{}{"op": "game_start", "ip": *publicIP, "port": r.RelayPort, "role": wireRole(r, x)})
			}
			r.broadcastState()
			log.Printf("%s promoted to player in %s", tu, r.Code)
			return
		}
	}
	c.sendError("این کاربر در اتاق نیست")
}

func opChat(c *Client, m map[string]interface{}) {
	if c.Room == nil {
		return
	}
	text, _ := m["text"].(string)
	text = strings.TrimSpace(text)
	if text == "" || len(text) > 500 {
		return
	}
	msg := map[string]interface{}{
		"op": "chat", "from": c.Memb.Display, "from_user": c.Memb.Username,
		"color": c.Memb.Color, "text": text, "ts": time.Now().Unix(),
	}
	c.Room.ChatLog = append(c.Room.ChatLog, msg)
	if len(c.Room.ChatLog) > 30 {
		c.Room.ChatLog = c.Room.ChatLog[len(c.Room.ChatLog)-30:]
	}
	c.Room.broadcast(msg)
}

func opKick(c *Client, m map[string]interface{}) {
	if c.Room == nil || c.Memb != c.Room.Owner {
		c.sendError("فقط میزبان می‌تواند کیک کند")
		return
	}
	tu, _ := m["username"].(string)
	for _, x := range c.Room.Members {
		if x.Username == tu {
			if x == c.Room.Owner {
				c.sendError("نمی‌توانی خودت را کیک کنی")
				return
			}
			if x.Cl != nil {
				x.Cl.send(map[string]interface{}{"op": "kicked"})
				x.Cl.Room = nil
				x.Cl.Memb = nil
			}
			c.Room.removeMember(x)
			c.Room.broadcastState()
			if u, ok := gUsers[tu]; ok {
				pushPresence(u) // kicked member left the room
			}
			log.Printf("%s kicked from %s", tu, c.Room.Code)
			return
		}
	}
	c.sendError("این کاربر در اتاق نیست")
}

func opClose(c *Client) {
	if c.Room == nil || c.Memb != c.Room.Owner {
		c.sendError("فقط میزبان می‌تواند اتاق را حذف کند")
		return
	}
	deleteRoom(c.Room)
}

func opStart(c *Client) {
	if c.Room == nil || c.Memb != c.Room.Owner {
		c.sendError("فقط میزبان می‌تواند بازی را شروع کند")
		return
	}
	r := c.Room
	if len(r.Members) < 2 || r.readyCount() < 2 {
		c.sendError("حداقل ۲ نفر باید آماده باشند")
		return
	}
	if err := r.openRelay(); err != nil {
		c.sendError("خطا در باز کردن کانال بازی: " + err.Error())
		return
	}
	r.Started = true
	for _, m := range r.Members {
		if m.Cl != nil {
			m.Cl.send(map[string]interface{}{"op": "game_start", "ip": *publicIP, "port": r.RelayPort, "role": wireRole(r, m)})
		}
	}
	r.broadcastState()
	bumpRoomPresence(r)
	log.Printf("room %s started, relay udp/%d", r.Code, r.RelayPort)
}

// roomSysMsg appends a system notice to the room chat so every member (and
// the in-game chat HUD) sees who left, dropped or came back.
func roomSysMsg(r *Room, text string) {
	msg := map[string]interface{}{
		"op": "chat", "from": "سیستم", "from_user": "system",
		"color": 0, "text": text, "ts": time.Now().Unix(),
	}
	r.ChatLog = append(r.ChatLog, msg)
	if len(r.ChatLog) > 30 {
		r.ChatLog = r.ChatLog[len(r.ChatLog)-30:]
	}
	r.broadcast(msg)
}

// clearPromoteReq drops a username from the promotion queue (if queued).
func (r *Room) clearPromoteReq(username string) {
	keep := r.PromoteReqs[:0]
	for _, u := range r.PromoteReqs {
		if u != username {
			keep = append(keep, u)
		}
	}
	r.PromoteReqs = keep
}

// opPromoteRequest: a spectator asks the host to be made a player. The
// request rides on room_state ("preqs") so it reaches the host even when the
// game is running and the lobby dialog is closed.
func opPromoteRequest(c *Client) {
	if c.Room == nil || c.Memb == nil {
		return
	}
	r := c.Room
	if !c.Memb.isPlayer() {
		c.sendError("تو همین حالا بازیکن هستی")
		return
	}
	if r.Started && r.playerCount() >= r.Capacity {
		c.sendError("جای خالی برای بازیکن وجود ندارد")
		return
	}
	for _, u := range r.PromoteReqs {
		if u == c.User.Username {
			return // already queued
		}
	}
	r.PromoteReqs = append(r.PromoteReqs, c.User.Username)
	if r.Owner != nil && r.Owner.Cl != nil && r.Owner != c.Memb {
		r.Owner.Cl.send(map[string]interface{}{
			"op": "promote_request", "from": c.User.Username, "from_display": c.User.Display,
		})
	}
	r.broadcastState()
}

// opExitGame: the user closed the game but keeps the lobby connection. Their
// seat stays, they get flagged for rejoin, and if they owned a started room
// the host role moves to another connected player - so when they come back
// they rejoin as a player (request: exiting players land back in the room).
func opExitGame(c *Client) {
	if c.Room == nil || c.Memb == nil || !c.Room.Started {
		return
	}
	r := c.Room
	if c.Memb == r.Owner {
		newOwner := (*Member)(nil)
		for _, x := range r.Members {
			if x != c.Memb && x.Cl != nil && x.isPlayer() {
				newOwner = x
				break
			}
		}
		if newOwner == nil {
			for _, x := range r.Members {
				if x != c.Memb && x.Cl != nil {
					newOwner = x
					break
				}
			}
		}
		if newOwner != nil {
			newOwner.Ready = true
			r.Owner = newOwner
			roomSysMsg(r, "«"+newOwner.Display+"» میزبان جدید شد")
			log.Printf("exitgame: host of %s moved to %s", r.Code, newOwner.Display)
		}
	}
	c.Memb.NeedRejoin = true
	roomSysMsg(r, "«"+c.User.Display+"» از بازی خارج شد و به اتاق برگشت")
	r.broadcastState()
}

// opRejoin lets a returning member of a started room boot back into the game.
func opRejoin(c *Client) {
	if c.Room == nil || c.Memb == nil {
		return
	}
	r := c.Room
	if !r.Started {
		c.sendError("بازی هنوز شروع نشده")
		return
	}
	c.Memb.NeedRejoin = false
	c.Memb.Cl = c
	roomSysMsg(r, "«"+c.User.Display+"» به بازی برگشت")
	c.send(map[string]interface{}{"op": "game_start", "ip": *publicIP, "port": r.RelayPort, "role": wireRole(r, c.Memb)})
	r.broadcastState()
	log.Printf("%s rejoined the game in %s", c.User.Username, r.Code)
}

// opMakeHost hands the host role to another member (owner only, before start).
func opMakeHost(c *Client, m map[string]interface{}) {
	if c.Room == nil || c.Memb != c.Room.Owner {
		c.sendError("فقط میزبان می‌تواند میزبان را عوض کند")
		return
	}
	r := c.Room
	if r.Started {
		c.sendError("هنگام بازی نمی‌توان میزبان را عوض کرد")
		return
	}
	tu, _ := m["username"].(string)
	tu = strings.ToLower(strings.TrimSpace(tu))
	for _, x := range r.Members {
		if x.Username == tu {
			if x == r.Owner {
				return
			}
			if !x.isPlayer() {
				c.sendError("اول باید تماشاگر به بازیکن ارتقا پیدا کند")
				return
			}
			c.Memb.Ready = false
			x.Ready = true
			r.Owner = x
			r.broadcastState()
			log.Printf("host of %s moved to %s", r.Code, tu)
			return
		}
	}
	c.sendError("این کاربر در اتاق نیست")
}

func opReportPing(c *Client, m map[string]interface{}) {
	if c.Room == nil {
		return
	}
	msf, ok := m["ms"].(float64)
	if !ok {
		return
	}
	ms := int(msf)
	if ms < 0 || ms > 10000 {
		ms = -1
	}
	if c.Memb.Ping != ms {
		c.Memb.Ping = ms
		c.Room.broadcastState()
	}
}

func opSecQGet(c *Client, m map[string]interface{}) {
	u, _ := m["username"].(string)
	u = strings.ToLower(strings.TrimSpace(u))
	usr, ok := gUsers[u]
	if !ok || usr.SecQ == "" {
		c.sendError("سؤال امنیتی برای این حساب ثبت نشده")
		return
	}
	c.send(map[string]interface{}{"op": "secq_ok", "question": usr.SecQ})
}

func opResetPass(c *Client, m map[string]interface{}) {
	u, _ := m["username"].(string)
	u = strings.ToLower(strings.TrimSpace(u))
	sqIdx, _ := m["secq_index"].(float64)
	a, _ := m["answer"].(string)
	np, _ := m["newpass"].(string)
	if len(np) < 4 {
		c.sendError("رمز جدید باید حداقل ۴ کاراکتر باشد")
		return
	}
	usr, ok := gUsers[u]
	if !ok || usr.SecQ == "" {
		c.sendError("حساب یا سؤال امنیتی پیدا نشد")
		return
	}
	// Validate secq_index matches stored question (for new users with predefined questions)
	if sqIdx >= 0 && int(sqIdx) < len(secQuestions) {
		if usr.SecQ != secQuestions[int(sqIdx)] {
			c.sendError("سؤال امنیتی با ثبت‌نام مطابقت ندارد")
			return
		}
	}
	if usr.SecA != hashPass(usr.Salt, normAnswer(a)) {
		c.sendError("پاسخ سؤال امنیتی اشتباه است")
		return
	}
	usr.Hash = hashPass(usr.Salt, np)
	usr.Token = randomHex(24)
	saveUsers()
	c.User = usr
	c.send(map[string]interface{}{"op": "auth_ok", "token": usr.Token, "username": u, "display": usr.Display})
	kickOldSessions(c, usr)
	deliverOffline(c, usr)
	pushPresence(usr)
	log.Printf("password reset for %s", u)
}

// ---------------------------------------------------------------- main

func handleConn(conn net.Conn) {
	c := &Client{conn: conn}
	if ra := conn.RemoteAddr(); ra != nil {
		c.IP = ra.String()
	}
	defer func() {
		gMu.Lock()
		if c.User != nil {
			if cur, ok := gOnline[c.User.Username]; ok && cur == c {
				delete(gOnline, c.User.Username)
			}
		}
		if c.Room != nil {
			r := c.Room
			// keep the seat for the rejoin grace window (request: a dropped
			// player must land right back in the room on reconnect)
			m := c.Memb
			m.Cl = nil
			m.Ping = -1
			m.OfflineSince = time.Now()
			if r.Started {
				m.NeedRejoin = true
			}
			// the host must never stall the room: migrate instantly
			if m == r.Owner {
				newOwner := (*Member)(nil)
				for _, x := range r.Members {
					if x != m && x.Cl != nil && x.isPlayer() {
						newOwner = x
						break
					}
				}
				if newOwner == nil {
					for _, x := range r.Members {
						if x != m && x.Cl != nil {
							newOwner = x
							break
						}
					}
				}
				if newOwner != nil {
					newOwner.Ready = true
					r.Owner = newOwner
					roomSysMsg(r, "«"+newOwner.Display+"» میزبان جدید شد")
				}
			}
				if r.Started {
			if c.User != nil {
				log.Printf("%s disconnected mid-game from room %s", c.User.Username, r.Code)
			}
		}
		roomSysMsg(r, "«"+m.Display+"» اتصالش قطع شد")
			r.broadcastState()
		}
		delete(gClients, c)
		if c.User != nil {
			pushPresence(c.User) // friends see "offline" now
		}
		gMu.Unlock()
		_ = conn.Close()
	}()
	gMu.Lock()
	gClients[c] = time.Now()
	gMu.Unlock()
	_ = conn.(*net.TCPConn).SetKeepAlive(true)

	sc := bufio.NewScanner(conn)
	sc.Buffer(make([]byte, 64*1024), 1024*1024)
	for sc.Scan() {
		handleLine(c, sc.Bytes())
	}
}

func main() {
	flag.Parse()
	loadUsers()
	gRooms = make(map[string]*Room)
	gOnline = make(map[string]*Client)
	go rejoinSweeper()
	gClients = make(map[*Client]time.Time)
	gRegRate = make(map[string][]time.Time)

	// heartbeat janitor: clients that go silent (no op, no ping) for 35s are
	// dropped so their rooms never zombie — host migration kicks in via defer.
	go func() {
		t := time.NewTicker(10 * time.Second)
		defer t.Stop()
		for range t.C {
			gMu.Lock()
			now := time.Now()
			for cl, last := range gClients {
				if now.Sub(last) > 35*time.Second {
					_ = cl.conn.Close()
				}
			}
			gMu.Unlock()
		}
	}()
	ln, err := net.Listen("tcp", fmt.Sprintf(":%d", tcpPort))
	if err != nil {
		log.Fatalf("listen: %v", err)
	}
	log.Printf("netlobby listening on tcp/%d, relay udp/%d-%d, public ip %s", tcpPort, udpRoomBase, udpRoomMax, *publicIP)
	for {
		conn, err := ln.Accept()
		if err != nil {
			log.Printf("accept: %v", err)
			continue
		}
		go handleConn(conn)
	}
}
