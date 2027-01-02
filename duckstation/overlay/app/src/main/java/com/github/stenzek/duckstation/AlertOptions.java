package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.Build;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import static android.os.Build.VERSION.SDK_INT;

final class AlertOptions extends PlayerSheet {
    static final int REQUEST=455;
    static final String[] types={"invite","chat","friend"};
    static final String[] titles={"دعوت بازی","پیام خصوصی","درخواست دوستی"};
    static String title(String type){return "chat".equals(type)?titles[1]:"friend".equals(type)?titles[2]:titles[0];}
    static void ensure(Context c,String type){
        if(SDK_INT<26)return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        String id="social_"+type;
        if(nm==null||nm.getNotificationChannel(id)!=null)return;
        NotificationChannel channel=new NotificationChannel(id,title(type),NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
        channel.enableVibration(true);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        nm.createNotificationChannel(channel);
    }
    static boolean allowed(Context c){
        if(SDK_INT>=33&&c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)return false;
        return androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled();
    }
    static void firstLogin(Activity a,TekkenFriends h){
        if(a==null||a.isFinishing()||a.isDestroyed()||h==null||!h.client.isAuthed())return;
        try{
            for(String type:types)ensure(a,type);
            if(SDK_INT>=33&&!allowed(a)&&!h.db.getBoolean("social_permission_455",false)
                    &&!a.shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS")){
                h.db.edit().putBoolean("social_permission_455",true).apply();
                a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},REQUEST);
            }
        }catch(RuntimeException ignored){}
    }
    final TekkenFriends h;
    final String account;
    final TextView[] notes=new TextView[3];
    final TextView overview;
    static void open(Context c,TekkenFriends h){
        Activity a=host(c);
        if(a!=null)new AlertOptions(a,h).show();
    }
    AlertOptions(Activity a,TekkenFriends hub){
        super(a,"صدا و اعلان‌ها");h=hub;account=h.client.savedUsername();
        LinearLayout lead=panel(0xff3d2c53,0xff29243e,0x557c70ce);
        overview=text("",14,MINT);lead.addView(overview);
        add(lead,text("برای صدای اعلان و نمایش بالای صفحه، در تنظیمات گوشی صدای هر دسته و گزینهٔ «شناور» یا «نمایش روی صفحه» را روشن کن.",12,DIM),5);
        add(lead,button("مجوز و تنظیمات گوشی","clock",false,v->system(null)),9);
        add(body,lead,2);
        for(int i=0;i<types.length;i++){
            final String type=types[i];
            ensure(a,type);
            LinearLayout panel=panel(0xff302a49,0xff25233a,0x44796d99);
            LinearLayout line=row();
            CheckBox check=new CheckBox(a);
            check.setButtonTintList(android.content.res.ColorStateList.valueOf(MINT));
            check.setText(titles[i]);check.setTextSize(14);check.setTextColor(PAPER);
            check.setTypeface(NetplayUiKit.font(a,"Bold"));check.setMinHeight(dp(48));check.setChecked(!h.flag("silent:"+type));
            check.setOnCheckedChangeListener((v,enable)->{
                if(!account.equals(h.client.savedUsername()))return;
                h.db.edit().putBoolean(h.key("silent:"+type),!enable).apply();refresh();
            });
            line.addView(check,new LinearLayout.LayoutParams(0,-2,1));
            TextView edit=text("تنظیم صدا",13,GOLD);edit.setMinHeight(dp(48));edit.setPadding(dp(5),0,dp(5),0);edit.setOnClickListener(v->system(type));
            line.addView(edit);panel.addView(line);
            notes[i]=text("",12,DIM);panel.addView(notes[i]);add(body,panel,8);
        }
        section("زمان‌های سکوت");
        for(String key:new String[]{"dnd","gameDnd"}){
            CheckBox check=new CheckBox(a);check.setMinHeight(dp(44));
            check.setText("dnd".equals(key)?"مزاحم نشوید":"سکوت هنگام بازی آنلاین");
            check.setTextColor(PAPER);check.setTypeface(NetplayUiKit.font(a,"Medium"));
            check.setButtonTintList(android.content.res.ColorStateList.valueOf(SOFT));
            check.setChecked(h.flag(key));
            check.setOnCheckedChangeListener((v,enabled)->{
                if(account.equals(h.client.savedUsername()))h.db.edit().putBoolean(h.key(key),enabled).apply();
                refresh();
            });body.addView(check);
        }
        add(body,button("آزمون اعلان در ۵ ثانیه","flash",true,v->test(v)),8);
        add(body,text("بعد از زدن دکمه به صفحهٔ اصلی گوشی برو. این آزمون محلی است و از سرور پیامی نمی‌فرستد.",12,DIM),7);
        dialog.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(focused->{if(focused)refresh();});
        refresh();
    }
    void refresh(){
        if(!account.equals(h.client.savedUsername())){dialog.dismiss();return;}
        NotificationManager nm=a.getSystemService(NotificationManager.class);
        boolean granted=allowed(a);
        boolean dnd=nm!=null&&nm.getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL;
        AudioManager audio=a.getSystemService(AudioManager.class);
        boolean silent=audio!=null&&(audio.getRingerMode()!=AudioManager.RINGER_MODE_NORMAL||audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)==0);
        String problem=!granted?"مجوز اعلان گوشی غیرفعال است":h.pro.quiet()?"سکوت داخل بازی روشن است":dnd?"مزاحم نشوید گوشی روشن است":silent?"صدای اعلان گوشی بسته است":"اعلان‌ها در گوشی مجازند";
        overview.setText(problem+(h.db.getString("push_device","").isEmpty()?"\nشناسهٔ اعلان پس‌زمینه هنوز آماده نیست":""));
        overview.setTextColor(granted&&!h.pro.quiet()&&!dnd&&!silent?MINT:GOLD);
        for(int i=0;i<types.length;i++){
            String line="صدا و نمایش بالای صفحه درخواست می‌شود";
            if(SDK_INT>=26&&nm!=null){
                NotificationChannel ch=nm.getNotificationChannel("social_"+types[i]);
                if(ch==null||ch.getImportance()==NotificationManager.IMPORTANCE_NONE)line="این دسته در گوشی بسته است";
                else line=(ch.getSound()==null||ch.getImportance()<NotificationManager.IMPORTANCE_DEFAULT?"بی‌صدا":"دارای صدا")
                    +(ch.getImportance()>=NotificationManager.IMPORTANCE_HIGH?"   •   اهمیت بالا":"   •   برای نمایش شناور، اهمیت را بالا ببر");
            }
            notes[i].setText(!granted?"مجوز گوشی لازم است":h.flag("silent:"+types[i])?"در بازی غیرفعال است":line);
        }
    }
    void system(String type){
        try{
            if(SDK_INT>=33&&a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&
                    (!h.db.getBoolean("social_permission_455",false)||a.shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"))){
                h.db.edit().putBoolean("social_permission_455",true).apply();
                a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},REQUEST);return;
            }
            if(SDK_INT>=26){
                boolean channel=type!=null&&allowed(a);
                Intent i=new Intent(channel?Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS:Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName());
                if(channel)i.putExtra(Settings.EXTRA_CHANNEL_ID,"social_"+type);
                a.startActivity(i);return;
            }
        }catch(RuntimeException ignored){}
        try{a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.getPackageName())));}
        catch(RuntimeException ignored){toast("تنظیمات اعلان گوشی را باز کن");}
    }
    void test(View v){
        if(!allowed(a)){system(null);return;}
        if(h.flag("silent:invite")||h.pro.quiet()){toast("اول سکوت دعوت را بردار");return;}
        v.setEnabled(false);v.setAlpha(.6f);
        toast("تا ۵ ثانیهٔ دیگر یک اعلان آزمایشی می‌آید");
        new android.os.Handler(a.getMainLooper()).postDelayed(()->{
            v.setEnabled(true);v.setAlpha(1f);
            if(!account.equals(h.client.savedUsername())||h.flag("silent:invite")||h.pro.quiet()||!allowed(a))return;
            try{
                Notification.Builder b=SDK_INT>=26?new Notification.Builder(a,"social_invite"):new Notification.Builder(a)
                        .setDefaults(Notification.DEFAULT_SOUND|Notification.DEFAULT_VIBRATE).setPriority(Notification.PRIORITY_HIGH);
                a.getSystemService(NotificationManager.class).notify(455,b.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setLargeIcon(SocialNotice.cover(a)).setContentTitle("آزمون اعلان تیکن ۳")
                    .setContentText("این پیام برای بررسی صدا و نمایش شناور است.").setAutoCancel(true).build());
            }catch(RuntimeException ignored){}
        },5000);
    }
}
