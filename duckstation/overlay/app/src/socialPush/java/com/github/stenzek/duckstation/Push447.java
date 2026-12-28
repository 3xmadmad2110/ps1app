package com.github.stenzek.duckstation;
import com.google.firebase.messaging.*;
import java.util.Map;
public final class Push447 extends FirebaseMessagingService {
    @Override public void onNewToken(String token){
        getSharedPreferences("tekken_friends_v1",0).edit().putString("push_device",token).apply();
        new android.os.Handler(getMainLooper()).post(()->{
            NetplayOnlineClient c=NetplayOnlineClient.peek();
            if(c!=null&&c.social!=null)c.social.plus.emit("sx_device","device",token);
        });
    }
    @Override public void onMessageReceived(RemoteMessage message){
        Map<String,String> m=message.getData();
        String type=m.get("Kind"),peer=m.get("Peer"),to=m.get("To");
        if(peer==null||to==null||type==null)return;
        long at;
        try{at=Long.parseLong(m.get("At"));}catch(Exception e){return;}
        if("invite".equals(type)&&System.currentTimeMillis()/1000-at>=30)return;
        NetplayOnlineClient c=NetplayOnlineClient.get(getApplicationContext());
        if(c.social==null||!to.equals(c.savedUsername()))return;
        TekkenFriends h=c.social;
        if("invite".equals(type)&&h.db.getLong(h.key("until:"+peer),0)>System.currentTimeMillis())return;
        String title="invite".equals(type)?"دعوت به بازی":"friend".equals(type)?"درخواست دوستی":"پیام خصوصی";
        h.alert(type,peer,title,"از طرف @"+peer);
    }
}
