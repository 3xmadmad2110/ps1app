package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.StatusBarNotification;

/** The time limit governs joining. History stays in the shade until dismissed. */
public final class InviteExpiry extends BroadcastReceiver {
    static boolean same(long stored,long expected){return expected>0 && expected==stored;}
    static boolean active(long deadline,long now){return deadline>now && deadline-now<=30000L;}
    static boolean shown(NotificationManager nm,String tag,long deadline){
        for(StatusBarNotification entry:nm.getActiveNotifications()){
            if(entry.getId()!=439||!tag.equals(entry.getTag()))continue;
            return same(entry.getNotification().extras.getLong("invite_expiry"),deadline);
        }
        return false;
    }
    static void schedule(Context context,String tag,long until){
        Context c=context.getApplicationContext();
        long delay=Math.max(1,until-System.currentTimeMillis()+40);
        new Handler(Looper.getMainLooper()).postDelayed(()->expire(c,tag,until),delay);
        // Fallback when FCM's process has gone away. No exact alarm permission.
        try{
            Intent i=new Intent(c,InviteExpiry.class).setAction("ps1.expire")
                .setData(new android.net.Uri.Builder().scheme("ps1-expiry").authority("local").appendPath(tag).build())
                .putExtra("tag",tag).putExtra("expiry",until);
            PendingIntent timer=PendingIntent.getBroadcast(c,439,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            AlarmManager manager=c.getSystemService(AlarmManager.class);
            if(manager!=null)manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime()+delay,timer);
        }catch(RuntimeException ignored){}
    }
    @Override public void onReceive(Context c,Intent i){
        if(i!=null&&"ps1.expire".equals(i.getAction()))expire(c,i.getStringExtra("tag"),i.getLongExtra("expiry",0));
    }
    static void refresh(Context c){
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(nm==null)return;
            for(StatusBarNotification entry:nm.getActiveNotifications()){
                long deadline=entry.getNotification().extras.getLong("invite_expiry");
                if(entry.getId()==439&&deadline>0&&deadline<=System.currentTimeMillis())
                    expire(c,entry.getTag(),deadline);
            }
        }catch(RuntimeException ignored){}
    }
    static void expire(Context c,String tag,long deadline){
        if(tag==null||deadline<=0)return;
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(nm==null||!shown(nm,tag,deadline))return;
            int split=tag.indexOf(":invite:");
            if(split<1)return;
            String account=tag.substring(0,split),user=tag.substring(split+8);
            Intent i=new Intent(c,GameLauncherActivity.class).setAction("ps1.social")
                .setData(new android.net.Uri.Builder().scheme("ps1-history").authority("local").appendPath(tag).build())
                .putExtra("account",account).putExtra("peer",user).putExtra("kind","invite_history")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(c,"social_invite"):new Notification.Builder(c);
            b.setShowWhen(true).setWhen(Math.min(deadline,System.currentTimeMillis()))
                .setSmallIcon(android.R.drawable.stat_notify_chat).setLargeIcon(SocialNotice.cover(c))
                .setContentTitle("دعوت منقضی شد").setContentText("تیکن ۳   •   دعوت از طرف \u2066@"+user+"\u2069")
                .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_SECRET)
                .setContentIntent(PendingIntent.getActivity(c,439,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(false).setColor(0xff796cb7);
            if(shown(nm,tag,deadline))nm.notify(tag,439,b.build());
        }catch(RuntimeException ignored){}
    }
}
