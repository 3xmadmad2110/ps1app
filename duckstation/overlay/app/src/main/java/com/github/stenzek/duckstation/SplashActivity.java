package com.github.stenzek.duckstation;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Initial splash: only the .showcase box; keep it visible long enough + log DOM. */
public class SplashActivity extends Activity {
    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable main = new Runnable() {
        @Override public void run() {
            startActivity(new Intent(SplashActivity.this, GameLauncherActivity.class));
            finish();
        }
    };

    // isolate .showcase + return a JSON snapshot for live verification
    private static final String ONLY_SHOWCASE_JS =
        "(function(){try{" +
        "var sc=document.querySelector('.showcase');" +
        "if(!sc)return JSON.stringify({ok:false,reason:'no showcase'});" +
        "document.body.innerHTML='';" +
        "document.body.appendChild(sc);" +
        "document.documentElement.style.cssText='margin:0;background:#05060d;width:100%;height:100%';" +
        "document.body.style.cssText='margin:0;padding:0;background:#05060d;min-height:100vh;min-height:100dvh;display:grid;place-items:center;overflow:hidden';" +
        "sc.style.margin='0';sc.style.flex='none';" +
        "var r=sc.getBoundingClientRect();" +
        "return JSON.stringify({ok:true,theme:sc.getAttribute('data-theme')||'',tag:(sc.querySelector('.stage-tag')||{}).textContent||'',htmlLen:sc.innerHTML.length,props:sc.querySelectorAll('.prop').length,figure:!!sc.querySelector('.figure-img'),bodyChildren:document.body.children.length,w:Math.round(r.width),h:Math.round(r.height)});" +
        "}catch(e){return JSON.stringify({ok:false,err:String(e)})}})();";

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

        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                android.util.Log.i("PS1Splash", "onPageFinished " + url);
                view.evaluateJavascript(ONLY_SHOWCASE_JS, new ValueCallback<String>() {
                    @Override public void onReceiveValue(String value) {
                        android.util.Log.i("PS1Splash", "only .showcase " + value);
                    }
                });
            }
        });

        android.util.Log.i("PS1Splash", "onCreate load splash.html only-showcase");
        web.loadUrl("javascript:window.PS1_CAST_ROOT='cast/';");
        web.loadUrl("file:///android_asset/splash.html");

        // اسپلش فقط کادر؛ کمی بمان + شخصیت‌ها تغییر کنند، بعد GameLauncher
        handler.postDelayed(main, 10000L);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(main);
        if (web != null) { web.removeAllViews(); web.destroy(); }
        super.onDestroy();
    }
}
