// SPDX-FileCopyrightText: 2023 Connor McLaughlin <stenzek@gmail.com> and contributors.
// SPDX-License-Identifier: (GPL-3.0 OR CC-BY-NC-ND-4.0)
//
// PS1App netplay: ported from stenzek/duckstation PR #3000, adapted to this
// 2021-era DuckStation base (no translation macros, fork settings struct).

#pragma once

#include "bios.h"
#include "types.h"

namespace Netplay {

enum class SessionState
{
  Inactive,
  Initializing,
  Connecting,
  Resetting,
  Running,
  ClosingSession,
};

enum class ControlMessage : u32
{
  // host->player
  ConnectResponse,
  JoinResponse,
  PreReset,
  Reset,
  ResumeSession,
  PlayerJoined,
  DropPlayer,
  CloseSession,

  // player->host
  JoinRequest,
  ResetComplete,
  ResetRequest,

  // bi-directional
  SetNickname,
  ChatMessage,
  Performance,
};

enum class DropPlayerReason : u32
{
  ConnectTimeout,
  DisconnectedFromHost,
};

#pragma pack(push, 1)
struct ControlMessageHeader
{
  ControlMessage type;
  u32 size;
};

struct ConnectResponseMessage
{
  ControlMessageHeader header;

  s32 num_players;
  s32 max_players;
  u64 game_hash;
  u32 game_serial_length;
  u32 game_title_length;
  BIOS::Hash bios_hash;

  // Determinism-relevant settings from the host. Both peers run the same APK,
  // so a packed struct is used instead of a settings dump.
  struct
  {
    ConsoleRegion console_region;
    CPUExecutionMode cpu_execution_mode;
    u32 cpu_overclock_numerator;
    u32 cpu_overclock_denominator;
    bool cpu_overclock_enable;
    bool cpu_recompiler_memory_exceptions;
    bool cpu_recompiler_icache;
    bool gpu_disable_interlacing;
    bool gpu_force_ntsc_timings;
    bool gpu_widescreen_hack;
    bool gpu_pgxp_enable;
    bool gpu_pgxp_culling;
    bool gpu_pgxp_cpu;
    bool gpu_pgxp_preserve_proj_fp;
    bool cdrom_region_check;
    bool disable_all_enhancements;
    bool enable_8mb_ram;
    DisplayAspectRatio display_aspect_ratio;
    u16 display_aspect_ratio_custom_numerator;
    u16 display_aspect_ratio_custom_denominator;
    MultitapMode multitap_mode;
    TickCount dma_max_slice_ticks;
    TickCount dma_halt_ticks;
    u32 gpu_fifo_size;
    TickCount gpu_max_run_ahead;
  } settings;

  // <char> * game_serial_length + game_title_length follows

  bool Validate() const
  {
    return (static_cast<unsigned>(settings.console_region) < static_cast<unsigned>(ConsoleRegion::Count) &&
            static_cast<unsigned>(settings.cpu_execution_mode) < static_cast<unsigned>(CPUExecutionMode::Count) &&
            static_cast<unsigned>(settings.display_aspect_ratio) < static_cast<unsigned>(DisplayAspectRatio::Count) &&
            static_cast<unsigned>(settings.multitap_mode) < static_cast<unsigned>(MultitapMode::Count));
  }

  std::string_view GetGameSerial() const
  {
    return std::string_view(reinterpret_cast<const char*>(this) + sizeof(ConnectResponseMessage), game_serial_length);
  }

  std::string_view GetGameTitle() const
  {
    return std::string_view(reinterpret_cast<const char*>(this) + sizeof(ConnectResponseMessage) + game_serial_length,
                            game_title_length);
  }

  static ControlMessage MessageType() { return ControlMessage::ConnectResponse; }
};

struct JoinRequestMessage
{
  enum class Mode
  {
    Player,
    Spectator,
    PlayerZlib, // Legacy hosts treat non-spectator modes as players.
  };

  ControlMessageHeader header;

  Mode mode;
  s32 requested_player_id;
  char nickname[MAX_NICKNAME_LENGTH];
  char session_password[MAX_SESSION_PASSWORD_LENGTH];

