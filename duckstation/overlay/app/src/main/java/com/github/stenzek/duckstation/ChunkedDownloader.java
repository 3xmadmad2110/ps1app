package com.github.stenzek.duckstation;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Resumable chunked OBB downloader.
 *
 * The manifest lists fixed-size parts. Each part is streamed into
 * {@code <obb>.chunks/chunk-XXX.part}; completed parts are appended to
 * {@code <obb>.part}. If the network drops, the app is killed or the user pauses,
 * both files stay on disk and the next run continues with an HTTP Range request
 * from the exact byte offset. Progress and speed are reported several times per
 * second based on real bytes written, not only at part boundaries.
 */
public class ChunkedDownloader implements DownloadTask {
    public interface Callback {
        void onFile(int index, int total, String name);

        void onProgress(int percent, long downloaded, long total, double speed);

        void onStatus(String message);

        void onSuccess(File obb);

        void onError(String message);
    }

    private static final String TAG = "PS1Chunked";
    private static final long REPORT_INTERVAL_MS = 300L;
    private static final int MAX_RETRIES = 6;

    private final Context context;
    private final String manifestUrl;
    private final File destination;

    private volatile Callback callback;
    private volatile Thread thread;
    private volatile boolean running;
    private volatile boolean paused;
    private volatile boolean cancelled;
    private volatile boolean deleteRequested;
    private volatile HttpURLConnection connection;

    private volatile long downloadedBytes;
    private volatile long totalBytes = -1L;
    private volatile double speed;
    private long sampleTime;
    private long sampleBytes;
    private long lastReportTime;

