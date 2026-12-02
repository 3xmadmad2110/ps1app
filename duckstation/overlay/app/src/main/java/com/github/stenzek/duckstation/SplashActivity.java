package com.github.stenzek.duckstation;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebSettings;
import android.webkit.WebView;

/**
 * farsipsx splash — same web splash-3d.js + cast/ system, 10 real characters.
 */
public class SplashActivity extends Activity {
    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable main = new Runnable() {
        @Override public void run() {
            startActivity(new Intent(SplashActivity.this, GameLauncherActivity.class));
            finish();
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        web = findViewById(R.id.splashWeb);
        web.setBackgroundColor(0xFF05060D);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        web.loadUrl("javascript:window.PS1_CAST_ROOT='cast/';");
        web.loadUrl("file:///android_asset/splash.html");

        handler.postDelayed(main, 3200L);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(main);
        if (web != null) { web.removeAllViews(); web.destroy(); }
        super.onDestroy();
    }
}
