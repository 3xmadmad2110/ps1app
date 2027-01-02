package com.github.stenzek.duckstation;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;

import android.os.SystemClock;

/**
 * PS1App online lobby client — TCP JSON lines to the netlobby server.
 *
 * Handles: register/login/token-resume (with protocol version), room ops,
 * chat, ping measurement (report_ping), single-session takeovers and the
 * client-side heartbeat (server drops silent clients after 35s, so we ping
 * every 5s). Also sends UDP "announce" datagrams to the room relay port so
 * the relay learns our NAT endpoint before the game session starts.
 *
 * All listener callbacks arrive on the main thread. Reconnects automatically
 * every 5s while connected-ness is wanted.
 */
public final class NetplayOnlineClient {

    public static final int PROTO_VER = 1;

    public interface Listener {
        default void seatWait(String id, String reason) {}
        default void onAuthOk(String token, String username, String display) {
        }

        default void onAuthExpired() {
        }

        default void onNeedUpdate() {
        }

        default void onSessionKicked() {
        }

        default void onError(String msg) {
        }

        /** Host: a spectator asked to become a player. */
        default void onPromoteRequest(String from, String display) {
        }

        default void onCatalog(JSONObject data) {}
        default void onRoomList(org.json.JSONArray rooms) {
        }

        default void onRoomState(org.json.JSONObject st) {
        }

        default void onChat(org.json.JSONObject msg) {
        }

        default void onChatHistory(org.json.JSONArray msgs) {
        }

        default void onGameStart(String ip, int port, String role) {
        }

        default void onKicked() {
        }

        default void onRoomClosed() {
        }

        default void onLeftRoom() {
        }

        default void onSecQuestion(String question) {
        }

        default void onServerState(boolean connected) {
        }

        // ------------------------------------------------------------ friends

        /** Full friends snapshot: {friends, incoming, outgoing, blocked}. */
        default void onFriends(JSONObject data) {
        }

        /** Incoming friend request (push). */
        default void onFriendReq(String from, String display) {
        }

        /** A pending request was accepted (by either side). */
        default void onFriendAdded(String username, String display) {
        }

        /** Private message (live or offline replay, offline=true). */
        default void socialAck(String op,JSONObject msg){}
        default void onDm(JSONObject msg) {
        }

        /** A friend invited us to their room. */
        default void onRoomInvite(JSONObject inv) {
        }

        /** join_friend result: friend's room info for the normal join flow. */
        default void onJoinOk(JSONObject jo) {
        }
    }

    private static final String PREFS = "NetplayOnline";
    private static final String DEFAULT_SERVER = "95.38.233.86";
    private static final int DEFAULT_PORT = 8100;

    private static NetplayOnlineClient sInstance;

    /** Existing instance or null - never creates/connects. */
    public static synchronized NetplayOnlineClient peek() {
        return sInstance;
    }

    public static synchronized NetplayOnlineClient get(Context ctx) {
        if (sInstance == null)
            sInstance = new NetplayOnlineClient(ctx.getApplicationContext());
        return sInstance;
    }

    private final Context mCtx;
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private volatile Socket mSocket;
    private java.util.concurrent.BlockingQueue<JSONObject> mSendQueue =
            new java.util.concurrent.LinkedBlockingQueue<>(64);
    private volatile Listener mListener;

    /** In-game chat hook: receives room chat while the netplay dialog is closed. */
    public interface ChatHook {
        default void slotRequest(String id,String name,String action,int port){}
        default void slotGo(String id,String action,int port){}
        default void padRequest(String id,String name) {}
        default void seatRequest(String id, String name) {}
        default void dismissSeat() {}
        void onChat(org.json.JSONObject m);

        void onHistory(org.json.JSONArray msgs);

        void onRoomState(org.json.JSONObject st);
    }

    private static volatile ChatHook sChatHook;

    static void clearChatHook(ChatHook old) {
        if (old != null && old == sChatHook) setChatHook(null);
    }

