package com.github.stenzek.duckstation;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Locates the game OBB, reads its metadata and extracts disc files.
 *
 * <p>Two formats are supported:</p>
 * <ul>
 *   <li><b>PS1OBB2</b> (new): a custom binary container. Metadata is encrypted
 *       with AES-256-GCM, each payload entry is encrypted with AES-256-CTR and
 *       authenticated with HMAC-SHA256. It is not a ZIP, so archive managers
 *       cannot list or extract it. The key is derived from the app package name
 *       and a random per-file salt, so an OBB is bound to one application.</li>
 *   <li><b>Legacy ZIP</b>: the old format with entry-level AES-CBC. It is kept
 *       only so installed games and already-downloaded OBBs keep working.</li>
 * </ul>
 */
public class ObbData {
    private static final byte[] MAGIC = new byte[]{'P', 'S', '1', 'O', 'B', 'B', '2', '\n'};
    private static final int HEADER_SIZE = 48;
    private static final int META_AREA_SIZE = 16 * 1024;
    private static final int GCM_TAG_SIZE = 16;
    private static final int ENTRY_MAC_SIZE = 32;
    private static final int ENTRY_IV_SIZE = 16;
    private static final int PAYLOAD_START = HEADER_SIZE + META_AREA_SIZE;

    // Same split secret as panel/obb.js. This is obfuscation, not DRM: if the
    // app can decrypt an OBB, a determined reverse-engineer can too. It does
    // stop generic archive tools and casual extraction completely.
    private static final String[] OBB_KEY_PARTS = {
            "2805aa71b3d8aaf9",
            "87e3595f21e662cb",
            "bc49b29a99a89008",
            "ed9b55cc776baa97",
    };

    public static class Entry {
        public final String name;
        public final long offset;
        public final long size;
        public final byte[] iv;
        public final byte[] mac;

        Entry(String name, long offset, long size, byte[] iv, byte[] mac) {
            this.name = name;
            this.offset = offset;
            this.size = size;
            this.iv = iv;
            this.mac = mac;
        }
    }

    public static class Meta {
        public final String gameName;
        public final String bin;
        public final String cue;
        public final String sbi;
        public final boolean encrypted;
        public final Map<String, Entry> entries;
        final long payloadStart;
        final byte[] encKey;
        final byte[] macKey;

        Meta(String gameName, String bin, String cue, String sbi, boolean encrypted,
             Map<String, Entry> entries, long payloadStart, byte[] encKey, byte[] macKey) {
            this.gameName = gameName;
            this.bin = bin;
            this.cue = cue;
            this.sbi = sbi;
            this.encrypted = encrypted;
            this.entries = entries;
            this.payloadStart = payloadStart;
            this.encKey = encKey;
            this.macKey = macKey;
        }
    }

    public static class Extracted {
        public final File bin;
        public final File cue;

        Extracted(File bin, File cue) {
            this.bin = bin;
            this.cue = cue;
        }
    }

    public static String expectedName(String packageName, int versionCode) {
        return "main." + versionCode + "." + packageName + ".obb";
    }

    public static File findObb(Context context) {
        File dir = context.getObbDir();
        if (dir == null)
            return null;
        String packageName = context.getPackageName();
        int versionCode;
        try {
            versionCode = context.getPackageManager().getPackageInfo(packageName, 0).versionCode;
        } catch (Exception e) {
            versionCode = 1;
        }
        String prefix = "main." + versionCode + ".";
        String suffix = "." + packageName + ".obb";
        File exact = new File(dir, expectedName(packageName, versionCode));
        if (exact.isFile())
            return exact;
        File[] files = dir.listFiles();
        if (files == null)
            return null;
        // شمارهٔ نسخهٔ APK ممکن است با هر بروزرسانی بالا برود، اما فایل دیتا
        // همان فایل قبلی می‌ماند. پس اگر فایل دقیق نبود، هر OBB هم‌نام همین
        // پکیج پذیرفته می‌شود تا کاربر مجبور به دانلود دوباره نشود.
        File best = null;
        for (File file : files) {
            if (!file.isFile() || !file.getName().endsWith(suffix))
                continue;
            if (file.getName().startsWith(prefix))
                return file;
            if (best == null || file.length() > best.length())
                best = file;
        }
        return best;
    }

