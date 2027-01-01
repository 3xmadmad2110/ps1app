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
        boolean loading;
        final Runnable timeout=()->{
            if(loading){AdReport.error(this.placement,"پایان مهلت دریافت");clear();}
        };
        String id,placement;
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
            loading=false;
            removeCallbacks(timeout);
            try {
                if(id!=null && kind==0) TapsellPlus.destroyStandardBanner(host,id,this);
                else if(id!=null) TapsellPlus.destroyNativeBanner(host,id);
            } catch(Exception|LinkageError ignored){}
            id=null;
            removeAllViews();
            setVisibility(GONE);
        }
        void load(String key,int resource,int type){
            if(key.equals(placement)&&type==kind&&(loading||id!=null)&&enabled(host,key))return;
            clear();
            placement=key;
            if(!enabled(host,key)){AdReport.log(key,"غیرفعال یا داخل روم");return;}
            if(type==2){
                ActivityManager am=(ActivityManager)host.getSystemService(Context.ACTIVITY_SERVICE);
                if(am==null || am.isLowRamDevice() || am.getMemoryClass()<192 || Build.VERSION.SDK_INT<26){AdReport.log(key,"محدودیت حافظه یا نسخه اندروید");return;}
            }
            kind=type;
            int t=token;
            loading=true;
            postDelayed(timeout,25000);
            postDelayed(()->{
                if(t!=token)return;
                if(!valid(t)){clear();return;}
                View parent=(View)getParent();
                if(kind==0 && parent.getWidth()-parent.getPaddingLeft()-parent.getPaddingRight()<dp(320)){
                    AdReport.log(key,"عرض کمتر از ۳۲۰");clear();return;
                }
                init(host,()->request(t,host.getString(resource)),()->{
                    if(t==token){AdReport.error(key,"راه‌اندازی");clear();}
                });
            },350);
        }
        void request(int t,String zone){
            if(t!=token)return;
            if(!valid(t)){clear();return;}
            AdReport.log(placement,"درخواست");
            AdRequestCallback cb=new AdRequestCallback(){
                public void error(String msg){main.post(()->{if(t==token&&loading){AdReport.error(placement,msg);clear();}});}
                public void response(TapsellPlusAdModel m){main.post(()->{
                    if(t!=token||!loading)return;
                    if(!valid(t)){clear();return;}
                    showAd(t,m==null?null:m.getResponseId());
                });}
            };
            try{
                if(kind==1)TapsellPlus.requestNativeAd(host,zone,cb);
                else if(kind==2)TapsellPlus.requestNativeVideo(host,zone,cb);
                else TapsellPlus.requestStandardBannerAd(host,zone,TapsellPlusBannerType.BANNER_320x50,cb);
            }catch(Exception|LinkageError e){AdReport.error(placement,e.getClass().getSimpleName());clear();}
        }
        void showAd(int t,String response){
            loading=false;
            removeCallbacks(timeout);
            if(response==null || response.isEmpty()){AdReport.error(placement,"پاسخ خالی");clear();return;}
            AdReport.log(placement,"آماده");
            id=response;
            AdShowListener listener=new AdShowListener(){
                @Override public void onOpened(TapsellPlusAdModel m){if(t==token)AdReport.log(placement,"نمایش");}
                @Override public void onError(TapsellPlusErrorModel e){main.post(()->{if(t==token){AdReport.error(placement,"نمایش ناموفق");clear();}});}
            };
            try{
                setVisibility(VISIBLE);
                if(kind==0)TapsellPlus.showStandardBannerAd(host,id,this,listener);
                else{
                    LinearLayout card=new LinearLayout(host);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setBackground(ArcadeUi.surface(host,0xff302a42,0xff222036,14));
                    TextView heading=new TextView(host);
                    heading.setText("تبلیغات");
                    heading.setTextColor(0xffffcc65);
                    heading.setGravity(Gravity.CENTER);
                    card.addView(heading,-1,dp(26));
                    FrameLayout body=new FrameLayout(host);
                    // The small native template has a transparent root and a dark title.
                    if(kind==1)body.setBackgroundColor(0xfffafaff);
                    card.addView(body,-1,-2);
                    addView(card,-1,-2);
                    if(kind==1){
                        AdHolder holder=TapsellPlus.createAdHolder(host,body,R.layout.tapsell_small_content_banner_ad_template);
                        if(holder==null){AdReport.error(placement,"قالب تبلیغ موجود نیست");clear();return;}
                        TapsellPlus.showNativeAd(host,id,holder,listener);
                    }else{
                        TapsellPlusVideoAdHolder holder=new TapsellPlusVideoAdHolder.Builder()
                            .setAdContainer(body).setAutoStartVideo(false).setMuteVideo(true)
                            .setFullscreenBtnEnabled(false).build();
                        TapsellPlus.showNativeVideo(host,id,holder,listener);
                    }
                }
            }catch(Exception|LinkageError e){AdReport.error(placement,e.getClass().getSimpleName());clear();}
        }
    }

    static Slot lobby(Activity a,LinearLayout column){
        if(!TekkenFriends.active(a))return null;
        Slot slot=new Slot(a,column.getChildAt(column.getChildCount()-1));
        slot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){slot.load("lobby",R.string.tekken_native_lobby,1);}
            public void onViewDetachedFromWindow(View v){}
        });
        if(slot.isAttachedToWindow()&&column.isShown())slot.load("lobby",R.string.tekken_native_lobby,1);
        return slot;
    }

    static SharedPreferences prefs(Context c){return c.getSharedPreferences("tekkenAdLimits",0);}
    static void rewarded(Context c){prefs(c).edit().putLong("last",System.currentTimeMillis()).apply();}
    static boolean eligible(Activity a,String key){
        SharedPreferences p=prefs(a);
        long now=System.currentTimeMillis(),last=Math.max(p.getLong("last",0),p.getLong(key+"Last",0));
        JSONObject s=settings(a);
        return enabled(a,"interstitial") && now-last>=Math.max(10,s.optInt("gap",10))*60000L
            && (now/86400000!=p.getLong("day",0) || p.getInt("count",0)<Math.min(5,s.optInt("cap",5)));
    }
}
