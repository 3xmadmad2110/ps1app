package com.github.stenzek.duckstation;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * بارگذارندهٔ سادهٔ کاور بازی‌ها با حافظهٔ موقت. کاور از همان سایت/پنل خوانده
 * می‌شود و اگر در دسترس نباشد، کاور رنگی جایگزین روی کارت باقی می‌ماند.
 */
final class CoverLoader {
    private static final int CACHE_KB = 16 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(CACHE_KB) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getByteCount() / 1024);
                }
            };

    private CoverLoader() {
    }

    static void load(final ImageView view, final String url) {
        if (view == null || url == null)
            return;
        final String key = url.trim();
        if (key.isEmpty()) {
            view.setTag(null);
            return;
        }

        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            apply(view, key, cached);
            return;
        }

        view.setTag(key);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = fetch(key);
                if (bitmap == null)
                    return;
                CACHE.put(key, bitmap);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        apply(view, key, bitmap);
                    }
                });
            }
        }, "ps1-cover").start();
    }

    private static void apply(ImageView view, String key, Bitmap bitmap) {
        // ImageViewها در GridLayout دوباره استفاده نمی‌شوند، ولی این بررسی
        // جلوی نشستن کاور قدیمی روی کارت تازه را می‌گیرد.
        if (view.getTag() == null || !key.equals(view.getTag()))
            return;
        view.setColorFilter(null);
        view.setImageBitmap(bitmap);
    }

    private static Bitmap fetch(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(true);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                return null;
            InputStream stream = connection.getInputStream();
            try {
                return BitmapFactory.decodeStream(stream);
            } finally {
                stream.close();
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null)
                connection.disconnect();
        }
    }
}
