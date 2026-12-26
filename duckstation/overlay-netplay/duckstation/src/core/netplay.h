// SPDX-FileCopyrightText: 2023 Connor McLaughlin <stenzek@gmail.com> and contributors.
// SPDX-License-Identifier: (GPL-3.0 OR CC-BY-NC-ND-4.0)
//
// PS1App netplay: ported from stenzek/duckstation PR #3000, adapted to this
// 2021-era DuckStation base. The Android frontend drives the session through
// RunFrame()/Throttle() from its emulation thread loop instead of a dedicated
// execute loop.

#pragma once

#include "types.h"

#include <string>
#include <string_view>

namespace Netplay {
void ConfigurePads(int port,int count,const std::string& key,int mode=0);
int PerformanceMode();
void ChooseMode(int port,int mode);
bool WaitingForInput();
void SetSharedPad(int port, bool single, bool guest);
void OnlineSlot(int port, const std::string& path, bool save);

enum : s32
{
  // Maximum number of emulated controllers.
  MAX_PLAYERS = 4,

  // Maximum number of spectators allowed to watch the session.
  MAX_SPECTATORS = 4,

  // Maximum netplay prediction frames
  MAX_ROLLBACK_FRAMES = 8,

  // Maximum length of a nickname
  MAX_NICKNAME_LENGTH = 128,

  // Maximum name of password for session
  MAX_SESSION_PASSWORD_LENGTH = 128,
};

enum : u8
{
  ENET_CHANNEL_CONTROL = 0,
  ENET_CHANNEL_GGPO = 1,

  NUM_ENET_CHANNELS,
};

// Starts hosting on the given local port. Requires a booted system.
bool CreateSession(std::string nickname, s32 port, s32 max_players, std::string password, int inputdelay);

// Connects to the host at hostname:port. Requires the same game to be booted
// locally; it will be replaced by the host's state during the reset handshake.
// Pass spectator=true to join as a spectator (watch-only, no input).
bool JoinSession(std::string nickname, const std::string& hostname, s32 port, std::string password,
                 int inputdelay, bool spectator = false);

// Online play: tells the core to announce this device's endpoint to the UDP
// relay (netlobby) from the real ENet socket, so the relay learns our NAT
// mapping before the first guest datagram arrives. Host side only.
// May be called from Android's lobby thread. Consumed on the emulation thread.
bool LiveHost();
int OnlineStats();
int OnlineProgress();
void OnlineOptions(bool paused, const std::string& key);
void LobbyLink(int port, int event);
void UpdateRoomRole(int relay_port, bool owner, bool other_player);
void SetRelayTarget(const std::string& addr, u16 port);

// True while a session is active (connecting/resetting/running).
bool IsActive();

// True while the session is being torn down.
bool IsClosing();

// SessionState from netplay_packets.h, as an int for the frontend.
int GetSessionState();
bool IsPlayingFrames();

// Number of players currently connected.
s32 GetConnectedPlayerCount();

/// Frees up resources associated with the current netplay session.
/// Should only be called by System::Shutdown().
void SystemDestroyed();

/// Per-frame session update. Called from the frontend emulation loop whenever
/// IsActive() or IsClosing() is true. Handles connecting/resetting/running
/// states and runs one emulated frame when running.
void RunFrame();

/// Frame pacing for netplay. Called from the frontend emulation loop in place
/// of the usual throttle whenever the session is running.
void Throttle();

/// Collects the local player's input for the next frame (slot 0 only for now).
void CollectInput(u32 slot, u32 bind, float value);

void SendChatMessage(const std::string_view& msg);

/// Requests a session close from the frontend (menu). Safe to call from any
/// thread; the teardown happens on the emulation thread.
void RequestCloseFromUI();

s32 GetPing();
u32 GetMaxPrediction();
std::string_view GetHostCode();

/// Updates the throttle period, call when target emulation speed changes.
void UpdateThrottlePeriod();

void ToggleDesyncNotifications();

} // namespace Netplay
