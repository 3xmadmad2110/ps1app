package com.github.stenzek.duckstation;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Entirely local, full-screen opening animation. It shows the "Arcade Grid"
 * artwork from assets/splash.html and then hands over to the game launcher.
 */
public class SplashActivity extends Activity {
    private static final String TAG = "PS1Splash";
    private static final long SPLASH_MS = 5000L;
    private static final long FALLBACK_MS = 6000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView webView;
    private boolean launched,elapsed,pendingLaunch;
    private EntryAd ad;
    void connected(){
        if(launched)return;
        if(pendingLaunch){continueLaunch();return;}
        if(ad==null)connect();
        else if(elapsed && hasWindowFocus())launchGame();
    }
    private void connect(){
        if(!InternetGuard.ready(this))return;
        if(ad==null){
            ad=new EntryAd(this,"splash");
            ad.prepare();
        }
        if(elapsed && hasWindowFocus())launchGame();
    }

    private final Runnable launchRunnable = new Runnable() {
        @Override
        public void run() {
            elapsed=true;
            launchGame();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "onCreate arcade grid splash");

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.BLACK);
        applyImmersiveMode();

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setLongClickable(false);
        webView.setHapticFeedbackEnabled(false);
        webView.setFocusable(false);
        webView.setClickable(false);
        webView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                return true;
            }
        });

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(false);
        settings.setDomStorageEnabled(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                Log.i(TAG, "onPageFinished " + url);
                if (url != null && url.contains("splash.html")) {
                    handler.removeCallbacks(launchRunnable);
                    handler.postDelayed(launchRunnable, SPLASH_MS);
                }
            }
        });

        setContentView(webView);
        webView.loadUrl("file:///android_asset/splash.html");
        handler.postDelayed(launchRunnable, FALLBACK_MS);
        connect();
    }

    private void applyImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void launchGame() {
        if(launched || isFinishing() || isDestroyed() || !hasWindowFocus())return;
        if(!InternetGuard.ready(this)){if(ad!=null)ad.cancel();ad=null;return;}
        if(ad==null){connect();return;}
        ad.proceed(0,this::continueLaunch);
    }
    private void continueLaunch(){
        if(launched || isFinishing() || isDestroyed())return;
        pendingLaunch=true;
        if(!hasWindowFocus())return;
        if(!InternetGuard.ready(this)){pendingLaunch=false;ad=null;connect();return;}
        launched = true;
        handler.removeCallbacks(launchRunnable);
        Intent dest=new Intent(this,GameLauncherActivity.class);
        android.net.Uri link=getIntent().getData();
        if(link!=null&&"farsipsx".equals(link.getScheme())&&"friend".equals(link.getHost())&&link.getLastPathSegment()!=null&&link.getLastPathSegment().matches("[A-Za-z0-9_]{2,40}")){
            dest.setAction("ps1.social").putExtra("kind","profile").putExtra("peer",link.getLastPathSegment());
        }
        startActivity(dest);
        overridePendingTransition(0, 0);
        finish();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveMode();
            if(pendingLaunch)continueLaunch();
            else if(elapsed && !launched)launchGame();
        }
    }

    @Override
    public void onBackPressed() {
        // A deliberate back press should not skip the opening animation.
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if(ad!=null)ad.cancel();
        
        if (webView != null) {
            webView.stopLoading();
            if (webView.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) webView.getParent()).removeView(webView);
            }
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