    public ChunkedDownloader(Context context, String manifestUrl, File destination, Callback callback) {
        this.context = context.getApplicationContext();
        this.manifestUrl = manifestUrl;
        this.destination = destination;
        this.callback = callback;
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public static boolean hasPartial(File destination) {
        return partialBytes(destination) > 0L || partialTotal(destination) > 0L;
    }

    /** Bytes already on disk for an interrupted download (assembled part + current chunk). */
    public static long partialBytes(File destination) {
        if (destination == null)
            return 0L;
        File parent = destination.getParentFile();
        if (parent == null)
            return 0L;
        long bytes = 0L;
        File part = new File(parent, destination.getName() + ".part");
        if (part.isFile())
            bytes += Math.max(0L, part.length());
        File chunks = new File(parent, destination.getName() + ".chunks");
        File[] children = chunks.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isFile())
                    bytes += Math.max(0L, child.length());
            }
        }
        return bytes;
    }

    /** Total size recorded in the manifest fingerprint, or -1 when unknown. */
    public static long partialTotal(File destination) {
        if (destination == null)
            return -1L;
        File parent = destination.getParentFile();
        if (parent == null)
            return -1L;
        File meta = new File(parent, destination.getName() + ".part.json");
        if (!meta.isFile())
            return -1L;
        try {
            String[] fields = readFile(meta).split("\\|");
            if (fields.length >= 2) {
                long total = Long.parseLong(fields[1].trim());
                return total > 0L ? total : -1L;
            }
        } catch (Exception ignored) {
        }
        return -1L;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isPaused() {
        return paused;
    }

    @Override
    public String key() {
        return "ps1_obb";
    }

    @Override
    public int percent() {
        long total = totalBytes;
        if (total <= 0L)
            return -1;
        return (int) Math.min(100L, downloadedBytes * 100L / total);
    }

    @Override
    public long downloaded() {
        return downloadedBytes;
    }

    @Override
    public long total() {
        return totalBytes;
    }

    @Override
    public double speed() {
        return paused ? 0.0 : speed;
    }

    public void start() {
        if (running)
            return;
        cancelled = false;
        paused = false;
        deleteRequested = false;
        speed = 0.0;
        totalBytes = -1L;
        downloadedBytes = 0L;
        running = true;
        thread = new Thread(this::run, "ps1-chunked-download");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void togglePause() {
        if (!running)
            return;
        if (paused) {
            paused = false;
        } else {
            paused = true;
            speed = 0.0;
            disconnect();
            publishStatus(context.getString(R.string.ps1_download_paused));
            publishProgress(true);
        }
    }

    @Override
    public void stop() {
        cancelled = true;
        paused = false;
        disconnect();
    }

    @Override
    public void cancel() {
        // Keep every partial artifact: cancel only stops the network phase, and
        // the next start must resume from the exact same byte offset instead of
        // downloading the game from zero again.
        cancelled = true;
        paused = false;
        disconnect();
    }

    /** Explicitly throws away the partial download (used only when its bytes are known to be invalid). */
    public void discard() {
        deleteRequested = true;
        cancelled = true;
        paused = false;
        disconnect();
        if (!running)
            cleanupArtifacts();
    }

    private File partFile() {
        return new File(destination.getParentFile(), destination.getName() + ".part");
    }

    private File metaFile() {
        return new File(destination.getParentFile(), destination.getName() + ".part.json");
    }

    private File partsDir() {
        return new File(destination.getParentFile(), destination.getName() + ".chunks");
    }

    private File chunkPartFile(File dir, int index) {
        return new File(dir, String.format(Locale.US, "chunk-%03d.part", index + 1));
    }

    private void run() {
        File tmp = partFile();
        File meta = metaFile();
        File partsDir = partsDir();
        RandomAccessFile out = null;
        try {
            File parent = destination.getParentFile();
            if (parent != null)
                parent.mkdirs();

            publishStatus("دریافت اطلاعات فایل…");
            JSONObject manifest = fetchManifest();
            if (cancelled)
                return;

            int totalChunks = manifest.getInt("totalChunks");
            long totalSize = manifest.getLong("size");
            String expectedSha = manifest.optString("sha256", "");
            JSONArray chunks = manifest.getJSONArray("chunks");
            String baseUrl = resolveBaseUrl(manifest);
            totalBytes = totalSize;

            String fingerprint = expectedSha + "|" + totalSize + "|" + totalChunks;
            if (!matchesFingerprint(meta, fingerprint)) {
                // A missing fingerprint file only means the bookkeeping was lost
                // (process kill, cleaner app). The downloaded bytes - including a
                // partially fetched current chunk - are still a valid resume point
                // and the final sha256 check will reject them if they belong to an
                // older build. A *different* fingerprint, however, means the
                // manifest really changed.
                long existing = partialBytes(destination);
                boolean keepPartial = !meta.isFile() && existing > 0L && existing <= totalSize;
                if (keepPartial) {
                    Log.i(TAG, "missing fingerprint; resuming existing partial (" + existing + " bytes)");
                } else {
                    boolean leftovers = tmp.exists() || partsDir.exists();
                    deleteQuietly(tmp);
                    deleteQuietly(meta);
                    deleteRecursively(partsDir);
                    if (leftovers)
                        Log.i(TAG, "manifest changed or unknown leftovers; starting from zero");
                }
            }
            writeFingerprint(meta, fingerprint);
            partsDir.mkdirs();

            long tmpLength = tmp.isFile() ? tmp.length() : 0L;
            int completed = 0;
            long assembled = 0L;
            long cumulative = 0L;
            for (int i = 0; i < totalChunks; i++) {
                cumulative += chunks.getJSONObject(i).getLong("size");
                if (tmpLength == cumulative) {
                    completed = i + 1;
                    assembled = cumulative;
                }
            }

            // Remove leftover part files that were already appended to the OBB.
            for (int i = 0; i < completed; i++)
                deleteQuietly(chunkPartFile(partsDir, i));

            out = new RandomAccessFile(tmp, "rw");
            if (out.length() != assembled) {
                out.setLength(assembled);
                Log.i(TAG, "truncated partial OBB to last complete boundary " + assembled);
            }
            out.seek(assembled);
            long resumeExtra = 0L;
            if (completed < totalChunks) {
                File resumePart = chunkPartFile(partsDir, completed);
                if (resumePart.isFile())
                    resumeExtra = Math.min(resumePart.length(),
                            chunks.getJSONObject(completed).getLong("size"));
            }
            downloadedBytes = assembled + resumeExtra;
            sampleBytes = downloadedBytes;
            sampleTime = System.currentTimeMillis();
            Log.i(TAG, "resume completedChunks=" + completed + " bytes=" + downloadedBytes + " total=" + totalSize);
            publishProgress(true);

            for (int i = completed; i < totalChunks; i++) {
                if (cancelled)
                    return;
                JSONObject chunk = chunks.getJSONObject(i);
                String name = chunk.optString("name", "chunk-" + (i + 1));
                long size = chunk.getLong("size");
                String sha = chunk.optString("sha256", "");
                String chunkUrl = baseUrl + "/" + name;

                publishFile(i + 1, totalChunks, name);
                while (true) {
                    if (cancelled)
                        return;
                    if (downloadChunk(i, chunkUrl, size, sha, partsDir, out, assembled))
                        break;
                    if (cancelled)
                        return;
                }

                assembled += size;
                downloadedBytes = assembled;
                out.getFD().sync();
                sampleBytes = assembled;
                sampleTime = System.currentTimeMillis();
                publishProgress(true);
            }

            out.close();
            out = null;
            if (cancelled)
                return;

            publishStatus("بررسی نهایی فایل…");
            if (tmp.length() != totalSize)
                throw new IOException("اندازهٔ نهایی غلط: " + tmp.length() + " != " + totalSize);
            String actualSha = sha256File(tmp);
            if (!expectedSha.isEmpty() && !actualSha.equalsIgnoreCase(expectedSha)) {
                cleanupArtifacts();
                throw new IOException("sha256 نهایی غلط");
            }

            if (destination.exists() && !destination.delete())
                Log.w(TAG, "could not delete previous OBB " + destination);
            if (!tmp.renameTo(destination)) {
                copyFile(tmp, destination);
                deleteQuietly(tmp);
            }
            if (destination.length() != totalSize)
                throw new IOException("انتقال فایل نهایی ناموفق بود");
            ObbData.readMeta(destination, context.getPackageName());

            deleteQuietly(meta);
            deleteRecursively(partsDir);
            speed = 0.0;
            Log.i(TAG, "OBB ready " + destination + " sha=" + actualSha);
            publishSuccess(destination);
        } catch (Throwable e) {
            Log.e(TAG, "error " + e, e instanceof Exception ? (Exception) e : null);
            if (!cancelled && !deleteRequested)
                publishError(String.valueOf(e.getMessage()));
        } finally {
            running = false;
            connection = null;
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (deleteRequested)
                cleanupArtifacts();
        }
    }

    private boolean downloadChunk(int index, String url, long size, String expectedSha,
                                  File partsDir, RandomAccessFile out, long assembled) throws Exception {
        File part = chunkPartFile(partsDir, index);
        int attempt = 0;
        while (true) {
            if (cancelled)
                return false;
            waitWhilePaused();
            if (cancelled)
                return false;

            if (part.length() > size) {
                deleteQuietly(part);
            }
            if (part.length() == size) {
                try {
                    commitChunk(part, out, assembled, expectedSha);
                    return true;
                } catch (Exception e) {
                    if (cancelled)
                        return false;
                    attempt++;
                    if (attempt > MAX_RETRIES)
                        throw e;
                    publishStatus(context.getString(R.string.ps1_download_retry, attempt));
                    if (!sleepInterruptible(1000L * attempt))
                        return false;
                    continue;
                }
            }

            try {
                downloadPart(url, part, size, assembled);
                if (cancelled)
                    return false;
                if (paused)
                    return false;
                if (part.length() == size) {
                    commitChunk(part, out, assembled, expectedSha);
                    return true;
                }
                throw new IOException("chunk ناقص: " + part.length() + " != " + size);
            } catch (Exception e) {
                if (cancelled)
                    return false;
                if (paused)
                    return false;
                attempt++;
                if (attempt > MAX_RETRIES)
                    throw e;
                publishStatus(context.getString(R.string.ps1_download_retry, attempt));
                if (!sleepInterruptible(1000L * attempt))
                    return false;
            }
        }
    }

    private void downloadPart(String url, File part, long size, long assembled) throws Exception {
        long offset = part.length();
        HttpURLConnection conn = open(url, offset);
        connection = conn;
        InputStream input = null;
        FileOutputStream output = null;
        try {
            int code = conn.getResponseCode();
            if (code == 416) {
                if (offset >= size) {
                    return;
                }
                deleteQuietly(part);
                throw new IOException("HTTP 416");
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL)
                throw new IOException("HTTP " + code);

            boolean append = code == HttpURLConnection.HTTP_PARTIAL && offset > 0L;
            if (append) {
                long start = parseRangeStart(conn.getHeaderField("Content-Range"));
                if (start >= 0L && start != offset) {
                    deleteQuietly(part);
                    throw new IOException("Range نامعتبر");
                }
            } else {
                offset = 0L;
            }

            output = new FileOutputStream(part, append);
            input = conn.getInputStream();
            byte[] buffer = new byte[64 * 1024];
            long written = offset;

            while (!paused && !cancelled) {
                int read;
                try {
                    read = input.read(buffer);
                } catch (IOException e) {
                    if (paused || cancelled)
                        break;
                    throw e;
                }
                if (read < 0)
                    break;
                output.write(buffer, 0, read);
                written += read;
                downloadedBytes = assembled + written;
                publishProgress(false);
                if (size > 0L && written >= size)
                    break;
            }

            output.flush();
            if (cancelled)
                return;
            if (paused)
                return;
            if (size > 0L && part.length() < size)
                throw new IOException("اتصال پیش از پایان فایل قطع شد");
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
            if (input != null) {
                try {
                    input.close();
                } catch (Exception ignored) {
                }
            }
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
            if (connection == conn)
                connection = null;
        }
    }

    private void commitChunk(File part, RandomAccessFile out, long assembled, String expectedSha) throws Exception {
        long start = out.getFilePointer();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream input = new FileInputStream(part);
        try {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                digest.update(buffer, 0, read);
            }
        } catch (Exception e) {
            out.setLength(start);
            out.seek(start);
            throw e;
        } finally {
            try {
                input.close();
            } catch (Exception ignored) {
            }
        }

        String actual = toHex(digest.digest());
        long partLength = part.length();
        if (!expectedSha.isEmpty() && !actual.equalsIgnoreCase(expectedSha)) {
            out.setLength(start);
            out.seek(start);
            deleteQuietly(part);
            throw new IOException("sha256 chunk غلط");
        }
        // Make the appended bytes durable before removing the chunk file. If the
        // process dies after this point the OBB can be resumed at the boundary.
        out.getFD().sync();
        deleteQuietly(part);
        downloadedBytes = assembled + partLength;
    }

    private void waitWhilePaused() {
        if (!paused)
            return;
        speed = 0.0;
        publishStatus(context.getString(R.string.ps1_download_paused));
        publishProgress(true);
        while (paused && !cancelled) {
            try {
                Thread.sleep(120L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (!cancelled) {
            sampleTime = 0L;
            lastReportTime = 0L;
            speed = 0.0;
        }
    }

    private boolean sleepInterruptible(long millis) {
        long remaining = millis;
        while (remaining > 0L) {
            if (cancelled || paused)
                return false;
            long chunk = Math.min(200L, remaining);
            try {
                Thread.sleep(chunk);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            remaining -= chunk;
        }
        return !cancelled && !paused;
    }

    private void publishProgress(boolean force) {
        Callback cb = callback;
        if (cb == null)
            return;
        long now = System.currentTimeMillis();
        if (!force && now - lastReportTime < REPORT_INTERVAL_MS)
            return;

        if (sampleTime == 0L) {
            sampleTime = now;
            sampleBytes = downloadedBytes;
        } else {
            long elapsed = now - sampleTime;
            if (elapsed >= 200L) {
                double instant = (downloadedBytes - sampleBytes) * 1000.0 / elapsed;
                if (instant < 0.0)
                    instant = 0.0;
                speed = speed <= 0.0 ? instant : speed * 0.65 + instant * 0.35;
                sampleTime = now;
                sampleBytes = downloadedBytes;
            }
        }
        if (paused || cancelled)
            speed = 0.0;
        int percent = totalBytes > 0L
                ? (int) Math.min(100L, downloadedBytes * 100L / totalBytes)
                : -1;
        lastReportTime = now;
        cb.onProgress(percent, downloadedBytes, totalBytes, speed);
    }

    private JSONObject fetchManifest() throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            if (cancelled)
                throw new IOException("cancelled");
            HttpURLConnection conn = null;
            try {
                conn = open(manifestUrl, 0L);
                connection = conn;
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK)
                    throw new IOException("HTTP " + code);
                InputStream input = conn.getInputStream();
                String text;
                try {
                    text = readAll(input);
                } finally {
                    input.close();
                }
                return new JSONObject(text);
            } catch (Exception e) {
                last = e;
                if (attempt < 3) {
                    publishStatus("تلاش مجدد برای دریافت اطلاعات…");
                    if (!sleepInterruptible(1000L * (attempt + 1)))
                        throw new IOException("cancelled");
                }
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
                connection = null;
            }
        }
        throw last == null ? new IOException("manifest ناموفق") : last;
    }

    private String resolveBaseUrl(JSONObject manifest) {
        String manifestBase = manifestUrl.substring(0, manifestUrl.lastIndexOf('/'));
        String configured = manifest.optString("chunkBaseUrl", "");
        if (configured.isEmpty())
            return manifestBase;
        try {
            return URI.create(manifestUrl).resolve(configured).toString();
        } catch (Exception e) {
            return configured;
        }
    }

    private HttpURLConnection open(String target, long rangeStart) throws Exception {
        String current = target;
        int redirects = 0;
        while (true) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", "PS1App");
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (rangeStart > 0L)
                conn.setRequestProperty("Range", "bytes=" + rangeStart + "-");
            try {
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400 && code != HttpURLConnection.HTTP_NOT_MODIFIED) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    redirects++;
                    if (location == null || location.trim().isEmpty() || redirects > 10)
                        throw new IOException("redirect failed");
                    current = URI.create(current).resolve(location).toString();
                    continue;
                }
                return conn;
            } catch (Exception e) {
                try {
                    conn.disconnect();
                } catch (Exception ignored) {
                }
                throw e;
            }
        }
    }

    private void disconnect() {
        HttpURLConnection conn = connection;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private boolean matchesFingerprint(File meta, String fingerprint) {
        if (!meta.isFile())
            return false;
        try {
            return fingerprint.equals(readFile(meta));
        } catch (Exception e) {
            return false;
        }
    }

    private void writeFingerprint(File meta, String fingerprint) throws Exception {
        FileOutputStream output = new FileOutputStream(meta);
        try {
            output.write(fingerprint.getBytes("UTF-8"));
            output.getFD().sync();
        } finally {
            output.close();
        }
    }

    private void publishFile(int index, int total, String name) {
        Callback cb = callback;
        if (cb != null)
            cb.onFile(index, total, name);
    }

    private void publishStatus(String message) {
        Callback cb = callback;
        if (cb != null)
            cb.onStatus(message);
    }

    private void publishSuccess(File obb) {
        Callback cb = callback;
        if (cb != null)
            cb.onSuccess(obb);
    }

    private void publishError(String message) {
        Callback cb = callback;
        if (cb != null)
            cb.onError(message);
    }

    private void cleanupArtifacts() {
        deleteQuietly(partFile());
        deleteQuietly(metaFile());
        deleteRecursively(partsDir());
    }

    private static long parseRangeStart(String contentRange) {
        if (contentRange == null)
            return -1L;
        int space = contentRange.indexOf(' ');
        int dash = contentRange.indexOf('-');
        if (space < 0 || dash <= space)
            return -1L;
        try {
            return Long.parseLong(contentRange.substring(space + 1, dash).trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static String readAll(InputStream input) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8 * 1024];
        int read;
        while ((read = input.read(buffer)) > 0)
            output.write(buffer, 0, read);
        return new String(output.toByteArray(), "UTF-8");
    }

    private static String readFile(File file) throws Exception {
        InputStream input = new FileInputStream(file);
        try {
            return readAll(input);
        } finally {
            input.close();
        }
    }

    private static String sha256File(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream input = new FileInputStream(file);
        try {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) > 0)
                digest.update(buffer, 0, read);
        } finally {
            input.close();
        }
        return toHex(digest.digest());
    }

    private static void copyFile(File source, File target) throws Exception {
        InputStream input = new FileInputStream(source);
        FileOutputStream output = new FileOutputStream(target);
        try {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) > 0)
                output.write(buffer, 0, read);
            output.getFD().sync();
        } finally {
            try {
                output.close();
            } catch (Exception ignored) {
            }
            try {
                input.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists())
            return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children)
                deleteRecursively(child);
        }
        deleteQuietly(file);
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            try {
                file.delete();
            } catch (Exception ignored) {
            }
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes)
            builder.append(String.format(Locale.US, "%02x", value));
        return builder.toString();
    }
}
