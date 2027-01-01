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
    final Social447 plus=new Social447(this);
    final Pro447 pro=new Pro447(this);
    final Context ctx;
    final SharedPreferences db;
    final NetplayOnlineClient client;
    String pendingUser, pendingText;
    long pendingAt;
    String editorKey="";
    java.lang.ref.WeakReference<EditText> editor=new java.lang.ref.WeakReference<>(null);
    boolean acknowledged;
    void confirmText(String u){
        String k=key("draft:"+u);
        if(!pendingText.equals((drafts.containsKey(k)?drafts.get(k):"").trim()))return;
        drafts.remove(k);
        EditText e=editor.get();
        if(e!=null && k.equals(editorKey) && e.getText().toString().trim().equals(pendingText))e.setText("");
    }
    JSONObject invitation;
    long expires;
    String page="دوستان", query="", reading="", recentRoom="";
    boolean visible;
    String filter="همه";
    final Map<String,String> drafts=new HashMap<>();
    static String norm(String text){
        return text.toLowerCase(Locale.ROOT).replace('ي','ی').replace('ك','ک')
            .replace("‌","").replace(" ","").replace("@","");
    }
    boolean include(JSONObject m){
        String u=m.optString("username");
        switch(filter){
            case "آنلاین":return !"آفلاین".equals(status(m));
            case "آمادهٔ دعوت":return "online".equals(m.optString("state"));
            case "ستاره‌دار":return flag("fav:"+u);
            case "خوانده‌نشده":return number("new:"+u)>0;
            default:return true;
        }
    }
    void chatTools(NetplayOnlineFlowDialogFragment f,LinearLayout p,EditText input){
        Context c=f.requireContext();
        plus.attach(f);String u=f.mDmWith,k=key("draft:"+u);
        editorKey=k;editor=new java.lang.ref.WeakReference<>(input);
        input.setText(drafts.get(k));
        input.setSelection(input.length());
        input.setMaxLines(3);
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence a,int b,int x,int d){}
            public void onTextChanged(CharSequence a,int b,int x,int d){}
            public void afterTextChanged(android.text.Editable e){
                if(e.length()==0)drafts.remove(k);else {drafts.put(k,e.toString());if(input.hasFocus())plus.typing(u);}
            }
        });
        JSONObject friend=peer(u);
        LinearLayout bar=new LinearLayout(c);
        bar.setBaselineAligned(false);bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView info=NetplayUiKit.label(c,"@"+u+"  •  "+(friend==null?"":Social447.detail(friend)),12,NetplayUiKit.T.txt,"Medium");
        info.setMaxLines(2);info.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        info.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.setOnClickListener(v->{JSONObject user=peer(u);if(user!=null)profile(f,user);});
        bar.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(NetplayUiKit.button(c,"جست‌وجو",NetplayUiKit.BTN_GHOST,v->{
            EditText q=NetplayUiKit.input(c,"جست‌وجو در پیام‌های این گوشی",false);
            LinearLayout body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);
            body.addView(q);
            ListView hits=new ListView(c);
            body.addView(hits,new LinearLayout.LayoutParams(-1,NetplayUiKit.dpI(c,180)));
            ArrayList<Integer> positions=new ArrayList<>();
            ArrayAdapter<String> rows=new ArrayAdapter<>(c,android.R.layout.simple_list_item_1);
            hits.setAdapter(rows);
            AlertDialog dialog=new AlertDialog.Builder(c).setView(body).setNegativeButton("بستن",null).create();
            q.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence a,int b,int x,int d){}
                public void onTextChanged(CharSequence a,int b,int x,int d){}
                public void afterTextChanged(android.text.Editable e){
                    rows.clear();positions.clear();
                    if(f.mDmList==null || !u.equals(f.mDmWith))return;
                    for(int i=f.mDmList.getChildCount()-1;i>=0;i--){
                        Object t=f.mDmList.getChildAt(i).getTag();
                        if(t instanceof String && norm((String)t).contains(norm(e.toString()))){
                            positions.add(i);rows.add((String)t);
                        }
                    }
                    if(positions.isEmpty())rows.add("پیامی پیدا نشد");
                }
            });
            hits.setOnItemClickListener((parent,vv,i,id)->{
                if(i>=positions.size()||f.mDmList==null||!u.equals(f.mDmWith))return;
                View target=f.mDmList.getChildAt(positions.get(i));
                if(target==null)return;
                dialog.dismiss();
                f.mDmScroll.smoothScrollTo(0,target.getTop());
                target.setAlpha(.45f);target.animate().alpha(1f).setDuration(700).start();
            });
            q.setText("");dialog.show();
        }));
        bar.addView(NetplayUiKit.button(c,"بیشتر",NetplayUiKit.BTN_GHOST,v->{
            new AlertDialog.Builder(c).setItems(new String[]{"پروفایل دوست","پاک کردن گفت‌وگو از این گوشی"},(d,i)->{
                if(i==0){info.performClick();return;}
                new AlertDialog.Builder(c).setMessage("پیام‌های این گفت‌وگو فقط از این گوشی پاک شوند؟")
                .setNegativeButton("انصراف",null).setPositiveButton("پاک کردن",(x,y)->{
                    if(!k.equals(key("draft:"+u))||!u.equals(f.mDmWith)||f.mDmList==null)return;
                    db.edit().putLong(key("hidden:"+u),System.currentTimeMillis()/1000).remove(key("dm:"+u)).remove(key("last:"+u)).apply();
                    read(u);f.mDmList.removeAllViews();
                }).show();
            }).show();
        }));
        for(int i=1;i<bar.getChildCount();i++){
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)bar.getChildAt(i).getLayoutParams();
            lp.setMarginStart(NetplayUiKit.dpI(c,6));
        }
        p.addView(bar,0);
    }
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
        reading=u;plus.enter(u);
        db.edit().remove(key("new:"+u)).apply();
        cancel("chat",u);
    }
    void cancel(String type,String u){
        try{ctx.getSystemService(NotificationManager.class).cancel(key(type+":"+u),439);}catch(RuntimeException ignored){}
    }
    void alert(String type,String u,String title,String body){
        if(pro.quiet()||flag("silence-"+type+":"+u)||flag("mute:"+u)||flag("silent:"+type))return;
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
            Intent i=new Intent(ctx,GameLauncherActivity.class).setAction("ps1.social")
                .putExtra("kind",type).putExtra("peer",u).putExtra("account",client.savedUsername())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            b.setContentIntent(PendingIntent.getActivity(ctx,key(type+":"+u).hashCode(),i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
            nm.notify(key(type+":"+u),439,b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title).setContentText(body).setVisibility(Notification.VISIBILITY_SECRET)
                .setOnlyAlertOnce(true).setAutoCancel(true).build());
        }catch(RuntimeException ignored){}
    }
    void reset(){
        dismiss();
        plus.resetAvatarRequest();plus.enabled=false;plus.me=new JSONObject();pro.leave();editor.clear();drafts.clear();filter="همه";recentRoom=""; pendingUser=null; pendingText=null; invitation=null; reading=""; query=""; page="دوستان";
        try{
            NotificationManager nm=ctx.getSystemService(NotificationManager.class);
            for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
                if(n.getId()==439 && n.getTag()!=null && n.getTag().startsWith(key("")))nm.cancel(n.getTag(),439);
        }catch(RuntimeException ignored){}
    }
    boolean send(String u,String text){return send(u,text,"");}
    boolean send(String u,String text,String audio){
        long now=android.os.SystemClock.elapsedRealtime();
        if(!client.isAuthed()||text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>500||
            (pendingUser!=null && now-pendingAt<10000))return false;
        pendingUser=u; pendingText=text; pendingAt=now;
        if(plus.enabled){
            plus.emit("msg","to",u,"text",text,"reply",u.equals(pro.replyPeer)?pro.reply:"","audio",audio);
            pro.clearReply();
        }else client.dm(u,text);
        return true;
    }
    void event(String op,JSONObject m){
        String from=m.optString("from"), to=m.optString("to");
        acknowledged=false;
        switch(op){
            case "error":if(pendingUser!=null&&m.optBoolean("dm_error"))pendingUser=null;break;
            case "auth_ok": pendingUser=null;pendingText=null;break;
            case "dm":String sender=m.optString("from_user");save(sender,m,true);plus.receipt(sender,m,visible&&sender.equals(reading));break;
            case "dm_sent":
                if(to.equals(pendingUser)){
                    acknowledged=true;if(!m.optBoolean("voice"))confirmText(to);
                    try{save(to,new JSONObject().put("from_user",client.savedUsername()).put("text",pendingText).put("voice",m.optBoolean("voice")).put("quote",m.optString("quote")).put("reply",m.optString("reply")).put("id",m.optString("id"))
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
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
                    if(invitation==m){invitation=null;cancel("invite",from);}
                },30050);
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
        JSONObject live=peer(u);
        if(live==null || (status(live).equals("آفلاین")&&!live.optBoolean("can_notify"))){f.toast("دوستت در دسترس نیست");return;}
        m=live;if(Social447.other(m)){plus.launch(f.requireContext(),m);return;}
        if(f.mRoomState==null){
            if(!m.optString("code").isEmpty()) client.joinFriend(u);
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
        box.setBackgroundColor(0xff211d32);
        int color=NetplayUiKit.colorFor(u);
        box.addView(NetplayUiKit.avatar(c,ArcadeAvatar.face(m,u),color,NetplayUiKit.shade(color,0.72f)),new LinearLayout.LayoutParams(4*pad,4*pad));
        box.addView(NetplayUiKit.label(c,Social447.nameOnly(m)+"  @"+u,18,0xfff5f6ff,"Bold"));
        box.addView(NetplayUiKit.label(c,Social447.detail(m)+(m.has("code")?"  •  "+(m.optBoolean("priv")?"خصوصی":"عمومی"):""),14,0xff67dcff,"Medium"));
        ScrollView scroll=new ScrollView(c);
        scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(c).setView(scroll).create();
        pro.profile(f,box,m,dialog);
        if(f.mRoomState==null&&"online".equals(m.optString("state"))&&!Social447.other(m)){
            add(box,NetplayUiKit.button(c,"دعوت سریع • ساخت اتاق عمومی دونفره",NetplayUiKit.BTN_ACCENT,v->{
                dialog.dismiss();dialogQuick(f,u);
            }));
        }
        if(plus.enabled){
            box.addView(NetplayUiKit.label(c,m.optInt("games")+" بازی آنلاین  •  "+m.optString("bio"),14,0xffd0dbf0,"Medium"));
            add(box,NetplayUiKit.button(c,"گزارش تخلف",NetplayUiKit.BTN_DANGER,v->plus.report(c,u)));
        }
        add(box,NetplayUiKit.button(c,"کپی نام کاربری",NetplayUiKit.BTN_GHOST,v->{
            ClipboardManager clipboard=(ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("نام کاربری",u));
            f.toast("نام کاربری کپی شد");
        }));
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
            if(i==1&&Social447.other(m))action.setText("باز کردن بازی دوست");
            if(i==1 && "آفلاین".equals(status(m))&&!m.optBoolean("can_notify")){action.setText("دعوت • دوستت آفلاین است");action.setEnabled(false);action.setAlpha(.55f);}
            if(i==0||i==2||i==3)action.setTextColor(0xfff5f6ff);
            add(box,action);
        }
        dialog.show();
    }
    void dialogQuick(NetplayOnlineFlowDialogFragment f,String u){
        f.inviteAfterCreate=u;f.showScreen(NetplayOnlineFlowDialogFragment.Screen.CREATE);
        client.createRoom(false,"",2,"تیکن ۳",false,false);f.showLoading(true);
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

        if(inv!=invitation||expires<=System.currentTimeMillis()){f.toast("دعوت دیگر فعال نیست");refresh(f);return;}
        if(!f.isResumed())return;
        if(current!=null && current.isShowing())return;
        String u=inv.optString("from");
        final boolean[] decided={false};
        AlertDialog a=new AlertDialog.Builder(f.requireContext()).setTitle("دعوت به تیکن ۳")
            .setMessage(inv.optString("from_display",u)+" • "+(inv.optBoolean("priv")?"اتاق خصوصی":"اتاق عمومی")+" • "+inv.optInt("count")+" از "+inv.optInt("cap")+" نفر")
            .setPositiveButton("پذیرفتن",(d,i)->{
        
        if(inv!=invitation||expires<=System.currentTimeMillis()){f.toast("دعوت منقضی شد");return;}
                if(f.mRoomState!=null){f.toast("ابتدا از اتاق فعلی خارج شو");return;}
                decided[0]=true;NetplayFlowPanels.joinPrompt(f,inv);
            }).setNegativeButton("رد",(d,i)->decided[0]=true).setNeutralButton("۵ دقیقه مسدود",(d,i)->{decided[0]=true;
                db.edit().putLong(key("until:"+u),System.currentTimeMillis()+300000).apply();}).create();
        a.setOnDismissListener(d->{current=null;if(invitation==inv && (decided[0]||expires<=System.currentTimeMillis())){invitation=null;cancel("invite",u);if(f.isAdded())refresh(f);}});
        current=a; a.show();a.getWindow().getDecorView().setAlpha(.2f);a.getWindow().getDecorView().animate().alpha(1f).setDuration(220).start();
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
        return norm(m.optString("username")+" "+m.optString("display")).contains(norm(query));
    }
    void add(LinearLayout l,View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=NetplayUiKit.dpI(ctx,8);l.addView(v,lp);
    }
    boolean render(NetplayOnlineFlowDialogFragment f,JSONObject data){
        plus.attach(f);Context c=f.requireContext();
        LinearLayout l=f.mFriendsList;
        f.updateNav();
        JSONArray friends=data.optJSONArray("friends"),requests=data.optJSONArray("incoming");
        ArrayList<JSONObject> people=new ArrayList<>();
        int online=0;
        if(friends!=null)for(int i=0;i<friends.length();i++){
            JSONObject m=friends.optJSONObject(i);
            if(m==null)continue;
            if(!status(m).equals("آفلاین"))online++;
            if(matches(m) && (!page.equals("دوستان") || include(m)))people.add(m);
        }
        HorizontalScrollView strip=new HorizontalScrollView(c);
        strip.setHorizontalScrollBarEnabled(true);strip.setScrollbarFadingEnabled(false);
        LinearLayout tabs=new LinearLayout(c);strip.addView(tabs);
        int[] counts={online,total(),requests==null?0:requests.length(),0,0,0};
        if(page.equals("دوستان")){
            String[] options={"همه","آنلاین","آمادهٔ دعوت","ستاره‌دار","خوانده‌نشده"};
            TextView filters=NetplayUiKit.button(c,"فیلتر • "+filter,NetplayUiKit.BTN_GHOST,v->{
                new AlertDialog.Builder(c).setTitle("نمایش دوستان")
                    .setSingleChoiceItems(options,Arrays.asList(options).indexOf(filter),(d,i)->{
                        filter=options[i];d.dismiss();refresh(f);
                    }).setNegativeButton("بستن",null).show();
            });
            tabs.addView(filters,new LinearLayout.LayoutParams(-2,-2));
        }
        if(plus.enabled)tabs.addView(NetplayUiKit.button(c,"پروفایل من",NetplayUiKit.BTN_GHOST,v->plus.edit(c)));
        int index=0;
        for(String t:new String[]{"دوستان","پیام‌ها","درخواست‌ها","پیشنهادها","اخیر","مسدودها"}){
            int n=counts[index++];
            TextView b=NetplayUiKit.button(c,t+(n>0?" "+n+(index==1?" آنلاین":""):""),page.equals(t)?NetplayUiKit.BTN_ACCENT:NetplayUiKit.BTN_GHOST,v->{page=t;refresh(f);});
            LinearLayout.LayoutParams tabSize=new LinearLayout.LayoutParams(-2,-2);
            tabSize.setMarginEnd(NetplayUiKit.dpI(c,6));
            tabs.addView(b,index==1?0:tabs.getChildCount(),tabSize);
            if(page.equals(t))strip.post(()->strip.scrollTo(Math.max(0,b.getLeft()-strip.getWidth()/3),0));
        }
        tabs.addView(NetplayUiKit.button(c,"تازه‌سازی",NetplayUiKit.BTN_GHOST,v->{
            if(!client.isAuthed()){f.toast("اتصال به لابی برقرار نیست");return;}
            client.friendsList();
        }),new LinearLayout.LayoutParams(-2,-2));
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
        if(page.equals("دوستان")&&query.isEmpty())pro.self(f,l,people);
        add(l,strip);
        if(invitation!=null&&expires>System.currentTimeMillis()){
            JSONObject inv=invitation;
            TextView review=NetplayUiKit.button(c,"دعوت از "+inv.optString("from_display")+" • بررسی",NetplayUiKit.BTN_ACCENT,v->prompt(f,inv));
            add(l,review);
            review.postDelayed(()->review.setVisibility(View.GONE),Math.max(1,expires-System.currentTimeMillis()));
        }
        int start=l.getChildCount();
        if(page.equals("دوستان")||page.equals("پیام‌ها")){
            Collections.sort(people,(a,b)->Long.compare(rank(b),rank(a)));
            for(JSONObject m:people){
                if(page.equals("پیام‌ها") && !db.contains(key("dm:"+m.optString("username"))) && !drafts.containsKey(key("draft:"+m.optString("username"))) && m.optLong("last_ts")<=db.getLong(key("hidden:"+m.optString("username")),0))continue;
                add(l,NetplayFlowPanels.friendRow(f,c,m));
            }
        }else if(page.equals("پیشنهادها")){
            JSONArray candidates=data.optJSONArray("suggest");
            if(candidates!=null)for(int i=0;i<candidates.length();i++){
                JSONObject m=candidates.optJSONObject(i);if(m==null||!matches(m))continue;
                String u=m.optString("username");
                add(l,NetplayUiKit.button(c,m.optString("display")+"  @"+u+" • هم‌بازی اخیر  ＋",NetplayUiKit.BTN_GHOST,v->f.doFriendAdd(u)));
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
                if(page.equals("درخواست‌ها") && a.length()>0 && query.isEmpty())
                    add(l,NetplayUiKit.label(c,(group.equals("incoming")?"دریافتی":"ارسال‌شده")+"  •  "+a.length(),13,NetplayUiKit.T.acc1,"Bold"));
                for(int i=0;i<a.length();i++){
                    JSONObject m=a.optJSONObject(i);
                    if(m!=null){
                        String u=m.optString("username");
                        if(!u.isEmpty()&&matches(m))add(l,group.equals("blocked")?
                            NetplayFlowPanels.blockedRow(f,c,u):group.equals("outgoing")?NetplayFlowPanels.outgoingRow(f,c,u):NetplayFlowPanels.requestRow(f,c,m));
                    }
                    else{
                        String u=a.optString(i);
                        if(u.isEmpty()||!u.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
                        add(l,group.equals("blocked")?NetplayFlowPanels.blockedRow(f,c,u):NetplayFlowPanels.outgoingRow(f,c,u));
                    }
                }
            }
        }
        if(l.getChildCount()==start)add(l,NetplayUiKit.label(c,!query.isEmpty()?"نتیجه‌ای پیدا نشد":page.equals("دوستان")&&!filter.equals("همه")?"دوستی با این فیلتر پیدا نشد":page.equals("دوستان")?"نام کاربری دوستت را وارد کن و + را بزن":"هنوز موردی اینجا نیست",14,NetplayUiKit.T.txt2,"Medium"));
        return true;
    }
    long rank(JSONObject m){
        String u=m.optString("username");
        long last=Math.max(m.optLong("last_ts")*1000L,db.getLong(key("last:"+u),0));
        return page.equals("پیام‌ها")?last+(flag("pin:"+u)?20000000000000L:0):last+(flag("fav:"+u)?10000000000000L:0)+(status(m).equals("آفلاین")?0:5000000000000L);
    }
}

