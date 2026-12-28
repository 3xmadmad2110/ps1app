package com.github.stenzek.duckstation;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Button;
import android.widget.LinearLayout;
import ir.tapsell.plus.*;
import ir.tapsell.plus.model.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class TekkenAdCheck {
    final Activity a;
    final Button button;
    int serial;
    static volatile boolean initialized;
    TekkenAdCheck(Activity host, LinearLayout menu){
        a=host;
        button=new Button(a);
        button.setTextColor(0xff171c29);
        button.setBackgroundColor(0xffffc74c);
        button.setText("تست تبلیغ جایزه‌دار");
        menu.addView(button,1,new LinearLayout.LayoutParams(-1,-2));
        button.setOnClickListener(v->start());
        // Remove the obsolete user-supplied value from the 4.40 test build.
        a.getSharedPreferences("adtest",0).edit().remove("app").apply();
    }
    boolean alive(int id){return serial==id&&!a.isFinishing()&&!a.isDestroyed();}
    void finish(int id,String message){
        a.runOnUiThread(()->{
            if(!alive(id))return;
            serial++;
            button.setEnabled(true);
            button.setText("تست تبلیغ جایزه‌دار");
            if(message!=null)new AlertDialog.Builder(a).setTitle("آزمایش تپسل").setMessage(message).setPositiveButton("باشه",null).show();
        });
    }
    void start(){
        final int id=++serial;
        button.setEnabled(false);button.setText("اتصال به تپسل…");
        button.postDelayed(()->{if(!button.isEnabled()&&alive(id))finish(id,"زمان اتصال تمام شد. اینترنت و دسترسی به تپسل را بررسی کن.");},45000);
        if(initialized){request(id);return;}
        AtomicBoolean once=new AtomicBoolean();
        try{
            TapsellPlus.initialize(a,a.getString(R.string.tekken_tapsell_key),new TapsellPlusInitListener(){
                public void onInitializeSuccess(AdNetworks n){
                    if(once.compareAndSet(false,true)){initialized=true;a.runOnUiThread(()->request(id));}
                }
                public void onInitializeFailed(AdNetworks n,AdNetworkError e){
                    if(!once.get())finish(id,"راه‌اندازی تپسل ناموفق بود. اتصال و شناسه برنامه را بررسی کن.");
                }
            });
        }catch(Exception|LinkageError e){finish(id,"خطای راه‌اندازی • "+e.getClass().getSimpleName());}
    }
    void request(int id){
        if(!alive(id))return;
        button.setText("دریافت ویدیو…");
        try{
            TapsellPlus.requestRewardedVideoAd(a,a.getString(R.string.tekken_tapsell_zone),new AdRequestCallback(){
                public void error(String msg){finish(id,"ویدیو دریافت نشد. ممکن است جایگاه هنوز فعال نباشد یا تبلیغی موجود نباشد.\n"+msg);}
                public void response(TapsellPlusAdModel model){
                    a.runOnUiThread(()->{
                        if(!alive(id))return;
                        int ready=++serial;
                        button.setText("ویدیو آماده است");
                        new AlertDialog.Builder(a).setTitle("ویدیوی جایزه‌دار آماده است")
                        .setMessage("این تست فقط دریافت پیام پاداش را بررسی می‌کند. زمان بازی حسابت تغییر نمی‌کند.")
                        .setOnCancelListener(d->finish(ready,null))
                        .setNegativeButton("لغو",(d,i)->finish(ready,null))
                        .setPositiveButton("تماشا",(d,i)->show(ready,model.getResponseId())).show();
                    });
                }
            });
        }catch(Exception|LinkageError e){finish(id,"خطای دریافت • "+e.getClass().getSimpleName());}
    }
    void show(int id,String response){
        if(!alive(id))return;
        AtomicBoolean rewarded=new AtomicBoolean();
        button.setText("بررسی پاداش…");
        try{
            TapsellPlus.showRewardedVideoAd(a,response,new AdShowListener(){
                public void onRewarded(TapsellPlusAdModel m){rewarded.set(true);}
                public void onClosed(TapsellPlusAdModel m){
                    button.postDelayed(()->finish(id,rewarded.get()?"پاداش آزمایشی از تپسل دریافت شد.":"ویدیو بسته شد و پیام پاداش دریافت نشد."),1200);
                }
                public void onError(TapsellPlusErrorModel e){finish(id,"نمایش تبلیغ ناموفق بود.");}
            });
        }catch(Exception|LinkageError e){finish(id,"خطای نمایش • "+e.getClass().getSimpleName());}
    }
}
