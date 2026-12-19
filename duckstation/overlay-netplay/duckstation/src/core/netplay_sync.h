#pragma once
#include <vector>
#include <cstdint>
#include <zlib.h>

namespace NetplaySync
{
// A shorter payload than the declared state size denotes a zlib stream.
// Equal lengths retain the legacy raw format.
inline std::vector<uint8_t> Pack(const uint8_t* src, uint32_t size)
{
  uLongf len = compressBound(size);
  std::vector<uint8_t> out(len);
  if (compress2(out.data(), &len, src, size, Z_BEST_SPEED) != Z_OK || len >= size)
    return {};
  out.resize(len);
  return out;
}

inline const uint8_t* Decode(const uint8_t* src, size_t bytes, uint32_t size, uint32_t limit,
                             std::vector<uint8_t>& storage)
{
  if (!bytes || bytes > size || size > limit)
    return nullptr;
  if (bytes == size)
    return src;
  storage.resize(size);
  uLongf len = size;
  if (uncompress(storage.data(), &len, src, bytes) != Z_OK || len != size)
    return nullptr;
  return storage.data();
}
}