    public static void setChatHook(ChatHook h) {
        sChatHook = h;
        if (sInstance != null) {
            NetplayOnlineClient c = sInstance;
            if (h == null) {
                c.mRecoverSince = 0;
                c.directAllowed = false;
                c.routeKey = "";
                c.pauseBy = "";
                c.gamePaused = false;
            } else if (c.mGsPort > 0) c.features();
        }
    }
    private volatile boolean mWantConnected = false;
    boolean gamePaused, directAllowed;
    String pauseBy = "", routeKey = "";
    private long testing;
    private int count, worst, best;
    private long lastFailure;
    void record(String event) {
        String prev = prefs().getString("connection_history", "");
        String row = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date()) + "   " + event + "\n";
        String lines = row + prev;
        if (lines.length() > 4096) lines = lines.substring(0,4096);
        prefs().edit().putString("connection_history", lines).apply();
    }
    void showReport(Context ctx) {
        String log = prefs().getString("connection_history", "هنوز رویدادی ثبت نشده");
        new android.app.AlertDialog.Builder(ctx).setTitle("گزارش محلی اتصال")
                .setMessage(log).setPositiveButton("بستن", null)
                .setNeutralButton("پاک کردن", (dlg,w) -> prefs().edit().remove("connection_history").apply()).show();
    }
    private void updateOptions() {
        AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi != null && sChatHook != null)
            hi.netplayOptions(gamePaused, directAllowed ? routeKey : "");
    }
    void features() {
        try {
            send(new JSONObject().put("op","features").put("slot_ready",sChatHook!=null).put("pad_ready",sChatHook != null).put("direct",directAllowed));
        } catch (Exception ignored) {}
    }
    void setDirect(boolean value) {
        directAllowed = value;
        if (!value) routeKey = "";
        updateOptions();
        features();
    }
    void pause(String action) {
        try { send(new JSONObject().put("op","pause").put("action",action)); }
        catch (Exception ignored) {}
    }
    void preflight(Context ctx, Runnable proceed) {
        if (testing != 0 || mCurrentRoom == null) return;
        final String code = mCurrentRoom.optString("code");
        testing = SystemClock.elapsedRealtime();
        final long start = testing;
        count = worst = 0;
        best = Integer.MAX_VALUE;
        android.widget.Toast.makeText(ctx, "در حال سنجش کیفیت اتصال…", android.widget.Toast.LENGTH_SHORT).show();
        for (int i=0;i<3;i++) mMain.postDelayed(() -> {
            if (testing != start) return;
            try { send(new JSONObject().put("op","ping").put("t", SystemClock.elapsedRealtime())); }
            catch(Exception ignored) {}
        }, i*300);
        mMain.postDelayed(() -> {
            if (testing != start) return;
            testing = 0;
            if (!mAuthed || mCurrentRoom == null || !code.equals(mCurrentRoom.optString("code"))) return;
            if (ctx instanceof android.app.Activity && (((android.app.Activity)ctx).isFinishing()
                    || ((android.app.Activity)ctx).isDestroyed())) return;
            int other = -1;
            JSONArray ms = mCurrentRoom.optJSONArray("members");
            if (ms != null) for (int i=0;i<ms.length();i++) {
                JSONObject m = ms.optJSONObject(i);
                if (m != null && !m.optBoolean("offline") && !savedUsername().equals(m.optString("username")))
                    other=Math.max(other,m.optInt("ping",-1));
            }
            if (count >= 3 && worst < 180 && worst-best < 70 && other < 180) {
                proceed.run();
                return;
            }
            String detail = (count < 3 ? "پاسخ کامل دریافت نشد" :
                    "بیشترین پینگ شما " + worst + " و اختلاف نمونه‌ها " + (worst-best) + " میلی‌ثانیه")
                    + (other >= 0 ? "\nپینگ حریف تا لابی " + other + " میلی‌ثانیه" : "");
            record(detail);
            new android.app.AlertDialog.Builder(ctx).setTitle("احتمال تأخیر در بازی")
                .setMessage(detail).setNegativeButton("انصراف", null)
                .setPositiveButton("ادامه", (dlg,w) -> {
                    if (mCurrentRoom != null && code.equals(mCurrentRoom.optString("code")) && mAuthed)
                        proceed.run();
                }).show();
        },1500);
    }
    private long mRecoverSince;
    private long mRetryAt;
    boolean recoveringGame() {
        return mRecoverSince != 0 && SystemClock.elapsedRealtime() - mRecoverSince < 110000;
    }

    private void beginRecovery() {
        ChatHook hud = sChatHook;
        if (hud != null) hud.dismissSeat();
        testing = 0;
        record("قطع ارتباط با لابی");
        routeKey = pauseBy = "";
        gamePaused = false;
        updateOptions();
        AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (sChatHook == null || mGsPort <= 0 || hi == null || !hi.netplayIsActive()
                || "spectator".equals(mGsRole)) return;
        if (mRecoverSince == 0) {
            mRecoverSince = SystemClock.elapsedRealtime();
            hi.netplayLobbyLink(mGsPort, 1);
        }
        mRetryAt = 0;
    }

    void recoverSeat(JSONObject room) {
        if (!recoveringGame() || !mAuthed || sChatHook == null || room == null ||
                !mPlayedRoom.equals(room.optString("code"))) return;
        JSONArray list = room.optJSONArray("members");
        if (list == null) return;
        for (int i = 0; i < list.length(); i++) {
            JSONObject member = list.optJSONObject(i);
            if (member == null || !savedUsername().equals(member.optString("username"))) continue;
            if (member.optBoolean("rejoin")) {
                if (SystemClock.elapsedRealtime() >= mRetryAt) {
                    mRetryAt = SystemClock.elapsedRealtime() + 5000;
                    rejoin();
                }
            } else {
                AndroidHostInterface hi = AndroidHostInterface.getInstance();
                if (hi != null) hi.netplayLobbyLink(mGsPort, member.optBoolean("host") ? 2 : 3);
                mRecoverSince = 0;
                record("اتصال دوباره به اتاق برقرار شد");
                features();
            }
            return;
        }
    }

    private volatile boolean mAuthed = false;
    private volatile int mRtt = -1;
    private volatile org.json.JSONObject mCurrentRoom;
    private volatile long mLastPong = 0;
    /** Bumped on every startReader(); stale threads' reconnects are ignored. */
    private volatile int mReaderGen = 0;
    private volatile Thread mHeartThread;
    private Thread mSenderThread;

    final RoomVoice voice;
    synchronized void offerVoice(JSONObject packet, int id) {
        if (mSocket==null || !mAuthed || mSendQueue.size()>=2 || !voice.sending(id)) return;
        try { mSendQueue.offer(packet.put("_capture",id)); } catch (org.json.JSONException ignored) {}
    }

    private NetplayOnlineClient(Context ctx) {
        voice=new RoomVoice(this,ctx);
        mCtx = ctx; social=TekkenFriends.active(ctx)?new TekkenFriends(ctx,this):null;
    }

    // ------------------------------------------------------------------ prefs

    private SharedPreferences prefs() {
        return mCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String server() {
        return prefs().getString("server", DEFAULT_SERVER);
    }

    public int serverPort() {
        return prefs().getInt("server_port", DEFAULT_PORT);
    }

    public void setServer(String ip, int port) {
        prefs().edit().putString("server", ip).putInt("server_port", port).apply();
    }

    public String token() {
        return prefs().getString("token", "");
    }

    public String savedUsername() {
        return prefs().getString("username", "");
    }

    public String savedDisplay() {
        return prefs().getString("display", "");
    }

    /** Password remembered when "یادآوری رمز" is on (Base64 in app-private prefs). */
    public String savedPassword() {
        String p = prefs().getString("pw_b64", "");
        if (p.isEmpty()) return "";
        try {
            return new String(android.util.Base64.decode(p, android.util.Base64.DEFAULT), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public void setSavedPassword(String pw) {
        if (pw == null || pw.isEmpty()) {
            prefs().edit().remove("pw_b64").apply();
            return;
        }
        prefs().edit().putString("pw_b64",
                android.util.Base64.encodeToString(pw.getBytes(), android.util.Base64.DEFAULT)).apply();
    }

    final TekkenFriends social;
    public void logout() {
        if(social!=null){social.plus.emit("sx_unbind","device",social.db.getString("push_device",""));social.reset();mFriends=null;}
        prefs().edit().remove("token").remove("username").remove("display")
                .remove("pw_b64").apply();
    }

    void clearListener(Listener old) {
        if (mListener == old) mListener = null;
    }

    public void setListener(Listener l) {
        mListener = l;
    }

    public boolean isAuthed() {
        return mAuthed;
    }

    public int lastRtt() {
        return mRtt;
    }

    /** Last room_state we received, or null when not in a room. */
    public org.json.JSONObject currentRoomState() {
        return mCurrentRoom;
    }

    // last game_start (kept so the room screen can re-enter a running game)
    private volatile String mGsIp;
    private volatile int mGsPort;
    private volatile String mGsRole;
    private volatile String mPlayedRoom = "";

    boolean playedInRoom(String code) {
        return !code.isEmpty() && code.equals(mPlayedRoom);
    }
    private volatile String mLastRoomPassword = "";

    public void setLastRoomPassword(String pass) {
        mLastRoomPassword = pass == null ? "" : pass;
    }

    public String lastRoomPassword() {
        return mLastRoomPassword;
    }

    public String lastGameStartIp() {
        return mGsIp;
    }

    public int lastGameStartPort() {
        return mGsPort;
    }

    public String lastGameStartRole() {
        return mGsRole;
    }

    // ------------------------------------------------------------------ connect

    public synchronized void connect() {
        if (mWantConnected)
            return;
        mWantConnected = true;
        mAuthed = false;
        startReader();
        startHeartbeat();
    }

    public synchronized void shutdown() {
        mWantConnected = false;
        mAuthed = false;
        mCurrentRoom = null;
        mGsIp = null;
        mGsPort = 0;
        mGsRole = null;
        mReaderGen++;
        mRecoverSince = 0;
        if (mHeartThread != null) mHeartThread.interrupt();
        mHeartThread = null;
        detach();
    }

    private static void closeLink(Socket socket) {
        try {
            if (socket != null) socket.close();
        } catch (java.io.IOException ignored) {}
    }

    // Caller holds this monitor. A new connection never inherits the old
    // sender or commands that may already have run on the server.
    private void detach() {
        voice.reset();
        Socket old = mSocket;
        mSocket = null;
        if (mSenderThread != null) mSenderThread.interrupt();
        mSenderThread = null;
        mSendQueue = new java.util.concurrent.LinkedBlockingQueue<>(64);
        mLastPong = 0;
        mRtt = -1;
        mAuthed = false;
        closeLink(old);
    }

    private synchronized void startReader() {
        if (!mWantConnected || mSocket != null) return;
        final String host = server();
        final int port = serverPort();
        final int gen = ++mReaderGen;
        final Socket link = new Socket();
        new Thread(() -> {
            boolean opened = false;
            try {
                link.connect(new InetSocketAddress(host, port), 6000);
                link.setSoTimeout(20000);
                link.setTcpNoDelay(true);
                final BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                        link.getOutputStream(), java.nio.charset.StandardCharsets.UTF_8));
                synchronized (this) {
                    if (!mWantConnected || gen != mReaderGen) return;
                    mSocket = link;
                    mLastPong = SystemClock.elapsedRealtime();
                    opened = true;
                }
                // Restore identity before releasing any queued room operations.
                String tk = token();
                if (!tk.isEmpty()) {
                    writer.write(new JSONObject().put("op", "resume").put("ver", PROTO_VER)
                            .put("social",social==null?"":"447").put("protocol","pad4").put("catalog_id", GameCatalog.id(mCtx)).put("token", tk).toString());
                    writer.newLine();
                    writer.flush();
                }
                synchronized (this) {
                    if (gen != mReaderGen || link != mSocket) return;
                    startSender(link, writer, mSendQueue);
                }
                mMain.post(() -> {
                    if (gen != mReaderGen || mSocket != link) return;
                    Listener l = mListener;
                    if (l != null) l.onServerState(true);
                });
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        link.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
                String line;
                while (gen == mReaderGen && (line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) continue;
                    try {
                        handle(new JSONObject(line), gen);
                    } catch (Exception e) {
                        Log.w("NPOnline", "bad line: " + e);
                    }
                }
            } catch (Exception e) {
                Log.w("NPOnline", "reader: " + e);
                mMain.post(() -> {
                    if (gen == mReaderGen && SystemClock.elapsedRealtime()-lastFailure > 5000) {
                        record("خطای اتصال • " + e.getClass().getSimpleName());
                        lastFailure = SystemClock.elapsedRealtime();
                    }
                });
            } finally {
                closeLink(link);
                synchronized (this) {
                    if (gen == mReaderGen && mWantConnected) {
                        if (opened) {
                            detach();
                            mMain.post(() -> {
                                if (gen != mReaderGen) return;
                                mAuthed = false;
                                beginRecovery();
                                Listener l = mListener;
                                if (l != null) l.onServerState(false);
                            });
                        }
                        mMain.postDelayed(() -> {
                            if (gen == mReaderGen) startReader();
                        }, opened ? 1200 : 5000);
                    }
                }
            }
        }, "np-online-reader").start();
    }

    private void startSender(Socket link, BufferedWriter writer,
                             java.util.concurrent.BlockingQueue<JSONObject> queue) {
        mSenderThread = new Thread(() -> {
            try {
                while (!link.isClosed()) {
                    JSONObject o = queue.take();
                    if (o.has("_capture")) {
                        if (!voice.sending(o.optInt("_capture"))) continue;
                        o.remove("_capture");
                    }
                    writer.write(o.toString());
                    writer.newLine();
                    writer.flush();
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (java.io.IOException failed) {
                closeLink(link);
            }
        }, "np-online-sender");
        mSenderThread.start();
    }

    private void startHeartbeat() {
        if (mHeartThread != null) return;
        mHeartThread = new Thread(() -> {
            while (Thread.currentThread() == mHeartThread) {
                try { Thread.sleep(5000); }
                catch (InterruptedException stop) { return; }
                synchronized (this) {
                    if (Thread.currentThread() != mHeartThread) return;
                    if (mSocket == null) continue;
                    long now = SystemClock.elapsedRealtime();
                    if (mLastPong != 0 && now - mLastPong > 15000) {
                        closeLink(mSocket);
                        continue;
                    }
                    try { send(new JSONObject().put("op", "ping").put("t", now)); }
                    catch (Exception ignored) {}
                }
            }
        }, "np-online-heart");
        mHeartThread.start();
    }

    public synchronized void send(JSONObject o) {
        if (!mSendQueue.offer(o)) {
            mMain.post(() -> {
                Listener listener = mListener;
                if (listener != null) listener.onError("صف درخواست‌ها پر است؛ دوباره تلاش کن");
            });
        }
    }

    // ------------------------------------------------------------------ ops

    public void register(String username, String display, String password, int secqIndex, String seca) {
        try {
            JSONObject o = new JSONObject();
            o.put("op", "register");
            o.put("social",social==null?"":"447").put("protocol","pad4").put("catalog_id", GameCatalog.id(mCtx));
            o.put("ver", PROTO_VER);
            o.put("username", username);
            o.put("display", display);
            o.put("password", password);
            o.put("secq_index", secqIndex);
            o.put("seca", seca);
            send(o);
        } catch (Exception ignored) {
        }
    }

    public void login(String username, String password) {
        try {
            JSONObject o = new JSONObject();
            o.put("op", "login");
            o.put("social",social==null?"":"447").put("protocol","pad4").put("catalog_id", GameCatalog.id(mCtx));
            o.put("ver", PROTO_VER);
            o.put("username", username);
            o.put("password", password);
            send(o);
        } catch (Exception ignored) {
        }
    }

    public void getSecQuestion(String username) {
        try {
            JSONObject o = new JSONObject();
            o.put("op", "secq_get");
            o.put("username", username);
            send(o);
        } catch (Exception ignored) {
        }
    }

    public void resetPassword(String username, int secqIndex, String answer, String newpass) {
        try {
            JSONObject o = new JSONObject();
            o.put("op", "reset_pass");
            o.put("username", username);
            o.put("secq_index", secqIndex);
            o.put("answer", answer);
            o.put("newpass", newpass);
            send(o);
        } catch (Exception ignored) {
        }
    }

    public void listRooms(String search) {
        try {
            JSONObject o = new JSONObject();
            o.put("op", "list");
            if (search != null && !search.trim().isEmpty())
                o.put("search", search.trim());
            send(o);
        } catch (Exception ignored) {
        }
    }

    public void createRoom(boolean priv, String password, int capacity, String game,
                           boolean spectAllowed, boolean story) {
        try {
            JSONObject o = new JSONObject();
            setLastRoomPassword(priv ? password : "");
            o.put("op", "create");
            o.put("mode",story ? "story" : "multi");
            o.put("priv", priv);
            if (priv && password != null && !password.isEmpty())
                o.put("password", password);
            o.put("capacity", capacity);
            o.put("game", game);
            o.put("spect", spectAllowed);
            send(o);
        } catch (Exception ignored) {
        }
    }

    volatile int naturalPlayers=2, gameCapacity=2;
    volatile String meshKey="";
    void requestSlot(boolean save,int port){
        try{send(new JSONObject().put("op","slot_request").put("port",port).put("action",save?"save":"load"));}
        catch(org.json.JSONException ignored){}
    }
    void seatMessage(String op, String id, boolean accept) { seatMessage(op,id,accept,false); }
    void seatMessage(String op, String id, boolean accept,boolean block) {
        try {
            send(new JSONObject().put("op", op).put("block",block).put("id", id).put("port", mGsPort).put("accept", accept));
        } catch (org.json.JSONException ignored) {}
    }

    public void joinRoom(String code, String password, String role) {
        try {
            JSONObject o = new JSONObject();
            setLastRoomPassword(password);
            o.put("op", "join").put("approval", true);
            o.put("code", code);
            if (password != null && !password.isEmpty())
                o.put("password", password);
            if (role != null)
                o.put("role", role);
            send(o);
        } catch (Exception ignored) {
        }
    }

    public void leaveRoom() {
        voice.reset();
        try {
            send(new JSONObject().put("op", "leave"));
        } catch (Exception ignored) {
        }
    }

    public void setReady(boolean v) {
        try {
            send(new JSONObject().put("op", "ready").put("v", v));
        } catch (Exception ignored) {
        }
    }

    /** Hands the host role to another member of the room (owner only). */
    public void makeHost(String username) {
        try {
            send(new JSONObject().put("op", "make_host").put("username", username));
        } catch (Exception ignored) {
        }
    }

    /** Boots back into a running game after a drop (server re-sends game_start). */
    /** PS1App: user closed the game but stays in the lobby; keep the seat
     *  flagged for rejoin (server migrates the host if we owned it). */
    public void exitGame() {
        try {
            send(new JSONObject().put("op", "exitgame"));
        } catch (Exception ignored) {
        }
    }

    // Only the lobby elects the owner. Native code applies this at a frame boundary.
    void publishGameRoster(JSONObject room) {
        if (room == null || !room.optBoolean("started") || mGsPort <= 0) return;
        JSONArray members = room.optJSONArray("members");
        if (members == null) return;
        String me = savedUsername();
        JSONObject self = null;
        boolean other = false;
        for (int i = 0; i < members.length(); ++i) {
            JSONObject m = members.optJSONObject(i);
            if (m == null || m.optBoolean("offline") || m.optBoolean("rejoin")
                    || !"player".equals(m.optString("role"))) continue;
            if (me.equals(m.optString("username"))) self = m;
            else other = true;
        }
        if (self == null) return;
        boolean owner = self.optBoolean("host");
        AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (hi != null) {
            hi.netplayRoomRole(mGsPort, owner, other);
            hi.netplayPad(mGsPort,room.optBoolean("single"),other && !room.optString("pad_guest").isEmpty());
            mGsRole = owner ? "host" : "player";
            NetplayAutoStart.setRoleLabel(owner ? "میزبان" : "مهمان");
        }
    }

    public void rejoin() {
        try {
            send(new JSONObject().put("op", "rejoin"));
        } catch (Exception ignored) {
        }
    }

    /** Spectator asks the host to be promoted to a player (queued via room_state). */
    public void promoteRequest() {
        try {
            send(new JSONObject().put("op", "promote_request"));
        } catch (Exception ignored) {
        }
    }

    public void chat(String text) {
        try {
            send(new JSONObject().put("op", "chat").put("text", text));
        } catch (Exception ignored) {
        }
    }

    public void kick(String username) {
        try {
            send(new JSONObject().put("op", "kick").put("username", username));
        } catch (Exception ignored) {
        }
    }

    public void promote(String username) {
        try {
            send(new JSONObject().put("op", "promote").put("username", username));
        } catch (Exception ignored) {
        }
    }

    public void closeRoom() {
        try {
            send(new JSONObject().put("op", "close"));
        } catch (Exception ignored) {
        }
    }

    public void startGame() {
        try {
            send(new JSONObject().put("op", "start"));
        } catch (Exception ignored) {
        }
    }

    public void reportPing(int ms) {
        try {
            send(new JSONObject().put("op", "report_ping").put("ms", ms));
        } catch (Exception ignored) {
        }
    }

    /** UDP announce to the room relay so the fan-out learns our NAT endpoint.
     *  NOTE: the game core now announces from its own real ENet socket (the
     *  mapping Java creates here is a different NAT slot, so this would be
     *  useless); kept as a no-op stub for API stability. */
    @SuppressWarnings("unused")
    public void announceToRelay(String ip, int port) {
    }

    // ------------------------------------------------------------------ friends

    /** Last friends snapshot from the server (op:"friends" response). */
    private volatile JSONObject mFriends;

    public JSONObject lastFriends() {
        return mFriends;
    }

    public void friendsList() {
        try {
            send(new JSONObject().put("op", "friends"));
        } catch (Exception ignored) {
        }
    }

    public void friendAdd(String username) {
        try {
            send(new JSONObject().put("op", "friend_add").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    public void friendAccept(String username) {
        try {
            send(new JSONObject().put("op", "friend_accept").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    public void friendDeny(String username) {
        try {
            send(new JSONObject().put("op", "friend_deny").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    public void friendCancel(String username) {
        try {
            send(new JSONObject().put("op", "friend_cancel").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    public void friendRemove(String username) {
        try {
            send(new JSONObject().put("op", "friend_remove").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    public void friendBlock(String username) {
        try {
            send(new JSONObject().put("op", "friend_block").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    public void friendUnblock(String username) {
        try {
            send(new JSONObject().put("op", "friend_unblock").put("username", username));
            if(social!=null)friendsList();
        } catch (Exception ignored) {
        }
    }

    /** Private message to a friend (server delivers live or stores offline). */
    public void dm(String to, String text) {
        try {
            send(new JSONObject().put("op", "msg").put("to", to).put("text", text));
        } catch (Exception ignored) {
        }
    }

    /** Ask for a friend's room so we can join/watch their game. */
    public void joinFriend(String username) {
        try {
            send(new JSONObject().put("op", "join_friend").put("username", username));
        } catch (Exception ignored) {
        }
    }

    /** Invite a friend to the room I am in. */
    public void inviteFriend(String username) {
        try {
            send(new JSONObject().put("op", "invite").put("to", username));
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ dispatch

    private void handle(JSONObject m, int gen) {
        if ("voice".equals(m.optString("op"))) {
            if (gen==mReaderGen) voice.receive(m);
            return;
        }
        String op = m.optString("op", "");
        mMain.post(() -> {
            if (gen != mReaderGen) return;
            Listener l = mListener;
            if(social!=null){
                social.event(op,m);
                if(op.startsWith("sx_")){social.plus.event(op,m);return;}
                if(op.equals("room_state"))social.remember(m);
                if(l!=null && (op.equals("dm_sent")||op.equals("invite_sent")))l.socialAck(op,m);
            }
            switch (op) {
                case "pong": {
                    long t = m.optLong("t", 0);
                    if (t > 0) {
                        mRtt = (int) (SystemClock.elapsedRealtime() - t);
                        if (testing != 0 && t >= testing) {
                            count++; worst = Math.max(worst,mRtt); best = Math.min(best,mRtt);
                        }
                        if (mRtt < 0 || mRtt > 10000)
                            mRtt = -1;
                    }
                    mLastPong = SystemClock.elapsedRealtime();
                    // share the measured latency so other members see our ping
                    if (mAuthed && mRtt >= 0) {
                        try {
                            send(new JSONObject().put("op", "report_ping").put("ms", mRtt));
                        } catch (Exception ignored) {
                        }
                    }
                    break;
                }
                case "auth_ok": {
                    mFriends = null;
                    mAuthed = true;
                    String tk = m.optString("token", "");
                    String un = m.optString("username", "");
                    String dp = m.optString("display", "");
                    prefs().edit().putString("token", tk).putString("username", un)
                            .putString("display", dp).apply();
                    if(social!=null)social.plus.auth(m);
                    if (l != null)
                        l.onAuthOk(tk, un, dp);
                    friendsList();
                    break;
                }
                case "auth_expired":
                    logout();
                    if (l != null)
                        l.onAuthExpired();
                    break;
                case "need_update":
                    if (l != null)
                        l.onNeedUpdate();
                    break;
                case "session_kicked":
                    mAuthed = false;
                    logout();
                    if (l != null)
                        l.onSessionKicked();
                    break;
                case "route":
                    routeKey = directAllowed ? m.optString("key") : "";
                    updateOptions();
                    break;
                case "pause_state":
                    pauseBy = m.optString("by");
                    gamePaused = m.optBoolean("paused");
                    updateOptions();
                    break;
                case "error":
                    record("درخواست لابی رد شد");
                    if (sChatHook != null) android.widget.Toast.makeText(mCtx, m.optString("msg"),
                            android.widget.Toast.LENGTH_SHORT).show();
                    if (l != null)
                        l.onError(m.optString("msg", "خطای ناشناخته"));
                    break;
                case "slot_go": {
                    ChatHook target=sChatHook;
                    if(target!=null)target.slotGo(m.optString("id"),m.optString("slot"),m.optInt("port"));
                    break;
                }
                case "pad_notice":
                    android.widget.Toast.makeText(mCtx,m.optString("msg"),android.widget.Toast.LENGTH_SHORT).show();
                    break;
                case "tt_update":
                    if(TekkenFriends.active(mCtx))TekkenAdCheck.receive(mCtx,this,m);
                    break;
                case "room_list":
                    if(TekkenFriends.active(mCtx))TekkenAdCheck.receive(mCtx,this,m);
                    naturalPlayers=Math.max(1,Math.min(4,m.optInt("natural_players",2)));
                    if (l != null) {
                        boolean match=GameCatalog.id(mCtx).equals(m.optString("catalog_id"));
                        l.onCatalog(match?m.optJSONObject("catalog"):null);
                        l.onRoomList(match?m.optJSONArray("rooms"):new org.json.JSONArray());
                    }
                    break;
                case "room_state":
                    mCurrentRoom = m;
                    voice.room(m);
                    recoverSeat(m);
                    if (l != null)
                        l.onRoomState(m);
                    ChatHook hr = sChatHook;
                    if (hr != null) {
                        publishGameRoster(m);
                        hr.onRoomState(m);
                    }
                    break;
                case "seat_request":
                case "seat_wait":
                case "seat_end": {
                    String id = m.optString("id");
                    ChatHook hook = sChatHook;
                    if ("seat_request".equals(m.optString("op"))) {
                        if (hook!=null && m.has("slot")) hook.slotRequest(id,m.optString("from"),m.optString("slot"),m.optInt("port"));
                        else if (hook != null && m.optBoolean("pad")) hook.padRequest(id,m.optString("from"));
                        else if (hook != null) hook.seatRequest(id, m.optString("from"));
                        else seatMessage("seat_reply", id, false);
                    } else if ("seat_wait".equals(m.optString("op"))) {
                        if (l != null) l.seatWait(id, null);
                        else seatMessage("seat_cancel", id, false);
                    } else {
                        if (hook != null) hook.seatRequest(id, null);
                        if (l != null) l.seatWait(id, m.optString("msg"));
                    }
                    break;
                }
                case "promote_request":
                    if (l != null)
                        l.onPromoteRequest(m.optString("from"), m.optString("from_display"));
                    break;
                case "chat_history":
                    if (l != null)
                        l.onChatHistory(m.optJSONArray("msgs"));
                    ChatHook hh = sChatHook;
                    if (hh != null)
                        hh.onHistory(m.optJSONArray("msgs"));
                    break;
                case "chat":
                    if (l != null)
                        l.onChat(m);
                    ChatHook hc = sChatHook;
                    if (hc != null)
                        hc.onChat(m);
                    break;
                case "game_start":
                    gameCapacity=m.optInt("cap",2);
                    meshKey=m.optString("mesh");
                    record("ورود به بازی");
                    mGsIp = m.optString("ip", "");
                    mGsPort = m.optInt("port", 0);
                    mGsRole = m.optString("role", "player");
                    JSONObject activeRoom = mCurrentRoom;
                    if (activeRoom != null) mPlayedRoom = activeRoom.optString("code");
                    if (recoveringGame() && sChatHook != null) break;
                    if (l != null)
                        l.onGameStart(mGsIp, mGsPort, mGsRole);
                    break;
                case "kicked":
                case "room_closed":
                case "left_room":
                    testing = 0;
                    mRecoverSince = 0;
                    routeKey = pauseBy = "";
                    gamePaused = directAllowed = false;
                    updateOptions();
                    voice.reset();
                    mCurrentRoom = null;
                    mGsIp = null;
                    mGsPort = 0;
                    mGsRole = null;
                    mLastRoomPassword = "";
                    if (!op.equals("left_room")) mPlayedRoom = "";
                    if (op.equals("kicked") && sChatHook!=null)
                        android.widget.Toast.makeText(mCtx,"میزبان شما را از اتاق خارج کرد",android.widget.Toast.LENGTH_LONG).show();
                    if (l != null) {
                        if (op.equals("kicked"))
                            l.onKicked();
                        else if (op.equals("room_closed"))
                            l.onRoomClosed();
                        else
                            l.onLeftRoom();
                    }
                    break;
                case "secq_ok":
                    if (l != null)
                        l.onSecQuestion(m.optString("question", ""));
                    break;
                case "friends":
                    mFriends = m;
                    if(social!=null)PlayerProfile.changed(social);
                    if(social!=null)social.liveInvitation();
                    if (l != null)
                        l.onFriends(m);
                    break;
                case "friend_req":
                    if (l != null)
                        l.onFriendReq(m.optString("from", ""), m.optString("display", ""));
                    friendsList(); // refresh badge/lists
                    break;
                case "friend_added":
                    if (l != null)
                        l.onFriendAdded(m.optString("username", ""), m.optString("display", ""));
                    friendsList();
                    break;
                case "friend_update": {
                    // Presence can arrive before the first full list on either device.
                    JSONObject snap = mFriends;
                    if (snap == null) break; // auth_ok already requested the snapshot
                    JSONArray fl = snap.optJSONArray("friends");
                    JSONObject pr = m.optJSONObject("presence");
                    String un = m.optString("username", "");
                    if (fl == null || pr == null || un.isEmpty() || !pr.has("state")) break;
                    for (int i = 0; i < fl.length(); i++) {
                        JSONObject fr = fl.optJSONObject(i);
                        if (fr == null || !un.equals(fr.optString("username"))) continue;
                        // The server omits room fields after a friend leaves.
                        try {
                            for (String key : new String[]{"state", "game", "code", "priv", "started","avatar","bio","vip","games","catalog","seen","count","cap","can_notify","mode"})
                                fr.put(key, pr.opt(key));
                        } catch (org.json.JSONException invalidPresence) {
                            break;
                        }
                        if(social!=null)PlayerProfile.changed(social);
                        if(social!=null&&social.invitation!=null&&un.equals(social.invitation.optString("from")))social.liveInvitation();
                        if (l != null) l.onFriends(snap);
                        break;
                    }
                    break;
                }
                case "dm":
                    if (l != null)
                        l.onDm(m);
                    break;
                case "dm_sent":
                    break; // optimistic UI already shows the bubble
                case "room_invite":
                    if (l != null)
                        l.onRoomInvite(m);
                    break;
                case "join_ok":
                    if (l != null)
                        l.onJoinOk(m);
                    break;
                case "invite_sent":
                    break;
                default:
                    break;
            }
        });
    }
}
