// SPDX-FileCopyrightText: 2023 Connor McLaughlin <stenzek@gmail.com> and contributors.
// SPDX-License-Identifier: (GPL-3.0 OR CC-BY-NC-ND-4.0)
//
// PS1App netplay: rollback netplay ported from stenzek/duckstation PR #3000,
// adapted to this 2021-era DuckStation base:
//  - Host:: calls are routed through g_host_interface.
//  - Save states use the fork's System::SaveState(ByteStream*, u32) /
//    System::LoadState(ByteStream*, bool) API.
//  - ImGui/chat UI is not used here; messages go to the host OSD, chat is
//    carried by the protocol but has no local UI in v1.
//  - Nat traversal is deferred to a later phase; sessions connect directly
//    by IP:port.

#include "netplay.h"
#include "netplay_packets.h"

// TEMP netplay debug: dual-channel, hang-proof logging.
//  - direct logd write (bypasses the Log:: pipeline entirely)
//  - mmap'd shared ring buffer (no syscalls per mark after init, so a stalled
//    FUSE/storage layer can never block the caller)
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <chrono>
#include <fcntl.h>
#include <sys/mman.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <android/log.h>
#endif

static void NpDbgRing(const char* line, size_t len)
{
  static char* s_ring = nullptr;
  static size_t s_ring_size = 0;
  if (!s_ring)
  {
#ifndef PS1_APP_ID
#define PS1_APP_ID com.farsipsx.ps1app
#endif
#define PS1_STRING_INNER(id) #id
#define PS1_STRING(id) PS1_STRING_INNER(id)
    const char* path = "/storage/emulated/0/Android/data/" PS1_STRING(PS1_APP_ID) "/files/np_ring.bin";
#undef PS1_STRING
#undef PS1_STRING_INNER
    const size_t kSize = 512 * 1024;
    int fd = open(path, O_RDWR | O_CREAT, 0644);
    if (fd < 0)
      return;
    ftruncate(fd, (off_t)kSize);
    void* m = mmap(nullptr, kSize, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    close(fd);
    if (m == MAP_FAILED)
      return;
    s_ring = static_cast<char*>(m);
    s_ring_size = kSize;
    if (std::memcmp(s_ring, "NPRING1", 8) != 0)
    {
      std::memcpy(s_ring, "NPRING1", 8);
      *reinterpret_cast<volatile unsigned long long*>(s_ring + 16) = 128;
    }
    NpDbgRing("=== NEW SESSION ===", 19);
    return;
  }

  unsigned long long cur = *reinterpret_cast<volatile unsigned long long*>(s_ring + 16);
  if (cur < 128 || cur + len + 2 >= s_ring_size)
    cur = 128;
  std::memcpy(s_ring + cur, line, len);
  s_ring[cur + len] = '\n';
  *reinterpret_cast<volatile unsigned long long*>(s_ring + 16) = cur + len + 1;
}

static void NpDbgFile(const char* fmt, ...)
{
  using DbgClk = std::chrono::steady_clock;
  static const DbgClk::time_point s_dbg_t0 = DbgClk::now();
  char buf[512];
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(buf, sizeof(buf), fmt, ap);
  va_end(ap);

  char line[600];
  const int n = snprintf(line, sizeof(line), "[%9.3f] %s",
                         std::chrono::duration<double>(DbgClk::now() - s_dbg_t0).count(), buf);
  if (n <= 0)
    return;
#ifdef __ANDROID__
  __android_log_print(ANDROID_LOG_ERROR, "NPDBG", "%s", line);
#endif
  NpDbgRing(line, static_cast<size_t>(n));
}

#include "bios.h"
#include "controller.h"
#include "cpu_core.h"
#include "cpu_code_cache.h"
#include "digital_controller.h"
#include "gpu.h"
#include "host_interface.h"
#include "memory_card.h"
#include "pad.h"
#include "save_state_version.h"
#include "settings.h"
#include "system.h"

#include "common/assert.h"
#include "common/byte_stream.h"
#include "common/log.h"
#include "common/string_util.h"
#include "common/timer.h"

#include "fmt/format.h"

#include <algorithm>
#include <atomic>
#include <mutex>
#include <bitset>
#include <cinttypes>
#include <cmath>
#include <cstddef>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <memory>

#include "xxhash.h"
#include "netplay_sync.h"
#include "netplay_path.h"
Log_SetChannel(Netplay);

#ifdef _WIN32
#include "common/windows_headers.h"
#endif

// TODO: windows.h getting picked up somewhere here...
#include "enet/enet.h"
#include "ggponet.h"

namespace Netplay {

using SaveStateBuffer = std::unique_ptr<System::MemorySaveState>;

struct Input
{
  u32 button_data;
};

// TODO: Might be a bit generous... should we move this to config?
static constexpr float MAX_CONNECT_TIME = 30.0f;
// Bulk state transfer has a separate deadline from initial connection.
static constexpr float MAX_SYNC_TIME = 90.0f;
static constexpr u32 MAX_CONNECT_RETRIES = 4;

static bool NpAdvFrameCb(void* ctx, int flags);
static bool NpSaveFrameCb(void* ctx, unsigned char** buffer, int* len, int* checksum, int frame);
static bool NpLoadFrameCb(void* ctx, unsigned char* buffer, int len, int rb_frames, int frame_to_load);
static void NpFreeBuffCb(void* ctx, void* buffer, int frame);
static bool NpOnEventCb(void* ctx, GGPOEvent* ev);

static Input ReadLocalInput();
static GGPOErrorCode AddLocalInput(Netplay::Input input);
static GGPOErrorCode SyncInput(Input inputs[MAX_PLAYERS], int* disconnect_flags);
static void SetInputs(Input inputs[MAX_PLAYERS]);

static void SetSettings(const ConnectResponseMessage* msg);
static void FillSettings(ConnectResponseMessage* msg);
static void RestoreSessionSettings();
static u64 ComputeLocalGameHash();
static void SnapshotAndIsolateSessionState();
static void RestoreSessionStateFromSnapshot();

static void CloseSessionWithError(const std::string_view& message);
static void RequestCloseSession(CloseSessionMessage::Reason reason);

// ENet
static bool InitializeEnet();
static void ShutdownEnetHost();
static std::string PeerAddressString(const ENetPeer* peer);
static void HandleEnetEvent(const ENetEvent* event);
static bool AwaitRoomOwner();
static void PollEnet(Common::Timer::Value until_time);

// Player management
static bool IsHost();
static bool IsValidPlayerId(s32 player_id);
static s32 GetFreePlayerId();
static s32 GetPlayerIdForPeer(const ENetPeer* peer);
std::string_view GetNicknameForPlayer(s32 player_id);
static void NotifyPlayerJoined(s32 player_id);
static void DropPlayer(s32 player_id, DropPlayerReason reason);
static void ShowChatMessage(s32 player_id, const std::string_view& message);
static void RequestReset(ResetRequestMessage::Reason reason, s32 causing_player_id = 0);
static void SendConnectRequest();

// Spectators
static bool IsSpectator(const ENetPeer* peer);
static s32 GetFreeSpectatorSlot();
static s32 GetSpectatorSlotForPeer(const ENetPeer* peer);
static void DropSpectator(s32 slot_id, DropPlayerReason reason);

// Control packets
static void HandleMessageFromNewPeer(ENetPeer* peer, const ENetPacket* pkt);
static void HandleControlMessage(s32 player_id, const ENetPacket* pkt);
static void HandleConnectResponseMessage(s32 player_id, const ENetPacket* pkt);
static void HandleJoinResponseMessage(s32 player_id, const ENetPacket* pkt);
static void HandlePreResetMessage(s32 player_id, const ENetPacket* pkt);
static void HandleResetMessage(s32 player_id, const ENetPacket* pkt);
static void HandleResetCompleteMessage(s32 player_id, const ENetPacket* pkt);
static void HandleResumeSessionMessage(s32 player_id, const ENetPacket* pkt);
static void HandleResetRequestMessage(s32 player_id, const ENetPacket* pkt);
static void HandlePlayerJoinedMessage(s32 player_id, const ENetPacket* pkt);
static void HandleDropPlayerMessage(s32 player_id, const ENetPacket* pkt);
static void HandleCloseSessionMessage(s32 player_id, const ENetPacket* pkt);
static void HandleChatMessage(s32 player_id, const ENetPacket* pkt);

// GGPO session.
static void CreateGGPOSession();
static void DestroyGGPOSession();
static bool Start(bool is_hosting, std::string nickname, const std::string& remote_addr, s32 port, s32 ldelay);
static void CloseSession();
static void SetSessionState(SessionState state);

// Host functions.
static void HandlePeerConnectionAsHost(ENetPeer* peer);
static void HandlePeerConnectionAsNonHost(ENetPeer* peer, s32 claimed_player_id);
static void HandlePeerDisconnectionAsHost(s32 player_id);
static void HandlePeerDisconnectionAsNonHost(s32 player_id);
static void PreReset();
static void Reset();
static void UpdateResetState();
static void UpdateConnectingState();

static void NetplayAdvanceFrame(Netplay::Input inputs[], int disconnect_flags);
static void AdvanceFrame();

static s32 CurrentFrame();

/// Frame Pacing
static void InitializeFramePacing();
static void HandleTimeSyncEvent(float frame_delta, int update_interval);

// Desync Detection
static void GenerateChecksumForFrame(int* checksum, int frame, unsigned char* buffer, int buffer_size);

// OSD
static void OnNetplayMessage(std::string message);

//////////////////////////////////////////////////////////////////////////
// Variables
//////////////////////////////////////////////////////////////////////////

static SessionState s_state = SessionState::Inactive;
static bool send_desync_notifications = true;
// PS1App: OSD flood guard - show at most one desync notice per ~7.5s (full detail stays in logcat)
static u32 s_lastDesyncOsdFrame = 0;

/// Enet
struct Peer
{
  ENetPeer* peer;
  std::string nickname;
  GGPOPlayerHandle ggpo_handle;
  bool supports_zlib = false;
  bool delta = false;
  u64 base = 0;
};
static ENetHost* s_enet_host = nullptr;
static ENetAddress s_host_address;
static std::array<Peer, MAX_PLAYERS> s_peers;
static s32 s_host_player_id = 0;
static s32 s_player_id = 0;
static s32 s_num_players = 0;
static u32 s_reset_cookie = 0;
static std::bitset<MAX_PLAYERS> s_reset_players;
static Common::Timer s_reset_start_time;
static Common::Timer s_last_host_connection_attempt;

// Spectators
static std::array<Peer, MAX_SPECTATORS> s_spectators;
static std::bitset<MAX_SPECTATORS> s_reset_spectators;
static s32 s_num_spectators = 0;
static s32 s_spectating_failed_count = 0;
static bool s_local_spectating = false;

/// Online relay (netlobby): when set, the HOST announces its endpoint to the
/// relay from this side's real ENet socket so the fan-out learns our NAT
/// mapping before the first guest datagram arrives (see PollEnet).
static std::string s_relay_announce_addr;
static u16 s_relay_announce_port = 0;
static ENetAddress s_relay_announce_eaddr = {};
static bool s_relay_announce_active = false;
static Common::Timer s_relay_announce_timer;
static double s_last_announce = -100.0;
static std::atomic<int> s_room_role{0};
extern "C" void ps1_mesh_config(int base, const char* key);
static int s_pad_count = 2;
static std::atomic<int> s_mode{0};
static bool s_input_wait = false;
static unsigned s_waits=0, s_replays=0, s_ticks=0;
int Netplay::PerformanceMode(){return s_mode.load();}
bool Netplay::WaitingForInput(){return s_input_wait;}
void Netplay::ConfigurePads(int port, int count, const std::string& key, int mode)
{
  s_mode=port>0 && (mode==1 || mode==2) ? mode : 0;
  s_input_wait=false;
  s_pad_count = count>=3 && count<=4 && key.size()==32 ? count : 2;
  ps1_mesh_config(s_pad_count>2 ? port : 0,key.c_str());
}
static std::atomic<int> s_shared_pad{0};
static constexpr u32 SINGLE_PAD = 1u << 30;
static constexpr u32 GUEST_PAD = 1u << 31;
void Netplay::SetSharedPad(int port, bool single, bool guest)
{
  s_shared_pad.store(single && port > 0 && port <= 65535 ? (port << 1) | int(guest) : 0);
}
static std::atomic<int> s_ping{-1};
static bool s_swap_ports = false;
static bool s_live_state = false;
static bool s_waiting_for_owner = false;
static Common::Timer s_owner_wait;
static Common::Timer s_ping_timer;
static std::atomic<int> s_link_event{0}, s_metrics{-1};
static bool s_resync_pending = false, s_recovering = false;
static Common::Timer s_sync_timer, s_recovery_timer;
// Compare distinct confirmed frames, not repeated reports of one frame.
struct MismatchWindow
{
  int first = -1;
  bool Confirm(int frame)
  {
    if (frame < 0 || frame <= first) return false;
    if (first < 0 || frame - first > 120)
    {
      first = frame;
      return false;
    }
    if (frame - first < 2) return false;
    first = frame;
    return true;
  }
};
static MismatchWindow s_mismatch;
static Common::Timer s_repair_window;
static unsigned s_repairs = 0;

static bool AllowRepair()
{
  if (s_repair_window.GetTimeSeconds() >= 60.0)
  {
    s_repair_window.Reset();
    s_repairs = 0;
  }
  return s_repairs < 2;
}
static SaveStateBuffer s_checkpoint;
static std::atomic<u32> s_solo_frame{0};
bool Netplay::LiveHost()
{
  const u32 last = s_solo_frame.load();
  return last && enet_time_get() - last < 1500;
}

int Netplay::OnlineStats() { return s_metrics.load(); }
void Netplay::LobbyLink(int port, int event)
{
  if (port > 0 && port <= 65535 && event >= 1 && event <= 3)
  {
    // The guest verdict can reach the emulation thread before the full roster.
    // Invalidate the previous owner bit before it can trigger a false takeover.
    if (event == 3)
      s_room_role.store((port << 2) | 2);
    s_link_event.store((port << 2) | event);
  }
}

void Netplay::UpdateRoomRole(int relay_port, bool owner, bool other_player)
{
  if (relay_port > 0 && relay_port <= 65535)
    s_room_role.store((relay_port << 2) | (owner ? 1 : 0) | (other_player ? 2 : 0));
}

/// GGPO
static std::string s_local_nickname;
static std::string s_local_session_password;
static GGPOPlayerHandle s_local_handle = GGPO_INVALID_HANDLE;
static s32 s_local_delay = 0;
static GGPONetworkStats s_last_net_stats{};
static GGPOSession* s_ggpo = nullptr;
// Only accessed on the emulation thread. ENet drops one packet reference
// per acknowledged fragment and invokes freeCallback after the last one.
struct SyncTransfer {
  ENetPacket* packet = nullptr;
  unsigned fragments = 0;
};
static SyncTransfer s_sync_transfer[MAX_PLAYERS + MAX_SPECTATORS];
static void ENET_CALLBACK FinishSyncTransfer(ENetPacket* packet)
{
  auto* transfer = static_cast<SyncTransfer*>(packet->userData);
  if (transfer && transfer->packet == packet)
    transfer->packet = nullptr;
}
static std::atomic<int> s_progress{-1}, s_failure{0};
static std::atomic<bool> s_direct{false}, s_pause{false}, s_options_dirty{false};
static std::mutex s_option_lock;
static std::string s_route_key;
static Common::Timer s_pause_age;
static bool s_has_paused = false;
static_assert(MAX_NICKNAME_LENGTH >= 128, "state transfer metadata needs bytes 108..127");
static std::vector<u8> s_baseline;
static u64 s_base_id = 0;
static Common::Timer s_base_age;
static void RememberState(const u8* data, u32 size)
{
  s_baseline.assign(data, data + size);
  s_base_id = XXH64(data, size, 0);
  s_base_age.Reset();
}
static u64 CurrentBase()
{
  return s_base_age.GetTimeSeconds() < 180.0 ? s_base_id : 0;
}
static void XorState(std::vector<u8>& data)
{
  NetplayPath::Difference(data.data(),static_cast<u32>(data.size()),s_baseline.data(),static_cast<u32>(s_baseline.size()));
}
int Netplay::OnlineProgress() { return s_progress.load() + 1 + (s_direct.load() ? 256 : 0) + (s_failure.load() << 9); }
void Netplay::OnlineOptions(bool paused, const std::string& key)
{
  s_pause.store(paused);
  std::lock_guard<std::mutex> guard(s_option_lock);
  s_route_key = key.size() == 32 ? key : "";
  s_options_dirty.store(true);
}

struct PathProbe
{
  ENetAddress relay{}, remote{};
  std::string key;
  u32 tick = 0, registration = 0, lastReply = 0, lastRelay = 0;
  int relayMs = -1, directMs = -1, wins = 0;
};
static PathProbe s_path;
static bool SamePath(const ENetAddress& a, const ENetAddress& b)
{
  return a.port && a.port == b.port && a.host == b.host;
}
static void ProbeSend(ENetHost* h, const ENetAddress& dst, void* bytes, size_t count)
{
  ENetBuffer b;
  b.data = bytes;
  b.dataLength = count;
  enet_socket_send(h->socket, &dst, &b, 1);
}
static int ENET_CALLBACK RoutePacket(ENetHost* h, ENetEvent*)
{
  auto& p = s_path;
  const bool relay = SamePath(h->receivedAddress, p.relay);
  const bool direct = SamePath(h->receivedAddress, p.remote);
  if (!relay && !direct)
    return 1;
  u8* d = h->receivedData;
  if (relay && h->receivedDataLength == 42 && !std::memcmp(d, "NPA1", 4))
  {
    if (p.key.size() == 32 && !std::memcmp(d+4, p.key.data(), 32))
    {
      ENetAddress addr{};
      std::memcpy(&addr.host, d+36, 4);
      addr.port = (d[40] << 8) | d[41];
      if (!SamePath(p.remote, addr))
      {
        p.remote = addr;
        p.wins = 0;
        p.directMs = -1;
        s_direct.store(false);
        h->directAddress = {};
      }
    }
    return 1;
  }
  if (h->receivedDataLength == 8 && !std::memcmp(d, "NPQ", 3))
  {
    if (p.key.empty())
      return 1;
    if (d[3] == '?')
    {
      d[3] = '!';
      ProbeSend(h, h->receivedAddress, d, 8);
    }
    else if (d[3] == '!')
    {
      u32 stamp;
      std::memcpy(&stamp,d+4,4);
      const u32 now = enet_time_get();
      if (stamp != p.tick || now-stamp > 600)
        return 1;
      int& avg = direct ? p.directMs : p.relayMs;
      avg = avg < 0 ? int(now-stamp) : (3*avg + int(now-stamp))/4;
      if (direct) p.lastReply = now;
      else p.lastRelay = now;
    }
    return 1;
  }
  if (direct)
    h->receivedAddress = p.relay;
  return 0;
}
static void UpdatePath()
{
  if (!s_enet_host || !s_relay_announce_port)
    return;
  auto& p = s_path;
  if (s_options_dirty.exchange(false))
  {
    std::lock_guard<std::mutex> guard(s_option_lock);
    if (p.key != s_route_key)
    {
      p = {};
      p.key = s_route_key;
      s_enet_host->directAddress = {};
      s_direct.store(false);
    }
  }
  p.relay = IsHost() ? s_relay_announce_eaddr : s_host_address;
  if (!p.relay.port)
    return;
  s_enet_host->intercept = RoutePacket;
  if (p.key.empty()) return;
  if (s_direct.load() && enet_time_get()-p.lastReply >= 1000)
  {
    s_enet_host->directAddress = {};
    s_direct.store(false);
    p.wins = 0;
  }
  const u32 now = enet_time_get();
  if (!p.registration || now-p.registration > (p.remote.port ? 5000u : 800u))
  {
    std::string req = "NPD1" + p.key;
    ProbeSend(s_enet_host,p.relay,req.data(),req.size());
    p.registration=now;
  }
  if (!p.remote.port || now-p.tick < 650) return;
  const bool use = NetplayPath::Select(now,p.lastReply,p.lastRelay,p.directMs,p.relayMs,s_direct.load(),
                                        s_state == SessionState::Running && s_num_players == 2,p.wins);
  s_enet_host->directAddress = use ? p.remote : ENetAddress{};
  s_direct.store(use);
  p.tick = now;
  u8 packet[8] = {'N','P','Q','?'};
  std::memcpy(packet+4,&now,4);
  ProbeSend(s_enet_host,p.relay,packet,8);
  ProbeSend(s_enet_host,p.remote,packet,8);
}

static std::deque<SaveStateBuffer> s_save_buffer_pool;

static std::array<std::array<float, 32>, NUM_CONTROLLER_AND_CARD_PORTS> s_net_input;

/// Frame timing. We manage our own frame pacing here, because we need to constantly adjust.
static float s_target_speed = 1.0f;
static Common::Timer::Value s_frame_period = 0;
static Common::Timer::Value s_next_frame_time = 0;
static s32 s_next_timesync_recovery_frame = -1;

// Session settings snapshot, restored when the session ends.
static Settings s_pre_netplay_settings;
static bool s_settings_saved = false;

// The user's memory cards are swapped out for fresh non-persistent cards for
// the duration of a session, so a netplay session can never touch real saves.
static std::array<std::unique_ptr<MemoryCard>, NUM_CONTROLLER_AND_CARD_PORTS> s_saved_memory_cards;

static constexpr float NETPLAY_MESSAGE_DURATION = 4.0f;

//////////////////////////////////////////////////////////////////////////
// Packet helpers
//////////////////////////////////////////////////////////////////////////

static std::string_view DropPlayerReasonToString(DropPlayerReason reason)
{
  switch (reason)
  {
    case DropPlayerReason::ConnectTimeout:
      return "پایان مهلت اتصال";
    case DropPlayerReason::DisconnectedFromHost:
      return "قطع ارتباط با میزبان";
    default:
      return "علت نامشخص";
  }
}

template<typename T>
struct PacketWrapper
{
  ENetPacket* pkt;

  ALWAYS_INLINE const T* operator->() const { return reinterpret_cast<const T*>(pkt->data); }
  ALWAYS_INLINE T* operator->() { return reinterpret_cast<T*>(pkt->data); }
  ALWAYS_INLINE const T* operator&() const { return reinterpret_cast<const T*>(pkt->data); }
  ALWAYS_INLINE T* operator&() { return reinterpret_cast<T*>(pkt->data); }
};
template<typename T>
static PacketWrapper<T> NewWrappedPacket(u32 size = sizeof(T), u32 flags = 0)
{
  return PacketWrapper<T>{enet_packet_create(nullptr, size, flags)};
}
template<typename T>
static PacketWrapper<T> NewControlPacket(u32 size = sizeof(T), u32 flags = ENET_PACKET_FLAG_RELIABLE)
{
  PacketWrapper<T> ret = NewWrappedPacket<T>(size, flags);
  ControlMessageHeader* hdr = reinterpret_cast<ControlMessageHeader*>(ret.pkt->data);
  hdr->type = T::MessageType();
  hdr->size = size;
  return ret;
}
template<typename T>
static bool SendControlPacket(ENetPeer* peer, const PacketWrapper<T>& pkt)
{
  const int rc = enet_peer_send(peer, ENET_CHANNEL_CONTROL, pkt.pkt);
  if (rc != 0)
  {
    Log_ErrorPrintf("enet_peer_send() failed: %d", rc);
    enet_packet_destroy(pkt.pkt);
    return false;
  }

  return true;
}
template<typename T>
static bool SendControlPacket(s32 player_id, const PacketWrapper<T>& pkt)
{
  DebugAssert(player_id >= 0 && player_id < MAX_PLAYERS && s_peers[player_id].peer);
  return SendControlPacket<T>(s_peers[player_id].peer, pkt);
}
template<typename T>
static void SendControlPacketToAll(const PacketWrapper<T>& pkt, bool send_to_spectators)
{
  const s32 total_peers = send_to_spectators ? MAX_PLAYERS + MAX_SPECTATORS : MAX_PLAYERS;
  for (s32 i = 0; i < total_peers; i++)
  {
    ENetPeer* peer_to_send = i < MAX_PLAYERS ? s_peers[i].peer : s_spectators[i - MAX_PLAYERS].peer;
    if (!peer_to_send)
      continue;

    ENetPacket* pkt_to_send = enet_packet_create(pkt.pkt->data, pkt.pkt->dataLength, pkt.pkt->flags);
    if (!pkt_to_send)
      continue;
    const int rc = enet_peer_send(peer_to_send, ENET_CHANNEL_CONTROL, pkt_to_send);
    if (rc != 0)
    {
      Log_ErrorPrintf("enet_peer_send() to player %d failed: %d", i, rc);
      enet_packet_destroy(pkt_to_send);
    }
  }
  enet_packet_destroy(pkt.pkt);
}
template<typename T>
static const T* CheckReceivedPacket(s32 player_id, const ENetPacket* pkt)
{
  if (pkt->dataLength < sizeof(T))
  {
    Log_ErrorPrintf("Received too-short control packet %u from player %d", static_cast<u32>(T::MessageType()),
                    player_id);
    return nullptr;
  }

  const ControlMessageHeader* hdr = reinterpret_cast<const ControlMessageHeader*>(pkt->data);
  if (hdr->size < sizeof(T))
  {
    Log_ErrorPrintf("Received too-short control packet %u from player %d [inner field]",
                    static_cast<u32>(T::MessageType()), player_id);
    return nullptr;
  }

  return reinterpret_cast<const T*>(pkt->data);
}

//////////////////////////////////////////////////////////////////////////
// Session lifecycle
//////////////////////////////////////////////////////////////////////////

bool Netplay::Start(bool is_hosting, std::string nickname, const std::string& remote_addr, s32 port, s32 ldelay)
{
  Log_ErrorPrintf("NP-DBG: Start enter host=%d port=%d gamevalid=%d", (int)is_hosting, port, (int)System::IsValid());
  NpDbgFile("NP: Start enter host=%d port=%d gamevalid=%d", (int)is_hosting, port, (int)System::IsValid());
  if (IsActive())
  {
    Log_ErrorPrintf("Netplay session already active");
    return false;
  }

  // Port should be valid regardless of hosting/joining.
  if (port < 0 || port >= 65535)
  {
    Log_ErrorPrintf("Invalid port %d", port);
    return false;
  }

  // v1 sessions are always started with the game already booted on this
  // device, both for hosting and joining (the host's state is transferred
  // during the reset handshake).
  if (!System::IsValid())
  {
    Log_ErrorPrintf("A game must be running to start a netplay session");
    return false;
  }

  SetSessionState(SessionState::Initializing);

  if (!InitializeEnet())
  {
    Log_ErrorPrintf("Failed to initialize Enet.");
    return false;
  }

  // Create our "host" (which is basically just our port).
  ENetAddress server_address;
  server_address.host = ENET_HOST_ANY;
  server_address.port = is_hosting ? static_cast<u16>(port) : ENET_PORT_ANY;
  s_enet_host = enet_host_create(&server_address, MAX_PLAYERS + MAX_SPECTATORS, NUM_ENET_CHANNELS, 0, 0);
  if (!s_enet_host)
  {
    Log_ErrorPrintf("Failed to create enet host.");
    return false;
  }
  Log_ErrorPrintf("NP-DBG: enet host created ok");
  // Leave room for mobile tunnels without IP fragmentation.
  s_enet_host->mtu = 1200;
  NpDbgFile("NP: enet host created ok");

  s_failure.store(0);
  s_recovering = s_resync_pending = false;
  s_repairs = 0;
  s_repair_window.Reset();
  s_sync_timer.Reset();
  s_swap_ports = false;
  s_live_state = is_hosting;
  s_waiting_for_owner = false;
  s_last_announce = -100.0;
  s_solo_frame.store(0);
  s_num_players = 0;
  s_host_address = {};
  s_host_player_id = 0;
  s_local_nickname = std::move(nickname);
  // The input wire format encodes consecutive frames. Changing delay in the
  // middle of a stream inserts padding locally without transmitting it.
  s_local_delay = s_relay_announce_port ? 2 : ldelay;
  s_reset_cookie = 0;
  s_reset_players.reset();
  s_reset_spectators.reset();

  // If we're the host, we can just continue on our merry way, the others will join later.
  if (is_hosting)
  {
    // Starting session with a single player.
    s_player_id = 0;
    s_num_players = 1;
    s_num_spectators = 0;
    s_reset_players = 1;
    s_reset_spectators = 0;
    s_peers[s_player_id].nickname = s_local_nickname;
    SetSettings(nullptr);
    CreateGGPOSession();
    SetSessionState(SessionState::Running);

    Log_ErrorPrintf("NP-DBG: host session RUNNING, returning");
    NpDbgFile("NP: host session RUNNING, returning");
    Log_InfoPrintf("Netplay session started as host on port %d.", port);

    // Online play: start announcing our ENet socket endpoint to the relay so
    // guests' datagrams can be fanned out to us through NAT.
    if (!s_relay_announce_addr.empty() && s_relay_announce_port != 0)
    {
      s_relay_announce_eaddr.port = s_relay_announce_port;
      if (enet_address_set_host(&s_relay_announce_eaddr, s_relay_announce_addr.c_str()) == 0)
      {
        s_relay_announce_active = true;
        s_relay_announce_timer.Reset();
        Log_InfoPrintf("Netplay: announcing endpoint to relay %s:%u", s_relay_announce_addr.c_str(),
                       s_relay_announce_port);
      }
      else
      {
        Log_ErrorPrintf("Netplay: failed to parse relay address '%s'", s_relay_announce_addr.c_str());
      }
    }
    return true;
  }

  // for non-hosts, we don't know our player id yet until after we connect...
  s_player_id = -1;

  OnNetplayMessage("در حال اتصال به میزبان…");
  // Connect to host.
  s_host_address.port = static_cast<u16>(port);
  if (enet_address_set_host(&s_host_address, remote_addr.c_str()) != 0)
  {
    Log_ErrorPrintf("Failed to parse host: '%s'", remote_addr.c_str());
    return false;
  }

  s_peers[s_host_player_id].peer =
    enet_host_connect(s_enet_host, &s_host_address, NUM_ENET_CHANNELS, static_cast<u32>(s_player_id));
  if (!s_peers[s_host_player_id].peer)
  {
    Log_ErrorPrintf("Failed to start connection to host.");
    return false;
  }

  // Wait until we're connected to the main host. They'll send us back state to load and a full player list.
  SetSessionState(SessionState::Connecting);
  s_reset_start_time.Reset();
  s_last_host_connection_attempt.Reset();
  return true;
}

void Netplay::SystemDestroyed()
{
  // something tried to shut us down..
  Log_InfoPrint("System destroyed, closing netplay session");
  DestroyGGPOSession();
  if (s_enet_host)
    CloseSession();
  else
    SetSessionState(SessionState::Inactive);
}

void Netplay::CloseSession()
{
  s_solo_frame.store(0);
  NpDbgFile("CLOSE: enter");
  // Start() can fail before the session is fully entered; tolerate that.
  if (s_state == SessionState::Inactive)
    return;

  Assert(IsActive() || s_state == SessionState::ClosingSession);

  DestroyGGPOSession();
  ShutdownEnetHost();
  s_room_role.store(0);
  s_shared_pad.store(0);
  s_link_event.store(0);
  OnlineOptions(false, "");
  s_path = {};
  s_has_paused = false;
  s_progress.store(-1);
  for (auto& transfer : s_sync_transfer) transfer = {};
  s_direct.store(false);
  s_metrics.store(-1);
  s_checkpoint.reset();
  s_ping.store(-1);
  s_relay_announce_addr.clear();
  s_relay_announce_port = 0;
  ConfigurePads(0,2,"");
  s_relay_announce_active = false;

  // Restore original settings and memory cards.
  RestoreSessionSettings();

  SetSessionState(SessionState::Inactive);
  s_local_spectating = false;
}

void Netplay::SetSessionState(SessionState state)
{
  if (state == s_state)
    return;

  NpDbgFile("STATE: %d -> %d", (int)s_state, (int)state);
  if (state != SessionState::Running)
    s_solo_frame.store(0);
  s_state = state;
  if (state == SessionState::Resetting)
  {
    s_progress.store(0);
    if (s_enet_host) s_enet_host->directAddress = {};
    s_direct.store(false);
  }
  else if (state == SessionState::Running)
    s_progress.store(100);
  else
    s_progress.store(-1);

  if (!System::IsValid())
    return;

  // Synchronize the netplay state with the system state, so the game does not
  // run while we're connecting or synchronizing.
  //
  // NOTE: this must go through PauseSystem() rather than System::SetState().
  // System::SetState() never touches the audio device. If the user opened the
  // pause menu before starting the session (which is the normal way to reach
  // the netplay dialog), the audio output device is paused. Netplay frames
  // still run the SPU timing events, so samples keep being rendered into the
  // stream's ring buffer while the (paused) OpenSL ES callback never drains
  // it. After ~93ms of emulated audio (~6 frames) the ring fills up and the
  // emulation thread deadlocks forever inside AudioStream::EnsureBuffer().
  switch (state)
  {
    case SessionState::Running:
    case SessionState::Inactive:
      g_host_interface->PauseSystem(false);
      break;

    case SessionState::Initializing:
    case SessionState::Connecting:
    case SessionState::Resetting:
      g_host_interface->PauseSystem(true);
      break;

    default:
      break;
  }
}

bool Netplay::IsActive()
{
  return (s_state >= SessionState::Initializing && s_state <= SessionState::Running);
}

bool Netplay::IsClosing()
{
  return (s_state == SessionState::ClosingSession);
}

bool Netplay::IsPlayingFrames()
{
  return s_state == SessionState::Running && !s_pause.load();
}

int Netplay::GetSessionState()
{
  return static_cast<int>(s_state);
}

s32 Netplay::GetConnectedPlayerCount()
{
  return s_num_players;
}

void Netplay::CloseSessionWithError(const std::string_view& message)
{
  // Export only categories, never raw messages containing game or peer details.
  const auto has = [&](const char* text) { return message.find(text) != std::string_view::npos; };
  const int failure = has("different game") || has("hash mismatch") ? 1 :
      has("timeout") || has("Timed out") || has("مهلت") ? 2 :
      has("rejected") || has("assignment") ? 3 :
      has("payload") || has("header") || has("ذخیره") ? 4 :
      has("state") || has("بازیابی") ? 5 :
      has("connect") || has("اتصال") ? 6 : 7;
  s_failure.store(failure);
  NpDbgFile("CLOSE: with error: %.*s", (int)message.size(), message.data());
  const char* const descriptions[] = {
    "", "نسخهٔ بازی دو دستگاه یکسان نیست", "مهلت اتصال یا همگام‌سازی بازی پایان یافت",
    "درخواست ورود به بازی پذیرفته نشد", "داده‌های همگام‌سازی ناقص یا نامعتبر است",
    "ذخیره یا بازیابی وضعیت بازی ناموفق بود", "ارتباط با بازیکن دیگر برقرار نشد",
    "خطایی در بازی آنلاین رخ داد"
  };
  if (message.find_first_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ") == std::string_view::npos)
    g_host_interface->ReportError(std::string(message).c_str());
  else
    g_host_interface->ReportError(descriptions[failure]);
  SetSessionState(SessionState::ClosingSession);

  if (s_peers[s_host_player_id].peer)
    enet_peer_disconnect_now(s_peers[s_host_player_id].peer, 0);
}

void Netplay::RequestCloseFromUI()
{
  RequestCloseSession(CloseSessionMessage::Reason::HostRequest);
}

void Netplay::RequestCloseSession(CloseSessionMessage::Reason reason)
{
  if (IsHost())
  {
    // Notify everyone
    auto pkt = NewControlPacket<CloseSessionMessage>();
    pkt->reason = reason;
    SendControlPacketToAll(pkt, true);
    // close spectator connections
    for (s32 i = 0; i < MAX_SPECTATORS; i++)
    {
      if (s_spectators[i].peer)
        enet_peer_disconnect_now(s_spectators[i].peer, 0);
    }
  }

  // Close player connections
  DestroyGGPOSession();
  for (s32 i = 0; i < MAX_PLAYERS; i++)
  {
    if (s_peers[i].peer)
    {
      if (IsHost())
        enet_peer_disconnect_later(s_peers[i].peer, 0);
      else
        enet_peer_disconnect_now(s_peers[i].peer, 0);
    }
  }

  // The actual teardown happens in CloseSession() on the next frame.
  SetSessionState(SessionState::ClosingSession);
}

//////////////////////////////////////////////////////////////////////////
// ENet
//////////////////////////////////////////////////////////////////////////

bool Netplay::InitializeEnet()
{
  static bool enet_initialized = false;
  int rc;
  if (!enet_initialized && (rc = enet_initialize()) != 0)
  {
    Log_ErrorPrintf("enet_initialize() returned %d", rc);
    return false;
  }

  std::atexit(enet_deinitialize);
  enet_initialized = true;
  return true;
}

void Netplay::ShutdownEnetHost()
{
  if (!s_enet_host)
    return;

  Log_DevPrint("Shutting down Enet host");
  for (u32 i = 0; i < MAX_PLAYERS; i++)
  {
    if (s_peers[i].peer)
      enet_peer_reset(s_peers[i].peer);

    s_peers[i] = {};
  }

  for (u32 i = 0; i < MAX_SPECTATORS; i++)
  {
    if (s_spectators[i].peer)
      enet_peer_reset(s_spectators[i].peer);

    s_spectators[i] = {};
  }

  enet_host_destroy(s_enet_host);
  s_enet_host = nullptr;
}

std::string Netplay::PeerAddressString(const ENetPeer* peer)
{
  char buf[128];
  if (enet_address_get_host_ip(&peer->address, buf, std::size(buf)))
    buf[0] = 0;

  return fmt::format("{}:{}", buf, peer->address.port);
}

void Netplay::HandleEnetEvent(const ENetEvent* event)
{
  if (event->type != ENET_EVENT_TYPE_RECEIVE)
    NpDbgFile("NP: enet event type=%d", (int)event->type);
  switch (event->type)
  {
    case ENET_EVENT_TYPE_CONNECT:
    {
      if (IsHost())
        HandlePeerConnectionAsHost(event->peer);
      else
        HandlePeerConnectionAsNonHost(event->peer, static_cast<s32>(event->data));

      return;
    }
    break;

    case ENET_EVENT_TYPE_DISCONNECT:
    {
      const s32 spectator_slot = GetSpectatorSlotForPeer(event->peer);
      const s32 player_id = GetPlayerIdForPeer(event->peer);

      if (s_state == SessionState::Connecting)
      {
        if (event->peer != s_peers[s_host_player_id].peer)
          return;
        if (!AwaitRoomOwner())
          CloseSessionWithError("Failed to connect to host");
        return;
      }
      else if (s_state == SessionState::Resetting && player_id < 0 && spectator_slot < 0)
      {
        // Unassigned transport peer.
        Log_DevPrintf("Ignoring disconnection from %d while synchronizing", player_id);
        return;
      }

      if (spectator_slot >= 0)
      {
        DropSpectator(spectator_slot, DropPlayerReason::DisconnectedFromHost);
        return;
      }

      Log_WarningPrintf("ENet player %d disconnected", player_id);
      if (IsValidPlayerId(player_id))
      {
        if (IsHost())
          HandlePeerDisconnectionAsHost(player_id);
        else
          HandlePeerDisconnectionAsNonHost(player_id);
      }
    }
    break;

    case ENET_EVENT_TYPE_RECEIVE:
    {
      s32 player_id = GetPlayerIdForPeer(event->peer);
      const s32 spectator_slot = GetSpectatorSlotForPeer(event->peer);

      if (player_id < 0 && spectator_slot < 0)
      {
        // If it's a new connection, we need to handle connection request messages.
        if (event->channelID == ENET_CHANNEL_CONTROL && IsHost())
          HandleMessageFromNewPeer(event->peer, event->packet);
        enet_packet_destroy(event->packet);
        return;
      }

      if (event->channelID == ENET_CHANNEL_CONTROL)
      {
        if (player_id < 0)
          player_id = spectator_slot + MAX_PLAYERS + 1;

        HandleControlMessage(player_id, event->packet);
      }
      else if (event->channelID == ENET_CHANNEL_GGPO)
      {
        Log_TracePrintf("Received %zu ggpo bytes from player %d", event->packet->dataLength, player_id);
        if (!s_ggpo)
        {
          enet_packet_destroy(event->packet);
          return;
        }
        const int rc = ggpo_handle_packet(s_ggpo, event->peer, event->packet);
        if (rc != GGPO_OK)
          Log_ErrorPrintf("Failed to process GGPO packet!");
      }
      else
      {
        Log_ErrorPrintf("Unexpected packet channel %u", event->channelID);
      }

      enet_packet_destroy(event->packet);
    }
    break;

    default:
    {
      Log_WarningPrintf("Unhandled enet event %d", event->type);
    }
    break;
  }
}

void Netplay::PollEnet(Common::Timer::Value until_time)
{
  ENetEvent event;

  u64 current_time = Common::Timer::GetValue();

  // Keep the relay endpoint alive while alone, including after a long match.
  if (s_relay_announce_active && s_enet_host && s_enet_host->connectedPeers == 0)
  {
    const double now = s_relay_announce_timer.GetTimeSeconds();
    if (now - s_last_announce >= (now < 10.0 ? 0.4 : 5.0))
    {
      s_last_announce = now;
      static const char announce_payload[] = "NPOA1";
      ENetBuffer announce_buffer;
      announce_buffer.data = const_cast<char*>(announce_payload);
      announce_buffer.dataLength = sizeof(announce_payload) - 1;
      enet_socket_send(s_enet_host->socket, &s_relay_announce_eaddr, &announce_buffer, 1);
    }
  }

  while (IsActive())
  {
    const u32 enet_timeout = (current_time >= until_time) ?
                               0 :
                               static_cast<u32>(Common::Timer::ConvertValueToMilliseconds(until_time - current_time));

    // make sure s_enet_host exists
    Assert(s_enet_host);

    // might need resending
    if (s_ggpo)
      ggpo_network_idle(s_ggpo);

    const int res = enet_host_service(s_enet_host, &event, enet_timeout);
    if (res > 0)
    {
      HandleEnetEvent(&event);

      // receiving can trigger sending
      if (s_ggpo)
        ggpo_network_idle(s_ggpo);

      // make sure we get all events
      current_time = Common::Timer::GetValue();
      continue;
    }
    // exit once we're nonblocking
    current_time = Common::Timer::GetValue();
    if (enet_timeout == 0 || current_time >= until_time)
      break;
  }

}

//////////////////////////////////////////////////////////////////////////
// Player management
//////////////////////////////////////////////////////////////////////////

bool Netplay::IsHost()
{
  return s_player_id == s_host_player_id;
}

s32 Netplay::GetPlayerIdForPeer(const ENetPeer* peer)
{
  for (s32 i = 0; i < MAX_PLAYERS; i++)
  {
    if (s_peers[i].peer == peer)
      return i;
  }

  return -1;
}

bool Netplay::IsValidPlayerId(s32 player_id)
{
  return s_player_id == player_id || (player_id >= 0 && player_id < MAX_PLAYERS && s_peers[player_id].peer);
}

s32 Netplay::GetFreePlayerId()
{
  for (s32 i = 0; i < MAX_PLAYERS; i++)
  {
    if (i != s_player_id && !s_peers[i].peer)
      return i;
  }

  return -1;
}

std::string_view Netplay::GetNicknameForPlayer(s32 player_id)
{
  return IsValidPlayerId(player_id) ?
           std::string_view(player_id == s_player_id ? s_local_nickname : s_peers[player_id].nickname) :
           std::string_view();
}

//////////////////////////////////////////////////////////////////////////
// GGPO session
//////////////////////////////////////////////////////////////////////////

void Netplay::CreateGGPOSession()
{
  Log_ErrorPrintf("NP-DBG: CreateGGPOSession enter");
  NpDbgFile("NP: CreateGGPOSession enter");
  GGPOSessionCallbacks cb = {};
  cb.advance_frame = NpAdvFrameCb;
  cb.save_game_state = NpSaveFrameCb;
  cb.load_game_state = NpLoadFrameCb;
  cb.free_buffer = NpFreeBuffCb;
  cb.on_event = NpOnEventCb;

  if (s_local_spectating)
  {
    ggpo_start_spectating(&s_ggpo, &cb, s_num_players, sizeof(Netplay::Input), s_peers[s_host_player_id].peer);
    return;
  }

  ggpo_start_session(&s_ggpo, &cb, s_num_players, sizeof(Netplay::Input), MAX_ROLLBACK_FRAMES);
  Log_ErrorPrintf("NP-DBG: ggpo_start_session returned (players=%d)", s_num_players);
  NpDbgFile("NP: ggpo_start_session returned (players=%d)", s_num_players);

  // if you are the host be sure to add the needed spectators to the session before the players
  // this way we prevent the session finishing to synchronize before adding the spectators.
  if (IsHost())
  {
    for (s32 i = 0; i < MAX_SPECTATORS; i++)
    {
      // slot filled?
      if (!s_spectators[i].peer)
        continue;

      GGPOErrorCode result;
      GGPOPlayer player = {sizeof(GGPOPlayer)};

      player.type = GGPO_PLAYERTYPE_SPECTATOR;
      player.u.remote.peer = s_spectators[i].peer;
      result = ggpo_add_player(s_ggpo, &player, &s_spectators[i].ggpo_handle);

      // It's a new session, this should always succeed...
      Assert(GGPO_SUCCEEDED(result));
    }
  }

  int player_num = 1;
  for (s32 i = 0; i < MAX_PLAYERS; i++)
  {
    // slot filled?
    if (!s_peers[i].peer && i != s_player_id)
      continue;

    GGPOPlayer player = {sizeof(GGPOPlayer)};
    GGPOErrorCode result;
    player.player_num = player_num++;
    if (i == s_player_id)
    {
      player.type = GGPO_PLAYERTYPE_LOCAL;
      result = ggpo_add_player(s_ggpo, &player, &s_peers[i].ggpo_handle);
      if (GGPO_SUCCEEDED(result))
        s_local_handle = s_peers[i].ggpo_handle;
    }
    else
    {
      player.type = GGPO_PLAYERTYPE_REMOTE;
      player.u.remote.peer = s_peers[i].peer;
      result = ggpo_add_player(s_ggpo, &player, &s_peers[i].ggpo_handle);
    }

    Log_InfoPrintf("Adding player: %d", i);
    // It's a new session, this should always succeed...
    Assert(GGPO_SUCCEEDED(result));
  }

  // Change delay only at a synchronized queue boundary. A mid-match
  // decrease would discard an input and an increase would pad the stream.
  if (s_relay_announce_port && !s_local_spectating)
  {
    s_local_delay=2;
    if (s_mode!=2 && s_num_players>1)
    {
      int budget=0;
      for (const auto& remote : s_peers)
      {
        const auto* peer=remote.peer;
        if(!peer || !peer->lastReceiveTime || peer->roundTripTime>=1000)continue;
        const int estimate=int(peer->roundTripTime)/2 + std::min(20,int(peer->roundTripTimeVariance));
        budget=std::max(budget,estimate);
      }
      s_local_delay=budget>=68 ? 4 : (budget>=43 || s_mode==1 ? 3 : 2);
    }
    NpDbgFile("AUTO mode=%d delay=%d players=%d",s_mode.load(),s_local_delay,s_num_players);
  }
  s_ticks=s_waits=s_replays=0;
  ggpo_set_frame_delay(s_ggpo, s_local_handle, s_local_delay);
  // Both peers start the repair cooldown at resume, excluding transfer time.
  s_sync_timer.Reset();
  s_resync_pending = false;
  s_lastDesyncOsdFrame = 0;
  s_mismatch = {};
  s_ping.store(-1);
  s_metrics.store(-1);
  InitializeFramePacing();
  Log_ErrorPrintf("NP-DBG: CreateGGPOSession exit");
  NpDbgFile("NP: CreateGGPOSession exit");
}

void Netplay::DestroyGGPOSession()
{
  if (!s_ggpo)
    return;

  Log_DevPrintf("Destroying GGPO session...");
  ggpo_close_session(s_ggpo);
  s_ggpo = nullptr;
  s_save_buffer_pool.clear();
  s_local_handle = GGPO_INVALID_HANDLE;
  s_spectating_failed_count = 0;

  for (Peer& p : s_peers)
    p.ggpo_handle = GGPO_INVALID_HANDLE;
}

//////////////////////////////////////////////////////////////////////////
// Control messages
//////////////////////////////////////////////////////////////////////////

static void BroadcastPerformance()
{
  auto msg=NewControlPacket<PerformanceMessage>();
  msg->mode=static_cast<u32>(s_mode.load());
  SendControlPacketToAll(msg,true);
}
static void ApplyPerformance(int mode)
{
  if(s_mode.exchange(mode)==mode)return;
  OnNetplayMessage(mode==1?"حالت سریع فعال شد":mode==2?"حالت استاندارد فعال شد":"حالت اتوماتیک فعال شد");
}
void Netplay::ChooseMode(int port,int mode)
{
  const int role=s_room_role.load();
  if(port<=0 || port!=s_relay_announce_port || (role>>2)!=port || !(role&1) ||
     !IsHost() || s_recovering || s_waiting_for_owner || s_link_event.load() ||
     s_state!=SessionState::Running || mode<0 || mode>2)return;
  ApplyPerformance(mode);
  BroadcastPerformance();
}
void Netplay::HandleControlMessage(s32 player_id, const ENetPacket* pkt)
{
  if (pkt->dataLength < sizeof(ControlMessageHeader))
  {
    Log_ErrorPrintf("Invalid control packet from player %d of size %zu", player_id, pkt->dataLength);
    return;
  }

  const ControlMessageHeader* hdr = reinterpret_cast<const ControlMessageHeader*>(pkt->data);
  switch (hdr->type)
  {
    case ControlMessage::ConnectResponse:
      HandleConnectResponseMessage(player_id, pkt);
      break;

    case ControlMessage::JoinResponse:
      HandleJoinResponseMessage(player_id, pkt);
      break;

    case ControlMessage::PreReset:
      HandlePreResetMessage(player_id, pkt);
      break;

    case ControlMessage::Reset:
      HandleResetMessage(player_id, pkt);
      break;

    case ControlMessage::ResetComplete:
      HandleResetCompleteMessage(player_id, pkt);
      break;

    case ControlMessage::ResumeSession:
      HandleResumeSessionMessage(player_id, pkt);
      break;

    case ControlMessage::PlayerJoined:
      HandlePlayerJoinedMessage(player_id, pkt);
      break;

    case ControlMessage::DropPlayer:
      HandleDropPlayerMessage(player_id, pkt);
      break;

    case ControlMessage::ResetRequest:
      HandleResetRequestMessage(player_id, pkt);
      break;

    case ControlMessage::CloseSession:
      HandleCloseSessionMessage(player_id, pkt);
      break;

    case ControlMessage::Performance:
    {
      if(!IsHost() && player_id==s_host_player_id && s_relay_announce_port && pkt->dataLength==sizeof(PerformanceMessage)){
        const auto* msg=CheckReceivedPacket<PerformanceMessage>(player_id,pkt);
        if(msg && msg->mode<=2)ApplyPerformance(static_cast<int>(msg->mode));
      }
      break;
    }
    case ControlMessage::ChatMessage:
      HandleChatMessage(player_id, pkt);
      break;

    default:
      Log_ErrorPrintf("Unhandled control packet %u from player %d of size %zu", hdr->type, player_id, pkt->dataLength);
      break;
  }
}

void Netplay::HandlePeerConnectionAsHost(ENetPeer* peer)
{
  // TODO: we might want to put an idle timeout here...
  Log_InfoPrintf("New peer connection from %s", PeerAddressString(peer).c_str());

  // send them the session details
  const std::string& game_title = System::GetRunningTitle();
  const std::string& game_serial = System::GetRunningCode();
  auto pkt = NewControlPacket<ConnectResponseMessage>(
    sizeof(ConnectResponseMessage) + static_cast<u32>(game_serial.length()) + static_cast<u32>(game_title.length()));
  pkt->num_players = s_num_players;
  pkt->max_players = MAX_PLAYERS;
  pkt->game_title_length = static_cast<u32>(game_title.length());
  pkt->game_serial_length = static_cast<u32>(game_serial.length());
  pkt->game_hash = ComputeLocalGameHash();
  pkt->bios_hash = System::GetBIOSHash();
  FillSettings(&pkt);

  std::memcpy(pkt.pkt->data + sizeof(ConnectResponseMessage), game_serial.c_str(), pkt->game_serial_length);
  std::memcpy(pkt.pkt->data + sizeof(ConnectResponseMessage) + pkt->game_serial_length, game_title.c_str(),
              pkt->game_title_length);
  SendControlPacket(peer, pkt);
}

void Netplay::HandleConnectResponseMessage(s32 player_id, const ENetPacket* pkt)
{
  const ConnectResponseMessage* msg = CheckReceivedPacket<ConnectResponseMessage>(-1, pkt);
  if (!msg || player_id != s_host_player_id)
  {
    Log_ErrorPrintf("Received unexpected connect response from player %d", player_id);
    return;
  }

  // ignore these messages when reconnecting
  if (s_state != SessionState::Connecting)
  {
    Log_DevPrintf("Ignoring connect response because we're not initially connecting");
    return;
  }

  if (!msg->Validate())
  {
    CloseSessionWithError("Cannot join session: Invalid details received.");
    return;
  }

  Log_InfoPrintf("Received session details from host: ");
  Log_InfoPrintf("  Console Region: %d", static_cast<int>(msg->settings.console_region));
  Log_InfoPrintf("  Game Serial: %.*s", msg->game_serial_length, msg->GetGameSerial().data());
  Log_InfoPrintf("  Game Title: %.*s", msg->game_title_length, msg->GetGameTitle().data());
  Log_InfoPrintf("  Game Hash: %" PRIX64, msg->game_hash);

  // v1: the guest must have the same game booted already.
  if (!System::IsValid())
  {
    CloseSessionWithError("Cannot join session: boot the game first, then join.");
    return;
  }

  const std::string_view host_serial = msg->GetGameSerial();
  if (host_serial != System::GetRunningCode())
  {
    CloseSessionWithError(fmt::format("Cannot join session: different game. Host has '{}' ({}), we have '{}'.",
                                      msg->GetGameTitle(), host_serial, System::GetRunningCode()));
    return;
  }

  if (msg->game_hash != ComputeLocalGameHash())
  {
    CloseSessionWithError("Cannot join session: game hash mismatch.");
    return;
  }

  // Single-BIOS policy: the app ships one canonical BIOS image, but users can
  // still end up with extra images on a device. Don't fail the join on a
  // difference — ignore it and continue (user request).
  if (!(msg->bios_hash == System::GetBIOSHash()))
  {
    Log_WarningPrintf("BIOS hash differs from host - BIOS mismatch ignored.");
  }

  OnNetplayMessage("اتصال برقرار شد؛ بازی و تنظیمات بررسی شدند");
  // Apply the host's determinism-relevant settings.
  SetSettings(msg);

  // We're ready to go, send the connection request.
  SendConnectRequest();
}

void Netplay::SendConnectRequest()
{
  DebugAssert(!IsHost());

  Log_DevPrintf("Sending connect request to host with player id %d", s_player_id);

  auto pkt = NewControlPacket<JoinRequestMessage>();
  pkt->mode = s_local_spectating ? JoinRequestMessage::Mode::Spectator : JoinRequestMessage::Mode::PlayerZlib;
  pkt->requested_player_id = s_player_id;
  std::memset(pkt->nickname, 0, sizeof(pkt->nickname));
  std::memset(pkt->session_password, 0, sizeof(pkt->session_password));
  StringUtil::Strlcpy(pkt->nickname, s_local_nickname, std::size(pkt->nickname));
  StringUtil::Strlcpy(pkt->session_password, s_local_session_password, std::size(pkt->session_password));
  // Optional capability in the unused tail of the fixed-size nickname.
  if (!s_local_spectating && s_local_nickname.size() < 108)
  {
    const u64 id = CurrentBase();
    std::memcpy(pkt->nickname+108, "DIF1", 4);
    std::memcpy(pkt->nickname+112, &id, 8);
  }
  SendControlPacket(s_peers[s_host_player_id].peer, pkt);
}

//////////////////////////////////////////////////////////////////////////
// Spectators
//////////////////////////////////////////////////////////////////////////

bool Netplay::IsSpectator(const ENetPeer* peer)
{
  if (!peer)
    return false;

  for (s32 i = 0; i < MAX_SPECTATORS; i++)
  {
    if (s_spectators[i].peer == peer)
      return true;
  }
  return false;
}

s32 Netplay::GetFreeSpectatorSlot()
{
  for (s32 i = 0; i < MAX_SPECTATORS; i++)
  {
    if (!s_spectators[i].peer)
      return i;
  }
  return -1;
}

s32 Netplay::GetSpectatorSlotForPeer(const ENetPeer* peer)
{
  for (s32 i = 0; i < MAX_SPECTATORS; i++)
  {
    if (s_spectators[i].peer == peer)
      return i;
  }
  return -1;
}

void Netplay::DropSpectator(s32 slot_id, DropPlayerReason reason)
{
  Assert(IsHost());
  Log_InfoPrintf("Dropping Spectator %d: %s", slot_id, s_spectators[slot_id].nickname.c_str());

  OnNetplayMessage(fmt::format("تماشاگر {} ({}) خارج شد، {}", slot_id, s_spectators[slot_id].nickname,
                               DropPlayerReasonToString(reason)));

  if (s_spectators[slot_id].peer)
    enet_peer_disconnect_now(s_spectators[slot_id].peer, 0);

  s_spectators[slot_id] = {};
  s_num_spectators--;

  if (s_num_spectators == 0 && s_num_players == 1)
    Reset();
}

//////////////////////////////////////////////////////////////////////////
// Connecting / resetting state
//////////////////////////////////////////////////////////////////////////

void Netplay::UpdateConnectingState()
{
  if (s_reset_start_time.GetTimeSeconds() >= MAX_CONNECT_TIME)
  {
    CloseSessionWithError("Timed out connecting to host.");
    return;
  }

  // MAX_CONNECT_RETRIES peer to host connection attempts
  // dividing by MAX_CONNECT_RETRIES + 1 because the last attempt will never happen.
  if (s_peers[s_host_player_id].peer &&
      s_last_host_connection_attempt.GetTimeSeconds() >= MAX_CONNECT_TIME / (MAX_CONNECT_RETRIES + 1) &&
      s_peers[s_host_player_id].peer->state != ENetPeerState::ENET_PEER_STATE_CONNECTED)
  {
    // we want to do this because the peer might have initiated a connection
    // too early while the host was still setting up. this gives the connection MAX_CONNECT_RETRIES tries within
    // MAX_CONNECT_TIME to establish the connection
    enet_peer_reset(s_peers[s_host_player_id].peer);
    s_peers[s_host_player_id].peer =
      enet_host_connect(s_enet_host, &s_host_address, NUM_ENET_CHANNELS, static_cast<u32>(s_player_id));
    if (!s_peers[s_host_player_id].peer)
    {
      CloseSessionWithError("Could not reconnect to host.");
      return;
    }
    s_last_host_connection_attempt.Reset();
  }

  // still waiting for connection to host..
  PollEnet(Common::Timer::GetValue() + Common::Timer::ConvertMillisecondsToValue(16));
}

void Netplay::HandleMessageFromNewPeer(ENetPeer* peer, const ENetPacket* pkt)
{
  const JoinRequestMessage* msg = CheckReceivedPacket<JoinRequestMessage>(-1, pkt);
  if (!msg || msg->header.type != ControlMessage::JoinRequest)
  {
    Log_WarningPrintf("Received unknown packet from unknown player");
    enet_peer_reset(peer);
    return;
  }

  Log_VerbosePrintf("New host peer connection from %s claiming player ID %d", PeerAddressString(peer).c_str(),
                    msg->requested_player_id);

  PacketWrapper<JoinResponseMessage> response = NewControlPacket<JoinResponseMessage>();
  response->player_id = -1;

  // Gatekeep using the session password.
  if (msg->GetSessionPassword() != s_local_session_password)
  {
    response->result = JoinResponseMessage::Result::InvalidPassword;
    SendControlPacket(peer, response);
    return;
  }

  if (msg->mode == JoinRequestMessage::Mode::Spectator)
  {
    // something is really wrong if this isn't the host.
    Assert(IsHost());

    const s32 spectator_slot = GetFreeSpectatorSlot();
    // no free slots? notify the peer.
    if (spectator_slot < 0)
    {
      response->result = JoinResponseMessage::Result::ServerFull;
      SendControlPacket(peer, response);
      return;
    }

    Assert(s_num_spectators < MAX_SPECTATORS);
    response->result = JoinResponseMessage::Result::Success;
    response->player_id = MAX_PLAYERS + 1 + spectator_slot;
    SendControlPacket(peer, response);
    // continue and add peer to the list.
    s_spectators[spectator_slot].peer = peer;
    s_spectators[spectator_slot].nickname = msg->GetNickname();
    s_num_spectators++;
    // Force everyone to resync for now. sadly since ggpo currently only supports adding spectators during setup..
    Reset();
    // notify host that the spectator joined
    OnNetplayMessage(fmt::format("{} به‌عنوان تماشاگر وارد می‌شود", msg->GetNickname()));
    return;
  }

  // Player is attempting to reconnect.
  // Hopefully both sides have disconnected completely before they reconnect.
  // If not, too bad.
  if (msg->requested_player_id >= MAX_PLAYERS || (msg->requested_player_id >= 0 && IsValidPlayerId(msg->requested_player_id)))
  {
    Log_ErrorPrintf("Player ID %d is already in use, rejecting connection.", msg->requested_player_id);
    response->result = JoinResponseMessage::Result::PlayerIDInUse;
    SendControlPacket(peer, response);
    return;
  }

  // Any free slots?
  const s32 new_player_id = s_pad_count>2 ?
    (static_cast<int>(peer->address.port)-s_relay_announce_port)/1000 :
    ((msg->requested_player_id >= 0) ? msg->requested_player_id : GetFreePlayerId());
  if (new_player_id <= 0 || new_player_id>=s_pad_count || IsValidPlayerId(new_player_id))
  {
    Log_ErrorPrintf("Server full, rejecting connection.");
    response->result = JoinResponseMessage::Result::ServerFull;
    SendControlPacket(peer, response);
    return;
  }

  Log_VerbosePrintf("New connection from %s assigned to player ID %d", PeerAddressString(peer).c_str(),
                    new_player_id);
  response->result = JoinResponseMessage::Result::Success;
  response->player_id = new_player_id;
  SendControlPacket(peer, response);

  // Set up their player slot.
  Assert(s_num_players < MAX_PLAYERS);
  s_peers[new_player_id].peer = peer;
  s_peers[new_player_id].supports_zlib = (msg->mode == JoinRequestMessage::Mode::PlayerZlib);
  auto& joining = s_peers[new_player_id];
  joining.delta = joining.supports_zlib && msg->GetNickname().size() < 108 &&
                  !std::memcmp(msg->nickname+108, "DIF1",4);
  joining.base = 0;
  if (joining.delta)
    std::memcpy(&joining.base,msg->nickname+112,8);
  s_peers[new_player_id].nickname = msg->GetNickname();
  s_num_players++;

  OnNetplayMessage("بازیکن وارد شد؛ در حال ارسال وضعیت بازی");
  // Force everyone to resynchronize with the new player.
  Reset();

  // Notify *after* reset so they have their nickname.
  NotifyPlayerJoined(new_player_id);
}

void Netplay::HandlePeerConnectionAsNonHost(ENetPeer* peer, s32 claimed_player_id)
{
  if (s_state == SessionState::Connecting)
  {
    if (peer != s_peers[s_host_player_id].peer)
    {
      Log_ErrorPrintf("Unexpected connection from %s claiming player ID %d", PeerAddressString(peer).c_str(),
                      claimed_player_id);
      enet_peer_disconnect_now(peer, 0);
    }

    // wait for session details
    return;
  }

  if (s_pad_count>2)
    for (int i=1;i<s_pad_count;i++)
      if (s_peers[i].peer == peer) return;
  if (s_pad_count>2 && claimed_player_id>s_player_id && claimed_player_id<s_pad_count &&
      peer->address.port==s_relay_announce_port+1000*claimed_player_id)
  {
    auto& p=s_peers[claimed_player_id];
    if(p.peer && p.peer!=peer) enet_peer_reset(p.peer);
    p.peer=peer;
    return;
  }
  // The room relay forwards every datagram to every member, so a client can
  // receive connect attempts that were meant for another peer (a new
  // spectator joining, a reconnecting player, ...). A stray connect must
  // never disturb the running session - politely drop the stranger.
  {
    bool known = false;
    for (s32 i = 0; i < MAX_PLAYERS; i++)
    {
      if (s_peers[i].peer == peer)
      {
        known = true;
        break;
      }
    }
    for (s32 i = 0; i < MAX_SPECTATORS && !known; i++)
    {
      if (s_spectators[i].peer == peer)
      {
        known = true;
        break;
      }
    }
    if (!known)
    {
      Log_WarningPrintf("Ignoring unexpected connection from %s (claimed player ID %d)",
                        PeerAddressString(peer).c_str(), claimed_player_id);
      enet_peer_disconnect_now(peer, 0);
      return;
    }
  }

  Log_VerbosePrintf("New peer connection from %s claiming player ID %d", PeerAddressString(peer).c_str(),
                    claimed_player_id);

  // shouldn't ever get a non-host connection without a valid ID
  if (claimed_player_id < 0 || claimed_player_id >= MAX_PLAYERS || claimed_player_id == s_player_id)
  {
    Log_ErrorPrintf("Invalid claimed_player_id %d", claimed_player_id);
    enet_peer_disconnect_now(peer, 0);
    return;
  }

  // the peer should match up, unless we're the one receiving the connection
  Assert(s_peers[claimed_player_id].peer == peer || claimed_player_id > s_player_id);
  if (s_peers[claimed_player_id].peer == peer)
  {
    Log_DevPrintf("Connection complete with player %d%s", claimed_player_id,
                  (claimed_player_id == s_host_player_id) ? "[HOST]" : "");
    return;
  }

  Log_DevPrintf("Connection received from peer %d", claimed_player_id);
  s_peers[claimed_player_id].peer = peer;
}

void Netplay::HandleJoinResponseMessage(s32 player_id, const ENetPacket* pkt)
{
  if (s_state != SessionState::Connecting)
  {
    Log_ErrorPrintf("Received unexpected join response from player %d", player_id);
    return;
  }

  const JoinResponseMessage* msg = CheckReceivedPacket<JoinResponseMessage>(player_id, pkt);
  if (!msg)
    return;
  if (msg->result != JoinResponseMessage::Result::Success)
  {
    CloseSessionWithError(
      fmt::format("Connection rejected by server with error code {}", static_cast<u32>(msg->result)));
    return;
  }

  if ((!s_local_spectating && (msg->player_id <= 0 || msg->player_id >= MAX_PLAYERS)) ||
      (s_local_spectating && (msg->player_id <= MAX_PLAYERS || msg->player_id > MAX_PLAYERS + MAX_SPECTATORS)))
  {
    CloseSessionWithError("Invalid player assignment.");
    return;
  }

  OnNetplayMessage("درخواست ورود پذیرفته شد؛ در انتظار دریافت وضعیت بازی");
  // Still need to wait for synchronization
  Log_InfoPrintf("Connected to host, we were assigned player ID %d", msg->player_id);
  s_player_id = msg->player_id;
  s_num_players = 0; // Do not acknowledge a previous session before the new state arrives.
  SetSessionState(SessionState::Resetting);
  s_reset_players.reset();
  s_reset_spectators.reset();
  s_reset_start_time.Reset();
}

void Netplay::HandlePreResetMessage(s32 player_id, const ENetPacket* pkt)
{
  if (player_id != s_host_player_id)
  {
    // This shouldn't ever happen, unless someone's being cheeky.
    Log_ErrorPrintf("Dropping Pre-reset from non-host player %d", player_id);
    return;
  }

  if (s_state != SessionState::Resetting)
  {
    // Destroy session to stop sending ggpo packets
    DestroyGGPOSession();
    // Setup a fake resetting situation,
    // the real reset message will come and override this one.
    s_num_players = 0;
    SetSessionState(SessionState::Resetting);
    s_reset_players.reset();
    s_reset_spectators.reset();
    s_reset_start_time.Reset();
  }
}

void Netplay::HandlePeerDisconnectionAsHost(s32 player_id)
{
  Log_InfoPrintf("Player %d disconnected from host, reclaiming their slot", player_id);
  DropPlayer(player_id, DropPlayerReason::DisconnectedFromHost);
}

// UDP close and the lobby election can arrive in either order. Never elect
// ourselves on a network timeout alone or restart the emulated game.
static bool AwaitRoomOwner()
{
  if (!s_live_state || !s_relay_announce_port || s_local_spectating || IsHost())
    return false;
  if (!s_waiting_for_owner)
  {
    s_waiting_for_owner = true;
    s_owner_wait.Reset();
    DestroyGGPOSession();
    SetSessionState(SessionState::Resetting);
    NpDbgFile("MIGRATE waiting for lobby");
  }
  return true;
}

static void TakeOverRunningGame()
{
  // Rebuild the mesh around the newly elected host.
  DestroyGGPOSession();
  // Keep this UDP socket and its NAT mapping. Remove only old ENet peers.
  for (size_t i = 0; i < s_enet_host->peerCount; ++i)
    enet_peer_reset(&s_enet_host->peers[i]);
  s_peers = {};
  s_spectators = {};
  s_num_spectators = 0;
  s_num_players = 1;
  if (!IsHost())
    s_swap_ports = s_pad_count==2 && !s_swap_ports;
  s_player_id = s_host_player_id = 0;
  s_peers[0].nickname = s_local_nickname;
  s_reset_players.reset();
  s_reset_players.set(0);
  s_reset_spectators.reset();
  s_waiting_for_owner = false;
  if (s_host_address.port)
    s_relay_announce_eaddr = s_host_address;
  s_last_announce = -100.0;
  s_relay_announce_timer.Reset();
  s_relay_announce_active = true;
  CreateGGPOSession();
  SetSessionState(SessionState::Running);
  NpDbgFile("MIGRATE host active pad=%d", int(s_swap_ports));
  OnNetplayMessage("شما میزبان جدید بازی هستید");
}

void Netplay::HandlePeerDisconnectionAsNonHost(s32 player_id)
{
  Log_InfoPrintf("Lost connection with player %d", player_id);
  if (player_id == s_host_player_id)
  {
    if (!AwaitRoomOwner())
      CloseSessionWithError("Lost connection to host");
    return;
  }

  // tell the host we dropped a connection, let them deal with it..
  RequestReset(ResetRequestMessage::Reason::ConnectionLost, player_id);
}

//////////////////////////////////////////////////////////////////////////
// Reset flow
//////////////////////////////////////////////////////////////////////////

void Netplay::PreReset()
{
  Assert(IsHost());

  Log_VerbosePrintf("Pre-Resetting...");

  SendControlPacketToAll(NewControlPacket<PreResetMessage>(), true);
}


// Slot commands execute between frames on the emulation thread. The lobby
// election and the native session must agree before reading or writing.
void Netplay::OnlineSlot(int port, const std::string& path, bool save)
{
  const int roster = s_room_role.load();
  if (port <= 0 || port != s_relay_announce_port || (roster >> 2) != port || !(roster & 1) ||
      s_state != SessionState::Running || !s_live_state || !IsHost() || s_local_spectating ||
      s_recovering || s_waiting_for_owner || !s_ggpo || s_link_event.load() || s_resync_pending ||
      s_pause.load() || !System::IsValid())
  {
    OnNetplayMessage("فقط میزبان در بازی در حال اجرا می‌تواند ذخیره یا بارگذاری کند");
    return;
  }
  GrowableMemoryByteStream before(nullptr, System::MAX_SAVE_STATE_SIZE);
  if (!System::SaveState(&before, 0))
  {
    OnNetplayMessage("ذخیرهٔ وضعیت فعلی بازی انجام نشد");
    return;
  }
  const u64 game = ComputeLocalGameHash();
  if (save)
  {
    const std::string tmp = path + ".tmp";
    const u32 size = static_cast<u32>(before.GetPosition());
    const u64 digest = XXH64(before.GetMemoryPointer(), size, game);
    std::FILE* fp = std::fopen(tmp.c_str(), "wb");
    bool ok = fp && size && size <= System::MAX_SAVE_STATE_SIZE &&
      std::fwrite(&game, sizeof(game), 1, fp) == 1 && std::fwrite(&size, sizeof(size), 1, fp) == 1 &&
      std::fwrite(&digest, sizeof(digest), 1, fp) == 1 &&
      std::fwrite(before.GetMemoryPointer(), 1, size, fp) == size;
    if (fp && std::fclose(fp) != 0) ok = false;
    ok = ok && std::rename(tmp.c_str(), path.c_str()) == 0;
    if (!ok) std::remove(tmp.c_str());
    OnNetplayMessage(ok ? "وضعیت بازی روی دستگاه میزبان ذخیره شد" : "ذخیره نشد؛ فضای دستگاه را بررسی کنید");
    return;
  }
  std::FILE* fp = std::fopen(path.c_str(), "rb");
  if (!fp)
  {
    OnNetplayMessage("این جایگاه هنوز خالی است");
    return;
  }
  u64 disk_game = 0, digest = 0;
  u32 size = 0;
  bool valid = std::fread(&disk_game, sizeof(disk_game), 1, fp) == 1 && disk_game == game &&
    std::fread(&size, sizeof(size), 1, fp) == 1 && size > 0 && size <= System::MAX_SAVE_STATE_SIZE &&
    std::fread(&digest, sizeof(digest), 1, fp) == 1;
  std::vector<u8> bytes(valid ? size : 0);
  valid = valid && std::fread(bytes.data(), 1, size, fp) == size && std::fgetc(fp) == EOF &&
          XXH64(bytes.data(), size, game) == digest;
  std::fclose(fp);
  if (!valid)
  {
    OnNetplayMessage("ذخیره خراب است یا به این بازی تعلق ندارد");
    return;
  }
  ReadOnlyMemoryByteStream stream(bytes.data(), size);
  if (!System::LoadState(&stream, true))
  {
    before.SeekAbsolute(0);
    if (!System::LoadState(&before, true))
      CloseSessionWithError("بازیابی وضعیت فعلی ممکن نشد");
    else
      OnNetplayMessage("ذخیره بارگذاری نشد؛ بازی از وضعیت قبلی ادامه دارد");
    return;
  }
  OnNetplayMessage("ذخیره بارگذاری شد؛ همگام‌سازی اتاق…");
  Reset();
}


void Netplay::Reset()
{
  s_resync_pending = false;
  s_sync_timer.Reset();
  // In high latency situations it smart to send a pre-reset message before sending the reset message.
  // To prepare them and not timeout.
  PreReset();

  Assert(IsHost());

  Log_VerbosePrintf("Resetting...");

  // No remote copy to synchronize. Keep the emulator and controller
  // mapping intact while the other seat is empty.
  if (s_num_players == 1 && s_num_spectators == 0)
  {
    DestroyGGPOSession();
    CreateGGPOSession();
    SetSessionState(SessionState::Running);
    s_last_announce = -100.0;
    return;
  }

  // Use the current system state, whatever that is.
  GrowableMemoryByteStream state(nullptr, System::MAX_SAVE_STATE_SIZE);
  if (!System::SaveState(&state, 0))
  {
    Log_ErrorPrintf("Failed to save state for reset");
    CloseSessionWithError("Failed to save the current game state for synchronization.");
    return;
  }

  const u32 state_data_size = static_cast<u32>(state.GetPosition());
  const auto packed = NetplaySync::Pack(state.GetMemoryPointer(), state_data_size);
  ResetMessage header = {};
  header.header.type = ControlMessage::Reset;
  header.state_data_size = state_data_size;
  header.cookie = ++s_reset_cookie;

  // Fill in player info.
  header.num_players = s_num_players;
  for (s32 i = 0; i < MAX_PLAYERS; i++)
  {
    if (!IsValidPlayerId(i))
    {
      header.players[i].controller_port = -1;
      continue;
    }

    header.players[i].controller_port = static_cast<s16>(i ^ int(s_swap_ports));
    StringUtil::Strlcpy(header.players[i].nickname, s_peers[i].nickname, std::size(header.players[i].nickname));

    if (i == s_player_id)
    {
      header.players[i].host = s_enet_host->address.host;
      header.players[i].port = s_enet_host->address.port;
    }
    else
    {
      header.players[i].host = s_peers[i].peer->address.host;
      header.players[i].port = s_peers[i].peer->address.port;
    }
  }

  for (auto& transfer : s_sync_transfer) transfer = {};
  // Distribute sync request to all peers, then wait for them to reload back.
  // Any GGPO packets will get dropped, since the session's gone temporarily.
  DestroyGGPOSession();

  for (s32 i = 0; i < MAX_PLAYERS + MAX_SPECTATORS; i++)
  {
    ENetPeer* peer_to_send = i < MAX_PLAYERS ? s_peers[i].peer : s_spectators[i - MAX_PLAYERS].peer;
    if (!peer_to_send)
      continue;

    const bool compressed = i < MAX_PLAYERS && s_peers[i].supports_zlib && !packed.empty();
    std::vector<u8> delta;
    const u64 base = CurrentBase();
    if (compressed && s_peers[i].delta && base && s_peers[i].base == base && s_local_nickname.size()<108)
    {
      std::vector<u8> diff(state.GetMemoryPointer(),state.GetMemoryPointer()+state_data_size);
      XorState(diff);
      delta = NetplaySync::Pack(diff.data(),state_data_size);
      if (delta.size() >= packed.size()) delta.clear();
    }
    const auto& payload = delta.empty() ? packed : delta;
    const u32 bytes = compressed ? static_cast<u32>(payload.size()) : state_data_size;
    header.header.size = sizeof(header) + bytes;
    NpDbgFile("SYNC send cookie=%u raw=%u wire=%u", header.cookie, state_data_size, bytes);
    ENetPacket* pkt = enet_packet_create(nullptr, header.header.size, ENET_PACKET_FLAG_RELIABLE);
    if (!pkt)
    {
      CloseSessionWithError("Failed to allocate synchronization packet.");
      return;
    }
    std::memcpy(pkt->data, &header, sizeof(header));
    if (!delta.empty())
    {
      auto* meta = reinterpret_cast<ResetMessage*>(pkt->data)->players[0].nickname+108;
      const u64 sum = XXH64(state.GetMemoryPointer(),state_data_size,0);
      std::memcpy(meta,"XOR1",4);
      std::memcpy(meta+4,&base,8);
      std::memcpy(meta+12,&sum,8);
    }
    std::memcpy(pkt->data + sizeof(header), compressed ? payload.data() : state.GetMemoryPointer(), bytes);
    if (i < MAX_PLAYERS) s_peers[i].base = 0;
    if (enet_peer_send(peer_to_send, ENET_CHANNEL_CONTROL, pkt) != 0)
    {
      enet_packet_destroy(pkt);
      CloseSessionWithError("Failed to queue synchronization packet.");
      return;
    }
    auto& transfer = s_sync_transfer[i];
    transfer.packet = pkt;
    transfer.fragments = static_cast<unsigned>(pkt->referenceCount);
    pkt->userData = &transfer;
    pkt->freeCallback = FinishSyncTransfer;
  }

  RememberState(state.GetMemoryPointer(),state_data_size);
  // Do a full state reload on the host as well, that way everything (including the GPU)
  // has a clean slate, reducing the chance of desyncs.
  state.SeekAbsolute(0);
  if (!System::LoadState(&state, true))
  {
    Log_ErrorPrintf("Failed to reload host state");
    CloseSessionWithError("Failed to reload the local game state for synchronization.");
    return;
  }

  SetSessionState(SessionState::Resetting);
  s_reset_players.reset();
  s_reset_spectators.reset();
  s_reset_players.set(s_player_id);
  s_reset_start_time.Reset();
}

void Netplay::HandleResetMessage(s32 player_id, const ENetPacket* pkt)
{
  if (player_id != s_host_player_id)
  {
    // This shouldn't ever happen, unless someone's being cheeky.
    Log_ErrorPrintf("Dropping reset from non-host player %d", player_id);
    return;
  }

  if (pkt->dataLength < sizeof(ResetMessage))
  {
    CloseSessionWithError("Truncated synchronization header.");
    return;
  }
  const ResetMessage* msg = reinterpret_cast<const ResetMessage*>(pkt->data);
  std::vector<uint8_t> storage;
  const auto* decoded = NetplaySync::Decode(pkt->data + sizeof(ResetMessage),
                                            pkt->dataLength - sizeof(ResetMessage), msg->state_data_size,
                                            System::MAX_SAVE_STATE_SIZE, storage);
  if (!decoded || msg->header.size != pkt->dataLength || msg->num_players > MAX_PLAYERS ||
      msg->num_players < (s_local_spectating ? 1 : 2) || s_player_id < 0)
  {
    NpDbgFile("SYNC invalid state cookie=%u", msg->cookie);
    CloseSessionWithError("Invalid synchronization payload.");
    return;
  }
  const char* meta = msg->players[0].nickname+108;
  if (msg->players[0].GetNickname().size()<108 && !std::memcmp(meta,"XOR1",4))
  {
    u64 base,sum;
    std::memcpy(&base,meta+4,8);
    std::memcpy(&sum,meta+12,8);
    if (!storage.empty() && base && base == s_base_id)
      XorState(storage);
    if (storage.empty() || !base || base != s_base_id || XXH64(storage.data(),storage.size(),0)!=sum)
    {
      CloseSessionWithError("نسخهٔ ذخیره متفاوت است؛ دوباره وارد بازی شو");
      s_base_id=0;
      return;
    }
  }
  s_progress.store(98);
  NpDbgFile("SYNC received cookie=%u bytes=%u", msg->cookie, msg->state_data_size);

  DestroyGGPOSession();

  // Make sure we're connected to all players.
  Assert(msg->num_players > 1 || s_local_spectating);
  Log_DevPrintf("Checking connections");
  s_num_players = msg->num_players;
  for (s32 i = 0; i < MAX_PLAYERS; i++)
  {
    // We are already connected to the host as a spectator we dont need any other connections
    if (s_local_spectating)
      continue;

    Peer& p = s_peers[i];
    if (msg->players[i].controller_port < 0)
    {
      // If we had a client here, it must've dropped or something..
      if (p.peer)
      {
        Log_WarningPrintf("Dropping connection to player %d", i);
        enet_peer_disconnect_now(p.peer, 0);
        p.peer = nullptr;
      }

      continue;
    }

    // Can't connect to ourselves!
    if (i == s_player_id)
      continue;

    // Update nickname.
    p.nickname = msg->players[i].GetNickname();

    // Or the host, which may not contain a correct address, since it's from itself.
    if (i == s_host_player_id)
      continue;

    // The host should fall into the category where we can reuse.
    if (p.peer && p.peer->address.host == msg->players[i].host && p.peer->address.port == msg->players[i].port)
    {
      Log_DevPrintf("Preserving connection to player %d", i);
      continue;
    }

    Assert(i != s_host_player_id);
    if (p.peer)
    {
      enet_peer_reset(p.peer);
      p.peer = nullptr;
    }

    // If this player has a higher ID than us, then they're responsible for connecting to us, not the other way around.
    // i.e. player 2 is responsible for connecting to players 0 and 1, player 1 is responsible for connecting to player
    // 0.
    if (i > s_player_id)
    {
      Log_DevPrintf("Not connecting to player %d, as they have a higher ID than us (%d)", i, s_player_id);
      continue;
    }

    const ENetAddress address = {msg->players[i].host, msg->players[i].port};
    p.peer = enet_host_connect(s_enet_host, &address, NUM_ENET_CHANNELS, static_cast<u32>(s_player_id));
    if (!p.peer)
    {
      CloseSessionWithError("Failed to connect to peer on resynchronize");
      return;
    }
  }

  OnNetplayMessage(fmt::format("وضعیت بازی دریافت شد • {} کیلوبایت", pkt->dataLength / 1024));
  // Load state from packet.
  Log_VerbosePrintf("Loading state from host");
  ReadOnlyMemoryByteStream stream(decoded, msg->state_data_size);
  if (!System::LoadState(&stream, true))
  {
    NpDbgFile("SYNC load failed");
    CloseSessionWithError("Failed to load the host's game state.");
    return;
  }

  SetSessionState(SessionState::Resetting);
  s_sync_timer.Reset();
  s_resync_pending = false;
  RememberState(decoded,msg->state_data_size);
  s_progress.store(99);
  s_swap_ports = (msg->players[0].controller_port == 1);
  s_live_state = true;
  s_reset_cookie = msg->cookie;
  s_reset_players.reset();
  s_reset_spectators.reset();

  if (s_local_spectating)
  {
    s_reset_spectators.set(s_player_id - (MAX_PLAYERS + 1));
    s_reset_start_time.Reset();
    return;
  }

  s_reset_players.set(s_player_id);
  s_reset_start_time.Reset();
}

void Netplay::HandleResetCompleteMessage(s32 player_id, const ENetPacket* pkt)
{
  const ResetCompleteMessage* msg = CheckReceivedPacket<ResetCompleteMessage>(player_id, pkt);
  if (!msg)
    return;

  if (s_state != SessionState::Resetting || player_id == s_host_player_id || player_id < 0 || player_id == MAX_PLAYERS || player_id > MAX_PLAYERS + MAX_SPECTATORS)
  {
    Log_ErrorPrintf("Received unexpected reset complete from player %d", player_id);
    return;
  }
  else if (player_id > MAX_PLAYERS && player_id <= MAX_PLAYERS + MAX_SPECTATORS)
  {
    const s32 spectator_slot = player_id - (MAX_PLAYERS + 1);
    s_reset_spectators.set(spectator_slot);
    Log_DevPrintf("Spectator %d is now reset and ready", spectator_slot);
    return;
  }
  else if (s_reset_players.test(player_id))
  {
    Log_ErrorPrintf("Received double reset from player %d", player_id);
    return;
  }
  else if (s_reset_cookie != msg->cookie)
  {
    Log_ErrorPrintf("Incorrect reset cookie sent from player %d", player_id);
    return;
  }

  Log_DevPrintf("Player %d is now reset and ready", player_id);
  NpDbgFile("SYNC acknowledged cookie=%u", msg->cookie);
  OnNetplayMessage("بازیکن دوم دریافت وضعیت بازی را تأیید کرد");
  s_peers[player_id].base = s_base_id;
  s_reset_players.set(player_id);
}

void Netplay::HandleResumeSessionMessage(s32 player_id, const ENetPacket* pkt)
{
  const ResumeSessionMessage* msg = CheckReceivedPacket<ResumeSessionMessage>(player_id, pkt);
  if (!msg)
    return;

  if (s_state != SessionState::Resetting || player_id != s_host_player_id)
  {
    Log_ErrorPrintf("Received unexpected resume session from player %d", player_id);
    return;
  }

  Log_DevPrintf("Resuming session");
  CreateGGPOSession();
  SetSessionState(SessionState::Running);
}

void Netplay::UpdateResetState()
{
  if (IsHost())
  {
    unsigned total=0, left=0;
    for (const auto& transfer : s_sync_transfer)
    {
      total += transfer.fragments;
      if (transfer.packet)
        left += static_cast<unsigned>(transfer.packet->referenceCount);
    }
    // Reserve the last percent for the remote state-load acknowledgement.
    if (total)
      s_progress.store(left ? NetplayPath::Progress(total,left) : 99);
  }
  if (!IsHost() && s_peers[0].peer && s_peers[0].peer->channelCount > ENET_CHANNEL_CONTROL)
  {
    auto* list = &s_peers[0].peer->channels[ENET_CHANNEL_CONTROL].incomingReliableCommands;
    for (auto it = enet_list_begin(list); it != enet_list_end(list); it = enet_list_next(it))
    {
      auto* cmd = reinterpret_cast<ENetIncomingCommand*>(it);
      if (cmd->fragmentCount > 1)
      {
        s_progress.store(NetplayPath::Progress(cmd->fragmentCount,cmd->fragmentsRemaining));
        break;
      }
    }
  }
  const s32 num_players = (s_local_spectating && s_num_players > 1 ? 1 : s_num_players);
  if (IsHost())
  {
    if (static_cast<s32>(s_reset_players.count()) == num_players &&
        static_cast<s32>(s_reset_spectators.count()) == s_num_spectators)
    {
      Log_VerbosePrintf("All players and spectators synchronized, resuming!");
      if(s_relay_announce_port)BroadcastPerformance();
      SendControlPacketToAll(NewControlPacket<ResumeSessionMessage>(), true);
      CreateGGPOSession();
      SetSessionState(SessionState::Running);
      return;
    }

    // connect timeout exceeded?
    if (s_reset_start_time.GetTimeSeconds() >= MAX_SYNC_TIME)
    {
      NpDbgFile("SYNC timeout cookie=%u", s_reset_cookie);
      Log_InfoPrintf("Reset timeout, dropping any players who aren't connected");
      for (s32 i = 0; i < MAX_PLAYERS; i++)
      {
        if (!IsValidPlayerId(i) || s_reset_players.test(i))
          continue;

        // we'll check if we're done again next loop
        Log_DevPrintf("Dropping player %d because they didn't connect in time", i);
        DropPlayer(i, DropPlayerReason::ConnectTimeout);
      }

      for (s32 i = 0; i < MAX_SPECTATORS; i++)
      {
        if (!IsSpectator(s_spectators[i].peer) || s_reset_spectators.test(i))
          continue;

        // we'll check if we're done again next loop
        Log_DevPrintf("Dropping Spectator %d because they didn't connect in time", i);
        DropSpectator(i, DropPlayerReason::ConnectTimeout);
      }
    }
  }
  else
  {
    if (static_cast<s32>(s_reset_players.count()) != num_players)
    {
      for (s32 i = 0; i < MAX_PLAYERS; i++)
      {
        if (!IsValidPlayerId(i) || s_reset_players.test(i))
          continue;
        // be sure to first check whether the peer is still valid.
        if (s_peers[i].peer && s_peers[i].peer->state == ENetPeerState::ENET_PEER_STATE_CONNECTED)
          s_reset_players.set(i);
      }

      if (static_cast<s32>(s_reset_players.count()) == num_players)
      {
        // now connected to all!
        Log_InfoPrintf("Connected to %d players, waiting for host...", s_num_players);
        auto pkt = NewControlPacket<ResetCompleteMessage>();
        NpDbgFile("SYNC sending ack cookie=%u", s_reset_cookie);
        pkt->cookie = s_reset_cookie;
        SendControlPacket(s_host_player_id, pkt);
      }
    }
    // cancel ourselves if we didn't get another synchronization request from the host
    if (s_reset_start_time.GetTimeSeconds() >= (MAX_SYNC_TIME + 15.0f))
    {
      CloseSessionWithError("Failed to connect within timeout");
      return;
    }
  }

  PollEnet(Common::Timer::GetValue() + Common::Timer::ConvertMillisecondsToValue(16));
}

void Netplay::RequestReset(ResetRequestMessage::Reason reason, s32 causing_player_id /* = 0 */)
{
  Assert(!IsHost());

  auto pkt = NewControlPacket<ResetRequestMessage>();
  pkt->reason = reason;
  pkt->causing_player_id = causing_player_id;

  Log_DevPrintf("Requesting reset from host due to %s", pkt->ReasonToString());
  SendControlPacket(s_host_player_id, pkt);
}

void Netplay::HandleResetRequestMessage(s32 player_id, const ENetPacket* pkt)
{
  const ResetRequestMessage* msg = CheckReceivedPacket<ResetRequestMessage>(player_id, pkt);
  if (!msg || !IsHost() || s_state != SessionState::Running || s_sync_timer.GetTimeSeconds() < 10.0 || !AllowRepair())
    return;

  ++s_repairs;
  NpDbgFile("SYNC peer requested repair frame=%d", int(CurrentFrame()));
  Log_InfoPrintf("Received reset request from player %d due to %s", player_id, msg->ReasonToString());
  Reset();
}

//////////////////////////////////////////////////////////////////////////
// Player join/drop notifications
//////////////////////////////////////////////////////////////////////////

void Netplay::NotifyPlayerJoined(s32 player_id)
{
  if (IsHost())
  {
    auto pkt = NewControlPacket<PlayerJoinedMessage>();
    pkt->player_id = player_id;
    SendControlPacketToAll(pkt, false);
  }

  OnNetplayMessage(fmt::format("{} به‌عنوان بازیکن {} وارد می‌شود", GetNicknameForPlayer(player_id),
                               player_id));
}

void Netplay::HandlePlayerJoinedMessage(s32 player_id, const ENetPacket* pkt)
{
  const PlayerJoinedMessage* msg = CheckReceivedPacket<PlayerJoinedMessage>(player_id, pkt);
  if (!msg || player_id != s_host_player_id)
    return;

  NotifyPlayerJoined(msg->player_id);
}

void Netplay::DropPlayer(s32 player_id, DropPlayerReason reason)
{
  Assert(IsValidPlayerId(player_id) && s_host_player_id != player_id && s_player_id != player_id);
  DebugAssert(s_peers[player_id].peer);

  Log_InfoPrintf("Dropping player %d", player_id);

  OnNetplayMessage(fmt::format("{} خارج شد، {}", GetNicknameForPlayer(player_id),
                               DropPlayerReasonToString(reason)));

  enet_peer_disconnect_now(s_peers[player_id].peer, 0);
  s_peers[player_id] = {};
  s_num_players--;

  if (!IsHost())
  {
    // if we're not the host, the host should send a resynchronize request shortly
    // but enter the state early, that way we don't keep sending ggpo stuff...
    DestroyGGPOSession();
    SetSessionState(SessionState::Resetting);
  }
  else
  {
    // tell who's left to also drop their side
    auto pkt = NewControlPacket<DropPlayerMessage>();
    pkt->reason = reason;
    pkt->player_id = player_id;
    SendControlPacketToAll(pkt, false);

    // resync with everyone who's left
    Reset();
  }
}

void Netplay::HandleDropPlayerMessage(s32 player_id, const ENetPacket* pkt)
{
  const DropPlayerMessage* msg = CheckReceivedPacket<DropPlayerMessage>(player_id, pkt);
  if (!msg)
    return;

  if (player_id != s_host_player_id)
  {
    Log_ErrorPrintf("Received unexpected drop player from player %d", player_id);
    return;
  }

  if (msg->player_id >= 0 && msg->player_id < MAX_PLAYERS && msg->player_id != s_player_id &&
      msg->player_id != s_host_player_id && s_peers[msg->player_id].peer)
    DropPlayer(msg->player_id, msg->reason);
}

void Netplay::HandleCloseSessionMessage(s32 player_id, const ENetPacket* pkt)
{
  const CloseSessionMessage* msg = CheckReceivedPacket<CloseSessionMessage>(player_id, pkt);
  if (!msg)
    return;

  if (player_id != s_host_player_id || AwaitRoomOwner())
    return;
  OnNetplayMessage(msg->reason == CloseSessionMessage::Reason::HostRequest ?
                   "میزبان بازی را پایان داد" : "اتصال میزبان قطع شد");
  RequestCloseSession(msg->reason);
}

void Netplay::ShowChatMessage(s32 player_id, const std::string_view& message)
{
  if (!message.empty())
    OnNetplayMessage(fmt::format("{}: {}", GetNicknameForPlayer(player_id), message));
}

void Netplay::HandleChatMessage(s32 player_id, const ENetPacket* pkt)
{
  const ChatMessage* msg = CheckReceivedPacket<ChatMessage>(player_id, pkt);
  if (!msg)
    return;

  ShowChatMessage(player_id, msg->GetMessage());
}

//////////////////////////////////////////////////////////////////////////
// Settings
//////////////////////////////////////////////////////////////////////////

u64 Netplay::ComputeLocalGameHash()
{
  // v1 identity check: both peers run the same APK, so the game serial is a
  // sufficient discriminator. Hash it so the packet layout stays compatible
  // with the upstream protocol.
  const std::string& serial = System::GetRunningCode();
  return XXH64(serial.data(), serial.size(), 0x4E455450); // "NETP"
}

void Netplay::SetSettings(const ConnectResponseMessage* msg)
{
  Settings old_settings(g_settings);

  // Enforced session settings, identical on every peer.
  for (u32 i = 0; i < static_cast<u32>(s_pad_count); i++)
    g_settings.controller_types[i] = ControllerType::DigitalController;
  for (u32 i = static_cast<u32>(s_pad_count); i < NUM_CONTROLLER_AND_CARD_PORTS; i++)
    g_settings.controller_types[i] = ControllerType::None;
  // We want all players to have the same memory card contents, and netplay
  // must never touch the user's real saves.
  for (u32 i = 0; i < NUM_CONTROLLER_AND_CARD_PORTS; i++)
    g_settings.memory_card_types[i] = (i == 0) ? MemoryCardType::NonPersistent : MemoryCardType::None;

  // No runahead or rewind, that'd be a disaster.
  g_settings.runahead_frames = 0;
  g_settings.rewind_enable = false;

  // Turn off fastmem, it can affect determinism depending on when it was loaded.
  g_settings.cpu_fastmem_mode = CPUFastmemMode::Disabled;

  // No cheats.. yet. Need to serialize them, and that has security risks.
  g_settings.auto_load_cheats = false;

  g_settings.multitap_mode = s_pad_count>2 ? MultitapMode::Port1Only : MultitapMode::Disabled;
  System::UpdateMultitaps();

  // Settings from host.
  if (msg)
  {
#define SELECT_SETTING(field) g_settings.field = msg->settings.field
    g_settings.region = msg->settings.console_region;
    SELECT_SETTING(cpu_execution_mode);
    SELECT_SETTING(cpu_overclock_enable);
    SELECT_SETTING(cpu_overclock_numerator);
    SELECT_SETTING(cpu_overclock_denominator);
    SELECT_SETTING(cpu_recompiler_memory_exceptions);
    SELECT_SETTING(cpu_recompiler_icache);
    SELECT_SETTING(gpu_disable_interlacing);
    SELECT_SETTING(gpu_force_ntsc_timings);
    SELECT_SETTING(gpu_widescreen_hack);
    SELECT_SETTING(gpu_pgxp_enable);
    SELECT_SETTING(gpu_pgxp_culling);
    SELECT_SETTING(gpu_pgxp_cpu);
    SELECT_SETTING(gpu_pgxp_preserve_proj_fp);
    SELECT_SETTING(cdrom_region_check);
    SELECT_SETTING(disable_all_enhancements);
    SELECT_SETTING(enable_8mb_ram);
    SELECT_SETTING(display_aspect_ratio);
    SELECT_SETTING(display_aspect_ratio_custom_numerator);
    SELECT_SETTING(display_aspect_ratio_custom_denominator);
    SELECT_SETTING(dma_max_slice_ticks);
    SELECT_SETTING(dma_halt_ticks);
    SELECT_SETTING(gpu_fifo_size);
    SELECT_SETTING(gpu_max_run_ahead);
#undef SELECT_SETTING
  }

  g_host_interface->CheckForSettingsChanges(old_settings);
}

void Netplay::FillSettings(ConnectResponseMessage* msg)
{
#define FILL_SETTING(field) msg->settings.field = g_settings.field
  msg->settings.console_region = System::GetRegion();
  FILL_SETTING(cpu_execution_mode);
  FILL_SETTING(cpu_overclock_enable);
  FILL_SETTING(cpu_overclock_numerator);
  FILL_SETTING(cpu_overclock_denominator);
  FILL_SETTING(cpu_recompiler_memory_exceptions);
  FILL_SETTING(cpu_recompiler_icache);
  FILL_SETTING(gpu_disable_interlacing);
  FILL_SETTING(gpu_force_ntsc_timings);
  FILL_SETTING(gpu_widescreen_hack);
  FILL_SETTING(gpu_pgxp_enable);
  FILL_SETTING(gpu_pgxp_culling);
  FILL_SETTING(gpu_pgxp_cpu);
  FILL_SETTING(gpu_pgxp_preserve_proj_fp);
  FILL_SETTING(cdrom_region_check);
  FILL_SETTING(disable_all_enhancements);
  FILL_SETTING(enable_8mb_ram);
  FILL_SETTING(display_aspect_ratio);
  FILL_SETTING(display_aspect_ratio_custom_numerator);
  FILL_SETTING(display_aspect_ratio_custom_denominator);
  FILL_SETTING(multitap_mode);
  FILL_SETTING(dma_max_slice_ticks);
  FILL_SETTING(dma_halt_ticks);
  FILL_SETTING(gpu_fifo_size);
  FILL_SETTING(gpu_max_run_ahead);
#undef FILL_SETTING
}

void Netplay::SnapshotAndIsolateSessionState()
{
  // Take a copy of the user's settings, so we can restore them after the
  // session ends.
  if (!s_settings_saved)
  {
    s_pre_netplay_settings = g_settings;
    s_settings_saved = true;
  }

  // Swap out the user's memory cards for fresh non-persistent cards, so a
  // netplay session can never corrupt their offline saves. Slot 0 gets a
  // fresh card (its contents are synchronized through save states), the rest
  // are removed.
  for (u32 i = 0; i < NUM_CONTROLLER_AND_CARD_PORTS; i++)
  {
    s_saved_memory_cards[i] = g_pad.RemoveMemoryCard(i);
    g_pad.SetMemoryCard(i, (i == 0) ? MemoryCard::Create() : nullptr);
  }

  // Only digital pads are supported for now.
  for (u32 i = 0; i < static_cast<u32>(s_pad_count); i++)
  {
    Controller* cont = g_pad.GetController(i);
    if (!cont || cont->GetType() != ControllerType::DigitalController)
      g_pad.SetController(i, DigitalController::Create());
  }
  for (u32 i = static_cast<u32>(s_pad_count); i < NUM_CONTROLLER_AND_CARD_PORTS; i++)
    g_pad.SetController(i, nullptr);
}

void Netplay::RestoreSessionStateFromSnapshot()
{
  if (!s_settings_saved)
    return;

  Settings old_settings(g_settings);
  g_settings = s_pre_netplay_settings;
  System::UpdateMultitaps();
  g_host_interface->CheckForSettingsChanges(old_settings);

  // Restore the controllers the user had before the session.
  for (u32 i = 0; i < NUM_CONTROLLER_AND_CARD_PORTS; i++)
  {
    const ControllerType ctype = g_settings.controller_types[i];
    Controller* cont = g_pad.GetController(i);
    if (cont && cont->GetType() == ctype)
      continue;

    if (ctype != ControllerType::None)
      g_pad.SetController(i, Controller::Create(ctype, i));
    else
      g_pad.SetController(i, nullptr);
  }

  // And their memory cards.
  for (u32 i = 0; i < NUM_CONTROLLER_AND_CARD_PORTS; i++)
  {
    g_pad.SetMemoryCard(i, std::move(s_saved_memory_cards[i]));
    s_saved_memory_cards[i].reset();
  }

  s_settings_saved = false;
}

void Netplay::RestoreSessionSettings()
{
  RestoreSessionStateFromSnapshot();
}

//////////////////////////////////////////////////////////////////////////
// Frame Pacing
//////////////////////////////////////////////////////////////////////////

void Netplay::InitializeFramePacing()
{
  // Start at 100% speed, adjust as soon as we get a timesync event.
  s_target_speed = 1.0f;
  UpdateThrottlePeriod();

  s_next_frame_time = Common::Timer::GetValue() + s_frame_period;
}

void Netplay::UpdateThrottlePeriod()
{
  s_frame_period =
    Common::Timer::ConvertSecondsToValue(1.0 / (static_cast<double>(System::GetThrottleFrequency()) * s_target_speed));
}

void Netplay::ToggleDesyncNotifications()
{
  send_desync_notifications = !send_desync_notifications;
}

void Netplay::HandleTimeSyncEvent(float frame_delta, int update_interval)
{
  // only activate timesync if its worth correcting.
  if (std::abs(frame_delta) < 1.75f)
    return;
  // Distribute the frame difference over the next N * 0.75 frames.
  // only part of the interval time is used since we want to come back to normal speed.
  // otherwise we will keep spiraling into unplayable gameplay.
  float total_time = (frame_delta * s_frame_period) / 4;
  float mun_timesync_frames = update_interval * 0.75f;
  float added_time_per_frame = -(total_time / mun_timesync_frames);
  float iterations_per_frame = 1.0f / s_frame_period;

  s_target_speed = (s_frame_period + added_time_per_frame) * iterations_per_frame;
  s_next_timesync_recovery_frame = CurrentFrame() + static_cast<s32>(std::ceil(mun_timesync_frames));

  UpdateThrottlePeriod();

  Log_VerbosePrintf("TimeSync: %f frames %s, target speed %.4f%%", std::abs(frame_delta),
                    (frame_delta >= 0.0f ? "ahead" : "behind"), s_target_speed * 100.0f);
}

void Netplay::Throttle()
{
  if (s_input_wait && s_state==SessionState::Running)
  {
    PollEnet(Common::Timer::GetValue()+Common::Timer::ConvertMillisecondsToValue(3));
    return;
  }
  if (s_state != SessionState::Running)
    return;

  static u32 s_dbg_thr = 0;
  const bool dbg = (s_dbg_thr < 3);
  if (dbg)
  {
    s_dbg_thr++;
    NpDbgFile("THR: enter f=%d next=%.2fms now=%.2fms spd=%.3f", (int)CurrentFrame(),
              Common::Timer::ConvertValueToMilliseconds(s_next_frame_time),
              Common::Timer::ConvertValueToMilliseconds(Common::Timer::GetValue()), s_target_speed);
  }

  // if the s_next_timesync_recovery_frame has been reached revert back to the normal throttle speed
  s32 current_frame = CurrentFrame();
  if (s_target_speed != 1.0f && current_frame >= s_next_timesync_recovery_frame)
  {
    s_target_speed = 1.0f;
    UpdateThrottlePeriod();

    Log_VerbosePrintf("TimeSync Recovery: frame %d, target speed %.4f%%", current_frame, s_target_speed * 100.0f);
  }

  s_next_frame_time += s_frame_period;

  // If we're running too slow, advance the next frame time based on the time we lost. Effectively skips
  // running those frames at the intended time, because otherwise if we pause in the debugger, we'll run
  // hundreds of frames when we resume.
  Common::Timer::Value current_time = Common::Timer::GetValue();
  if (current_time > s_next_frame_time)
  {
    const Common::Timer::Value diff = static_cast<s64>(current_time) - static_cast<s64>(s_next_frame_time);
    s_next_frame_time += (diff / s_frame_period) * s_frame_period;
    PollEnet(0);
    return;
  }

  // Poll at 2ms throughout the sleep.
  // We need to send our ping requests through.
  const Common::Timer::Value sleep_period = Common::Timer::ConvertMillisecondsToValue(2);
  while (IsActive())
  {
    current_time = Common::Timer::GetValue();
    if (current_time >= s_next_frame_time)
      break;

    // ENet accepts whole milliseconds. Avoid repeatedly polling with zero
    // timeout during the fractional tail of every frame.
    const auto left = s_next_frame_time - current_time;
    if (left < Common::Timer::ConvertMillisecondsToValue(1))
    {
      const auto us = static_cast<unsigned>(Common::Timer::ConvertValueToMilliseconds(left) * 1000.0);
      if (us > 0)
        usleep(us);
      break;
    }
    PollEnet(std::min(current_time + sleep_period, s_next_frame_time));
  }

  if (dbg)
    NpDbgFile("THR: exit");
}

//////////////////////////////////////////////////////////////////////////
// Desync Detection
//////////////////////////////////////////////////////////////////////////

void Netplay::GenerateChecksumForFrame(int* checksum, int frame, unsigned char* buffer, int buffer_size)
{
  const u32 sliding_window_size = 4096 * 4; // 4 pages.
  if (buffer_size < sliding_window_size)
  {
    *checksum = XXH32(buffer, buffer_size, frame);
    return;
  }
  const u32 num_group_of_pages = buffer_size / sliding_window_size;
  const u32 start_position = (frame % num_group_of_pages) * sliding_window_size;
  *checksum = XXH32(buffer + start_position, sliding_window_size, frame);
}

//////////////////////////////////////////////////////////////////////////
// Input
//////////////////////////////////////////////////////////////////////////

s32 Netplay::CurrentFrame()
{
  s32 current = -1;
  if (s_ggpo)
    ggpo_get_current_frame(s_ggpo, current);
  return current;
}

void Netplay::CollectInput(u32 slot, u32 bind, float value)
{
  if (slot >= s_net_input.size() || bind >= s_net_input[slot].size())
    return;

  s_net_input[slot][bind] = value;
}

Netplay::Input Netplay::ReadLocalInput()
{
  // get controller data of the first controller (0 internally)
  Netplay::Input inp{0};
  for (u32 i = 0; i < (u32)DigitalController::Button::Count; i++)
  {
    if (s_net_input[0][i] >= 0.25f)
      inp.button_data |= 1 << i;
  }
  // The host encodes ownership in its GGPO input. Prediction, replay and
  // rollback all use the same frame's selection, independent of lobby latency.
  const int shared = s_shared_pad.load();
  if (s_relay_announce_port && (shared >> 1) == s_relay_announce_port && IsHost())
  {
    inp.button_data |= SINGLE_PAD;
    if ((shared & 1) && s_num_players == 2 && (s_room_role.load() & 3) == 3)
      inp.button_data |= GUEST_PAD;
  }
  return inp;
}

void Netplay::SendChatMessage(const std::string_view& msg)
{
  if (msg.empty())
    return;

  auto pkt = NewControlPacket<ChatMessage>(sizeof(ChatMessage) + static_cast<u32>(msg.length()));
  std::memcpy(pkt.pkt->data + sizeof(ChatMessage), msg.data(), msg.length());
  SendControlPacketToAll(pkt, false);

  // add own netplay message locally
  ShowChatMessage(s_player_id, msg);
}

GGPOErrorCode Netplay::SyncInput(Netplay::Input inputs[MAX_PLAYERS], int* disconnect_flags)
{
  return ggpo_synchronize_input(s_ggpo, inputs, sizeof(Netplay::Input) * s_num_players, disconnect_flags);
}

GGPOErrorCode Netplay::AddLocalInput(Netplay::Input input)
{
  return ggpo_add_local_input(s_ggpo, s_local_handle, &input, sizeof(Netplay::Input));
}

s32 Netplay::GetPing()
{
  return s_ping.load();
}

u32 Netplay::GetMaxPrediction()
{
  return MAX_ROLLBACK_FRAMES;
}

std::string_view Netplay::GetHostCode()
{
  // Traversal is not available in v1.
  return std::string_view();
}

void Netplay::SetInputs(Netplay::Input inputs[MAX_PLAYERS])
{
  // GGPO packs active peers tightly, even when a middle seat is empty.
  Input physical[MAX_PLAYERS] = {};
  int active=0;
  for (int seat=0;seat<s_pad_count;++seat)
    if (IsValidPlayerId(seat) && active<s_num_players)
      physical[seat]=inputs[active++];
  for (u32 i = 0; i < static_cast<u32>(s_pad_count); i++)
  {
    Controller* cont = System::GetController(i);
    if (!cont)
      continue;

    const u32 host = physical[0].button_data;
    const u32 buttons = (host & SINGLE_PAD) ?
      (i == 0 ? physical[(host & GUEST_PAD) ? 1 : 0].button_data : 0u) :
      physical[i ^ unsigned(s_swap_ports)].button_data;
    std::bitset<sizeof(u32) * 8> button_bits(buttons);
    for (u32 j = 0; j < (u32)DigitalController::Button::Count; j++)
      cont->SetButtonState(static_cast<s32>(j), button_bits.test(j));
  }
}

//////////////////////////////////////////////////////////////////////////
// Session entry points
//////////////////////////////////////////////////////////////////////////

bool Netplay::CreateSession(std::string nickname, s32 port, s32 max_players, std::string password, int inputdelay)
{
  (void)max_players;
  Log_ErrorPrintf("NP-DBG: CreateSession enter port=%d", port);
  NpDbgFile("NP: CreateSession enter port=%d", port);

  s_local_session_password = std::move(password);

  // Isolate the user's settings and memory cards for the duration of the
  // session, then enforce the netplay settings on our side as well.
  SnapshotAndIsolateSessionState();

  if (!Netplay::Start(true, std::move(nickname), std::string(), port, inputdelay))
  {
    CloseSession();
    return false;
  }

  OnNetplayMessage("اتاق آماده است؛ منتظر اتصال بازیکن دوم");
  return true;
}

void Netplay::SetRelayTarget(const std::string& addr, u16 port)
{
  s_relay_announce_addr = addr;
  s_relay_announce_port = port;
  NpDbgFile("NP: relay target set %s:%u", addr.c_str(), port);
}

bool Netplay::JoinSession(std::string nickname, const std::string& hostname, s32 port, std::string password,
                          int inputdelay, bool spectator)
{
  Log_ErrorPrintf("NP-DBG: JoinSession enter host=%s port=%d spect=%d", hostname.c_str(), port, (int)spectator);
  NpDbgFile("NP: JoinSession enter host=%s port=%d spect=%d", hostname.c_str(), port, (int)spectator);
  s_local_session_password = std::move(password);
  s_local_spectating = spectator;

  SnapshotAndIsolateSessionState();

  if (!Netplay::Start(false, std::move(nickname), hostname, port, inputdelay))
  {
    CloseSession();
    return false;
  }

  return true;
}

//////////////////////////////////////////////////////////////////////////
// Frame loop (driven by the frontend)
//////////////////////////////////////////////////////////////////////////

static void ReconnectGuest()
{
  DestroyGGPOSession();
  if (IsHost())
  {
    s_host_address = s_relay_announce_eaddr;
    // Now a guest. Preserve our physical controller if elected again before
    // the new host finishes sending its controller map.
    s_swap_ports = s_pad_count==2 && !s_swap_ports;
  }
  else if (s_peers[s_host_player_id].peer &&
           s_peers[s_host_player_id].peer->state == ENET_PEER_STATE_CONNECTED)
    enet_peer_disconnect_now(s_peers[s_host_player_id].peer, 0);
  for (size_t i = 0; i < s_enet_host->peerCount; ++i)
    enet_peer_reset(&s_enet_host->peers[i]);
  s_peers = {};
  s_spectators = {};
  s_num_players = s_num_spectators = 0;
  s_resync_pending = false;
  // The last loaded state remains usable during a second outage. A fresh
  // join still starts with s_live_state=false until the first successful load.
  s_relay_announce_active = s_waiting_for_owner = false;
  NpDbgFile("RECOVERY reconnect guest live=%d", int(s_live_state));
  s_player_id = -1;
  s_host_player_id = 0;
  s_peers[0].peer = enet_host_connect(s_enet_host, &s_host_address, NUM_ENET_CHANNELS, static_cast<u32>(-1));
  if (!s_peers[0].peer)
  {
    CloseSessionWithError("اتصال مجدد به میزبان ناموفق بود");
    return;
  }
  s_reset_start_time.Reset();
  s_last_host_connection_attempt.Reset();
  SetSessionState(SessionState::Connecting);
  OnNetplayMessage("اتصال مجدد؛ دریافت آخرین وضعیت از میزبان…");
}

static void SampleQuality()
{
  ENetPeer* peer = s_peers[IsHost() ? 1 : 0].peer;
  if (!peer || peer->state != ENET_PEER_STATE_CONNECTED)
    return;
  const int jitter = std::min(1023, static_cast<int>(peer->roundTripTimeVariance));
  const int loss = static_cast<int>(peer->packetLoss * 1000ULL / ENET_PEER_PACKET_LOSS_SCALE);
  // GGPO reports zero before the first quality reply. Use measured ENet RTT
  // only once the transport has received a sample, never its initial estimate.
  if (s_ping.load() <= 0 && peer->lastRoundTripTime > 0 && peer->lastRoundTripTimeVariance > 0)
    s_ping.store(static_cast<int>(peer->roundTripTime));
  s_metrics.store((s_local_delay << 20) | (loss << 10) | jitter);
}

void Netplay::RunFrame()
{
  s_input_wait=false;
  UpdatePath();
  const int link = s_link_event.exchange(0);
  if (IsActive() && s_live_state && !s_local_spectating && s_relay_announce_port &&
      (link >> 2) == s_relay_announce_port)
  {
    if ((link & 3) == 1 && !s_recovering)
    {
      NpDbgFile("RECOVERY lobby lost host=%d", int(IsHost()));
      s_recovery_timer.Reset();
      s_recovering = true;
      s_checkpoint = std::make_unique<System::MemorySaveState>();
      if (!System::SaveMemoryState(s_checkpoint.get()))
        s_checkpoint.reset();
      OnNetplayMessage("ارتباط لابی قطع شد؛ در حال بازیابی…");
    }
    // A disconnect and its authenticated roster can both arrive between
    // frames. The final roster is authoritative even without a checkpoint.
    else if ((link & 3) >= 2)
    {
      NpDbgFile("RECOVERY lobby restored role=%d", link & 3);
      s_recovering = false;
      s_resync_pending = false;
      if ((link & 3) == 2)
      {
        if (s_checkpoint && !System::LoadMemoryState(*s_checkpoint))
        {
          s_checkpoint.reset();
          CloseSessionWithError("بازیابی وضعیت موقت ناموفق بود");
          return;
        }
        TakeOverRunningGame();
      }
      else
        ReconnectGuest();
      s_checkpoint.reset();
      return;
    }
  }
  if (s_recovering && IsActive())
  {
    if (s_recovery_timer.GetTimeSeconds() >= 110.0)
      CloseSessionWithError("مهلت بازیابی اتاق پایان یافت");
    else
      usleep(16000);
    return;
  }
  if (s_num_players != 2 || s_waiting_for_owner)
    s_resync_pending = false;
  if (s_pause.load() && s_state == SessionState::Running && s_num_players == 2 && s_ggpo && s_relay_announce_port)
  {
    if (!s_has_paused)
    {
      s_pause_age.Reset();
      s_has_paused = true;
      OnNetplayMessage("توقف با توافق هر دو بازیکن");
    }
    if (s_pause_age.GetTimeSeconds() < 62.0)
    {
      PollEnet(Common::Timer::GetValue() + Common::Timer::ConvertMillisecondsToValue(16));
      return;
    }
    s_pause.store(false);
  }
  if (s_has_paused)
  {
    s_has_paused = false;
    InitializeFramePacing();
  }
  if (s_resync_pending && s_state == SessionState::Running && s_ggpo && s_num_players >= 2)
  {
    s_resync_pending = false;
    ++s_repairs;
    NpDbgFile("SYNC repair host=%d frame=%d", int(IsHost()), int(CurrentFrame()));
    s_sync_timer.Reset();
    OnNetplayMessage("اختلاف وضعیت شناسایی شد؛ همگام‌سازی دوباره…");
    if (IsHost())
      Reset();
    else
      RequestReset(ResetRequestMessage::Reason::ConnectionLost);
    return;
  }
  // Consume the roster only at a frame boundary, outside GGPO callbacks.
  const int role = s_room_role.load();
  if (IsActive() && s_live_state && !s_local_spectating && s_relay_announce_port &&
      (role >> 2) == s_relay_announce_port && (role & 1))
  {
    if (!IsHost())
      TakeOverRunningGame();
    else if (!(role & 2))
    {
      for (int i=1;i<s_pad_count;++i)
        if(s_peers[i].peer) HandlePeerDisconnectionAsHost(i);
    }
  }
  if (s_waiting_for_owner && IsActive())
  {
    if (s_owner_wait.GetTimeSeconds() >= 6.0 && (role >> 2) == s_relay_announce_port && (role & 2))
      ReconnectGuest();
    else if (s_owner_wait.GetTimeSeconds() >= MAX_CONNECT_TIME)
      CloseSessionWithError("Timed out waiting for lobby host handoff.");
    else
      PollEnet(Common::Timer::GetValue() + Common::Timer::ConvertMillisecondsToValue(16));
    return;
  }
  if (!s_ggpo || s_num_players < 2 || s_local_spectating)
  {
    s_ping.store(-1);
    s_metrics.store(-1);
  }
  else if (s_ping_timer.GetTimeSeconds() >= 0.5)
  {
    int handle=GGPO_INVALID_HANDLE;
    for(int i=0;i<s_pad_count;i++)
      if(i!=s_player_id && s_peers[i].peer){handle=s_peers[i].ggpo_handle;break;}
    s_ping.store(-1);
    if (handle!=GGPO_INVALID_HANDLE && ggpo_get_network_stats(s_ggpo, handle, &s_last_net_stats) == GGPO_OK)
      s_ping.store(s_last_net_stats.network.ping > 0 ? s_last_net_stats.network.ping : -1);
    SampleQuality();
    s_ping_timer.Reset();
  }
  static u32 s_dbg_rf = 0;
  const bool dbg = (s_dbg_rf < 3) && IsActive();
  if (IsActive())
    s_dbg_rf++;
  if (dbg)
    NpDbgFile("RF: enter st=%d f=%d", (int)s_state, (int)CurrentFrame());

  switch (s_state)
  {
    case SessionState::Connecting:
    {
      UpdateConnectingState();
    }
    break;

    case SessionState::Resetting:
    {
      UpdateResetState();
    }
    break;

    case SessionState::Running:
    {
      PollEnet(0);
      if (dbg)
        NpDbgFile("RF: poll0 done");

      if (!s_ggpo)
        break;

      // housekeeping
      ggpo_idle(s_ggpo);
      if (dbg)
        NpDbgFile("RF: idle done");

      // run game
      GGPOErrorCode result = GGPO_OK;
      int disconnect_flags = 0;
      Input inputs[MAX_PLAYERS] = {};

      // add local input
      if (s_local_handle != GGPO_INVALID_HANDLE)
      {
        auto inp = ReadLocalInput();
        result = AddLocalInput(inp);
        if(result==GGPO_ERRORCODE_PREDICTION_THRESHOLD && s_relay_announce_port)
        {
          // No frame was advanced. Wait for packets rather than rendering
          // a duplicate frame and charging another entire frame interval.
          ++s_waits;
          s_input_wait=true;
          return;
        }
      }
      if (dbg)
        NpDbgFile("RF: addlocal r=%d", (int)result);

      // advance game
      if (GGPO_SUCCEEDED(result))
      {
        result = SyncInput(inputs, &disconnect_flags);
        if (dbg)
          NpDbgFile("RF: syncinput r=%d", (int)result);

        // check if you get stuck while spectating. if this is the case try to disconnect.
        if (s_local_spectating && result != GGPO_OK)
        {
          s_spectating_failed_count++;
          // after 15 seconds and still not spectating? you should close since you are stuck.
          if (s_spectating_failed_count > 900)
            CloseSessionWithError("Failed to sync spectator with host. Please try again.");
        }

        if (GGPO_SUCCEEDED(result))
        {
          NetplayAdvanceFrame(inputs, disconnect_flags);
          // A host can resume an already-started room as its sole occupant.
          // Only a completed local frame counts. The lobby checks reserved seats.
          if(++s_ticks>=300){
            NpDbgFile("PERF ping=%d delay=%d waits=%u replay=%u",s_ping.load(),s_local_delay,s_waits,s_replays);
            s_ticks=s_waits=s_replays=0;
          }
          s_solo_frame.store(s_num_players == 1 && IsHost() && s_live_state && !s_recovering &&
                             !s_waiting_for_owner && s_state == SessionState::Running &&
                             s_relay_announce_port ? enet_time_get() : 0);
          if (dbg)
            NpDbgFile("RF: advanceframe done");
          s_spectating_failed_count = 0;
        }
      }
    }
    break;

    case SessionState::ClosingSession:
    {
      CloseSession();
    }
    break;

    default:
    case SessionState::Initializing:
    case SessionState::Inactive:
      break;
  }
}

void Netplay::AdvanceFrame()
{
  ggpo_advance_frame(s_ggpo, 0);
}

void Netplay::NetplayAdvanceFrame(Netplay::Input inputs[], int disconnect_flags)
{
  (void)disconnect_flags;
  Netplay::SetInputs(inputs);

  // Run exactly one emulated frame, mirroring System::DoRunFrame() without
  // the audio generation or cheat application (cheats are disabled anyway).
  g_gpu->RestoreGraphicsAPIState();

  switch (g_settings.cpu_execution_mode)
  {
    case CPUExecutionMode::Recompiler:
#ifdef WITH_RECOMPILER
      CPU::CodeCache::ExecuteRecompiler();
#else
      CPU::CodeCache::Execute();
#endif
      break;

    case CPUExecutionMode::CachedInterpreter:
      CPU::CodeCache::Execute();
      break;

    case CPUExecutionMode::Interpreter:
    default:
      CPU::Execute();
      break;
  }

  g_gpu->ResetGraphicsAPIState();

  Netplay::AdvanceFrame();
}

//////////////////////////////////////////////////////////////////////////
// GGPO callbacks
//////////////////////////////////////////////////////////////////////////

bool Netplay::NpAdvFrameCb(void* ctx, int flags)
{
  (void)ctx;
  (void)flags;
  ++s_replays;
  Netplay::Input inputs[MAX_PLAYERS] = {};
  int disconnect_flags;
  Netplay::SyncInput(inputs, &disconnect_flags);
  NetplayAdvanceFrame(inputs, disconnect_flags);
  return true;
}

bool Netplay::NpSaveFrameCb(void* ctx, unsigned char** buffer, int* len, int* checksum, int frame)
{
  (void)ctx;
  static u32 s_save_dbg_count = 0;
  const bool save_dbg = (s_save_dbg_count < 3);
  if (save_dbg)
  {
    s_save_dbg_count++;
    NpDbgFile("SAVE: enter f=%d", frame);
  }

  SaveStateBuffer our_buffer;
  if (s_save_buffer_pool.empty())
  {
    our_buffer = std::make_unique<System::MemorySaveState>();
  }
  else
  {
    our_buffer = std::move(s_save_buffer_pool.front());
    s_save_buffer_pool.pop_front();
  }

  if (!System::SaveMemoryState(our_buffer.get()))
  {
    s_save_buffer_pool.push_front(std::move(our_buffer));
    return false;
  }

  // desync detection
  const u32 state_size = static_cast<u32>(our_buffer.get()->state_stream->GetPosition());
  unsigned char* state = reinterpret_cast<unsigned char*>(our_buffer.get()->state_stream->GetMemoryPointer());
  GenerateChecksumForFrame(checksum, frame, state, state_size);

  if (save_dbg)
    NpDbgFile("SAVE: done f=%d len=%u", frame, state_size);

  *len = sizeof(System::MemorySaveState);
  *buffer = reinterpret_cast<unsigned char*>(our_buffer.release());

  return true;
}

bool Netplay::NpLoadFrameCb(void* ctx, unsigned char* buffer, int len, int rb_frames, int frame_to_load)
{
  (void)ctx;
  (void)len;
  (void)rb_frames;
  (void)frame_to_load;

  const u32 prev_frame = System::GetFrameNumber();
  if (!System::LoadMemoryState(*reinterpret_cast<const System::MemorySaveState*>(buffer)))
    return false;

  Log_VerbosePrintf("Loaded real frame %u from GGPO frame %d [prev %u]", System::GetFrameNumber(), frame_to_load,
                    prev_frame);
  return true;
}

void Netplay::NpFreeBuffCb(void* ctx, void* buffer, int frame)
{
  (void)ctx;
  (void)frame;
  SaveStateBuffer our_buffer(reinterpret_cast<System::MemorySaveState*>(buffer));
  s_save_buffer_pool.push_back(std::move(our_buffer));
}

bool Netplay::NpOnEventCb(void* ctx, GGPOEvent* ev)
{
  (void)ctx;
  switch (ev->code)
  {
    case GGPOEventCode::GGPO_EVENTCODE_CONNECTED_TO_PEER:
      Log_InfoPrintf("GGPO connected to player: %d", ev->u.connected.player);
      // PS1App: connection phase status on screen
      OnNetplayMessage("اتصال به بازیکن برقرار شد");
      break;
    case GGPOEventCode::GGPO_EVENTCODE_SYNCHRONIZING_WITH_PEER:
      Log_InfoPrintf("GGPO synchronizing with player %d: %d/%d", ev->u.synchronizing.player, ev->u.synchronizing.count,
                     ev->u.synchronizing.total);
      if (ev->u.synchronizing.count == 1 || ev->u.synchronizing.count == ev->u.synchronizing.total)
        OnNetplayMessage(fmt::format("در حال همگام‌سازی {}/{} تا شروع بازی…",
                                   ev->u.synchronizing.count, ev->u.synchronizing.total));
      break;
    case GGPOEventCode::GGPO_EVENTCODE_SYNCHRONIZED_WITH_PEER:
      Log_InfoPrintf("GGPO synchronized with player: %d", ev->u.synchronized.player);
      OnNetplayMessage("همگام‌سازی کامل شد");
      break;
    case GGPOEventCode::GGPO_EVENTCODE_RUNNING:
      Log_InfoPrintf("GGPO running");
      if (s_num_players > 1)
        OnNetplayMessage("بازی آنلاین با موفقیت شروع شد");
      break;
    case GGPOEventCode::GGPO_EVENTCODE_TIMESYNC:
      HandleTimeSyncEvent(ev->u.timesync.frames_ahead, ev->u.timesync.timeSyncPeriodInFrames);
      break;
    case GGPOEventCode::GGPO_EVENTCODE_DESYNC:
      // Never destroy GGPO from within one of its callbacks.
      if (!s_mismatch.Confirm(ev->u.desync.nFrameOfDesync))
        break;
      if (s_num_players >= 2 && !s_local_spectating && s_sync_timer.GetTimeSeconds() >= 10.0 && AllowRepair())
        s_resync_pending = true;
      if (!send_desync_notifications || s_resync_pending)
        break;

      // PS1App: rate-limit the OSD - a constant desync used to flood the screen
      if (CurrentFrame() - s_lastDesyncOsdFrame < 450)
        break;
      s_lastDesyncOsdFrame = CurrentFrame();

      OnNetplayMessage(fmt::format("اختلاف وضعیت بازی در فریم {}", ev->u.desync.nFrameOfDesync));
      break;
    default:
      Log_ErrorPrintf("Netplay Event Code: %d", static_cast<int>(ev->code));
      break;
  }

  return true;
}

//////////////////////////////////////////////////////////////////////////
// OSD
//////////////////////////////////////////////////////////////////////////

void Netplay::OnNetplayMessage(std::string message)
{
  Log_InfoPrintf("Netplay: %s", message.c_str());
  g_host_interface->AddOSDMessage(std::move(message), NETPLAY_MESSAGE_DURATION);
}

} // namespace Netplay
