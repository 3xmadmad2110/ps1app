package com.github.stenzek.duckstation;
import com.google.firebase.messaging.*;
import java.util.Map;
public final class Push447 extends FirebaseMessagingService {
    public static void refresh(android.content.Context ctx){
        android.content.Context c=ctx.getApplicationContext();
        FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token->{
            if(token!=null&&!token.isEmpty()&&!token.equals(c.getSharedPreferences("tekken_friends_v1",0).getString("push_device","")))bind(c,token);
        });
    }
    @Override public void onNewToken(String token){bind(this,token);}
    static void bind(android.content.Context context,String token){
        context.getSharedPreferences("tekken_friends_v1",0).edit().putString("push_device",token).apply();
        new android.os.Handler(context.getMainLooper()).post(()->{
            NetplayOnlineClient c=NetplayOnlineClient.peek();
            if(c!=null&&c.social!=null)c.social.plus.emit("sx_device","device",token);
        });
    }
    @Override public void onMessageReceived(RemoteMessage message){
        Map<String,String> m=message.getData();
        String type=m.get("Kind"),peer=m.get("Peer"),to=m.get("To");
        if(peer==null||to==null||!("invite".equals(type)||"chat".equals(type)||"friend".equals(type)))return;
        long at;
        try{at=Long.parseLong(m.get("At"));}catch(Exception e){return;}
        if("invite".equals(type)&&(System.currentTimeMillis()/1000-at>=30||at<=0))return;
        NetplayOnlineClient c=NetplayOnlineClient.get(getApplicationContext());
        if(c.social==null||!to.equals(c.savedUsername()))return;
        TekkenFriends h=c.social;
        if("invite".equals(type)&&h.db.getLong(h.key("until:"+peer),0)>System.currentTimeMillis())return;
        String title="invite".equals(type)?"دعوت به بازی":"friend".equals(type)?"درخواست دوستی":"پیام خصوصی";
        if("invite".equals(type)){
            long until=Math.min(System.currentTimeMillis()+30000,(at+30)*1000);
            String details="تیکن ۳   •   برای دیدن اتاق لمس کن";
            org.json.JSONObject room=new org.json.JSONObject();
            try{
                int cap=Integer.parseInt(m.get("Capacity")), count=Integer.parseInt(m.get("Count"));
                if(cap>=2&&cap<=4&&count>=0&&count<=cap){
                    room.put("count",count).put("cap",cap).put("priv",Boolean.parseBoolean(m.get("Private")))
                        .put("started",Boolean.parseBoolean(m.get("Started")));
                    details=SocialNotice.details(room);
                }
            }catch(NumberFormatException|org.json.JSONException ignored){}
            SocialNotice.post(h,type,peer,"دعوت به تیکن ۳ از @"+peer,details,room,until,false);
            return;
        }
        h.alert(type,peer,title+" از @"+peer,"chat".equals(type)?"برای خواندن پیام خصوصی لمس کن":"برای پاسخ به درخواست لمس کن");
    }
}
