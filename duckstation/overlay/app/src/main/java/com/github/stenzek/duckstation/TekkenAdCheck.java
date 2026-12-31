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
    static java.lang.ref.WeakReference<TekkenAdCheck> current=new java.lang.ref.WeakReference<>(null);
    final NetplayOnlineClient cl;
    final android.widget.TextView label;
    final String user;
    String ticket="",boundId="";
    long waitUntil;
    final Runnable tick=new Runnable(){
        public void run(){
            if(busy||current.get()!=TekkenAdCheck.this||!button.isAttachedToWindow())return;
            long seconds=(waitUntil-android.os.SystemClock.elapsedRealtime()+999)/1000;
            if(seconds>0){
                button.setEnabled(false);
                button.setText("تبلیغ بعدی تا "+seconds+" ثانیه");
                button.postDelayed(this,1000);
            }else{
                button.setText("تازه‌سازی زمان");
                button.setEnabled(true);
                sync(a,cl);
            }
        }
    };
    boolean busy,boxVip,paying; String order="";
    int bonus;
    static void attach(android.content.Context c,LinearLayout menu,NetplayOnlineClient client){
        while(c instanceof android.content.ContextWrapper&&!(c instanceof Activity))c=((android.content.ContextWrapper)c).getBaseContext();
        if(c instanceof Activity)new TekkenAdCheck((Activity)c,menu,client);
    }
    static void send(NetplayOnlineClient cl,String op,String ticket,String response,long elapsed){
        if(!cl.isAuthed())return;
        try{
            cl.send(new org.json.JSONObject().put("op",op).put("verification","sdk443")
                    .put("ticket",ticket).put("response",response).put("elapsed",elapsed));
        }catch(org.json.JSONException impossible){throw new AssertionError(impossible);}
    }
    static android.content.SharedPreferences prefs(android.content.Context c){return c.getSharedPreferences("tekkenTime443",0);}
    static void sync(android.content.Context c,NetplayOnlineClient cl){
        String u=cl.savedUsername();
        android.content.SharedPreferences p=prefs(c);
        String t=p.getString(u,"");
        if(t.isEmpty())send(cl,"tt_time","","",0);
        else send(cl,"tt_pay",t,p.getString(u+".id",""),p.getLong(u+".ms",0));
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
        button=new Button(a);button.setTextColor(0xff171c29);button.setBackgroundTintList(null);
        button.setBackground(NetplayUiKit.ripple(a,ArcadeUi.surface(a,0xffffb558,0xffff846a,14)));
        button.setTypeface(NetplayUiKit.font(a,"Bold"));button.setStateListAnimator(null);
        label.setTypeface(NetplayUiKit.font(a,"Medium"));
        button.setText("تازه‌سازی زمان");box.addView(button,new LinearLayout.LayoutParams(-1,-2));
        Shop448.attach(a,box,this);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=pad;menu.addView(box,lp);
        button.setOnClickListener(v->{
            if(busy)return;
            if(bonus<=0||prefs(a).contains(user)){sync(a,cl);return;}
            ticket="";boundId="";busy=true;button.setEnabled(false);button.setText("دریافت مجوز…");
            int wait=++serial;button.postDelayed(()->{if(alive(wait)&&busy)finish(wait,"سرور پاسخ نداد. دوباره تلاش کن.");},12000);
            send(cl,"tt_ad","","",0);
        });
        sync(a,cl);
    }
    static void receive(android.content.Context c,NetplayOnlineClient cl,org.json.JSONObject m){
        if(!m.has("ttLeft"))return;
        Arcade450.lastUser=cl.savedUsername();Arcade450.left=m.optInt("ttLeft");Arcade450.lastAt=android.os.SystemClock.elapsedRealtime();
        String u=cl.savedUsername(),ack=m.optString("ttAck","");
        if(!ack.isEmpty()&&ack.equals(prefs(c).getString(u,""))){
            AdReport.log("reward","پاسخ لابی • "+m.optString("ttMsg"));
            prefs(c).edit().remove(u).remove(u+".id").remove(u+".ms").apply();
            android.widget.Toast.makeText(c,m.optString("ttMsg"),android.widget.Toast.LENGTH_LONG).show();
        }
        TekkenAdCheck v=current.get();
        if(v==null||!v.user.equals(u)||v.a.isDestroyed()||v.a.isFinishing())return;
        v.boxVip=m.optBoolean("ttVip");
        v.order=m.optString("test449","");
        if(m.has("result449"))android.widget.Toast.makeText(c,m.optString("result449"),android.widget.Toast.LENGTH_LONG).show();
        int left=m.optInt("ttLeft");
        v.label.setText(left<0?"زمان آنلاین نامحدود":"زمان آنلاین امروز  •  "+(left/60)+" دقیقه و "+(left%60)+" ثانیه"+"\nبازنشانی ساعت ۰۰:۰۰ به وقت ایران");
        boolean enabled=m.optBoolean("ttSDK");
        v.bonus=enabled?m.optInt("ttBonus"):0;
        v.button.removeCallbacks(v.tick);
        if(m.optBoolean("ttPending"))
            android.widget.Toast.makeText(c,m.optString("ttMsg"),android.widget.Toast.LENGTH_LONG).show();
        if(!v.boundId.isEmpty()&&!v.ticket.isEmpty()&&v.ticket.equals(m.optString("ttBound",""))&&v.busy){
            String response=v.boundId;v.boundId="";
            v.show(++v.serial,response);return;
        }
        String t=m.optString("ttTicket","");
        if(enabled&&!t.isEmpty()&&v.busy&&v.ticket.isEmpty()&&v.button.isAttachedToWindow()){
            v.ticket=t;v.start();return;
        }
        if(m.optBoolean("ttDenied")&&ack.isEmpty()&&v.busy){v.finish(v.serial,m.optString("ttMsg"));return;}
        if(!v.busy){
            boolean pending=prefs(c).contains(u);
            if(!pending&&v.bonus>0&&m.optInt("ttWait")>0){
                v.waitUntil=android.os.SystemClock.elapsedRealtime()+1000L*m.optInt("ttWait");
                v.button.post(v.tick);return;
            }
            int remaining=m.optInt("ttRemaining");
            if(enabled&&v.bonus>0)v.label.append("\nفرصت امروز • "+remaining+" ویدیو");
            v.button.setText(pending?"پیگیری پاداش":v.bonus>0?"تماشای تبلیغ  •  +"+v.bonus+" دقیقه":enabled&&remaining==0?"سهمیهٔ امروز تمام شد":"پاداش موقتاً در دسترس نیست");
            v.button.setEnabled(pending||v.bonus>0);
        }
    }
    boolean alive(int id){return serial==id&&user.equals(cl.savedUsername())&&!a.isFinishing()&&!a.isDestroyed();}
    void finish(int id,String message){
        a.runOnUiThread(()->{
            if(!alive(id))return;
            serial++;
            busy=false;ticket="";boundId="";button.setEnabled(true);
            button.setText(prefs(a).contains(user)?"پیگیری پاداش":"تازه‌سازی زمان");
            bonus=0;if(button.isAttachedToWindow())send(cl,"tt_time","","",0);
            if(message!=null)android.widget.Toast.makeText(a,message,android.widget.Toast.LENGTH_LONG).show();
        });
    }
    void start(){
        final int id=++serial;
        button.setEnabled(false);button.setText("اتصال به تپسل…");
        button.postDelayed(()->{if(!button.isEnabled()&&alive(id))finish(id,"زمان اتصال تمام شد. اینترنت و دسترسی به تپسل را بررسی کن.");},45000);
        TekkenPlacements.init(a,()->{if(alive(id))request(id);},
                ()->finish(id,"راه‌اندازی تپسل ناموفق بود. اتصال را بررسی کن."));
    }
    void request(int id){
        if(!alive(id))return;
        button.setText("دریافت ویدیو…");
        try{
            AdReport.log("reward","درخواست");
            TapsellPlus.requestRewardedVideoAd(a,a.getString(R.string.tekken_tapsell_zone),new AdRequestCallback(){
                public void error(String msg){AdReport.error("reward",msg);finish(id,"ویدیو دریافت نشد. ممکن است جایگاه هنوز فعال نباشد یا تبلیغی موجود نباشد.\n"+msg);}
                public void response(TapsellPlusAdModel model){AdReport.log("reward","آماده");
                    a.runOnUiThread(()->{
                        if(!alive(id))return;
                        if(!button.isAttachedToWindow()||!button.hasWindowFocus()){finish(id,null);return;}int ready=++serial;
                        button.setText("ویدیو آماده است");
                        new AlertDialog.Builder(a).setTitle("ویدیوی جایزه‌دار آماده است")
                        .setMessage("ویدیو را کامل ببین تا "+bonus+" دقیقه به زمان آنلاین امروزت اضافه شود.")
                        .setOnCancelListener(d->finish(ready,null))
                        .setNegativeButton("لغو",(d,i)->finish(ready,null))
                        .setPositiveButton("تماشا",(d,i)->bind(ready,model.getResponseId())).show();
                    });
                }
            });
        }catch(Exception|LinkageError e){finish(id,"خطای دریافت • "+e.getClass().getSimpleName());}
    }
    void bind(int id,String response){
        if(!alive(id))return;
        if(response==null||response.isEmpty()||!cl.isAuthed()||cl.currentRoomState()!=null){
            finish(id,"ویدیو قابل ثبت نیست؛ اتصال لابی را بررسی کن.");return;
        }
        boundId=response;
        button.setText("ثبت ویدیو…");
        button.postDelayed(()->finish(id,"سرور به درخواست ویدیو پاسخ نداد."),12000);
        send(cl,"tt_bind",ticket,response,0);
    }
    void show(int id,String response){
        if(!alive(id)||!button.isAttachedToWindow()||!cl.isAuthed()||cl.currentRoomState()!=null){
            finish(id,null);return;
        }
        final AtomicBoolean rewarded=new AtomicBoolean();
        final String claim=ticket;
        button.setText("بررسی پاداش…");
        button.postDelayed(()->finish(id,null),300000);
        try{
            TapsellPlus.showRewardedVideoAd(a,response,new AdShowListener(){
                long opened=-1;
                @Override public synchronized void onOpened(TapsellPlusAdModel m){
                    if(opened>=0||!user.equals(cl.savedUsername()))return;
                    opened=android.os.SystemClock.elapsedRealtime();
                    AdReport.log("reward","نمایش");
                    TekkenPlacements.rewarded(a);
                    send(cl,"tt_open",claim,response,0);
                }
                @Override public synchronized void onRewarded(TapsellPlusAdModel m){
                    if(opened<0||!rewarded.compareAndSet(false,true))return;
                    AdReport.log("reward","تکمیل ویدیو • در انتظار لابی");
                    long ms=android.os.SystemClock.elapsedRealtime()-opened;
                    prefs(a).edit().putString(user,claim).putString(user+".id",response)
                        .putLong(user+".ms",ms).apply();
                    if(user.equals(cl.savedUsername()))send(cl,"tt_pay",claim,response,ms);
                }
                @Override public void onClosed(TapsellPlusAdModel m){
                    button.postDelayed(()->finish(id,rewarded.get()?null:"ویدیو بسته شد و پیام پاداش دریافت نشد."),1200);
                }
                @Override public void onError(TapsellPlusErrorModel e){finish(id,"نمایش تبلیغ ناموفق بود.");}
            });
        }catch(Exception|LinkageError e){finish(id,"خطای نمایش • "+e.getClass().getSimpleName());}
    }
}
