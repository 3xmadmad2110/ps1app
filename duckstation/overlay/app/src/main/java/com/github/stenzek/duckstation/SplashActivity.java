package com.github.stenzek.duckstation;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Only the main .showcase box; no outer margins/header/footer; inside splash intact. */
public class SplashActivity extends Activity {
    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable main = new Runnable() {
        @Override public void run() {
            startActivity(new Intent(SplashActivity.this, GameLauncherActivity.class));
            finish();
        }
    };

    private static final String ONLY_MAIN_BOX_JS =
        "(function(){try{" +
        "var sc=document.querySelector('.showcase');if(!sc)return;" +
        "document.body.innerHTML='';document.body.appendChild(sc);" +
        "document.documentElement.style.cssText='margin:0!important;padding:0!important;background:#05060d;width:100%;height:100%;overflow:hidden';" +
        "document.body.style.cssText='margin:0!important;padding:0!important;background:#05060d;min-height:100vh;min-height:100dvh;display:grid;place-items:center;overflow:hidden';" +
        "sc.style.margin='0';sc.style.flex='none';" +
        "}catch(e){}})();";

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
        s.setDefaultTextEncodingName("UTF-8");
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                android.util.Log.i("PS1Splash", "onPageFinished " + url);
                view.evaluateJavascript(ONLY_MAIN_BOX_JS, null); // only main .showcase box
            }
        });

        android.util.Log.i("PS1Splash", "onCreate splash only main box no margins");
        web.loadUrl("javascript:window.PS1_CAST_ROOT='cast/';");
        web.loadUrl("file:///android_asset/splash.html");

        handler.postDelayed(main, 10000L);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(main);
        if (web != null) { web.removeAllViews(); web.destroy(); }
        super.onDestroy();
    }
}
