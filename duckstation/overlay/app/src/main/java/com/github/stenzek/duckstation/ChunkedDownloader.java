package com.github.stenzek.duckstation;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Chunked OBB downloader: manifest -> parts 1..X -> stream to disk -> verify -> assemble OBB.
 * Never holds a whole 100 MiB chunk in memory (fixes OutOfMemoryError in readAll).
 */
public class ChunkedDownloader {
    public interface Callback {
        void onFile(int index, int total, String name);
        void onProgress(int percent, long downloaded, long total);
        void onStatus(String message);
        void onSuccess(File obb);
        void onError(String message);
    }

    private final Context context;
    private final String manifestUrl;
    private final File destination;
    private final Callback callback;
    private volatile Thread thread;
    private volatile boolean cancelled;

    public ChunkedDownloader(Context context, String manifestUrl, File destination, Callback callback) {
        this.context = context.getApplicationContext();
        this.manifestUrl = manifestUrl;
        this.destination = destination;
        this.callback = callback;
    }

    public void start() {
        cancelled = false;
        thread = new Thread(this::run, "ps1-chunked-download");
        thread.setDaemon(true);
        thread.start();
    }

    public void cancel() { cancelled = true; }

    private void run() {
        File partsDir = new File(context.getCacheDir(), "obb-parts");
        partsDir.mkdirs();
        File tmp = new File(destination.getParentFile(), destination.getName() + ".part");
        try {
            if (callback != null) callback.onStatus("دریافت manifest...");
            JSONObject m = new JSONObject(httpGetString(manifestUrl));
            int totalChunks = m.getInt("totalChunks");
            long totalSize = m.getLong("size");
            String expectSha = m.optString("sha256", "");
            JSONArray chunks = m.getJSONArray("chunks");
            String manifestBase = manifestUrl.substring(0, manifestUrl.lastIndexOf('/'));
            String baseUrl = m.optString("chunkBaseUrl", "");
            if (baseUrl.isEmpty()) baseUrl = manifestBase + "/obb.chunks";
            else if (baseUrl.startsWith("/")) {
                java.net.URI u = java.net.URI.create(manifestUrl);
                baseUrl = u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? (":" + u.getPort()) : "") + baseUrl;
            }

            long downloaded = 0L;
            File parent = destination.getParentFile();
            if (parent != null) parent.mkdirs();

            FileOutputStream out = new FileOutputStream(tmp);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try {
                for (int i = 1; i <= totalChunks; i++) {
                    if (cancelled) return;
                    JSONObject c = chunks.getJSONObject(i - 1);
                    String name = c.getString("name");
                    String chunkUrl = baseUrl + "/" + name;
                    Log.i("PS1Chunked", "file " + i + " of " + totalChunks + " " + name);
                    if (callback != null) callback.onFile(i, totalChunks, name);

                    File chunkTmp = new File(partsDir, name + ".download");
                    // STREAM chunk to a temp file; never read a whole 100 MiB chunk into a byte[].
                    long written = httpGetToFile(chunkUrl, chunkTmp);
                    int csize = c.optInt("size", (int) Math.min(written, Integer.MAX_VALUE));
                    if (written != csize) throw new Exception("اندازهٔ chunk غلط: " + name + " " + written + " != " + csize);

                    String csha = c.optString("sha256", "");
                    String cshaActual = sha256File(chunkTmp);
                    if (!csha.isEmpty() && !cshaActual.equals(csha)) throw new Exception("sha256 chunk غلط: " + name);

                    // append streaming + update final digest streaming
                    copyStreamToOut(chunkTmp, out, digest);
                    chunkTmp.delete();
                    downloaded += written;

                    if (callback != null) {
                        int pct = totalSize > 0 ? (int) Math.min(100L, downloaded * 100L / totalSize) : -1;
                        callback.onProgress(pct, downloaded, totalSize);
                    }
                }
            } finally { out.close(); }

            if (downloaded != totalSize) throw new Exception("اندازهٔ نهایی غلط: " + downloaded + " != " + totalSize);
            String finalSha = toHex(digest.digest());
            if (!expectSha.isEmpty() && !finalSha.equals(expectSha)) throw new Exception("sha256 نهایی غلط");

            copyFile(tmp, destination);
            tmp.delete();

            ObbData.readMeta(destination);

            Log.i("PS1Chunked", "OBB ready " + destination + " sha=" + finalSha);
            if (callback != null) callback.onSuccess(destination);
        } catch (Throwable e) {
            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
            Log.e("PS1Chunked", "error " + e, e instanceof Exception ? (Exception) e : null);
            if (callback != null) callback.onError(String.valueOf(e.getMessage()));
        }
    }

    private long httpGetToFile(String url, File outFile) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "PS1App");
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode() + " " + url);
            InputStream in = conn.getInputStream();
            OutputStream out = new FileOutputStream(outFile);
            long count = 0;
            try {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) > 0) { out.write(buf, 0, r); count += r; }
            } finally { out.close(); in.close(); }
            return count;
        } finally { conn.disconnect(); }
    }

    private byte[] httpGetBytes(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "PS1App");
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode() + " " + url);
            InputStream in = conn.getInputStream();
            try { return readAll(in); } finally { in.close(); }
        } finally { conn.disconnect(); }
    }

    private String httpGetString(String url) throws Exception { return new String(httpGetBytes(url), "UTF-8"); }

    // only for small files (manifest); NOT used for 100 MiB chunks
    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8 * 1024]; int r;
        while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        return bos.toByteArray();
    }

    private static void copyStreamToOut(File src, OutputStream out, MessageDigest digest) throws Exception {
        InputStream in = new FileInputStream(src);
        try {
            byte[] buf = new byte[64 * 1024]; int r;
            while ((r = in.read(buf)) > 0) { out.write(buf, 0, r); digest.update(buf, 0, r); }
        } finally { in.close(); }
    }

    private static String sha256File(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[64 * 1024]; int r;
            while ((r = in.read(buf)) > 0) d.update(buf, 0, r);
        } finally { in.close(); }
        return toHex(d.digest());
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
        return sb.toString();
    }

    private static void copyFile(File src, File dst) throws Exception {
        InputStream in = new FileInputStream(src);
        OutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[64 * 1024]; int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        } finally { out.close(); in.close(); }
    }
}
