package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import ir.tapsell.mediation.Tapsell;
import ir.tapsell.mediation.ad.AdStateListener;
import ir.tapsell.mediation.ad.request.BannerSize;
import ir.tapsell.mediation.ad.request.RequestResultListener;
import ir.tapsell.mediation.ad.show.AdShowCompletionState;
import ir.tapsell.mediation.ad.views.banner.BannerContainer;
import ir.tapsell.mediation.ad.views.ntv.NativeAdView;
import ir.tapsell.mediation.ad.views.ntv.NativeAdViewContainer;
import org.json.JSONObject;
import java.io.*;

final class TekkenPlacements {
    private static final Handler main = new Handler(Looper.getMainLooper());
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
        Slot(Activity a, View anchor) { this(a,anchor,false); }
        Slot(Activity a, View anchor, boolean before) {
            super(a);
            host=a;
            setVisibility(GONE);
            LinearLayout parent=(LinearLayout)anchor.getParent();
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.setMargins(0,dp(14),0,dp(12));
            parent.addView(this,parent.indexOfChild(anchor)+(before?0:1),lp);
        }
        int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
        boolean valid(int t){return t==token && isAttachedToWindow() && getWindowVisibility()==VISIBLE &&
                !host.isFinishing() && !host.isDestroyed() && !inRoom() && ((View)getParent()).isShown();}
        @Override protected void onDetachedFromWindow(){clear();super.onDetachedFromWindow();}
        void clear(){
            token++;
            loading=false;
            removeCallbacks(timeout);
            release(id,kind);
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
                request(t,host.getString(resource));
            },350);
        }
        private void release(String response,int type){
            if(response==null||response.isEmpty())return;
            try{
                if(type==0)Tapsell.destroyBannerAd(response);
                else Tapsell.destroyNativeAd(response);
            }catch(RuntimeException|LinkageError ignored){}
        }
        void request(int t,String zone){
            if(t!=token)return;
            if(!valid(t)){clear();return;}
            final int type=kind;
            AdReport.log(placement,"درخواست");
            RequestResultListener cb=new RequestResultListener(){
                @Override public void onFailure(String msg){main.post(()->{
                    if(t==token&&loading){AdReport.error(placement,msg);clear();}
                });}
                @Override public void onSuccess(String response){main.post(()->{
                    if(t!=token||!loading){
                        if(response!=null&&!response.equals(id))release(response,type);
                        return;
                    }
                    if(!valid(t)){release(response,type);clear();return;}
                    showAd(t,response);
                });}
            };
            try{
                if(type==0)Tapsell.requestBannerAd(zone,BannerSize.BANNER_320_50,host,cb);
                else Tapsell.requestNativeAd(zone,host,cb);
            }catch(RuntimeException|LinkageError e){AdReport.error(placement,e.getClass().getSimpleName());clear();}
        }
        void showAd(int t,String response){
            loading=false;
            removeCallbacks(timeout);
            if(response==null||response.isEmpty()){AdReport.error(placement,"پاسخ خالی");clear();return;}
            AdReport.log(placement,"آماده");
            id=response;
            try{
                setVisibility(VISIBLE);
                SlotEvents events=new SlotEvents(t);
                if(kind==0){
                    BannerContainer banner=new BannerContainer(host);
                    addView(banner,new FrameLayout.LayoutParams(dp(320),dp(50),Gravity.CENTER));
                    Tapsell.showBannerAd(id,banner,host,events);
                }else{
                    Tapsell.showNativeAd(id,nativeCard(kind==2),host,events);
                }
            }catch(RuntimeException|LinkageError e){AdReport.error(placement,e.getClass().getSimpleName());clear();}
        }
        final class SlotEvents implements AdStateListener.Banner,AdStateListener.Native {
            final int generation;
            SlotEvents(int generation){this.generation=generation;}
            @Override public void onAdImpression(){main.post(()->{
                if(generation==token)AdReport.log(placement,"نمایش");
            });}
            @Override public void onAdClicked(){}
            @Override public void onAdFailed(String msg){main.post(()->{
                if(generation==token){AdReport.error(placement,msg);clear();}
            });}
            @Override public void onAdClosed(AdShowCompletionState state){main.post(()->{
                if(generation==token){AdReport.closed(placement,state);clear();}
            });}
        }
        NativeAdView nativeCard(boolean video){
            NativeAdViewContainer root=new NativeAdViewContainer(host);
            LinearLayout card=new LinearLayout(host);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            card.setPadding(dp(12),dp(8),dp(12),dp(10));
            card.setBackground(ArcadeUi.surface(host,0xff302a42,0xff222036,14));
            root.addView(card,-1,-2);
            addView(root,-1,-2);
            TextView sponsor=NetplayUiKit.label(host,"تبلیغات",12,0xffffcb82,"Medium");
            sponsor.setGravity(Gravity.RIGHT);card.addView(sponsor,-1,-2);
            LinearLayout row=new LinearLayout(host);
            row.setBaselineAligned(false);row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0,dp(6),0,dp(8));card.addView(row,-1,-2);
            ImageView logo=new ImageView(host);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            row.addView(logo,dp(50),dp(50));
            LinearLayout text=new LinearLayout(host);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(dp(8),0,dp(8),0);
            row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
            TextView title=NetplayUiKit.label(host,"",15,0xfffaf7ff,"Bold");
            TextView description=NetplayUiKit.label(host,"",13,0xffe6ddf7,"Regular");
            for(TextView line:new TextView[]{title,description}){
                line.setGravity(Gravity.RIGHT);line.setMaxLines(2);
                line.setEllipsize(android.text.TextUtils.TruncateAt.END);
                text.addView(line,-1,-2);
            }
            NativeAdView.Builder builder=new NativeAdView.Builder(root)
                .withLogo(logo).withTitle(title).withDescription(description).withSponsored(sponsor);
            if(video){
                FrameLayout media=new FrameLayout(host);
                int content=Math.max(dp(160),((View)getParent()).getWidth()-dp(24));
                card.addView(media,-1,Math.min(dp(280),content*9/16));
                builder.withMedia(media);
            }
            Button cta=new Button(host);
            cta.setAllCaps(false);cta.setTextSize(13);cta.setTextColor(0xff21142a);
            cta.setBackgroundTintList(null);
            cta.setBackground(NetplayUiKit.buttonBg(host,NetplayUiKit.BTN_ACCENT));
            cta.setMinHeight(dp(44));cta.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            if(video)lp.topMargin=dp(8);
            card.addView(cta,lp);
            return builder.withCtaButton(cta).build();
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
