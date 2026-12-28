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
    static java.lang.ref.WeakReference<TekkenAdCheck> current=new java.lang.ref.WeakReference<>(null);
    final NetplayOnlineClient cl;
    final android.widget.TextView label;
    final String user;
    String ticket="";
    boolean busy;
    int bonus;
    static void attach(android.content.Context c,LinearLayout menu,NetplayOnlineClient client){
        while(c instanceof android.content.ContextWrapper&&!(c instanceof Activity))c=((android.content.ContextWrapper)c).getBaseContext();
        if(c instanceof Activity)new TekkenAdCheck((Activity)c,menu,client);
    }
    static void send(NetplayOnlineClient cl,String op,String t){
        try{cl.send(new org.json.JSONObject().put("op",op).put("ticket",t));}catch(org.json.JSONException ignored){}
    }
    static android.content.SharedPreferences prefs(android.content.Context c){return c.getSharedPreferences("tekkenTime",0);}
    static void sync(android.content.Context c,NetplayOnlineClient cl){
        String t=prefs(c).getString(cl.savedUsername(),"");
        send(cl,t.isEmpty()?"tt_time":"tt_pay",t);
    }
    TekkenAdCheck(Activity host,LinearLayout menu,NetplayOnlineClient client){
        a=host;cl=client;user=client.savedUsername();current=new java.lang.ref.WeakReference<>(this);
        int pad=(int)(12*a.getResources().getDisplayMetrics().density);
        LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad,pad,pad,pad);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xff192640);bg.setCornerRadius(1.5f*pad);box.setBackground(bg);
        label=new android.widget.TextView(a);label.setTextColor(0xfff1f5ff);label.setTextSize(15);
        label.setGravity(17);label.setPadding(0,0,0,pad);label.setText("دریافت زمان آنلاین…");box.addView(label);
        button=new Button(a);button.setTextColor(0xff171c29);button.setBackgroundColor(0xffffc74c);
        button.setText("تازه‌سازی زمان");box.addView(button,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=pad;menu.addView(box,lp);
        button.setOnClickListener(v->{
            if(busy)return;
            if(bonus<=0||prefs(a).contains(user)){sync(a,cl);return;}
            busy=true;button.setEnabled(false);button.setText("دریافت مجوز…");
            int wait=++serial;button.postDelayed(()->{if(alive(wait)&&busy)finish(wait,"سرور پاسخ نداد. دوباره تلاش کن.");},12000);
            send(cl,"tt_ad","");
        });
        sync(a,cl);
    }
    static void receive(android.content.Context c,NetplayOnlineClient cl,org.json.JSONObject m){
        if(!m.has("ttLeft"))return;
        String u=cl.savedUsername(),ack=m.optString("ttAck","");
        if(!ack.isEmpty()&&ack.equals(prefs(c).getString(u,""))){
            prefs(c).edit().remove(u).apply();
            android.widget.Toast.makeText(c,m.optString("ttMsg"),android.widget.Toast.LENGTH_LONG).show();
        }
        TekkenAdCheck v=current.get();
        if(v==null||!v.user.equals(u)||v.a.isDestroyed()||v.a.isFinishing())return;
        int left=m.optInt("ttLeft");
        v.label.setText(left<0?"زمان آنلاین نامحدود":"زمان آنلاین امروز  •  "+(left/60)+" دقیقه و "+(left%60)+" ثانیه"+"\nبازنشانی ساعت ۰۰:۰۰ به وقت ایران");
        v.bonus=m.optInt("ttBonus");
        String t=m.optString("ttTicket","");
        if(!t.isEmpty()&&v.busy&&v.button.isAttachedToWindow()){
            v.ticket=t;v.start();return;
        }
        if(m.optBoolean("ttDenied")){v.finish(v.serial,m.optString("ttMsg"));return;}
        if(!v.busy){
            boolean pending=prefs(c).contains(u);
            v.button.setText(pending?"پیگیری پاداش":v.bonus>0?"تماشای تبلیغ  •  +"+v.bonus+" دقیقه":"پاداش امروز در دسترس نیست");
            v.button.setEnabled(pending||v.bonus>0);
        }
    }
    boolean alive(int id){return serial==id&&!a.isFinishing()&&!a.isDestroyed();}
    void finish(int id,String message){
        a.runOnUiThread(()->{
            if(!alive(id))return;
            serial++;
            busy=false;button.setEnabled(true);button.setText("تازه‌سازی زمان");bonus=0;sync(a,cl);
            if(message!=null)new AlertDialog.Builder(a).setTitle("زمان آنلاین تیکن ۳").setMessage(message).setPositiveButton("باشه",null).show();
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
                        if(!button.isAttachedToWindow()||!button.hasWindowFocus()){finish(id,null);return;}int ready=++serial;
                        button.setText("ویدیو آماده است");
                        new AlertDialog.Builder(a).setTitle("ویدیوی جایزه‌دار آماده است")
                        .setMessage("ویدیو را کامل ببین تا "+bonus+" دقیقه به زمان آنلاین امروزت اضافه شود.")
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
        AtomicBoolean rewarded=new AtomicBoolean();final String claim=ticket;
        button.setText("بررسی پاداش…");
        try{
            TapsellPlus.showRewardedVideoAd(a,response,new AdShowListener(){
                public void onRewarded(TapsellPlusAdModel m){if(rewarded.compareAndSet(false,true)){
                    prefs(a).edit().putString(user,claim).apply();
                    if(user.equals(cl.savedUsername()))send(cl,"tt_pay",claim);
                }}
                public void onClosed(TapsellPlusAdModel m){
                    button.postDelayed(()->finish(id,rewarded.get()?null:"ویدیو بسته شد و پیام پاداش دریافت نشد."),1200);
                }
                public void onError(TapsellPlusErrorModel e){finish(id,"نمایش تبلیغ ناموفق بود.");}
            });
        }catch(Exception|LinkageError e){finish(id,"خطای نمایش • "+e.getClass().getSimpleName());}
    }
}
