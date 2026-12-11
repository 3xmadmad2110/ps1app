package com.github.stenzek.duckstation;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * بارگذارندهٔ سادهٔ کاور بازی‌ها با حافظهٔ موقت. کاور از همان سایت/پنل خوانده
 * می‌شود و تا رسیدن تصویر، کاور پیش‌فرض کارت دست‌نخورده (بدون تغییر رنگ)
 * باقی می‌ماند.
 */
final class CoverLoader {
    private static final String TAG = "PS1CoverLoader";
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
            // تگ باید قبل از apply ست شود، وگرنه کاور کش‌شده رد می‌شود و
            // تصویر پیش‌فرض (که ممکن است تغییررنگ‌داده باشد) روی کارت می‌ماند.
            view.setTag(key);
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
            connection.setRequestProperty("Accept", "image/*,*/*");
            connection.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) PS1App");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Cover HTTP " + code + " for " + url);
                return null;
            }
            InputStream stream = connection.getInputStream();
            try {
                Bitmap bitmap = BitmapFactory.decodeStream(stream);
                if (bitmap == null)
                    Log.w(TAG, "Could not decode cover " + url);
                else
                    Log.i(TAG, "Cover loaded " + bitmap.getWidth() + "x"
                            + bitmap.getHeight() + " " + url);
                return bitmap;
            } finally {
                stream.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Cover failed for " + url + ": " + e.getMessage());
            return null;
        } finally {
            if (connection != null)
                connection.disconnect();
        }
    }
}
