package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import ir.tapsell.mediation.ad.show.AdShowCompletionState;

final class AdReport {
    static final String[] KEYS={"splash","offline","home","download","lobby","video","reward","preroll"};
    static final String[] LABELS={"بعد از اسپلش","شروع آفلاین","بنر خانه","بنر دانلود","همسان لابی","ویدیوی معرفی","ویدیوی جایزه‌دار","پیش از تریلر"};
    static final Map<String,Row> rows=new HashMap<>();
    static class Row {
        int requests,shown,errors,completed,skipped,unknown;
        long start,latency;
        String state="هنوز درخواستی ثبت نشده";
    }
    static synchronized void log(String key,String status){
        Row r=rows.get(key);
        if(r==null){r=new Row();rows.put(key,r);}
        if(status.equals("درخواست")){r.requests++;r.start=SystemClock.elapsedRealtime();r.latency=0;}
        if(status.equals("آماده") && r.start!=0)r.latency=SystemClock.elapsedRealtime()-r.start;
        if(status.startsWith("خطا"))r.errors++;
        if(status.equals("نمایش"))r.shown++;
        r.state=status;
    }
    static synchronized void closed(String key,AdShowCompletionState state){
        boolean complete=state==AdShowCompletionState.COMPLETED;
        boolean skipped=state==AdShowCompletionState.SKIPPED;
        log(key,complete?"پخش کامل":skipped?"رد شد":"پایان نامشخص");
        Row r=rows.get(key);
        if(complete)r.completed++;
        else if(skipped)r.skipped++;
        else r.unknown++;
    }
    static void error(String key,String message){
        String clean=message==null?"نامشخص":message.replaceAll("https?://\\S+|[\\w-]{20,}","…").replaceAll("[\\r\\n]"," ");
        log(key,"خطا • "+clean.substring(0,Math.min(clean.length(),120)));
    }
    static boolean online(Context c){
        try {
            ConnectivityManager m=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities n=m.getNetworkCapabilities(m.getActiveNetwork());
            return n!=null && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch(RuntimeException e){return false;}
    }
    static synchronized String summary(Context c){
        StringBuilder s=new StringBuilder(online(c)?"اینترنت متصل":"اینترنت تأیید نشده");
        s.append("\nتپسل مدیشن ۱.۴.۰ • آمار همین اجرا\n");
        for(int i=0;i<KEYS.length;i++){
            String k=KEYS[i];
            Row r=rows.get(k);
            if(r==null)r=new Row();
            String flag=(i<2)?"interstitial":k;
            boolean enabled=k.equals("reward")||TekkenPlacements.settings(c).optBoolean(flag,false);
            s.append("\n").append(LABELS[i]).append("  •  ").append(enabled?r.state:"غیرفعال");
            s.append("\nدرخواست ").append(r.requests).append("   نمایش ").append(r.shown)
                    .append("   خطا ").append(r.errors);
            if(r.completed+r.skipped+r.unknown>0)
                s.append("\nکامل ").append(r.completed).append("   ردشده ").append(r.skipped)
                    .append("   نامشخص ").append(r.unknown);
            if(r.latency>0)s.append("   دریافت ").append(r.latency).append(" ms");
            s.append("\n");
        }
        return s.toString();
    }
    static void install(Activity a,View title){
        final Runnable open=()->{
            if(!title.isShown() || !title.hasWindowFocus() || a.isFinishing() || a.isDestroyed()
                    || !InternetGuard.ready(a))return;
            if(TekkenPlacements.inRoom())return;
            ScrollView scroll=new ScrollView(a);
            TextView t=new TextView(a);
            t.setPadding(34,20,34,32);
            t.setTextSize(15);
            t.setTextColor(0xffe6ecff);
            t.setTextDirection(View.TEXT_DIRECTION_RTL);
            scroll.setBackgroundColor(0xff111a30);
            scroll.addView(t);
            t.setText(summary(a));
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle("عیب‌یابی تبلیغات تیکن ۳")
                    .setView(scroll).setPositiveButton("بستن",null).setNeutralButton("تازه‌سازی",null)
                    .setNegativeButton("پاک کردن آمار",null).show();
            dialog.getButton(-3).setOnClickListener(x->t.setText(summary(a)));
            dialog.getButton(-2).setOnClickListener(x->{synchronized(AdReport.class){rows.clear();}t.setText(summary(a));});
        };
        title.setLongClickable(false);
        title.setOnTouchListener((v,e)->{
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                v.removeCallbacks(open);
                v.postDelayed(open,8000L);
            }else if(action!=MotionEvent.ACTION_MOVE || e.getX()<0 || e.getY()<0
                    || e.getX()>=v.getWidth() || e.getY()>=v.getHeight()){
                v.removeCallbacks(open);
            }
            return true;
        });
        title.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){v.removeCallbacks(open);}
        });
    }
}
