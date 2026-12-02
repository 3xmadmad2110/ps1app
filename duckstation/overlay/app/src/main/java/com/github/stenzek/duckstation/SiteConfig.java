package com.github.stenzek.duckstation;

import android.content.Context;
import android.net.Uri;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * آدرس سایت توسط پنل ادمین تغییر میکند. اپ بهجای ذخیرهٔ آدرس دائمی، از آدرس
 * ثابت Bootstrap میخواند و آخرین آدرس سایت و کافه بازار را در SharedPreferences
 * نگه میدارد تا در همان لحظهٔ کلیک کاربر استفاده شود.
 */
public final class SiteConfig {
    private static final String TAG = "PS1SiteConfig";
    private static final String KEY_SITE_URL = "ps1_site_url";
    private static final String KEY_BAZAAR_URL = "ps1_bazaar_url";
    private static final String KEY_SITE_TITLE = "ps1_site_title";
    private static final String KEY_UPDATED_AT = "ps1_site_updated_at";

    private SiteConfig() {
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    public static void refresh(final Context context) {
        final String bootstrap = safeString(context, R.string.ps1_bootstrap_url);
        if (bootstrap.trim().isEmpty()) {
            Log.w(TAG, "Bootstrap URL is empty; pass -PbootstrapUrl when building the APK.");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(bootstrap.trim()).openConnection();
                    connection.setConnectTimeout(7000);
                    connection.setReadTimeout(7000);
                    connection.setRequestMethod("GET");
                    connection.setInstanceFollowRedirects(true);
                    int code = connection.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK) {
                        Log.w(TAG, "Bootstrap returned HTTP " + code);
                        return;
                    }
                    InputStream stream = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                    StringBuilder body = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                    reader.close();

                    JSONObject json = new JSONObject(body.toString());
                    String siteUrl = json.optString("siteUrl", "");
                    String bazaarUrl = json.optString("bazaarUrl", "");
                    String title = json.optString("siteTitle", "");
                    SharedPreferences.Editor editor = prefs(context).edit();
                    if (!siteUrl.isEmpty()) editor.putString(KEY_SITE_URL, siteUrl);
                    if (!bazaarUrl.isEmpty()) editor.putString(KEY_BAZAAR_URL, bazaarUrl);
                    if (!title.isEmpty()) editor.putString(KEY_SITE_TITLE, title);
                    editor.putLong(KEY_UPDATED_AT, System.currentTimeMillis());
                    editor.apply();
                } catch (Exception e) {
                    Log.w(TAG, "Could not refresh site config: " + e.getMessage());
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        }, "ps1-site-config").start();
    }

    private static String safeString(Context context, int resId) {
        try {
            return context.getString(resId);
        } catch (Exception e) {
            return "";
        }
    }

    public static String siteUrl(Context context) {
        String saved = prefs(context).getString(KEY_SITE_URL, "");
        if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        return safeString(context, R.string.ps1_site_url);
    }

    public static String bazaarUrl(Context context) {
        String saved = prefs(context).getString(KEY_BAZAAR_URL, "");
        if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        String fallback = safeString(context, R.string.ps1_bazaar_url_fallback);
        return fallback.trim().isEmpty() ? "https://cafebazaar.ir/" : fallback.trim();
    }

    private static final String KEY_DATA_URL = "ps1_data_url_dynamic";
    private static final String KEY_COVER_URL = "ps1_cover_url_dynamic";
    private static final String KEY_ENCRYPTED = "ps1_obb_encrypted_dynamic";

    public static void refreshGameConfig(final Context context, final String slug) {
        if (slug == null || slug.trim().isEmpty()) return;
        final String base = siteUrl(context).trim().isEmpty() ? safeString(context, R.string.ps1_site_url).trim() : siteUrl(context).trim();
        if (base.isEmpty()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    String url = base.replaceAll("/+$", "") + "/api/app-config/" + Uri.encode(slug.trim());
                    connection = (HttpURLConnection) new URL(url).openConnection();
                    connection.setConnectTimeout(7000);
                    connection.setReadTimeout(7000);
                    connection.setRequestMethod("GET");
                    connection.setInstanceFollowRedirects(true);
                    if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return;
                    InputStream stream = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                    StringBuilder body = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                    reader.close();
                    JSONObject json = new JSONObject(body.toString());
                    SharedPreferences.Editor editor = prefs(context).edit();
                    String dataUrl = json.optString("dataUrl", "");
                    if (!dataUrl.isEmpty()) editor.putString(KEY_DATA_URL, dataUrl);
                    String coverUrl = json.optString("coverUrl", "");
                    if (!coverUrl.isEmpty()) editor.putString(KEY_COVER_URL, coverUrl);
                    editor.putBoolean(KEY_ENCRYPTED, json.optBoolean("encrypted", false));
                    editor.apply();
                } catch (Exception e) {
                    Log.w(TAG, "Could not refresh game config: " + e.getMessage());
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        }, "ps1-game-config").start();
    }

    public static String dataUrl(Context context, String fallback) {
        String fb = fallback == null ? "" : fallback.trim();
        if (fb.endsWith(".manifest.json")) return fb;
        String saved = prefs(context).getString(KEY_DATA_URL, "");
        if (saved != null && !saved.trim().isEmpty()) {
            String s = saved.trim();
            if (s.endsWith(".obb") && fb.endsWith(".manifest.json")) return fb;
            return s;
        }
        return fb;
    }

    public static String coverUrl(Context context, String fallback) {
        String saved = prefs(context).getString(KEY_COVER_URL, "");
        if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        return fallback == null ? "" : fallback.trim();
    }

    public static boolean encrypted(Context context) {
        return prefs(context).getBoolean(KEY_ENCRYPTED, false);
    }
}
