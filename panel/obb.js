// panel/obb.js — PS1OBB2 encrypted container writer.
//
// The old OBB was a normal ZIP whose BIN/CUE entries were encrypted. Archive
// managers could still open it, list the entries and extract the (random)
// payload, which looked like a successful extraction. This container is not a
// ZIP at all: it has a fixed binary header, an encrypted metadata block and
// AES-256-CTR + HMAC-SHA256 encrypted payload entries. Only the app (which
// derives the same key from the app package name and the embedded salt) can
// read it.
import fs from 'node:fs';
import crypto from 'node:crypto';

export const OBB_MAGIC = Buffer.from('PS1OBB2\n', 'utf8');
export const OBB_VERSION = 2;
export const OBB_HEADER_SIZE = 48;
export const OBB_META_AREA_SIZE = 16 * 1024;
export const OBB_GCM_TAG_SIZE = 16;
export const OBB_ENTRY_MAC_SIZE = 32;
export const OBB_ENTRY_IV_SIZE = 16;
export const OBB_PAYLOAD_START = OBB_HEADER_SIZE + OBB_META_AREA_SIZE;

// Split into pieces so a simple `strings` pass does not reveal one long key.
// This is obfuscation, not a substitute for server-side DRM: anything the app
// can decrypt can be recovered by someone who reverse-engineers the app.
const OBB_KEY_PARTS = [
  '2805aa71b3d8aaf9',
  '87e3595f21e662cb',
  'bc49b29a99a89008',
  'ed9b55cc776baa97',
];

function masterSecret() {
  return Buffer.from(OBB_KEY_PARTS.join(''), 'utf8');
}

function hkdf(ikm, salt, info, length = 32) {
  return Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from(info, 'utf8'), length));
}

/**
 * Derive the per-container keys. The package name binds the file to one app:
 * the same OBB copied to another package (or decrypted by a generic tool)
 * derives a different key and fails authentication.
 */
export function deriveObbKeys(salt, packageName) {
  const master = masterSecret();
  return {
    encKey: hkdf(master, salt, 'PS1OBB2|enc|' + packageName),
    macKey: hkdf(master, salt, 'PS1OBB2|mac|' + packageName),
  };
}

export function entryAad(name) {
  return Buffer.from('PS1OBB2|entry|' + name, 'utf8');
}

function buildHeader(salt, metaIv, metaLen) {
  const header = Buffer.alloc(OBB_HEADER_SIZE);
  OBB_MAGIC.copy(header, 0);
  header.writeUInt32LE(OBB_VERSION, 8);
  header.writeUInt32LE(OBB_HEADER_SIZE, 12);
  salt.copy(header, 16);
  metaIv.copy(header, 32);
  header.writeUInt32LE(metaLen >>> 0, 44);
  return header;
}

/**
 * Create an encrypted PS1OBB2 file.
 *
 * @param {string} outputPath
 * @param {Array<{path: string, name: string}>} entries payload entries (bin, cue, ...)
 * @param {object} meta metadata written inside the encrypted block
 * @returns {Promise<{size: number, payloadStart: number}>}
 */