  std::string_view GetNickname() const
  {
    const size_t len = strnlen(nickname, std::size(nickname));
    return std::string_view(nickname, len);
  }

  std::string_view GetSessionPassword() const
  {
    const size_t len = strnlen(session_password, std::size(session_password));
    return std::string_view(session_password, len);
  }

  static ControlMessage MessageType() { return ControlMessage::JoinRequest; }
};

struct JoinResponseMessage
{
  enum class Result : u32
  {
    Success = 0,
    ServerFull,
    PlayerIDInUse,
    SessionClosed,
    InvalidPassword,
  };

  ControlMessageHeader header;

  Result result;
  s32 player_id;

  static ControlMessage MessageType() { return ControlMessage::JoinResponse; }
};

struct PreResetMessage
{
  ControlMessageHeader header;

  static ControlMessage MessageType() { return ControlMessage::PreReset; }
};

struct ResetMessage
{
  struct PlayerAddress
  {
    u32 host;
    u16 port;
    s16 controller_port; // -1 if not present
    char nickname[MAX_NICKNAME_LENGTH];

    std::string_view GetNickname() const
    {
      const size_t len = strnlen(nickname, std::size(nickname));
      return std::string_view(nickname, len);
    }
  };

  ControlMessageHeader header;
  u32 cookie;
  s32 num_players;
  PlayerAddress players[MAX_PLAYERS];
  u32 state_data_size;
  // Uncompressed length. PlayerZlib may receive a shorter compressed payload.

  static ControlMessage MessageType() { return ControlMessage::Reset; }
};

struct ResetCompleteMessage
{
  ControlMessageHeader header;

  u32 cookie;

  static ControlMessage MessageType() { return ControlMessage::ResetComplete; }
};

struct ResumeSessionMessage
{
  ControlMessageHeader header;

  static ControlMessage MessageType() { return ControlMessage::ResumeSession; }
};

struct PlayerJoinedMessage
{
  ControlMessageHeader header;
  s32 player_id;

  static ControlMessage MessageType() { return ControlMessage::PlayerJoined; }
};

struct DropPlayerMessage
{
  ControlMessageHeader header;
  DropPlayerReason reason;
  s32 player_id;

  static ControlMessage MessageType() { return ControlMessage::DropPlayer; }
};

struct ResetRequestMessage
{
  enum class Reason : u32
  {
    ConnectionLost,
  };

  ControlMessageHeader header;
  Reason reason;
  s32 causing_player_id;

  const char* ReasonToString() const
  {
    switch (reason)
    {
      case Reason::ConnectionLost:
        return "Connection lost to a player";
      default:
        return "Unknown";
    }
  }

  static ControlMessage MessageType() { return ControlMessage::ResetRequest; }
};

struct CloseSessionMessage
{
  enum class Reason : u32
  {
    HostRequest,
    HostShutdown,
  };

  ControlMessageHeader header;
  Reason reason;

  std::string_view ReasonToString() const
  {
    switch (reason)
    {
      case Reason::HostRequest:
        return "Session closed due to host request.";

      case Reason::HostShutdown:
        return "Session closed due to host shutdown.";

      default:
        return "Unknown";
    }
  }

  static ControlMessage MessageType() { return ControlMessage::CloseSession; }
};

struct SetNicknameMessage
{
  ControlMessageHeader header;

  static ControlMessage MessageType() { return ControlMessage::SetNickname; }
};

struct ChatMessage
{
  ControlMessageHeader header;

  std::string_view GetMessage() const
  {
    return (header.size > sizeof(ChatMessage)) ?
             std::string_view(reinterpret_cast<const char*>(this) + sizeof(ChatMessage),
                              header.size - sizeof(ChatMessage)) :
             std::string_view();
  }

  static ControlMessage MessageType() { return ControlMessage::ChatMessage; }
};
struct PerformanceMessage
{
  ControlMessageHeader header;
  u32 mode;
  static ControlMessage MessageType() { return ControlMessage::Performance; }
};
#pragma pack(pop)

} // namespace Netplay
