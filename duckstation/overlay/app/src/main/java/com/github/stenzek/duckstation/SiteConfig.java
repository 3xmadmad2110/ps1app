package com.github.stenzek.duckstation;

import android.content.Context;
import android.net.Uri;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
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
    private static final String KEY_GAME_BAZAAR_URL = "ps1_game_bazaar_url";
    private static final String KEY_SITE_TITLE = "ps1_site_title";
    private static final String KEY_TELEGRAM_ID = "ps1_telegram_id";
    private static final String KEY_BALE_ID = "ps1_bale_id";
    private static final String KEY_INSTAGRAM_ID = "ps1_instagram_id";
    private static final String KEY_YOUTUBE_ID = "ps1_youtube_id";
    private static final String KEY_APARAT_ID = "ps1_aparat_id";
    private static final String KEY_BIOS_URL = "ps1_bios_url_dynamic";
    private static final String KEY_PLATFORMS = "ps1_platforms_json";
    private static final String KEY_PLATFORM_BADGE_SIZE = "ps1_platform_badge_size";
    private static final String KEY_UPDATED_AT = "ps1_site_updated_at";

    private SiteConfig() {
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    public static void refresh(Context context) {
        refresh(context, null);
    }

    /**
     * آخرین آدرس‌ها و آیدی پیام‌رسان‌ها را از Bootstrap می‌خواند. callback بعد از
     * ذخیره شدن مقادیر روی رشتهٔ اصلی اجرا می‌شود تا صفحهٔ ارتباط با ما تازه شود.
     */
    public static void refresh(final Context context, final Runnable onDone) {
        final String bootstrap = safeString(context, R.string.ps1_bootstrap_url);
        if (bootstrap.trim().isEmpty()) {
            Log.w(TAG, "Bootstrap URL is empty; pass -PbootstrapUrl when building the APK.");
            runCallback(onDone);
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
                    // اگر ادمین آیدی را پاک کند، همان خالی بودن هم باید در اپ ذخیره شود.
                    if (json.has("telegramId"))
                        editor.putString(KEY_TELEGRAM_ID, json.optString("telegramId", ""));
                    if (json.has("baleId"))
                        editor.putString(KEY_BALE_ID, json.optString("baleId", ""));
                    if (json.has("instagramId"))
                        editor.putString(KEY_INSTAGRAM_ID, json.optString("instagramId", ""));
                    if (json.has("youtubeId"))
                        editor.putString(KEY_YOUTUBE_ID, json.optString("youtubeId", ""));
                    if (json.has("aparatId"))
                        editor.putString(KEY_APARAT_ID, json.optString("aparatId", ""));
                    if (json.has("biosUrl"))
                        editor.putString(KEY_BIOS_URL, json.optString("biosUrl", ""));
                    if (json.has("platforms")) {
                        org.json.JSONArray arr = json.optJSONArray("platforms");
                        editor.putString(KEY_PLATFORMS, arr != null ? arr.toString() : "[]");
                    }
                    if (json.has("platformBadgeSize"))
                        editor.putInt(KEY_PLATFORM_BADGE_SIZE, json.optInt("platformBadgeSize", 40));
                    editor.putLong(KEY_UPDATED_AT, System.currentTimeMillis());
                    editor.apply();
                } catch (Exception e) {
                    Log.w(TAG, "Could not refresh site config: " + e.getMessage());
                } finally {
                    if (connection != null) connection.disconnect();
                    runCallback(onDone);
                }
            }
        }, "ps1-game-config").start();
    }

    private static void runCallback(final Runnable callback) {
        if (callback == null)
            return;
        new Handler(Looper.getMainLooper()).post(callback);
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

    /**
     * Per-game Café Bazaar page configured in the admin panel. The download
     * button, the rating screen and the app-lock dialog all use this one link.
     * A runtime value received from the site wins, then the value baked at
     * build time, then the site-wide default, then the package page.
     */
    public static String gameBazaarUrl(Context context) {
        String saved = prefs(context).getString(KEY_GAME_BAZAAR_URL, "");
        if (saved != null && !saved.trim().isEmpty() && !isBazaarHome(saved))
            return normalizeBazaarUrl(saved);
        String baked = "";
        try {
            baked = BuildConfig.GAME_BAZAAR_URL;
        } catch (Exception ignored) {
        }
        if (baked != null && !baked.trim().isEmpty() && !isBazaarHome(baked))
            return normalizeBazaarUrl(baked);
        String siteWide = bazaarUrl(context);
        if (siteWide != null && !siteWide.trim().isEmpty() && !isBazaarHome(siteWide))
            return normalizeBazaarUrl(siteWide);
        return "https://cafebazaar.ir/app/" + context.getPackageName();
    }

    /** True when the link is only the Café Bazaar home page, not a game page. */
    public static boolean isBazaarHome(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return true;
        String lower = value.toLowerCase().replaceFirst("^https?://", "").replaceFirst("/+$", "");
        return lower.equals("cafebazaar.ir") || lower.equals("www.cafebazaar.ir");
    }

    /** Accepts full URLs, bare domains and bare package names from the panel. */
    private static String normalizeBazaarUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return value;
        String lower = value.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) return value;
        if (lower.startsWith("cafebazaar.ir/") || lower.startsWith("www.cafebazaar.ir/"))
            return "https://" + value;
        if (value.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))
            return "https://cafebazaar.ir/app/" + value;
        return "https://" + value;
    }

    public static String telegramId(Context context) {
        String saved = prefs(context).getString(KEY_TELEGRAM_ID, "");
        return saved == null ? "" : saved.trim();
    }

    public static String baleId(Context context) {
        String saved = prefs(context).getString(KEY_BALE_ID, "");
        return saved == null ? "" : saved.trim();
    }

    public static String instagramId(Context context) {
        String saved = prefs(context).getString(KEY_INSTAGRAM_ID, "");
        return saved == null ? "" : saved.trim();
    }

    public static String youtubeId(Context context) {
        String saved = prefs(context).getString(KEY_YOUTUBE_ID, "");
        return saved == null ? "" : saved.trim();
    }

    public static String aparatId(Context context) {
        String saved = prefs(context).getString(KEY_APARAT_ID, "");
        return saved == null ? "" : saved.trim();
    }

    public static String telegramUrl(Context context) {
        return messengerUrl("https://t.me/", telegramId(context));
    }

    public static String baleUrl(Context context) {
        return messengerUrl("https://ble.ir/", baleId(context));
    }

    public static String instagramUrl(Context context) {
        return socialUrl("https://instagram.com/", instagramId(context),
                "instagram.com/", "www.instagram.com/");
    }

    public static String aparatUrl(Context context) {
        return socialUrl("https://www.aparat.com/", aparatId(context),
                "aparat.com/", "www.aparat.com/");
    }

    /**
     * یوتیوب هم هندل (@name) را می‌پذیرد و هم لینک کانال/channel/c/user را.
     */
    public static String youtubeUrl(Context context) {
        String value = socialValue(youtubeId(context),
                "youtube.com/", "www.youtube.com/", "m.youtube.com/");
        if (value.isEmpty()) return "";
        String lower = value.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) return value;
        if (lower.startsWith("channel/") || lower.startsWith("c/")
                || lower.startsWith("user/") || lower.startsWith("playlist/"))
            return "https://www.youtube.com/" + value;
        return "https://www.youtube.com/@" + value;
    }

    /** لینک جایگزین بایوس که از پنل ادمین سایت تنظیم می‌شود. */
    public static String biosUrl(Context context, String fallback) {
        String saved = prefs(context).getString(KEY_BIOS_URL, "");
        if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        return fallback == null ? "" : fallback.trim();
    }

    /**
     * ادمین می‌تواند فقط آیدی (@username) یا لینک کامل را وارد کند؛ هر دو حالت
     * به یک لینک قابل باز کردن تبدیل می‌شوند.
     */
    private static String messengerUrl(String base, String raw) {
        String value = socialValue(raw, "t.me/", "telegram.me/", "ble.ir/");
        if (value.isEmpty()) return "";
        String lower = value.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) return value;
        return base + value;
    }

    /**
     * آیدی/هندل یا لینک کامل را به یک مقدار یکسان تبدیل می‌کند. اگر لینک کامل
     * باشد دست‌نخورده برمی‌گردد، وگرنه پیشوند دامنه و @ حذف می‌شود.
     */
    private static String socialValue(String raw, String... hosts) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        String lower = value.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) return value;
        while (value.startsWith("@")) value = value.substring(1).trim();
        lower = value.toLowerCase();
        for (String host : hosts) {
            if (lower.startsWith(host)) {
                value = value.substring(host.length());
                break;
            }
        }
        while (value.startsWith("@") || value.startsWith("/"))
            value = value.substring(1).trim();
        return value.trim();
    }

    private static String socialUrl(String base, String raw, String... hosts) {
        String value = socialValue(raw, hosts);
        if (value.isEmpty()) return "";
        String lower = value.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) return value;
        return base + value;
    }

    private static final String KEY_DATA_URL = "ps1_data_url_dynamic";
    private static final String KEY_ALT_DATA_URL = "ps1_alt_data_url_dynamic";
    private static final String KEY_ALT_MANIFEST_URL = "ps1_alt_manifest_url_dynamic";
    private static final String KEY_COVER_URL = "ps1_cover_url_dynamic";
    private static final String KEY_ENCRYPTED = "ps1_obb_encrypted_dynamic";
    private static final String KEY_MANUAL_DATA_URL = "ps1_manual_data_url";
    private static final String KEY_GAME_UPDATE_URL = "ps1_game_update_url";
    private static final String KEY_GAME_UPDATE_VERSION = "ps1_game_update_version";
    private static final String KEY_GAME_UPDATE_FORCE = "ps1_game_update_force";
    private static final String KEY_GAME_DESCRIPTION = "ps1_game_description";

    public static void refreshGameConfig(final Context context, final String slug) {
        refreshGameConfig(context, slug, null);
    }

    /** فچ app-config با callback بعد از ذخیرهٔ مقادیر (یا شکست) روی UI thread. */
    public static void refreshGameConfig(final Context context, final String slug,
                                         final Runnable onDone) {
        if (slug == null || slug.trim().isEmpty()) {
            runCallback(onDone);
            return;
        }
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
                    if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                        runCallback(onDone);
                        return;
                    }
                    InputStream stream = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                    StringBuilder body = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                    reader.close();
                    JSONObject json = new JSONObject(body.toString());
                    SharedPreferences.Editor editor = prefs(context).edit();
                    final Runnable done = onDone;
                    String dataUrl = json.optString("dataUrl", "");
                    if (!dataUrl.isEmpty()) editor.putString(KEY_DATA_URL, dataUrl);
                    String coverUrl = json.optString("coverUrl", "");
                    if (!coverUrl.isEmpty()) editor.putString(KEY_COVER_URL, coverUrl);
                    if (json.has("bazaarUrl"))
                        editor.putString(KEY_GAME_BAZAAR_URL, json.optString("bazaarUrl", "").trim());
                    // پنل ادمین ممکن است لینک جایگزین را بعداً خالی کند؛ همان خالی بودن هم ذخیره شود.
                    if (json.has("altDataUrl"))
                        editor.putString(KEY_ALT_DATA_URL, json.optString("altDataUrl", "").trim());
                    if (json.has("altManifestUrl"))
                        editor.putString(KEY_ALT_MANIFEST_URL, json.optString("altManifestUrl", "").trim());
                    if (json.has("manualDataUrl"))
                        editor.putString(KEY_MANUAL_DATA_URL, json.optString("manualDataUrl", "").trim());
                    if (json.has("gameUpdateUrl"))
                        editor.putString(KEY_GAME_UPDATE_URL, json.optString("gameUpdateUrl", "").trim());
                    if (json.has("gameUpdateVersion"))
                        editor.putString(KEY_GAME_UPDATE_VERSION, json.optString("gameUpdateVersion", "").trim());
                    if (json.has("gameUpdateForce"))
                        editor.putBoolean(KEY_GAME_UPDATE_FORCE, json.optBoolean("gameUpdateForce", false));
                    if (json.has("description"))
                        editor.putString(KEY_GAME_DESCRIPTION, json.optString("description", "").trim());
                    editor.putBoolean(KEY_ENCRYPTED, json.optBoolean("encrypted", false));
                    runCallback(done);
                    editor.apply();
                } catch (Exception e) {
                    Log.w(TAG, "Could not refresh game config: " + e.getMessage());
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        }, "ps1-game-config").start();
    }

    public static String manualDataUrl(Context context) {
        String saved = prefs(context).getString(KEY_MANUAL_DATA_URL, "");
        return saved == null ? "" : saved.trim();
    }

    public static String gameUpdateUrl(Context context) {
        String saved = prefs(context).getString(KEY_GAME_UPDATE_URL, "");
        return saved == null ? "" : saved.trim();
    }

    public static String gameUpdateVersion(Context context) {
        String saved = prefs(context).getString(KEY_GAME_UPDATE_VERSION, "");
        return saved == null ? "" : saved.trim();
    }

    public static boolean gameUpdateForce(Context context) {
        return prefs(context).getBoolean(KEY_GAME_UPDATE_FORCE, false);
    }

    public static String gameDescription(Context context) {
        String saved = prefs(context).getString(KEY_GAME_DESCRIPTION, "");
        return saved == null ? "" : saved.trim();
    }

    public static String dataUrl(Context context, String fallback) {
        String fb = fallback == null ? "" : fallback.trim();

        // اولویت: مانیفست چندفایلهٔ جایگزین، سپس لینک تکی جایگزین.
        String altManifest = prefs(context).getString(KEY_ALT_MANIFEST_URL, "");
        if (altManifest != null && !altManifest.trim().isEmpty()) return altManifest.trim();
        String altData = prefs(context).getString(KEY_ALT_DATA_URL, "");
        if (altData != null && !altData.trim().isEmpty()) return altData.trim();

        // پیش‌فرض: همان دیتای آپلودشده در ریلیز همین بازی (آدرس داخل بیلد).
        if (fb.endsWith(".manifest.json")) return fb;
        String saved = prefs(context).getString(KEY_DATA_URL, "");
        if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        return fb;
    }

    public static boolean isChunkedManifest(Context context, String url) {
        if (url == null) return false;
        String value = url.trim();
        if (value.isEmpty()) return false;
        String alt = prefs(context).getString(KEY_ALT_MANIFEST_URL, "");
        if (alt != null && !alt.trim().isEmpty() && value.equals(alt.trim())) return true;
        int query = value.indexOf('?');
        String path = query >= 0 ? value.substring(0, query) : value;
        return path.toLowerCase().endsWith(".manifest.json");
    }

    public static String coverUrl(Context context, String fallback) {
        String saved = prefs(context).getString(KEY_COVER_URL, "");
        if (saved != null && !saved.trim().isEmpty()) return saved.trim();
        return fallback == null ? "" : fallback.trim();
    }

    public static boolean encrypted(Context context) {
        return prefs(context).getBoolean(KEY_ENCRYPTED, false);
    }

    public static String platformsJson(Context context) {
        String saved = prefs(context).getString(KEY_PLATFORMS, "");
        return saved == null ? "" : saved.trim();
    }

    public static int platformBadgeSizeDp(Context context) {
        int v = prefs(context).getInt(KEY_PLATFORM_BADGE_SIZE, 40);
        if (v < 28) return 28;
        if (v > 96) return 96;
        return v;
    }
}