    public static Meta readMeta(File obb) throws Exception {
        String packageName = packageFromObbName(obb.getName());
        if (packageName == null && isV2(obb))
            throw new Exception("نام فایل OBB برای رمزگشایی معتبر نیست");
        return readMeta(obb, packageName);
    }

    public static Meta readMeta(File obb, String packageName) throws Exception {
        if (isV2(obb))
            return readMetaV2(obb, packageName);
        return readMetaLegacy(obb);
    }

    private static Meta readMetaLegacy(File obb) throws Exception {
        ZipFile zip = new ZipFile(obb);
        try {
            ZipEntry entry = zip.getEntry("meta.json");
            if (entry == null)
                throw new Exception("meta.json not found in OBB");
            InputStream stream = zip.getInputStream(entry);
            String text;
            try {
                byte[] bytes = new byte[(int) entry.getSize()];
                int read = 0;
                while (read < bytes.length) {
                    int count = stream.read(bytes, read, bytes.length - read);
                    if (count < 0)
                        break;
                    read += count;
                }
                text = new String(bytes, 0, read, "UTF-8");
            } finally {
                stream.close();
            }
            JSONObject json = new JSONObject(text);
            return new Meta(
                    json.optString("gameName", "PS1 Game"),
                    json.getString("bin"),
                    json.getString("cue"),
                    sidecar(json, zip.getEntry(sbiName(json.getString("cue"))) != null),
                    json.optBoolean("encrypted", false),
                    null, -1L, null, null);
        } finally {
            zip.close();
        }
    }

