package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import org.json.*;
import static com.github.stenzek.duckstation.ArcadeUi.digits;

final class PlayerProfile extends PlayerSheet {
    private static WeakReference<PlayerProfile> visible=new WeakReference<>(null);
    final TekkenFriends h;
    final String user;
    final TextView avatar,name,bio,mode,games,friends,unread,requests,privacy,online,time;
    final String[] modes={"normal","ready","busy","hidden"};
    static void open(Context c,TekkenFriends h){
        Activity a=host(c);
        if(h==null||!h.client.isAuthed()||a==null||a.isFinishing()||a.isDestroyed()||showing(h))return;
        PlayerProfile s=new PlayerProfile(a,h);
        visible=new WeakReference<>(s);s.show();s.refresh();
        h.client.friendsList();TekkenAdCheck.sync(a,h.client);
        AlertOptions.firstLogin(a,h);
    }
    static boolean showing(TekkenFriends h){
        PlayerProfile p=visible.get();
        return p!=null&&p.h==h&&p.dialog.isShowing();
    }
    static void changed(TekkenFriends h){
        PlayerProfile p=visible.get();
        if(p!=null&&p.h==h&&p.dialog.isShowing())p.body.post(p::refresh);
    }
    @Override void closed(){if(visible.get()==this)visible.clear();}
    boolean valid(){
        boolean same=h.client.isAuthed()&&user.equals(h.client.savedUsername());
        if(!same)dialog.dismiss();return same;
    }
    PlayerProfile(Activity a,TekkenFriends hub){
        super(a,"پروفایل من");h=hub;user=h.client.savedUsername();
        LinearLayout lead=panel(0xff46315a,0xff29243d,0x88aa87ff);
        LinearLayout head=row();
        avatar=text("",24,PAPER);avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(ArcadeUi.surface(a,0xff85557a,0xff402f56,21));
        avatar.setContentDescription("تغییر آواتار");
        avatar.setOnClickListener(v->{if(valid())h.plus.chooseAvatar(a);});
        head.addView(avatar,dp(72),dp(72));
        LinearLayout labels=col();labels.setPadding(dp(6),0,dp(12),0);
        name=text("",17,PAPER);labels.addView(name);
        TextView id=text("@"+user,13,MINT);id.setTextDirection(View.TEXT_DIRECTION_LTR);
        id.setMinHeight(dp(38));id.setContentDescription("کپی نام کاربری "+user);
        id.setOnClickListener(v->{
            if(!valid())return;
            ClipboardManager cb=a.getSystemService(ClipboardManager.class);
            if(cb!=null){cb.setPrimaryClip(ClipData.newPlainText("username","@"+user));if(android.os.Build.VERSION.SDK_INT<33)toast("نام کاربری کپی شد");}
        });labels.addView(id);
        head.addView(labels,new LinearLayout.LayoutParams(0,-2,1));lead.addView(head);
        bio=text("",13,DIM);add(lead,bio,8);
        LinearLayout tools=row();
        split(tools,button("تغییر آواتار",null,false,v->{if(valid())h.plus.chooseAvatar(a);}),
            button("کد دوستی","grid",false,v->{if(valid())h.pro.share(a);}));
        add(lead,tools,10);add(body,lead,3);
        mode=button("وضعیت من",null,false,v->presence());add(body,mode,8);
        LinearLayout stats=panel(0xff30304b,0xff252239,0x446d6291);
        LinearLayout top=row(),bottom=row();
        games=metric();friends=metric();unread=metric();requests=metric();
        split(top,games,friends);split(bottom,unread,requests);
        stats.addView(top);add(stats,bottom,10);
        online=text("",12,MINT);online.setGravity(Gravity.CENTER);add(stats,online,9);
        add(body,stats,8);
        LinearLayout wallet=panel(0xff473141,0xff30253b,0x88ffb066);
        time=text("زمان آنلاین",14,GOLD);wallet.addView(time);
        add(wallet,button("خرید اشتراک","crown",true,v->{if(valid())VipStore.open(a,h.client,null);}),9);add(body,wallet,8);
        section("تنظیمات حساب");
        add(body,button("ویرایش پروفایل و حریم خصوصی","users",false,v->{if(valid())h.plus.edit(a);}),6);
        privacy=text("",12,DIM);add(body,privacy,7);
        add(body,button("صدا و اعلان‌ها","chat",false,v->{if(valid())AlertOptions.open(a,h);}),9);
        add(body,button("تازه‌سازی اطلاعات",null,false,v->{
            if(valid()){h.client.friendsList();TekkenAdCheck.sync(a,h.client);refresh();}
        }),7);
    }
    TextView metric(){TextView t=text("",14,PAPER);t.setGravity(Gravity.CENTER);return t;}
    void presence(){
        if(!valid())return;
        if(!user.equals(h.plus.me.optString("username"))){toast("منتظر اطلاعات حساب بمان");return;}
        String[] titles=new String[modes.length];int current=0;
        for(int i=0;i<modes.length;i++){
            titles[i]=Pro447.modeName(modes[i]);if(modes[i].equals(h.pro.mode(h.plus.me)))current=i;
        }
        new AlertDialog.Builder(a).setTitle("وضعیت حضور").setSingleChoiceItems(titles,current,(d,i)->{
            if(valid())h.plus.emit("sx_mode","mode",modes[i]);d.dismiss();
        }).setNegativeButton("انصراف",null).show();
    }
    static int count(JSONObject o,String key){
        JSONArray arr=o==null?null:o.optJSONArray(key);return arr==null?0:arr.length();
    }
    void refresh(){
        if(!dialog.isShowing()||!valid())return;
        JSONObject m=h.plus.me;
        boolean known=user.equals(m.optString("username"));
        if(!known)m=new JSONObject();
        String display=known?Social447.nameOnly(m):h.client.savedDisplay();
        name.setText(display.isEmpty()?user:display);
        AvatarArt.bind(avatar,ArcadeAvatar.face(m,display.isEmpty()?user:display),64);
        bio.setText(m.optString("bio").trim().isEmpty()?"در بخش ویرایش پروفایل، خودت را معرفی کن.":m.optString("bio"));
        mode.setText("وضعیت حضور   •   "+(known?Pro447.modeName(h.pro.mode(m)):"…")+"   ▾");
        games.setText((m.has("games")?digits(m.optInt("games")):"–")+" بازی");
        JSONObject f=h.client.lastFriends();
        friends.setText((f==null?"–":digits(count(f,"friends")))+" دوست");
        unread.setText(digits(h.total())+" پیام جدید");
        requests.setText((f==null?"–":digits(count(f,"incoming")))+" درخواست");
        int now=0;
        JSONArray list=f==null?null:f.optJSONArray("friends");
        if(list!=null)for(int i=0;i<list.length();i++){
            JSONObject friend=list.optJSONObject(i);
            if(friend!=null&&!"off".equals(friend.optString("state","off")))now++;
        }
        online.setText(f==null?"در حال دریافت فهرست دوستان…":digits(now)+" دوست آنلاین   •   "+digits(count(f,"blocked"))+" مسدودشده");
        boolean recent=user.equals(Arcade450.lastUser)&&SystemClock.elapsedRealtime()-Arcade450.lastAt<90000;
        time.setText(recent?(Arcade450.lastVip?"اشتراک ویژه":"زمان آنلاین")+"   •   "+VipStore.time(Arcade450.left):"برای دیدن زمان آنلاین، تازه‌سازی کن");
        privacy.setText(known?(m.optBoolean("private")?"آخرین بازدید مخفی است":"آخرین بازدید برای دوستان پیداست")+
            (m.optBoolean("noinvite")?"   •   دعوت بسته است":"")+(m.optBoolean("nochat")?"   •   پیام بسته است":"")+
            (m.optBoolean("norequests")?"   •   درخواست دوستی بسته است":""):"در حال دریافت تنظیمات…");
    }
}
