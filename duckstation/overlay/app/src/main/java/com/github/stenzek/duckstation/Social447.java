package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

final class Social447 {
    final TekkenFriends h;
    boolean enabled;
    JSONObject me=new JSONObject();
    
    long lastTyped;
    final Handler ui=new Handler(Looper.getMainLooper());
    java.lang.ref.WeakReference<NetplayOnlineFlowDialogFragment> screen=new java.lang.ref.WeakReference<>(null);
    Social447(TekkenFriends hub){h=hub;}
    void emit(String op,Object... args){
        if(!enabled||!h.client.isAuthed())return;
        try{
            JSONObject o=new JSONObject().put("op",op);
            for(int i=0;i<args.length;i+=2)o.put((String)args[i],args[i+1]);
            h.client.send(o);
        }catch(JSONException ignored){}
    }
    void attach(NetplayOnlineFlowDialogFragment f){screen=new java.lang.ref.WeakReference<>(f);}
    void auth(JSONObject m){
        resetAvatarRequest();
        enabled=m.optBoolean("social447");me=new JSONObject();
        if(enabled){
            String token=h.db.getString("push_device","");
            if(!token.isEmpty())emit("sx_device","device",token);
            try{
                Class.forName("com.github.stenzek.duckstation.Push447").getMethod("refresh",Context.class).invoke(null,h.ctx);
            }catch(Exception|LinkageError unavailable){}
        }
    }
    void typing(String u){
        long now=SystemClock.elapsedRealtime();
        if(now-lastTyped>2200){lastTyped=now;emit("sx_typing","to",u);}
    }
    void receipt(String u,JSONObject msg,boolean read){
        if(!msg.optString("id").isEmpty()&&u.equals(msg.optString("from_user"))&&!msg.optBoolean("read"))
            emit("sx_receipt","id",msg.optString("id"),"to",u,"read",read);
    }
    void enter(String u){
        if(!h.visible||u.isEmpty())return;
        emit("sx_chat","to",u);
    }
    void redraw(String u){
        NetplayOnlineFlowDialogFragment f=screen.get();
        if(f==null||!f.isAdded()||!u.equals(f.mDmWith)||f.mDmList==null||f.mDmScroll==null)return;
        boolean bottom=!f.mDmScroll.canScrollVertically(1);
        int y=f.mDmScroll.getScrollY();
        f.mDmList.removeAllViews();
        JSONArray rows=h.list("dm:"+u);
        for(int i=0;i<rows.length();i++)if(rows.optJSONObject(i)!=null)NetplayFlowPanels.appendDmBubble(f,rows.optJSONObject(i));
        ScrollView sv=f.mDmScroll;
        sv.post(()->{if(bottom)sv.fullScroll(View.FOCUS_DOWN);else sv.scrollTo(0,y);});
    }
    void event(String op,JSONObject m){
        NetplayOnlineFlowDialogFragment f=screen.get();
        String u=m.optString("from");
        if("sx_audio".equals(op)){h.pro.play(m);return;}
        if("sx_changed".equals(op)){
            JSONArray rows=h.list("dm:"+u);
            for(int i=0;i<rows.length();i++){
                JSONObject x=rows.optJSONObject(i);if(x==null)continue;
                try{
                    if(m.optString("id").equals(x.optString("id"))){
                        x.put("reactions",m.optString("reactions"));
                        if(m.optBoolean("deleted"))x.put("text","پیام حذف شد").put("deleted",true).put("quote","").put("voice",false);
                    }
                    if(m.optBoolean("deleted")&&m.optString("id").equals(x.optString("reply")))x.put("quote","پیام حذف شد");
                }catch(Exception ignored){}
            }
            h.put("dm:"+u,rows);redraw(u);
            if(f!=null&&f.isAdded()&&f.mDmList==null)h.refresh(f);
            return;
        }
        if("sx_me".equals(op)){
            JSONObject updated=m.optJSONObject("profile");
            if(updated==null||!h.client.savedUsername().equals(updated.optString("username")))return;
            me=updated;
            PlayerProfile.changed(h);
            if(pendingAvatar!=null&&pendingAvatar.equals(me.optString("avatar"))){
                TextView target=homeAvatar.get();
                if(target!=null&&target.isAttachedToWindow())AvatarArt.bind(target,ArcadeAvatar.face(me,h.client.savedUsername()),38);
                resetAvatarRequest();
                if(h.visible||target!=null||PlayerProfile.showing(h))Toast.makeText(h.ctx,"آواتار ذخیره شد",Toast.LENGTH_SHORT).show();
            }
            if(f!=null&&f.isAdded()&&f.mFriendsList!=null)h.refresh(f);
            return;
        }
        if("sx_reported".equals(op)){Toast.makeText(h.ctx,"گزارش برای بررسی ثبت شد",Toast.LENGTH_SHORT).show();return;}
        if("sx_typing".equals(op)&&f!=null&&f.isAdded()&&h.visible&&u.equals(h.reading)&&f.mTitleView!=null){
            TextView title=f.mTitleView;title.setText("در حال نوشتن…");
            int serial=++typingEpoch;
            ui.postDelayed(()->{if(serial==typingEpoch&&u.equals(h.reading)&&f.mTitleView==title)title.setText(f.mDmDisplay);},3500);
        }
        if("sx_receipt".equals(op)){
            JSONArray a=h.list("dm:"+u);
            for(int i=0;i<a.length();i++){
                JSONObject x=a.optJSONObject(i);
                if(x!=null&&!x.optString("id").isEmpty()&&((m.optJSONObject("ids")!=null&&m.optJSONObject("ids").has(x.optString("id")))||m.optString("id").equals(x.optString("id")))){
                    try{x.put("delivered",true).put("read",m.optBoolean("read")||x.optBoolean("read"));}catch(JSONException ignored){}
                }
            }
            h.put("dm:"+u,a);redraw(u);
        }
        if("sx_chat".equals(op)){
            String peer=m.optString("peer");
            JSONArray cloud=m.optJSONArray("rows");
            if(peer.isEmpty()||cloud==null)return;
            JSONArray local=h.list("dm:"+peer);
            Map<String,JSONObject> byId=new LinkedHashMap<>();
            long hidden=h.db.getLong(h.key("hidden:"+peer),0);
            for(int i=0;i<local.length();i++){
                JSONObject x=local.optJSONObject(i);if(x==null)continue;
                String id=x.optString("id");byId.put(id.isEmpty()?"local"+i:id,x);
            }
            String latest="";
            for(int i=0;i<cloud.length();i++){
                JSONObject x=cloud.optJSONObject(i);if(x==null||x.optLong("Ts")<=hidden)continue;
                String id=x.optString("ID");if(id.isEmpty())continue;
                try{byId.put(id,new JSONObject().put("id",id).put("from_user",x.optString("From")).put("text",x.optString("Text"))
                    .put("voice",x.optBoolean("Voice")).put("deleted",x.optBoolean("Deleted")).put("quote",x.optString("Quote")).put("reply",x.optString("Reply")).put("reactions",x.optString("Reactions")).put("ts",x.optLong("Ts")).put("delivered",x.optBoolean("Delivered")).put("read",x.optBoolean("Read")));}
                catch(JSONException ignored){}
                if(peer.equals(x.optString("From"))&&!x.optBoolean("Read"))latest=id;
            }
            ArrayList<JSONObject> all=new ArrayList<>(byId.values());
            Collections.sort(all,(a,b)->Long.compare(a.optLong("ts"),b.optLong("ts")));
            JSONArray result=new JSONArray();for(int i=Math.max(0,all.size()-60);i<all.size();i++)result.put(all.get(i));
            if(result.length()>0){h.put("dm:"+peer,result);h.db.edit().putLong(h.key("last:"+peer),result.optJSONObject(result.length()-1).optLong("ts")*1000L).apply();}
            if(!latest.isEmpty()&&h.visible&&peer.equals(h.reading))emit("sx_receipt","to",peer,"id",latest,"read",true,"through",true);
            redraw(peer);
        }
    }
    int typingEpoch;
    static String label(JSONObject m){
        String icon=m.optString("avatar");
        return nameOnly(m);
    }
    static String nameOnly(JSONObject m){
        String name=m.optString("display");if(name.isEmpty())name=m.optString("username");
        return name+(m.optBoolean("vip")?"  • VIP آزمایشی":"");
    }
    static boolean other(JSONObject m){String id=m.optString("catalog");return !id.isEmpty()&&!id.equals("tekken_3");}
    static String detail(JSONObject m){
        String text=TekkenFriends.status(m);if(!"off".equals(m.optString("state"))&&("busy".equals(m.optString("mode"))||"ready".equals(m.optString("mode"))))text+=" • "+Pro447.modeName(m.optString("mode"));
        if(other(m))text+=" • "+GameCatalog.socialGame(m.optString("catalog"))[1];
        if(m.optInt("cap")>0)text+=" • "+m.optInt("count")+" از "+m.optInt("cap");
        if("off".equals(m.optString("state"))&&m.optLong("seen")>0)
            {
                long minutes=Math.max(0,(System.currentTimeMillis()/1000-m.optLong("seen"))/60);
                text+=" • آخرین بازدید "+(minutes<1?"همین الان":minutes<60?minutes+" دقیقه پیش":minutes<1440?(minutes/60)+" ساعت پیش":(minutes/1440)+" روز پیش");
            }
        return text;
    }
    void launch(Context c,JSONObject friend){
        String id=friend.optString("catalog");String[] item=GameCatalog.socialGame(id);
        if(!id.matches("[a-z0-9_]{1,80}"))return;
        String pkg=android.net.Uri.parse(item[2]).getLastPathSegment();
        if(pkg==null||!pkg.matches("com\\.farsipsx[0-9]*(\\.ps1app\\.[a-z0-9_]+)?"))pkg="com.farsipsx.ps1app."+id;
        Intent launch=c.getPackageManager().getLaunchIntentForPackage(pkg);
        String url="https://cafebazaar.ir/app/"+pkg;
        new AlertDialog.Builder(c).setTitle(item[1]).setMessage(detail(friend))
            .setPositiveButton(launch==null?"صفحهٔ بازار":"اجرای بازی",(d,i)->{
                try{c.startActivity(launch!=null?launch:new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)));}
                catch(RuntimeException e){Toast.makeText(c,"امکان باز کردن بازی یا بازار نیست",Toast.LENGTH_SHORT).show();}
            }).setNegativeButton("بستن",null).show();
    }
    private String pendingAvatar;
    private int avatarSerial;
    private boolean ready(Context c,String account){
        if(!enabled||!h.client.isAuthed()||account.isEmpty()||!account.equals(h.client.savedUsername())
                ||!account.equals(me.optString("username"))){
            Toast.makeText(c,"ابتدا به لابی وصل شو و منتظر دریافت پروفایل بمان.",Toast.LENGTH_SHORT).show();
            return false;
        }
        if(pendingAvatar!=null){
            Toast.makeText(c,"در انتظار تأیید آواتار قبلی",Toast.LENGTH_SHORT).show();return false;
        }
        return true;
    }
    private java.lang.ref.WeakReference<TextView> homeAvatar=new java.lang.ref.WeakReference<>(null);
    void chooseAvatar(Context c){chooseAvatar(c,null);}
    void chooseAvatar(Context c,TextView target){
        String account=h.client.savedUsername();
        if(!ready(c,account))return;
        ArcadeAvatar.picker(c,me,me.optString("avatar"),icon->{
            if(!ready(c,account)||icon.equals(me.optString("avatar")))return;
            int request=++avatarSerial;
            pendingAvatar=icon;
            homeAvatar=new java.lang.ref.WeakReference<>(target);
            h.client.send(ArcadeAvatar.payload(me,icon));
            ui.postDelayed(()->{
                if(request!=avatarSerial||pendingAvatar==null)return;
                boolean notify=h.visible||homeAvatar.get()!=null;
                resetAvatarRequest();
                if(account.equals(h.client.savedUsername())&&notify)
                    Toast.makeText(h.ctx,"تأیید آواتار نرسید. اتصال را بررسی کن.",Toast.LENGTH_SHORT).show();
            },10000);
        });
    }
    void resetAvatarRequest(){++avatarSerial;pendingAvatar=null;homeAvatar.clear();}
    void edit(Context c){
        String account=h.client.savedUsername();
        if(!ready(c,account))return;
        int pad=NetplayUiKit.dpI(c,16);
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(pad,pad/2,pad,pad);box.setBackgroundColor(0xff1d192f);
        TextView title=NetplayUiKit.label(c,nameOnly(me)+"  @"+account,16,0xffffd477,"Bold");
        title.setPadding(0,pad/2,0,pad);box.addView(title);
        String[] selected={me.optString("avatar")};
        TextView pick=NetplayUiKit.button(c,"",NetplayUiKit.BTN_ACCENT,null);
        Runnable paint=()->pick.setText((ArcadeAvatar.title(selected[0]))+"   •   تغییر آواتار");
        paint.run();
        pick.setOnClickListener(v->ArcadeAvatar.picker(c,me,selected[0],icon->{selected[0]=icon;paint.run();}));
        box.addView(pick);
        EditText bio=NetplayUiKit.input(c,"دربارهٔ من",false);bio.setText(me.optString("bio"));
        bio.setTextColor(0xfff8f5ff);bio.setHintTextColor(0xffc7bed7);
        bio.setBackground(ArcadeUi.surface(c,0xff322f49,0xff29243d,14));
        bio.setOnFocusChangeListener(null);
        bio.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.topMargin=pad;box.addView(bio,bp);
        String[] names={"پیام خصوصی از دوستان","دعوت به بازی از دوستان","درخواست دوستی از دیگران","نمایش آخرین بازدید به دوستان"};
        String[] fields={"nochat","noinvite","norequests","private"};
        CheckBox[] opts=new CheckBox[4];
        for(int i=0;i<4;i++){CheckBox b=new CheckBox(c);b.setText(names[i]);b.setTextColor(0xffecf4ff);b.setChecked(!me.optBoolean(fields[i]));box.addView(b);opts[i]=b;}
        ScrollView scroll=new ScrollView(c);scroll.addView(box);
        new AlertDialog.Builder(c).setTitle("پروفایل و حریم خصوصی").setView(scroll).setNegativeButton("انصراف",null)
            .setPositiveButton("ذخیره",(d,i)->{if(ready(c,account))emit("sx_profile","bio",bio.getText().toString(),"avatar",selected[0],
                fields[0],!opts[0].isChecked(),fields[1],!opts[1].isChecked(),fields[2],!opts[2].isChecked(),fields[3],!opts[3].isChecked());}).show();
    }
    void report(Context c,String u){
        EditText reason=new EditText(c);reason.setHint("دلیل گزارش، حداکثر ۱۸۰ حرف");
        reason.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(180)});
        new AlertDialog.Builder(c).setTitle("گزارش تخلف @"+u).setView(reason).setNegativeButton("انصراف",null)
            .setPositiveButton("ارسال گزارش",(d,i)->{String text=reason.getText().toString().trim();
                if(text.isEmpty())Toast.makeText(c,"دلیل گزارش را بنویس",Toast.LENGTH_SHORT).show();
                else emit("sx_report","to",u,"reason",text);}).show();
    }
}
