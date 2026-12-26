package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

final class TekkenFriends {
    static boolean active(Context c) { return "com.farsipsx.ps1app.tekken_3".equals(c.getPackageName()); }
    final Context ctx;
    final SharedPreferences db;
    final NetplayOnlineClient client;
    String pendingUser, pendingText;
    long pendingAt;
    JSONObject invitation;
    long expires;
    String page="دوستان", query="", reading="", recentRoom="";
    boolean visible;
    TekkenFriends(Context c,NetplayOnlineClient n) {
        ctx=c; client=n; db=c.getSharedPreferences("tekken_friends_v1",0);
    }
    String key(String k){return client.savedUsername()+":"+k;}
    int number(String k){return db.getInt(key(k),0);}
    boolean flag(String k){return db.getBoolean(key(k),false);}
    JSONArray list(String k){
        try{return new JSONArray(db.getString(key(k),"[]"));}catch(Exception e){return new JSONArray();}
    }
    void put(String k,JSONArray a){db.edit().putString(key(k),a.toString()).apply();}
    void remember(JSONObject st){
        JSONArray members=st.optJSONArray("members");
        StringBuilder roster=new StringBuilder(st.optString("code"));
        if(members!=null)for(int i=0;i<members.length();i++){
            JSONObject m=members.optJSONObject(i);
            if(m!=null)roster.append(":").append(m.optString("username"));
        }
        if(recentRoom.equals(roster.toString()))return;
        recentRoom=roster.toString();
        if(members==null)return;
        JSONArray old=list("recent"), next=new JSONArray();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<members.length()+old.length();i++){
            JSONObject m=i<members.length()?members.optJSONObject(i):old.optJSONObject(i-members.length());
            if(m==null)continue;
            String u=m.optString("username");
            if(u.isEmpty()||client.savedUsername().equals(u)||!seen.add(u))continue;
            try{next.put(new JSONObject().put("username",u).put("display",m.optString("display",u)));}catch(JSONException ignored){}
            if(next.length()==20)break;
        }
        if(!next.toString().equals(old.toString()))put("recent",next);
    }
    void save(String u,JSONObject m,boolean incoming){
        if(u.isEmpty())return;
        JSONArray a=list("dm:"+u);
        while(a.length()>=60)a.remove(0);
        put("dm:"+u,a.put(m));
        db.edit().putLong(key("last:"+u),System.currentTimeMillis()).apply();
        if(incoming && !(visible && u.equals(reading))){
            db.edit().putInt(key("new:"+u),number("new:"+u)+1).apply();
            alert("chat",u,"پیام جدید از "+m.optString("from",u),"برای خواندن پیام وارد دوستان شو");
        }
    }
    int total(){
        int n=0;
        JSONObject snap=client.lastFriends();
        JSONArray a=snap==null?null:snap.optJSONArray("friends");
        if(a!=null)for(int i=0;i<a.length();i++){
            JSONObject m=a.optJSONObject(i);
            if(m!=null)n+=number("new:"+m.optString("username"));
        }
        return n;
    }
    void read(String u){
        reading=u;
        db.edit().remove(key("new:"+u)).apply();
        cancel("chat",u);
    }
    void cancel(String type,String u){
        try{ctx.getSystemService(NotificationManager.class).cancel(key(type+":"+u),439);}catch(RuntimeException ignored){}
    }
    void alert(String type,String u,String title,String body){
        if(flag("mute:"+u)||flag("silent:"+type))return;
        try{
            NotificationManager nm=ctx.getSystemService(NotificationManager.class);
            if(Build.VERSION.SDK_INT>=33 && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)return;
            String channel="social_"+type;
            Notification.Builder b;
            if(Build.VERSION.SDK_INT>=26){
                nm.createNotificationChannel(new NotificationChannel(channel,type.equals("chat")?"پیام خصوصی":type.equals("invite")?"دعوت بازی":"دوستی",NotificationManager.IMPORTANCE_DEFAULT));
                b=new Notification.Builder(ctx,channel);
                if(type.equals("invite"))b.setTimeoutAfter(30000);
            }else b=new Notification.Builder(ctx);
            Intent i=ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
            if(i!=null)b.setContentIntent(PendingIntent.getActivity(ctx,439,i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
            nm.notify(key(type+":"+u),439,b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title).setContentText(body).setVisibility(Notification.VISIBILITY_SECRET)
                .setOnlyAlertOnce(true).setAutoCancel(true).build());
        }catch(RuntimeException ignored){}
    }
    void reset(){
        dismiss();
        recentRoom=""; pendingUser=null; pendingText=null; invitation=null; reading=""; query=""; page="دوستان";
        try{
            NotificationManager nm=ctx.getSystemService(NotificationManager.class);
            for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
                if(n.getId()==439 && n.getTag()!=null && n.getTag().startsWith(key("")))nm.cancel(n.getTag(),439);
        }catch(RuntimeException ignored){}
    }
    boolean send(String u,String text){
        long now=android.os.SystemClock.elapsedRealtime();
        if(!client.isAuthed()||text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>500||
            (pendingUser!=null && now-pendingAt<10000))return false;
        pendingUser=u; pendingText=text; pendingAt=now;
        client.dm(u,text);
        return true;
    }
    void event(String op,JSONObject m){
        String from=m.optString("from"), to=m.optString("to");
        switch(op){
            case "error": case "auth_ok": pendingUser=null;break;
            case "dm":save(m.optString("from_user"),m,true);break;
            case "dm_sent":
                if(to.equals(pendingUser)){
                    try{save(to,new JSONObject().put("from_user",client.savedUsername()).put("text",pendingText)
                        .put("ts",System.currentTimeMillis()/1000).put("offline",m.optBoolean("offline")),false);}
                    catch(JSONException ignored){}
                    pendingUser=null;
                }
                break;
            case "friend_req":alert("friend",from,"درخواست دوستی",m.optString("display",from)+" درخواست دوستی فرستاد");break;
            case "friend_added":cancel("friend",m.optString("username"));alert("friend",m.optString("username"),"دوست جدید",m.optString("display")+" به دوستانت اضافه شد");break;
            case "room_invite":
                if((invitation!=null && expires>System.currentTimeMillis())||db.getLong(key("until:"+from),0)>System.currentTimeMillis()||flag("mute:"+from))return;
                invitation=m;expires=System.currentTimeMillis()+30000;
                alert("invite",from,"دعوت به تیکن ۳",m.optString("from_display",from)+" تو را به بازی دعوت کرد");
                break;
        }
    }
    static String status(JSONObject m){
        switch(m.optString("state")){
            case "online":return "آنلاین";
            case "room":return "در اتاق تیکن ۳";
            case "playing":return "در حال بازی";
            default:return "آفلاین";
        }
    }
    void invite(NetplayOnlineFlowDialogFragment f,JSONObject m){
        String u=m.optString("username");
        if(f.mRoomState==null){
            if(m.has("code")) client.joinFriend(u);
            else {
                f.inviteAfterCreate=u;
                f.showScreen(NetplayOnlineFlowDialogFragment.Screen.CREATE);
            }
        }else client.inviteFriend(u);
    }
    void profile(NetplayOnlineFlowDialogFragment f,JSONObject m){
        String u=m.optString("username"),name=m.optString("display",u);
        String[] actions={"پیام خصوصی", f.mRoomState==null&&m.has("code")?"پیوستن به اتاق":"دعوت به بازی",
            flag("fav:"+u)?"حذف از علاقه‌مندی‌ها":"★ افزودن به علاقه‌مندی‌ها",
            flag("mute:"+u)?"فعال کردن اعلان‌ها":"بی‌صدا کردن و رد دعوت‌ها","حذف دوست","مسدود کردن"};
        Context c=f.requireContext();
        LinearLayout box=new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad=NetplayUiKit.dpI(c,16);
        box.setPadding(pad,pad,pad,pad);
        box.setBackgroundColor(0xff171c2e);
        int color=NetplayUiKit.colorFor(u);
        box.addView(NetplayUiKit.avatar(c,name.isEmpty()?"؟":name.substring(0,1),color,NetplayUiKit.shade(color,0.72f)),new LinearLayout.LayoutParams(4*pad,4*pad));
        box.addView(NetplayUiKit.label(c,name+"  @"+u,18,0xfff5f6ff,"Bold"));
        box.addView(NetplayUiKit.label(c,status(m)+(m.has("code")?"  •  "+(m.optBoolean("priv")?"خصوصی":"عمومی"):""),14,0xff67dcff,"Medium"));
        ScrollView scroll=new ScrollView(c);
        scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(c).setView(scroll).create();
        for(int j=0;j<actions.length;j++){
            final int i=j;
            TextView action=NetplayUiKit.button(c,actions[i],i==1?NetplayUiKit.BTN_ACCENT:i>=4?NetplayUiKit.BTN_DANGER:NetplayUiKit.BTN_GHOST,v->{
                dialog.dismiss();
                if(i==0){open(f,m);return;}
                if(i==1){invite(f,m);return;}
                if(i<4){
                    String k=(i==2?"fav:":"mute:")+u;
                    db.edit().putBoolean(key(k),!flag(k)).apply();refresh(f);return;
                }
                new AlertDialog.Builder(f.requireContext()).setTitle(actions[i]+" • "+name)
                    .setPositiveButton("تأیید",(a,b)->{if(i==4)client.friendRemove(u);else client.friendBlock(u);client.friendsList();})
                    .setNegativeButton("انصراف",null).show();
            });
            if(i==0||i==2||i==3)action.setTextColor(0xfff5f6ff);
            add(box,action);
        }
        dialog.show();
    }
    void open(NetplayOnlineFlowDialogFragment f,JSONObject m){
        f.mDmWith=m.optString("username"); f.mDmDisplay=m.optString("display",f.mDmWith);
        f.showScreen(NetplayOnlineFlowDialogFragment.Screen.DM);
    }
    void refresh(NetplayOnlineFlowDialogFragment f){
        if(f.mFriendsList!=null && client.lastFriends()!=null)NetplayFlowPanels.renderFriends(f,client.lastFriends());
    }
    AlertDialog current;
    void dismiss(){
        if(current!=null)current.dismiss();
        current=null;
    }
    void prompt(NetplayOnlineFlowDialogFragment f,JSONObject inv){
        if(inv!=invitation||!f.isResumed()||expires<=System.currentTimeMillis())return;
        if(current!=null && current.isShowing())return;
        String u=inv.optString("from");
        AlertDialog a=new AlertDialog.Builder(f.requireContext()).setTitle("دعوت به تیکن ۳")
            .setMessage(inv.optString("from_display",u)+" • "+(inv.optBoolean("priv")?"اتاق خصوصی":"اتاق عمومی")+" • "+inv.optInt("count")+" از "+inv.optInt("cap")+" نفر")
            .setPositiveButton("پذیرفتن",(d,i)->{
                if(inv!=invitation||expires<=System.currentTimeMillis()){f.toast("دعوت منقضی شد");return;}
                if(f.mRoomState!=null){f.toast("ابتدا از اتاق فعلی خارج شو");return;}
                NetplayFlowPanels.joinPrompt(f,inv);
            }).setNegativeButton("رد",null).setNeutralButton("۵ دقیقه مسدود",(d,i)->
                db.edit().putLong(key("until:"+u),System.currentTimeMillis()+300000).apply()).create();
        a.setOnDismissListener(d->{current=null;if(invitation==inv){invitation=null;cancel("invite",u);if(f.isAdded())refresh(f);}});
        current=a; a.show();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{if(a.isShowing())a.dismiss();},Math.max(1,expires-System.currentTimeMillis()));
    }
    JSONObject peer(String u){
        JSONObject data=client.lastFriends();
        JSONArray a=data==null?null:data.optJSONArray("friends");
        if(a!=null)for(int i=0;i<a.length();i++){
            JSONObject m=a.optJSONObject(i);
            if(m!=null&&u.equals(m.optString("username")))return m;
        }
        return null;
    }
    boolean matches(JSONObject m){
        return (m.optString("username")+" "+m.optString("display")).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
    }
    void add(LinearLayout l,View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=NetplayUiKit.dpI(ctx,8);l.addView(v,lp);
    }
    boolean render(NetplayOnlineFlowDialogFragment f,JSONObject data){
        Context c=f.requireContext();
        LinearLayout l=f.mFriendsList;
        JSONArray friends=data.optJSONArray("friends"),requests=data.optJSONArray("incoming");
        ArrayList<JSONObject> people=new ArrayList<>();
        int online=0;
        if(friends!=null)for(int i=0;i<friends.length();i++){
            JSONObject m=friends.optJSONObject(i);
            if(m==null)continue;
            if(!status(m).equals("آفلاین"))online++;
            if(matches(m))people.add(m);
        }
        HorizontalScrollView strip=new HorizontalScrollView(c);
        strip.setHorizontalScrollBarEnabled(true);strip.setScrollbarFadingEnabled(false);
        LinearLayout tabs=new LinearLayout(c);strip.addView(tabs);
        int[] counts={online,total(),requests==null?0:requests.length(),0,0};
        int index=0;
        for(String t:new String[]{"دوستان","پیام‌ها","درخواست‌ها","اخیر","مسدودها"}){
            int n=counts[index++];
            TextView b=NetplayUiKit.button(c,t+(n>0?" "+n+(index==1?" آنلاین":""):""),page.equals(t)?NetplayUiKit.BTN_ACCENT:NetplayUiKit.BTN_GHOST,v->{page=t;refresh(f);});
            tabs.addView(b,new LinearLayout.LayoutParams(-2,-2));
            if(page.equals(t))strip.post(()->strip.scrollTo(Math.max(0,b.getLeft()-strip.getWidth()/3),0));
        }
        tabs.addView(NetplayUiKit.button(c,"اعلان‌ها",NetplayUiKit.BTN_GHOST,v->{
            String[] keys={"chat","friend","invite"};
            boolean[] enabled={!flag("silent:chat"),!flag("silent:friend"),!flag("silent:invite")};
            new AlertDialog.Builder(c).setTitle("اعلان‌های اندروید")
                .setMultiChoiceItems(new String[]{"پیام خصوصی","درخواست و پذیرش دوستی","دعوت به بازی"},enabled,
                    (dialog,i,on)->db.edit().putBoolean(key("silent:"+keys[i]),!on).apply())
                .setPositiveButton("بستن",null)
                .setNeutralButton("تنظیمات گوشی",(dialog,i)->{
                    try{c.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+ctx.getPackageName())));}catch(RuntimeException ignored){}
                }).show();
        }),new LinearLayout.LayoutParams(-2,-2));
        add(l,strip);
        if(invitation!=null&&expires>System.currentTimeMillis()){
            JSONObject inv=invitation;
            add(l,NetplayUiKit.button(c,"دعوت از "+inv.optString("from_display")+" • بررسی",NetplayUiKit.BTN_ACCENT,v->prompt(f,inv)));
        }
        int start=l.getChildCount();
        if(page.equals("دوستان")||page.equals("پیام‌ها")){
            Collections.sort(people,(a,b)->Long.compare(rank(b),rank(a)));
            for(JSONObject m:people){
                if(page.equals("پیام‌ها") && !db.contains(key("dm:"+m.optString("username"))))continue;
                add(l,NetplayFlowPanels.friendRow(f,c,m));
            }
        }else if(page.equals("اخیر")){
            JSONArray recent=list("recent");
            for(int i=0;i<recent.length();i++){
                JSONObject m=recent.optJSONObject(i);
                if(m==null||!matches(m))continue;
                String u=m.optString("username");
                JSONArray blocked=data.optJSONArray("blocked");
                boolean hidden=false;
                if(blocked!=null)for(int j=0;j<blocked.length();j++){
                    JSONObject b=blocked.optJSONObject(j);
                    if(u.equals(b==null?blocked.optString(j):b.optString("username"))){hidden=true;break;}
                }
                if(hidden)continue;
                JSONObject known=peer(u);
                if(known!=null)add(l,NetplayFlowPanels.friendRow(f,c,known));
                else add(l,NetplayUiKit.button(c,m.optString("display",u)+"  @"+u+"   •   درخواست دوستی",NetplayUiKit.BTN_GHOST,v->f.doFriendAdd(u)));
            }
        }else{
            for(String group:page.equals("مسدودها")?new String[]{"blocked"}:new String[]{"incoming","outgoing"}){
                JSONArray a=data.optJSONArray(group);
                if(a==null)continue;
                for(int i=0;i<a.length();i++){
                    JSONObject m=a.optJSONObject(i);
                    if(m!=null){
                        String u=m.optString("username");
                        if(!u.isEmpty()&&matches(m))add(l,group.equals("blocked")?
                            NetplayFlowPanels.blockedRow(f,c,u):NetplayFlowPanels.requestRow(f,c,m));
                    }
                    else{
                        String u=a.optString(i);
                        if(u.isEmpty()||!u.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
                        add(l,group.equals("blocked")?NetplayFlowPanels.blockedRow(f,c,u):NetplayFlowPanels.outgoingRow(f,c,u));
                    }
                }
            }
        }
        if(l.getChildCount()==start)add(l,NetplayUiKit.label(c,!query.isEmpty()?"نتیجه‌ای پیدا نشد":page.equals("دوستان")?"نام کاربری دوستت را وارد کن و + را بزن":"هنوز موردی اینجا نیست",14,NetplayUiKit.T.txt2,"Medium"));
        return true;
    }
    long rank(JSONObject m){
        String u=m.optString("username");
        long last=db.getLong(key("last:"+u),0);
        return page.equals("پیام‌ها")?last:last+(flag("fav:"+u)?10000000000000L:0)+(status(m).equals("آفلاین")?0:5000000000000L);
    }
}

