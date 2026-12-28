package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import ir.tapsell.plus.*;
import ir.tapsell.plus.model.*;
import org.json.JSONObject;
import java.util.ArrayList;
import java.io.*;

final class TekkenPlacements {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ArrayList<Runnable[]> waiting = new ArrayList<>();
    private static int attempt;
    private static boolean ready;
    private static JSONObject policy;

    static JSONObject settings(Context c) {
        if (policy == null) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    c.getAssets().open("tekken-ads.json"), "UTF-8"))) {
                StringBuilder b = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) b.append(line);
                policy = new JSONObject(b.toString());
            } catch (Exception e) { policy = new JSONObject(); }
        }
        return policy;
    }

    static void init(Activity a, Runnable ok, Runnable fail) {
        if (ready) { ok.run(); return; }
        waiting.add(new Runnable[]{ok,fail});
        if (waiting.size() > 1) return;
        int n = ++attempt;
        main.postDelayed(() -> finish(n,false), 12000);
        try {
            TapsellPlus.initialize(a,a.getString(R.string.tekken_tapsell_key),new TapsellPlusInitListener(){
                public void onInitializeSuccess(AdNetworks network){main.post(() -> finish(n,true));}
                public void onInitializeFailed(AdNetworks network,AdNetworkError error){main.post(() -> finish(n,false));}
            });
        } catch (Exception|LinkageError e) { finish(n,false); }
    }

    private static void finish(int n,boolean success) {
        if (n != attempt || waiting.isEmpty()) return;
        ready = success;
        ArrayList<Runnable[]> pending = new ArrayList<>(waiting);
        waiting.clear();
        for (Runnable[] callbacks:pending) callbacks[success ? 0 : 1].run();
    }

    static boolean inRoom() {
        NetplayOnlineClient cl = NetplayOnlineClient.peek();
        return cl != null && cl.currentRoomState() != null;
    }

    static boolean enabled(Activity a,String key) {
        return TekkenFriends.active(a) && settings(a).optBoolean(key,false)
                && !a.isFinishing() && !a.isDestroyed() && !inRoom();
    }

    static final class Slot extends FrameLayout {
        final Activity host;
        int token,kind;
        String id;
        Slot(Activity a, View anchor) {
            super(a);
            host=a;
            setVisibility(GONE);
            LinearLayout parent=(LinearLayout)anchor.getParent();
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.setMargins(0,dp(14),0,dp(12));
            parent.addView(this,parent.indexOfChild(anchor)+1,lp);
        }
        int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
        boolean valid(int t){return t==token && isAttachedToWindow() && getWindowVisibility()==VISIBLE &&
                !host.isFinishing() && !host.isDestroyed() && !inRoom() && ((View)getParent()).isShown();}
        @Override protected void onDetachedFromWindow(){clear();super.onDetachedFromWindow();}
        void clear(){
            token++;
            try {
                if(id!=null && kind==0) TapsellPlus.destroyStandardBanner(host,id,this);
                else if(id!=null) TapsellPlus.destroyNativeBanner(host,id);
            } catch(Exception|LinkageError ignored){}
            id=null;
            removeAllViews();
            setVisibility(GONE);
        }
        void load(String key,int resource,int type){
            clear();
            if(!enabled(host,key))return;
            if(type==2){
                ActivityManager am=(ActivityManager)host.getSystemService(Context.ACTIVITY_SERVICE);
                if(am==null || am.isLowRamDevice() || am.getMemoryClass()<192 || Build.VERSION.SDK_INT<26)return;
            }
            kind=type;
            int t=token;
            postDelayed(()->{
                if(!valid(t))return;
                if(kind==0 && ((View)getParent()).getWidth()<dp(320))return;
                init(host,()->request(t,host.getString(resource)),()->{});
            },350);
        }
        void request(int t,String zone){
            if(!valid(t))return;
            AdRequestCallback cb=new AdRequestCallback(){
                public void error(String msg){main.post(()->{if(t==token)clear();});}
                public void response(TapsellPlusAdModel m){main.post(()->{
                    if(valid(t) && m!=null)showAd(t,m.getResponseId());
                });}
            };
            try{
                if(kind==1)TapsellPlus.requestNativeAd(host,zone,cb);
                else if(kind==2)TapsellPlus.requestNativeVideo(host,zone,cb);
                else TapsellPlus.requestStandardBannerAd(host,zone,TapsellPlusBannerType.BANNER_320x50,cb);
            }catch(Exception|LinkageError e){clear();}
        }
        void showAd(int t,String response){
            if(response==null || response.isEmpty())return;
            id=response;
            AdShowListener listener=new AdShowListener(){
                @Override public void onError(TapsellPlusErrorModel e){main.post(()->{if(t==token)clear();});}
            };
            try{
                setVisibility(VISIBLE);
                if(kind==0)TapsellPlus.showStandardBannerAd(host,id,this,listener);
                else{
                    LinearLayout card=new LinearLayout(host);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackgroundColor(0xff202a40);
                    TextView heading=new TextView(host);
                    heading.setText("تبلیغات");
                    heading.setTextColor(0xffffcc65);
                    heading.setGravity(Gravity.CENTER);
                    card.addView(heading,-1,dp(26));
                    FrameLayout body=new FrameLayout(host);
                    card.addView(body,-1,-2);
                    addView(card,-1,-2);
                    if(kind==1){
                        AdHolder holder=TapsellPlus.createAdHolder(host,body,R.layout.tapsell_small_content_banner_ad_template);
                        if(holder==null){clear();return;}
                        TapsellPlus.showNativeAd(host,id,holder,listener);
                    }else{
                        TapsellPlusVideoAdHolder holder=new TapsellPlusVideoAdHolder.Builder()
                            .setAdContainer(body).setAutoStartVideo(false).setMuteVideo(true)
                            .setFullscreenBtnEnabled(false).build();
                        TapsellPlus.showNativeVideo(host,id,holder,listener);
                    }
                }
            }catch(Exception|LinkageError e){clear();}
        }
    }

    static void lobby(Activity a,LinearLayout column){
        if(!TekkenFriends.active(a))return;
        Slot slot=new Slot(a,column.getChildAt(column.getChildCount()-1));
        slot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){slot.load("lobby",R.string.tekken_native_lobby,1);}
            public void onViewDetachedFromWindow(View v){}
        });
        if(slot.isAttachedToWindow())slot.load("lobby",R.string.tekken_native_lobby,1);
    }

    static SharedPreferences prefs(Context c){return c.getSharedPreferences("tekkenAdLimits",0);}
    static void rewarded(Context c){prefs(c).edit().putLong("last",System.currentTimeMillis()).apply();}
    static boolean eligible(Activity a){
        SharedPreferences p=prefs(a);
        long now=System.currentTimeMillis(),last=p.getLong("last",0);
        JSONObject s=settings(a);
        return enabled(a,"interstitial") && now-last>=Math.max(10,s.optInt("gap",10))*60000L
            && (now/86400000!=p.getLong("day",0) || p.getInt("count",0)<Math.min(5,s.optInt("cap",5)));
    }
    static void onReturn(GameLauncherActivity a){
        if(!eligible(a))return;
        long deadline=SystemClock.elapsedRealtime()+2200;
        init(a,()->{
            if(!a.canShowReturnAd() || SystemClock.elapsedRealtime()>deadline)return;
            try{
                TapsellPlus.requestInterstitialAd(a,a.getString(R.string.tekken_interstitial),new AdRequestCallback(){
                    public void error(String e){}
                    public void response(TapsellPlusAdModel m){main.post(()->{
                        if(m==null || SystemClock.elapsedRealtime()>deadline || !a.canShowReturnAd() || !eligible(a))return;
                        try{
                            TapsellPlus.showInterstitialAd(a,m.getResponseId(),new AdShowListener(){
                                @Override public void onOpened(TapsellPlusAdModel ad){
                                    SharedPreferences p=prefs(a);
                                    long now=System.currentTimeMillis(),day=now/86400000;
                                    int count=p.getLong("day",0)==day?p.getInt("count",0):0;
                                    p.edit().putLong("last",now).putLong("day",day).putInt("count",count+1).apply();
                                }
                            });
                        }catch(Exception|LinkageError ignored){}
                    });}
                });
            }catch(Exception|LinkageError ignored){}
        },()->{});
    }
}
