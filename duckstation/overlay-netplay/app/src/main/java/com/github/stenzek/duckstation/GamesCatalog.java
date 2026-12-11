package com.github.stenzek.duckstation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * فهرست بازی‌ها را فقط از API عمومی سایت/پنل می‌خواند. این API خودش
 * {@code published=1} را فیلتر می‌کند، بنابراین فروشگاه هرگز بازی منتشرنشده
 * نشان نمی‌دهد و با انتشار بازی جدید در پنل، خودکار در اپ ظاهر می‌شود.
 */
public final class GamesCatalog {
    private static final String TAG = "PS1GamesCatalog";

    public interface Callback {
        void onLoaded(List<StoreGame> games);

        void onError(String message);
    }

    private GamesCatalog() {
    }

    public static void load(final Context context, final Callback callback) {
        final Handler main = new Handler(Looper.getMainLooper());
        final String base = SiteConfig.siteUrl(context).trim().replaceAll("/+$", "");
        if (base.isEmpty()) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    callback.onError("آدرس سایت تنظیم نشده است.");
                }
            });
            return;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(base + "/api/games").openConnection();
                    connection.setConnectTimeout(8000);
                    connection.setReadTimeout(10000);
                    connection.setRequestMethod("GET");
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("Accept", "application/json");

                    int code = connection.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK) {
                        final int status = code;
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                callback.onError("HTTP " + status);
                            }
                        });
                        return;
                    }

                    StringBuilder body = new StringBuilder();
                    InputStream stream = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(stream, StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null)
                        body.append(line);
                    reader.close();

                    JSONArray array = new JSONArray(body.toString());
                    final List<StoreGame> games = new ArrayList<>();
                    for (int i = 0; i < array.length(); i++) {
                        JSONObject json = array.optJSONObject(i);
                        if (json == null)
                            continue;
                        StoreGame game = StoreGame.fromJson(json, base);
                        if (game != null)
                            games.add(game);
                    }

                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            Log.i(TAG, "Loaded " + games.size() + " published games");
                            callback.onLoaded(games);
                        }
                    });
                } catch (Exception e) {
                    Log.w(TAG, "Could not load games: " + e.getMessage());
                    final String message = String.valueOf(e.getMessage());
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onError(message);
                        }
                    });
                } finally {
                    if (connection != null)
                        connection.disconnect();
                }
            }
        }, "ps1-games-catalog").start();
    }
}
