package com.github.stenzek.duckstation;

import android.app.*;
import android.net.*;
import android.os.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class InternetGuard extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Activity current,pausedByUs;
    private AlertDialog blocker;
    private Network verified;
    private long checked,missing=-1,nextTry;
    private boolean testing;
    private final Runnable tick=this::check;

    @Override public void onCreate(){
        super.onCreate();
        CrashChoice.start(this);
        if(TekkenFriends.active(this))registerActivityLifecycleCallbacks(this);
    }
    private Network transport(){
        ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        if(cm==null)return null;
        Network n=cm.getActiveNetwork();
        if(n==null)return null;
        NetworkCapabilities caps=cm.getNetworkCapabilities(n);
        return caps!=null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)?n:null;
    }
    static boolean ready(Activity a){
        InternetGuard g=(InternetGuard)a.getApplication();
        return !TekkenFriends.active(a) || (g.verified!=null && g.verified.equals(g.transport())
            && SystemClock.elapsedRealtime()-g.checked<30000);
    }
    private boolean probe(Network n){
        for(String url:new String[]{"https://farsipsx.ir/","https://github.com/"}){
            HttpsURLConnection c=null;
            try{
                c=(HttpsURLConnection)n.openConnection(new URL(url));
                c.setConnectTimeout(1800);
                c.setReadTimeout(1800);
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setRequestMethod("HEAD");
                if(c.getResponseCode()>=200)return true;
            }catch(java.io.IOException | RuntimeException ignored){}
            finally{if(c!=null)c.disconnect();}
        }
        return false;
    }
    private void check(){
        ui.removeCallbacks(tick);
        Activity a=current;
        if(a==null || a.isDestroyed() || a.isFinishing())return;
        long now=SystemClock.elapsedRealtime();
        Network n=transport();
        if(n==null || !n.equals(verified))verified=null;
        if(n!=null && !testing && now>=nextTry && (verified==null || now-checked>=20000)){
            testing=true;
            worker.execute(()->{
                boolean ok=probe(n);
                ui.post(()->{
                    testing=false;
                    if(n.equals(transport())){
                        if(ok){verified=n;checked=SystemClock.elapsedRealtime();}
                        else {
                            verified=null;
                            nextTry=SystemClock.elapsedRealtime()+3500;
                            if(blocker!=null)blocker.setMessage("دسترسی به اینترنت تأیید نشد. اتصال را بررسی کن.");
                        }
                    }
                    ui.removeCallbacks(tick);
                    ui.postDelayed(tick,ok?0:1500);
                });
            });
        }
        if(ready(a)){
            missing=-1;
            unblock();
            if(a instanceof SplashActivity)((SplashActivity)a).connected();
        }else{
            if(missing<0)missing=now;
            if((n==null && !(a instanceof EmulationActivity)) || now-missing>=
                (a instanceof EmulationActivity?5000:a instanceof SplashActivity?3500:0))block(a);
        }
        ui.postDelayed(tick,1000);
    }
    private void block(Activity a){
        if(a instanceof EmulationActivity && !((EmulationActivity)a).isOnlineGame()
                && AndroidHostInterface.hasInstance()){
            AndroidHostInterface host=AndroidHostInterface.getInstance();
            if(host.isEmulationThreadRunning() && !host.isEmulationThreadPaused()){
                host.pauseEmulationThread(true);
                pausedByUs=a;
            }
        }
        if(blocker!=null)return;
        blocker=new AlertDialog.Builder(a).setTitle("اتصال اینترنت لازم است")
            .setMessage("وای‌فای یا دادهٔ همراه را روشن کن. با برقراری اتصال، برنامه خودکار ادامه پیدا می‌کند.")
            .setCancelable(false).setPositiveButton("تلاش مجدد",null)
            .setNegativeButton("خروج",(d,i)->a.finishAffinity()).show();
        blocker.getButton(-1).setOnClickListener(v->{
            if(blocker!=null)blocker.setMessage(transport()==null?"هنوز به شبکه وصل نیستی.":"در حال بررسی اینترنت…");
            nextTry=0; check();
        });
    }
    private void dismiss(){
        if(blocker!=null){blocker.dismiss();blocker=null;}
    }
    private void unblock(){
        dismiss();
        if(pausedByUs==current){
            pausedByUs=null;
            if(AndroidHostInterface.hasInstance() && !((EmulationActivity)current).isOnlineGame()){
                AndroidHostInterface host=AndroidHostInterface.getInstance();
                if(host.isEmulationThreadRunning() && host.isEmulationThreadPaused())host.pauseEmulationThread(false);
            }
        }
    }
    public void onActivityResumed(Activity a){
        if(!a.getClass().getName().startsWith("com.github.stenzek.duckstation."))return;
        if(current!=a)dismiss();
        if(a instanceof SplashActivity && verified!=null && SystemClock.elapsedRealtime()-checked>=5000)verified=null;
        current=a;check();
    }
    public void onActivityPaused(Activity a){
        if(current==a){current=null;ui.removeCallbacks(tick);dismiss();}
    }
    public void onActivityDestroyed(Activity a){if(pausedByUs==a)pausedByUs=null;}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