export async function createEncryptedObb(outputPath, entries, meta) {
  const packageName = String((meta && meta.packageName) || '').trim();
  if (!packageName) throw new Error('packageName برای رمزنگاری OBB لازم است');
  if (!Array.isArray(entries) || !entries.length) throw new Error('حداقل یک فایل برای OBB لازم است');

  const salt = crypto.randomBytes(16);
  const metaIv = crypto.randomBytes(12);
  const { encKey, macKey } = deriveObbKeys(salt, packageName);

  const fd = fs.openSync(outputPath, 'w');
  try {
    // Reserve the fixed header + encrypted-metadata area. The payload starts at
    // a constant offset so offsets stored in the metadata do not depend on the
    // final metadata length (no circular size calculation).
    fs.writeSync(fd, buildHeader(salt, metaIv, 0), 0, OBB_HEADER_SIZE, 0);
    fs.writeSync(fd, Buffer.alloc(OBB_META_AREA_SIZE), 0, OBB_META_AREA_SIZE, OBB_HEADER_SIZE);

    const entryMeta = [];
    let entryOffset = 0;

    for (const entry of entries) {
      const iv = crypto.randomBytes(OBB_ENTRY_IV_SIZE);
      const cipher = crypto.createCipheriv('aes-256-ctr', encKey, iv);
      const hmac = crypto.createHmac('sha256', macKey);
      hmac.update(entryAad(entry.name));

      let written = 0;
      const input = fs.createReadStream(entry.path, { highWaterMark: 1024 * 1024 });
      for await (const chunk of input) {
        const ciphertext = cipher.update(chunk);
        if (ciphertext.length) {
          fs.writeSync(fd, ciphertext, 0, ciphertext.length, OBB_PAYLOAD_START + entryOffset + written);
          hmac.update(ciphertext);
          written += ciphertext.length;
        }
      }
      const tail = cipher.final();
      if (tail.length) {
        fs.writeSync(fd, tail, 0, tail.length, OBB_PAYLOAD_START + entryOffset + written);
        hmac.update(tail);
        written += tail.length;
      }
      const mac = hmac.digest();
      fs.writeSync(fd, mac, 0, mac.length, OBB_PAYLOAD_START + entryOffset + written);

      entryMeta.push({
        name: entry.name,
        offset: entryOffset,
        size: written,
        iv: iv.toString('base64'),
        mac: mac.toString('base64'),
      });
      entryOffset += written + OBB_ENTRY_MAC_SIZE;
    }

    const fullMeta = {
      v: OBB_VERSION,
      container: 'PS1OBB2',
      encrypted: true,
      ...meta,
      entries: entryMeta,
    };
    const plain = Buffer.from(JSON.stringify(fullMeta), 'utf8');
    if (plain.length > OBB_META_AREA_SIZE - OBB_GCM_TAG_SIZE) {
      throw new Error('متادیتای OBB بیش از حد بزرگ است');
    }

    const header = buildHeader(salt, metaIv, plain.length);
    const gcm = crypto.createCipheriv('aes-256-gcm', encKey, metaIv);
    gcm.setAAD(header);
    const ciphertext = Buffer.concat([gcm.update(plain), gcm.final()]);
    const tag = gcm.getAuthTag();

    fs.writeSync(fd, header, 0, OBB_HEADER_SIZE, 0);
    fs.writeSync(fd, ciphertext, 0, ciphertext.length, OBB_HEADER_SIZE);
    // The tag sits at the end of the reserved metadata area, never adjacent to
    // an archive-manager-readable structure.
    fs.writeSync(fd, tag, 0, tag.length, OBB_HEADER_SIZE + OBB_META_AREA_SIZE - OBB_GCM_TAG_SIZE);
    fs.fsyncSync(fd);
  } finally {
    fs.closeSync(fd);
  }

  return { size: fs.statSync(outputPath).size, payloadStart: OBB_PAYLOAD_START };
}

/** Read and verify the encrypted metadata block of a PS1OBB2 file. */
export function readEncryptedObbMeta(file, packageName) {
  const fd = fs.openSync(file, 'r');
  try {
    const header = Buffer.alloc(OBB_HEADER_SIZE);
    fs.readSync(fd, header, 0, header.length, 0);
    if (!header.subarray(0, OBB_MAGIC.length).equals(OBB_MAGIC)) {
      throw new Error('این فایل PS1OBB2 نیست');
    }
    const version = header.readUInt32LE(8);
    const headerSize = header.readUInt32LE(12);
    if (version !== OBB_VERSION || headerSize !== OBB_HEADER_SIZE) {
      throw new Error('نسخهٔ OBB پشتیبانی نمی‌شود');
    }
    const salt = header.subarray(16, 32);
    const metaIv = header.subarray(32, 44);
    const metaLen = header.readUInt32LE(44);
    if (metaLen <= 0 || metaLen > OBB_META_AREA_SIZE - OBB_GCM_TAG_SIZE) {
      throw new Error('طول متادیتای OBB معتبر نیست');
    }
    const ciphertext = Buffer.alloc(metaLen);
    fs.readSync(fd, ciphertext, 0, metaLen, OBB_HEADER_SIZE);
    const tag = Buffer.alloc(OBB_GCM_TAG_SIZE);
    fs.readSync(fd, tag, 0, tag.length, OBB_HEADER_SIZE + OBB_META_AREA_SIZE - OBB_GCM_TAG_SIZE);

    const { encKey } = deriveObbKeys(Buffer.from(salt), packageName);
    const gcm = crypto.createDecipheriv('aes-256-gcm', encKey, Buffer.from(metaIv));
    gcm.setAAD(header);
    gcm.setAuthTag(tag);
    const plain = Buffer.concat([gcm.update(ciphertext), gcm.final()]);
    return JSON.parse(plain.toString('utf8'));
  } finally {
    fs.closeSync(fd);
  }
}
