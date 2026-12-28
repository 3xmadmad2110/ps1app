package com.github.stenzek.duckstation;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.*;
import ir.tapsell.plus.*;
import ir.tapsell.plus.model.*;

final class EntryAd {
    final Activity a;
    final String key;
    final Handler ui=new Handler(Looper.getMainLooper());
    String response;
    boolean failed,showing,ended,opened;
    Runnable next;
    EntryAd(Activity a,String key){this.a=a;this.key=key;}
    boolean alive(){return !ended && !a.isFinishing() && !a.isDestroyed();}
    void prepare(){
        if(!TekkenPlacements.eligible(a,key)){
            failed=true;AdReport.log(key,"محدودیت نمایش یا حضور در روم");return;
        }
        AdReport.log(key,"راه‌اندازی");
        TekkenPlacements.init(a,()->{
            if(!alive())return;
            AdReport.log(key,"درخواست");
            try{
                TapsellPlus.requestInterstitialAd(a,a.getString(R.string.tekken_interstitial),new AdRequestCallback(){
                    public void error(String msg){ui.post(()->fail(msg));}
                    public void response(TapsellPlusAdModel m){ui.post(()->{
                        if(!alive() || showing)return;
                        if(m==null || m.getResponseId()==null){fail("پاسخ خالی");return;}
                        response=m.getResponseId();
                        AdReport.log(key,"آماده");
                        if(next!=null)display();
                    });}
                });
            }catch(RuntimeException|LinkageError e){fail(e.getClass().getSimpleName());}
        },()->fail("راه‌اندازی تپسل"));
    }
    void proceed(int wait,Runnable action){
        if(!alive() || next!=null)return;
        next=action;
        if(failed){finish();return;}
        if(response!=null){display();return;}
        if(wait==0){fail("تا پایان اسپلش آماده نشد");return;}
        ui.postDelayed(()->{if(!showing)fail("مهلت دریافت تمام شد");},wait);
    }
    void display(){
        if(!alive()||showing)return;
        if(!a.hasWindowFocus() || !TekkenPlacements.eligible(a,key)){finish();return;}
        showing=true;
        ui.postDelayed(this::checkShow,4500);
        try{
            TapsellPlus.showInterstitialAd(a,response,new AdShowListener(){
                public void onOpened(TapsellPlusAdModel m){ui.post(()->{
                    if(!alive() || opened)return;
                    opened=true;
                    AdReport.log(key,"نمایش");
                    SharedPreferences p=TekkenPlacements.prefs(a);
                    long now=System.currentTimeMillis(),day=now/86400000;
                    int count=p.getLong("day",0)==day?p.getInt("count",0):0;
                    p.edit().putLong(key+"Last",now).putLong("day",day).putInt("count",count+1).apply();
                });}
                public void onClosed(TapsellPlusAdModel m){ui.post(()->{if(alive()){AdReport.log(key,"بسته شد");finish();}});}
                public void onError(TapsellPlusErrorModel e){ui.post(()->fail("نمایش ناموفق"));}
            });
        }catch(RuntimeException|LinkageError e){fail(e.getClass().getSimpleName());}
    }
    private void checkShow(){
        if(!alive())return;
        if(!a.hasWindowFocus()){ui.postDelayed(this::checkShow,1000);return;}
        if(!opened)fail("نمایش شروع نشد");
    }
    void fail(String why){
        if(!alive())return;
        failed=true;AdReport.error(key,why);
        if(next!=null)finish();
    }
    void cancel(){ended=true;ui.removeCallbacksAndMessages(null);next=null;}
    void finish(){Runnable done=next;cancel();if(done!=null)done.run();}
}
