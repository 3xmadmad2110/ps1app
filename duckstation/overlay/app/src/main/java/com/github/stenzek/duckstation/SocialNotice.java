package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import static com.github.stenzek.duckstation.NetplayUiKit.dpI;

final class SocialNotice {
    private static Bitmap icon;
    static Bitmap cover(Context c){
        if(icon!=null)return icon;
        Drawable image=c.getApplicationInfo().loadIcon(c.getPackageManager()).mutate();
        Bitmap bitmap=Bitmap.createBitmap(224,224,Bitmap.Config.ARGB_8888);
        image.setBounds(0,0,224,224);image.draw(new Canvas(bitmap));
        return icon=bitmap;
    }
    static String preview(JSONObject m){
        if(m.optBoolean("deleted"))return "پیام حذف شد";
        if(m.optBoolean("voice")||!m.optString("audio").isEmpty())return "پیام صوتی";
        String text=m.optString("text").trim().replace('\n',' ');
        if(text.isEmpty())return "پیام خصوصی";
        int count=text.codePointCount(0,text.length());
        return count<=140?text:text.substring(0,text.offsetByCodePoints(0,140))+"…";
    }
    static int players(JSONObject room){
        if(room.has("count"))return room.optInt("count");
        JSONArray members=room.optJSONArray("members");
        int count=0;
        if(members!=null)for(int j=0;j<members.length();j++){
            JSONObject m=members.optJSONObject(j);
            if(m!=null&&"player".equals(m.optString("role")))count++;
        }
        return count;
    }
    static boolean full(JSONObject room){
        return room.optInt("cap")>0 && players(room)>=room.optInt("cap");
    }
    static String details(JSONObject room){
        String s=room.optBoolean("priv")?"اتاق خصوصی":"اتاق عمومی";
        if(room.optInt("cap")>0)s+="   •   "+ArcadeUi.digits(players(room))+" از "+ArcadeUi.digits(room.optInt("cap"))+" نفر";
        return s+"   •   "+(full(room)?"تکمیل ظرفیت":room.optBoolean("started")?"در حال بازی":"منتظر بازیکن");
    }
    static boolean muted(TekkenFriends h,String type,String user){
        return h.pro.quiet()||h.flag("silence-"+type+":"+user)||h.flag("mute:"+user)||h.flag("silent:"+type);
    }
    static void post(TekkenFriends h,String type,String user,String title,String body,JSONObject room,long until,boolean update){
        if(muted(h,type,user))return;
        Context c=h.ctx;
        boolean invite="invite".equals(type),chat="chat".equals(type);
        String tag=h.key(type+":"+user);
        long left=until-System.currentTimeMillis();
        if(invite&&left<=0)return;
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(nm==null||Build.VERSION.SDK_INT>=33&&c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)return;
            if(update){
                boolean shown=false;
                for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
                    if(n.getId()==439&&tag.equals(n.getTag())){shown=true;break;}
                if(!shown)return;
            }
            String channel="social_"+type;
            Notification.Builder b;
            if(Build.VERSION.SDK_INT>=26){
                if(nm.getNotificationChannel(channel)==null){
                    NotificationChannel ch=new NotificationChannel(channel,chat?"پیام خصوصی":invite?"دعوت بازی":"دوستی",
                        invite?NotificationManager.IMPORTANCE_HIGH:NotificationManager.IMPORTANCE_DEFAULT);
                    ch.setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
                        new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
                    nm.createNotificationChannel(ch);
                }
                b=new Notification.Builder(c,channel);
                if(invite)b.setTimeoutAfter(left);
            }else{
                b=new Notification.Builder(c);
                if(!update)b.setDefaults(Notification.DEFAULT_SOUND);
                if(invite)b.setPriority(Notification.PRIORITY_HIGH);
            }
            Intent i=new Intent(c,GameLauncherActivity.class).setAction("ps1.social")
                .setData(new android.net.Uri.Builder().scheme("ps1-alert").authority("local").appendPath(tag).build())
                .putExtra("kind",type).putExtra("peer",user).putExtra("account",h.client.savedUsername())
                .putExtra("expiry",until).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            b.setContentIntent(PendingIntent.getActivity(c,439,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
            b.setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(title).setContentText(body)
                .setShowWhen(true).setVisibility(Notification.VISIBILITY_SECRET).setColor(invite?0xffe88422:0xff784de9)
                .setOnlyAlertOnce(update).setAutoCancel(true);
            if(invite){
                b.getExtras().putLong("invite_expiry",until);
                b.setLargeIcon(cover(c)).setCategory(Notification.CATEGORY_EVENT).setSubText("تیکن ۳");
                new Notification.BigTextStyle(b).bigText(body);
                if(Build.VERSION.SDK_INT>=24)b.setWhen(until).setUsesChronometer(true).setChronometerCountDown(true);
            }else{
                JSONObject fr=h.peer(user);
                Bitmap avatar=fr==null?null:AvatarArt.get(fr.optString("avatar"));
                b.setLargeIcon(avatar!=null?avatar:cover(c));
                b.setSubText("@"+user);
                if(chat){
                    int unread=Math.max(1,h.number("new:"+user));
                    b.setNumber(unread).setCategory(Notification.CATEGORY_MESSAGE);
                    new Notification.BigTextStyle(b).bigText(body).setSummaryText(ArcadeUi.digits(unread)+" پیام خوانده‌نشده");
                }
            }
            nm.notify(tag,439,b.build());
            if(invite&&!update&&Build.VERSION.SDK_INT<26){
                new Handler(Looper.getMainLooper()).postDelayed(()->{
                    try{
                        for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
                            if(tag.equals(n.getTag())&&n.getId()==439&&n.getNotification().extras.getLong("invite_expiry")==until)nm.cancel(tag,439);
                    }catch(RuntimeException ignored){}
                },left+100);
            }
        }catch(RuntimeException ignored){}
    }
    static void sentTone(TekkenFriends h,String u){
        if(muted(h,"invite",u))return;
        try{
            Context c=h.ctx;
            AudioManager audio=c.getSystemService(AudioManager.class);
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(audio==null||audio.getRingerMode()!=AudioManager.RINGER_MODE_NORMAL||
               audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)==0||nm==null||
               nm.getCurrentInterruptionFilter()!=NotificationManager.INTERRUPTION_FILTER_ALL)return;
            if(Build.VERSION.SDK_INT>=24&&!nm.areNotificationsEnabled())return;
            if(Build.VERSION.SDK_INT>=26){
                NotificationChannel ch=nm.getNotificationChannel("social_invite");
                if(ch!=null&&(ch.getImportance()<NotificationManager.IMPORTANCE_DEFAULT||ch.getSound()==null))return;
            }
            ToneGenerator tone=new ToneGenerator(AudioManager.STREAM_NOTIFICATION,45);
            new Handler(Looper.getMainLooper()).postDelayed(tone::release,450);
            tone.startTone(ToneGenerator.TONE_PROP_ACK,160);
        }catch(RuntimeException ignored){}
    }
    static LinearLayout card(Context c, Bitmap img,String title,String body){
        LinearLayout row=new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int d=dpI(c,12);
        row.setPadding(d,d,d,d);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(ArcadeUi.surface(c,0xff342751,0xff201e3a,18));
        ImageView face=new ImageView(c);face.setImageBitmap(img);row.addView(face,4*d,4*d);
        LinearLayout column=new LinearLayout(c);column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(d,0,d,0);
        TextView t=NetplayUiKit.label(c,title,15,0xffffd178,"Bold");
        TextView line=NetplayUiKit.label(c,body,13,0xfff1ecff,"Medium");
        t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.setMaxLines(3);line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        for(TextView label:new TextView[]{t,line}){
            label.setGravity(Gravity.RIGHT);label.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
            column.addView(label,-1,-2);
        }
        row.addView(column,new LinearLayout.LayoutParams(0,-2,1));
        return row;
    }
    static void banner(NetplayOnlineFlowDialogFragment f,String u,String title,String body,boolean invite){
        if(!f.isResumed()||f.getDialog()==null||f.getDialog().getWindow()==null)return;
        View root=f.getDialog().getWindow().findViewById(android.R.id.content);
        if(!(root instanceof FrameLayout)){f.toast(title);return;}
        FrameLayout host=(FrameLayout)root;
        Context c=host.getContext();
        JSONObject friend=f.client().social.peer(u);
        Bitmap art=invite||friend==null?null:AvatarArt.get(friend.optString("avatar"));
        LinearLayout note=card(c,art==null?cover(c):art,title,body);
        String tag="social-feedback";
        View previous=host.findViewWithTag(tag);
        if(previous!=null&&previous.getParent()==host)host.removeView(previous);
        note.setTag(tag);note.setElevation(dpI(c,9));
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        int gap=dpI(c,10);lp.setMargins(gap,gap,gap,0);
        host.addView(note,lp);
        note.setAlpha(0);note.setTranslationY(-gap);
        note.animate().translationY(0).alpha(1).setDuration(145).start();
        note.setOnClickListener(v->host.removeView(note));
        note.postDelayed(()->{if(note.getParent()==host)note.animate().alpha(0).setDuration(140).withEndAction(()->host.removeView(note)).start();},2400);
    }
    static View invitation(Context c,JSONObject inv,long expiry){
        LinearLayout column=new LinearLayout(c);column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(0xff201e3a);
        String name=inv.optString("from_display",inv.optString("from"));
        column.addView(card(c,cover(c),"دعوت به تیکن ۳",name+" تو را به بازی دعوت کرد"),-1,-2);
        TextView state=NetplayUiKit.label(c,"",14,0xfff3edff,"Bold");
        TextView timer=NetplayUiKit.label(c,"",13,0xff83eed9,"Medium");
        ProgressBar progress=new ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(30);int d=dpI(c,12);
        for(TextView v:new TextView[]{state,timer}){v.setGravity(Gravity.CENTER);v.setPadding(d,d,d,d);column.addView(v,-1,-2);}
        column.addView(progress,-1,dpI(c,6));
        Runnable tick=new Runnable(){
            public void run(){
                int sec=(int)Math.max(0,(expiry-System.currentTimeMillis()+999)/1000);
                state.setText(details(inv));timer.setText(ArcadeUi.digits(sec)+" ثانیه تا پایان دعوت");
                progress.setProgress(sec);
                if(sec>0&&column.isAttachedToWindow())column.postDelayed(this,500);
            }
        };
        column.post(tick);return column;
    }
}