    private static Meta readMetaV2(File obb, String packageName) throws Exception {
        RandomAccessFile raf = new RandomAccessFile(obb, "r");
        try {
            byte[] header = new byte[HEADER_SIZE];
            raf.readFully(header);
            if (!startsWithMagic(header))
                throw new Exception("فایل OBB رمزنگاری‌شده نیست");
            int version = readIntLE(header, 8);
            int headerSize = readIntLE(header, 12);
            if (version != 2 || headerSize != HEADER_SIZE)
                throw new Exception("نسخهٔ OBB پشتیبانی نمی‌شود");
            byte[] salt = Arrays.copyOfRange(header, 16, 32);
            byte[] metaIv = Arrays.copyOfRange(header, 32, 44);
            int metaLen = readIntLE(header, 44);
            if (metaLen <= 0 || metaLen > META_AREA_SIZE - GCM_TAG_SIZE)
                throw new Exception("طول متادیتای OBB معتبر نیست");

            byte[] ciphertext = new byte[metaLen];
            raf.seek(HEADER_SIZE);
            raf.readFully(ciphertext);
            byte[] tag = new byte[GCM_TAG_SIZE];
            raf.seek(HEADER_SIZE + META_AREA_SIZE - GCM_TAG_SIZE);
            raf.readFully(tag);

            byte[][] keys = deriveKeys(salt, packageName);
            byte[] combined = new byte[metaLen + GCM_TAG_SIZE];
            System.arraycopy(ciphertext, 0, combined, 0, metaLen);
            System.arraycopy(tag, 0, combined, metaLen, GCM_TAG_SIZE);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(keys[0], "AES"),
                    new GCMParameterSpec(128, metaIv));
            cipher.updateAAD(header);
            byte[] plain = cipher.doFinal(combined);
            JSONObject json = new JSONObject(new String(plain, "UTF-8"));

            JSONArray array = json.optJSONArray("entries");
            if (array == null)
                throw new Exception("لیست فایل‌های OBB خالی است");
            Map<String, Entry> entries = new HashMap<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                String name = item.getString("name");
                long offset = item.getLong("offset");
                long size = item.getLong("size");
                byte[] iv = Base64.decode(item.getString("iv"), Base64.NO_WRAP);
                byte[] mac = Base64.decode(item.getString("mac"), Base64.NO_WRAP);
                if (iv.length != ENTRY_IV_SIZE || mac.length != ENTRY_MAC_SIZE)
                    throw new Exception("اطلاعات رمزنگاری OBB معتبر نیست");
                entries.put(name, new Entry(name, offset, size, iv, mac));
            }
            return new Meta(
                    json.optString("gameName", "PS1 Game"),
                    json.getString("bin"),
                    json.getString("cue"),
                    sidecar(json, entries.containsKey(sbiName(json.getString("cue")))),
                    true, entries, PAYLOAD_START, keys[0], keys[1]);
        } finally {
            raf.close();
        }
    }

    // The native CUE reader looks up a lowercase .sbi next to the boot path.
    private static String sbiName(String cue) {
        int dot = cue.lastIndexOf('.');
        return (dot < 0 ? cue : cue.substring(0, dot)) + ".sbi";
    }

    private static String sidecar(JSONObject json, boolean present) throws Exception {
        String expected = sbiName(json.getString("cue"));
        if (!json.isNull("sbi") && (!present || !expected.equals(json.getString("sbi"))))
            throw new Exception("فایل SBI در بستهٔ بازی ناقص است یا با نام CUE همخوانی ندارد.");
        return present ? expected : null;
    }

    private static File discFile(File target, String name) {
        return new File(target, new File(name).getName());
    }

    private static boolean readyEntry(File target, Meta meta, String name) {
        File file = discFile(target, name);
        if (!file.isFile() || file.length() == 0) return false;
        if (meta.entries == null) return true;
        Entry entry = meta.entries.get(name);
        return entry != null && file.length() == entry.size &&
                markerMatches(new File(target, file.getName() + ".ps1done"), entry, file.length());
    }

    /** Ignore old CUEs and partial extractions when data is replaced or upgraded. */
    public static File readyCue(File target, Meta meta) {
        if (meta == null || !readyEntry(target, meta, meta.bin) || !readyEntry(target, meta, meta.cue))
            return null;
        if (meta.sbi != null ? !readyEntry(target, meta, meta.sbi)
                : discFile(target, sbiName(meta.cue)).exists())
            return null;
        return discFile(target, meta.cue);
    }

    private static void clearOldSidecar(File target, Meta meta) throws Exception {
        if (meta.sbi != null) return;
        File old = discFile(target, sbiName(meta.cue));
        if (old.exists() && !old.delete()) throw new Exception("حذف فایل SBI قبلی ممکن نشد.");
        new File(target, old.getName() + ".ps1done").delete();
    }

    /** Progress callback for extraction. Runs on the extracting thread. */
    public interface Progress {
        /** @return false to abort the current extraction. */
        boolean onProgress(long copied, long total);
    }

    public static Extracted extract(File obb, File target) throws Exception {
        return extract(obb, target, null, packageFromObbName(obb.getName()));
    }

    public static Extracted extract(File obb, File target, Progress progress) throws Exception {
        return extract(obb, target, progress, packageFromObbName(obb.getName()));
    }

    public static Extracted extract(File obb, File target, Progress progress, String packageName) throws Exception {
        Meta meta = readMeta(obb, packageName);
        if (!target.exists())
            target.mkdirs();
        if (meta.entries != null)
            return extractV2(obb, target, meta, progress);
        return extractLegacy(obb, target, meta, progress);
    }

    private static Extracted extractV2(File obb, File target, Meta meta, Progress progress) throws Exception {
        long total = entrySize(meta, meta.bin) + entrySize(meta, meta.cue) + entrySize(meta, meta.sbi);
        long[] copied = new long[]{0L};
        File bin = copyEntryV2(obb, target, meta, meta.bin, progress, total, copied);
        File cue = copyEntryV2(obb, target, meta, meta.cue, progress, total, copied);
        if (meta.sbi != null && copyEntryV2(obb, target, meta, meta.sbi, progress, total, copied) == null)
            throw new Exception("فایل SBI در بستهٔ بازی پیدا نشد.");
        if (bin == null)
            throw new Exception("BIN file not found in OBB: " + meta.bin);
        if (cue == null)
            throw new Exception("CUE file not found in OBB: " + meta.cue);
        clearOldSidecar(target, meta);
        return new Extracted(bin, cue);
    }

    private static long entrySize(Meta meta, String name) {
        Entry entry = name == null ? null : meta.entries.get(name);
        return entry == null ? 0L : entry.size;
    }

    private static File copyEntryV2(File obb, File target, Meta meta, String name,
                                    Progress progress, long total, long[] copied) throws Exception {
        Entry entry = name == null ? null : meta.entries.get(name);
        if (entry == null)
            return null;
        File out = discFile(target, name);
        File marker = new File(target, out.getName() + ".ps1done");
        if (out.isFile() && markerMatches(marker, entry, out.length())) {
            copied[0] += entry.size;
            if (progress != null && !progress.onProgress(copied[0], total))
                throw new Exception("cancelled");
            return out;
        }

        RandomAccessFile input = new RandomAccessFile(obb, "r");
        FileOutputStream output = new FileOutputStream(out);
        boolean ok = false;
        try {
            input.seek(meta.payloadStart + entry.offset);
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(meta.encKey, "AES"),
                    new IvParameterSpec(entry.iv));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(meta.macKey, "HmacSHA256"));
            mac.update(entryAad(name));

            byte[] buffer = new byte[128 * 1024];
            long remaining = entry.size;
            while (remaining > 0L) {
                int want = (int) Math.min(buffer.length, remaining);
                int read = input.read(buffer, 0, want);
                if (read <= 0)
                    throw new Exception("فایل OBB ناقص است");
                mac.update(buffer, 0, read);
                byte[] plain = cipher.update(buffer, 0, read);
                if (plain != null && plain.length > 0)
                    output.write(plain);
                remaining -= read;
                copied[0] += read;
                if (progress != null && !progress.onProgress(copied[0], total))
                    throw new Exception("cancelled");
            }
            byte[] tail = cipher.doFinal();
            if (tail != null && tail.length > 0)
                output.write(tail);
            byte[] actualMac = mac.doFinal();
            if (!MessageDigest.isEqual(actualMac, entry.mac))
                throw new Exception("صحت داده‌های OBB تأیید نشد");
            output.getFD().sync();
            ok = true;
        } finally {
            output.close();
            input.close();
            if (!ok)
                out.delete();
        }
        writeMarkerV2(marker, entry, out.length());
        return out;
    }

    private static Extracted extractLegacy(File obb, File target, Meta meta, Progress progress) throws Exception {
        ZipFile zip = new ZipFile(obb);
        try {
            ZipEntry binEntry = zip.getEntry(meta.bin);
            ZipEntry cueEntry = zip.getEntry(meta.cue);
            ZipEntry sbiEntry = meta.sbi == null ? null : zip.getEntry(meta.sbi);
            long total = (binEntry != null ? Math.max(0L, binEntry.getSize()) : 0L)
                    + (cueEntry != null ? Math.max(0L, cueEntry.getSize()) : 0L)
                    + (sbiEntry != null ? Math.max(0L, sbiEntry.getSize()) : 0L);
            long[] copied = new long[]{0L};
            File bin = copyEntryLegacy(zip, meta.bin, target, meta.encrypted, progress, total, copied);
            File cue = copyEntryLegacy(zip, meta.cue, target, meta.encrypted, progress, total, copied);
            if (bin == null)
                throw new Exception("BIN file not found in OBB: " + meta.bin);
            if (cue == null)
                throw new Exception("CUE file not found in OBB: " + meta.cue);
            if (meta.sbi != null && copyEntryLegacy(zip, meta.sbi, target, meta.encrypted, progress, total, copied) == null)
                throw new Exception("فایل SBI در بستهٔ بازی پیدا نشد.");
            clearOldSidecar(target, meta);
            return new Extracted(bin, cue);
        } finally {
            zip.close();
        }
    }

    private static final String LEGACY_OBB_SECRET = "PS1-APP-OBB-KEY-2026-SECURE";

    private static byte[] deriveLegacyKey() throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return md.digest(LEGACY_OBB_SECRET.getBytes("UTF-8"));
    }

    private static File copyEntryLegacy(ZipFile zip, String name, File target, boolean encrypted,
                                        Progress progress, long total, long[] copied) throws Exception {
        if (name == null || name.trim().isEmpty())
            return null;
        ZipEntry entry = zip.getEntry(name);
        if (entry == null)
            return null;
        File out = discFile(target, name);
        File marker = new File(target, out.getName() + ".ps1done");
        // A previous run may have been killed after this entry was fully written.
        // The marker records the source entry checksum so the next launch can skip
        // decrypting the same multi-hundred-megabyte file again.
        if (out.isFile() && markerMatchesLegacy(marker, entry, out.length())) {
            copied[0] += Math.max(0L, entry.getSize());
            if (progress != null && !progress.onProgress(copied[0], total))
                throw new Exception("cancelled");
            return out;
        }

        InputStream input = zip.getInputStream(entry);
        FileOutputStream output = new FileOutputStream(out);
        boolean ok = false;
        try {
            if (encrypted) {
                byte[] iv = new byte[16];
                int ivRead = 0;
                while (ivRead < iv.length) {
                    int r = input.read(iv, ivRead, iv.length - ivRead);
                    if (r < 0) throw new Exception("IV ناقص در فایل رمزگذاری شده");
                    ivRead += r;
                }
                Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(deriveLegacyKey(), "AES"), new IvParameterSpec(iv));
                CipherInputStream cis = new CipherInputStream(input, cipher);
                byte[] buffer = new byte[128 * 1024];
                int read;
                while ((read = cis.read(buffer)) > 0) {
                    output.write(buffer, 0, read);
                    copied[0] += read;
                    if (progress != null && !progress.onProgress(copied[0], total))
                        throw new Exception("cancelled");
                }
                cis.close();
            } else {
                byte[] buffer = new byte[128 * 1024];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    output.write(buffer, 0, read);
                    copied[0] += read;
                    if (progress != null && !progress.onProgress(copied[0], total))
                        throw new Exception("cancelled");
                }
            }
            output.getFD().sync();
            ok = true;
        } finally {
            output.close();
            input.close();
            if (!ok)
                out.delete();
        }
        writeMarkerLegacy(marker, entry, out.length());
        return out;
    }

    private static boolean isV2(File obb) {
        try {
            FileInputStream input = new FileInputStream(obb);
            try {
                byte[] prefix = new byte[MAGIC.length];
                int read = 0;
                while (read < prefix.length) {
                    int count = input.read(prefix, read, prefix.length - read);
                    if (count < 0)
                        break;
                    read += count;
                }
                return read == prefix.length && startsWithMagic(prefix);
            } finally {
                input.close();
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean startsWithMagic(byte[] bytes) {
        if (bytes.length < MAGIC.length)
            return false;
        for (int i = 0; i < MAGIC.length; i++) {
            if (bytes[i] != MAGIC[i])
                return false;
        }
        return true;
    }

    private static int readIntLE(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF)
                | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16)
                | ((bytes[offset + 3] & 0xFF) << 24);
    }

    private static String packageFromObbName(String name) {
        if (name == null || !name.endsWith(".obb"))
            return null;
        String base = name.substring(0, name.length() - 4);
        int first = base.indexOf('.');
        if (first < 0)
            return null;
        int second = base.indexOf('.', first + 1);
        if (second < 0)
            return null;
        return base.substring(second + 1);
    }

    private static byte[] masterSecret() throws Exception {
        StringBuilder builder = new StringBuilder();
        for (String part : OBB_KEY_PARTS)
            builder.append(part);
        return builder.toString().getBytes("UTF-8");
    }

    private static byte[][] deriveKeys(byte[] salt, String packageName) throws Exception {
        if (packageName == null || packageName.trim().isEmpty())
            throw new Exception("نام پکیج برای رمزگشایی OBB لازم است");
        byte[] master = masterSecret();
        byte[] encKey = hkdf(master, salt, ("PS1OBB2|enc|" + packageName).getBytes("UTF-8"));
        byte[] macKey = hkdf(master, salt, ("PS1OBB2|mac|" + packageName).getBytes("UTF-8"));
        return new byte[][]{encKey, macKey};
    }

    /** RFC 5869 HKDF-SHA256 (extract + expand) with a 32-byte output. */
    private static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        byte[] actualSalt = (salt == null || salt.length == 0) ? new byte[32] : salt;
        mac.init(new SecretKeySpec(actualSalt, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);

        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        byte[] output = new byte[32];
        byte[] previous = new byte[0];
        int position = 0;
        int counter = 1;
        while (position < output.length) {
            mac.reset();
            mac.update(previous);
            mac.update(info);
            mac.update((byte) counter);
            previous = mac.doFinal();
            int count = Math.min(previous.length, output.length - position);
            System.arraycopy(previous, 0, output, position, count);
            position += count;
            counter++;
        }
        return output;
    }

    private static byte[] entryAad(String name) throws Exception {
        return ("PS1OBB2|entry|" + name).getBytes("UTF-8");
    }

    private static boolean markerMatches(File marker, Entry entry, long outLength) {
        if (!marker.isFile())
            return false;
        try {
            String expected = Base64.encodeToString(entry.mac, Base64.NO_WRAP)
                    + ":" + entry.size + ":" + outLength;
            return expected.equals(readAll(marker).trim());
        } catch (Exception e) {
            return false;
        }
    }

    private static void writeMarkerV2(File marker, Entry entry, long outLength) {
        try {
            FileOutputStream output = new FileOutputStream(marker);
            try {
                String value = Base64.encodeToString(entry.mac, Base64.NO_WRAP)
                        + ":" + entry.size + ":" + outLength;
                output.write(value.getBytes("UTF-8"));
                output.getFD().sync();
            } finally {
                output.close();
            }
        } catch (Exception ignored) {
            // The marker is only an optimisation; a missing marker just means one
            // extra extraction pass.
        }
    }

    private static boolean markerMatchesLegacy(File marker, ZipEntry entry, long outLength) {
        if (!marker.isFile())
            return false;
        try {
            String text = readAll(marker);
            String expected = entry.getCrc() + ":" + entry.getSize() + ":" + outLength;
            return expected.equals(text);
        } catch (Exception e) {
            return false;
        }
    }

    private static void writeMarkerLegacy(File marker, ZipEntry entry, long outLength) {
        try {
            FileOutputStream output = new FileOutputStream(marker);
            try {
                output.write((entry.getCrc() + ":" + entry.getSize() + ":" + outLength).getBytes("UTF-8"));
                output.getFD().sync();
            } finally {
                output.close();
            }
        } catch (Exception ignored) {
            // The marker is only an optimisation; a missing marker just means one
            // extra extraction pass.
        }
    }

    private static String readAll(File file) throws Exception {
        InputStream input = new FileInputStream(file);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) > 0)
                bytes.write(buffer, 0, read);
            return new String(bytes.toByteArray(), "UTF-8");
        } finally {
            input.close();
        }
    }
}
