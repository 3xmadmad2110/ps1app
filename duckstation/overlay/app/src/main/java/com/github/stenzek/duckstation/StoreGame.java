package com.github.stenzek.duckstation;

import org.json.JSONObject;

/**
 * یک بازی منتشرشده در پنل/سایت. فقط همان فیلدهایی که API عمومی برمی‌گرداند
 * نگه داشته می‌شوند تا فروشگاه هیچ‌گاه بازی‌های منتشرنشده را نشان ندهد.
 */
public final class StoreGame {
    public final String slug;
    public final String name;
    public final String description;
    public final String genre;
    public final String year;
    public final String platform;
    public final String coverUrl;
    public final String bazaarUrl;

    private StoreGame(String slug, String name, String description, String genre,
                      String year, String platform, String coverUrl, String bazaarUrl) {
        this.slug = slug;
        this.name = name;
        this.description = description;
        this.genre = genre;
        this.year = year;
        this.platform = platform;
        this.coverUrl = coverUrl;
        this.bazaarUrl = bazaarUrl;
    }

    static StoreGame fromJson(JSONObject json, String baseUrl) {
        if (json == null)
            return null;
        String slug = value(json, "slug");
        String name = value(json, "name");
        if (slug.isEmpty() || name.isEmpty())
            return null;

        String cover = value(json, "cover");
        if (cover.startsWith("/"))
            cover = baseUrl + cover;

        return new StoreGame(
                slug,
                name,
                value(json, "description"),
                value(json, "genre"),
                value(json, "year"),
                value(json, "platform"),
                cover,
                value(json, "bazaarUrl"));
    }

    private static String value(JSONObject json, String key) {
        String text = json.optString(key, "");
        return text == null ? "" : text.trim();
    }

    /** «پلتفرم: پلی‌استیشن ۱» یا رشتهٔ خالی. */
    public String platformLine() {
        return platform.isEmpty() ? "" : "پلتفرم: " + platform;
    }

    /** «نقش‌آفرینی | ۱۹۹۸» یا رشتهٔ خالی. */
    public String genreYearLine() {
        StringBuilder out = new StringBuilder();
        if (!genre.isEmpty())
            out.append(genre);
        if (!year.isEmpty()) {
            if (out.length() > 0)
                out.append(" | ");
            out.append(year);
        }
        return out.toString();
    }

    /** رنگ جایگزین کاور تا وقتی تصویر واقعی از سایت بارگیری شود. */
    public float fallbackHue() {
        int hash = slug.hashCode() & 0x7fffffff;
        return hash % 360;
    }
}
