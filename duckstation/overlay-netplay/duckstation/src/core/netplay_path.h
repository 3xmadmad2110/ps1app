#pragma once
// Policy shared by both peers. All times are milliseconds; timestamps wrap.
namespace NetplayPath {
inline bool Select(unsigned now, unsigned directReply, unsigned relayReply, int directMs, int relayMs,
                   bool active, bool running, int& wins)
{
  const bool fresh = directReply && now - directReply < 900;
  const bool comparable = fresh && directMs >= 0 && relayMs >= 0 && now - relayReply < 1500;
  if (comparable && directMs + 8 < relayMs)
  {
    if (wins < 4)
      ++wins;
  }
  else
    wins = 0;
  return running && comparable && (wins >= 3 || (active && directMs <= relayMs + 5));
}
inline void Difference(unsigned char* data, unsigned size, const unsigned char* base, unsigned baseSize)
{
  const unsigned length = size < baseSize ? size : baseSize;
  for (unsigned i = 0; i < length; ++i)
    data[i] ^= base[i];
}
inline int Progress(unsigned total, unsigned left)
{
  if (!total || left > total)
    return 0;
  const int percent = int((total-left)*100ULL/total);
  return percent > 97 ? 97 : percent;
}
}
