package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.io.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

final class Pro447 {
    final TekkenFriends h;
    final Handler ui=new Handler(Looper.getMainLooper());
    String reply="",replyPeer="",audioId="";
    TextView quoted,voice;
    MediaRecorder rec;
    MediaPlayer player;
    File sound,playFile;
    long start;
    final Runnable timeout=()->stop(true);
    Pro447(TekkenFriends hub){h=hub;}
    int d(int n){return NetplayUiKit.dpI(h.ctx,n);}
    GradientDrawable bg(int a,int b,int radius){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});
        g.setCornerRadius(d(radius));return g;
    }
    TextView label(Context c,String text,int size,int color){
        TextView t=NetplayUiKit.label(c,text,size,color,"Bold");t.setGravity(Gravity.CENTER);return t;
    }
    void toast(String text){Toast.makeText(h.ctx,text,Toast.LENGTH_SHORT).show();}
    String mode(JSONObject m){return m.optString("mode","normal");}
    boolean quiet(){JSONObject r=h.client.currentRoomState();return h.flag("dnd")||(h.flag("gameDnd")&&r!=null&&r.optBoolean("started"));}
    void settings(Context c,String u){
        String[] keys=u.isEmpty()?new String[]{"dnd","gameDnd"}:new String[]{"silence-chat:"+u,"silence-invite:"+u,"silence-friend:"+u};
        String[] labels=u.isEmpty()?new String[]{"مزاحم نشوید","سکوت هنگام بازی آنلاین"}:new String[]{"اعلان پیام","اعلان دعوت","اعلان دوستی"};
        boolean[] state=new boolean[keys.length];for(int i=0;i<keys.length;i++)state[i]=h.flag(keys[i])==u.isEmpty();
        new AlertDialog.Builder(c).setTitle(u.isEmpty()?"حالت سکوت":"اعلان‌های @"+u).setMultiChoiceItems(labels,state,
            (a,i,on)->h.db.edit().putBoolean(h.key(keys[i]),on==u.isEmpty()).apply()).setPositiveButton("بستن",null).show();
    }
    void share(Context c){
        String id=h.client.savedUsername();
        String link="farsipsx://friend/"+android.net.Uri.encode(id);
        try{
            int n=d(156);
            BitMatrix bits=new MultiFormatWriter().encode(link,BarcodeFormat.QR_CODE,n,n);
            Bitmap image=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);
            for(int y=0;y<n;y++)for(int x=0;x<n;x++)image.setPixel(x,y,bits.get(x,y)?Color.BLACK:Color.WHITE);
            ImageView v=new ImageView(c);v.setImageBitmap(image);
            new AlertDialog.Builder(c).setTitle("@"+id).setView(v).setPositiveButton("اشتراک‌گذاری",(a,i)->{
                try{c.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,
                    "در تیکن ۳ دوست من شو\n@"+id+"\n"+link+"\nhttps://cafebazaar.ir/app/com.farsipsx.ps1app.tekken_3"),"ارسال پروفایل"));}catch(Exception e){toast("برنامه‌ای برای اشتراک‌گذاری پیدا نشد");}
            }).setNegativeButton("بستن",null).show();
        }catch(Exception e){toast("ساخت کد ممکن نشد");}
    }
    void self(NetplayOnlineFlowDialogFragment f,LinearLayout list,ArrayList<JSONObject> people){
        Context c=f.requireContext();JSONObject m=h.plus.me;
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(d(12),d(6),d(12),d(6));
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);row.setBackground(bg(0xff46293e,0xff29243d,20));
        LinearLayout card=new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);card.setBackground(bg(0xff46293e,0xff29243d,20));
        row.setBackground(null);row.setPadding(d(10),d(10),d(10),d(6));card.addView(row);
        String name=m.has("username")?Social447.nameOnly(m):h.client.savedUsername();
        TextView face=label(c,ArcadeAvatar.face(m,name),23,0xfffaf7ff);
        AvatarArt.bind(face,ArcadeAvatar.face(m,name),46);
        face.setBackground(NetplayUiKit.ripple(c,bg(0xff69445a,0xff3d3049,18)));
        face.setContentDescription("پروفایل من");face.setOnClickListener(v->PlayerProfile.open(c,h));
        row.addView(face,d(50),d(50));
        LinearLayout details=new LinearLayout(c);details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(d(8),0,d(8),0);details.setOnClickListener(v->PlayerProfile.open(c,h));
        TextView t=label(c,name,14,0xfff6f7ff);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);details.addView(t);
        TextView edit=label(c,"پروفایل من",12,0xffddcbe3);edit.setGravity(Gravity.START);details.addView(edit);
        row.addView(details,new LinearLayout.LayoutParams(0,-2,1));
        TextView choose=label(c,"تغییر آواتار",12,0xffffc17d);
        choose.setPadding(d(10),0,d(10),0);choose.setMinHeight(d(46));
        choose.setBackground(NetplayUiKit.ripple(c,bg(0xff543644,0xff402c42,14)));
        choose.setOnClickListener(v->h.plus.chooseAvatar(c));row.addView(choose);
        LinearLayout actions=new LinearLayout(c);actions.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        actions.setGravity(Gravity.CENTER_VERTICAL);card.addView(actions);
        TextView games=label(c,ArcadeUi.digits(m.optInt("games"))+" بازی",12,0xffebdef1);
        actions.addView(games,new LinearLayout.LayoutParams(0,d(44),1));
        TextView state=label(c,modeName(mode(m)),12,0xff6af5d9);state.setPadding(d(10),d(10),d(10),d(10));
        state.setOnClickListener(v->new AlertDialog.Builder(c).setTitle("وضعیت من").setItems(
            new String[]{"عادی","آمادهٔ بازی","مشغول","نامرئی"},(a,i)->h.plus.emit("sx_mode","mode",new String[]{"normal","ready","busy","hidden"}[i])).show());
        actions.addView(state);
        TextView qr=label(c,"QR",14,0xffffd383);qr.setPadding(d(10),d(10),d(10),d(10));qr.setOnClickListener(v->share(c));actions.addView(qr,d(46),d(46));
        TextView bell=label(c,quiet()?"ساکت":"صدا",12,0xfff0ccff);bell.setPadding(d(6),d(10),d(6),d(10));bell.setOnClickListener(v->AlertOptions.open(c,h));actions.addView(bell,d(56),d(46));
        h.add(list,card);
        HorizontalScrollView strip=new HorizontalScrollView(c);LinearLayout avatars=new LinearLayout(c);
        strip.addView(avatars);strip.setHorizontalScrollBarEnabled(false);
        for(JSONObject friend:people){
            if("آفلاین".equals(TekkenFriends.status(friend)))continue;
            String name1=friend.optString("display",friend.optString("username"));
            LinearLayout chip=new LinearLayout(c);chip.setGravity(Gravity.CENTER);chip.setOrientation(LinearLayout.VERTICAL);
            String icon=ArcadeAvatar.face(friend,name1);
            TextView av=label(c,icon,17,Color.WHITE);AvatarArt.bind(av,icon,32);
            GradientDrawable g=bg(0xff493049,0xff28253d,22);
            g.setStroke(d(2),color(friend));av.setBackground(g);chip.addView(av,d(38),d(38));
            TextView nick=label(c,name1,11,NetplayUiKit.T.txt);nick.setSingleLine();nick.setEllipsize(android.text.TextUtils.TruncateAt.END);chip.addView(nick);
            chip.setOnClickListener(v->h.profile(f,friend));avatars.addView(chip,d(76),-2);
        }
        if(avatars.getChildCount()>0)h.add(list,strip);
    }
    static int color(JSONObject m){return "playing".equals(m.optString("state"))?0xffffc74c:"آفلاین".equals(TekkenFriends.status(m))?0xff96a4b8:0xff41dea5;}
    static String modeName(String s){return "hidden".equals(s)?"نامرئی":"busy".equals(s)?"مشغول":"ready".equals(s)?"آمادهٔ بازی":"عادی";}
    void profile(NetplayOnlineFlowDialogFragment f,LinearLayout box,JSONObject m,AlertDialog dialog){
        String u=m.optString("username");Context c=f.requireContext();
        JSONArray common=m.optJSONArray("common");StringBuilder names=new StringBuilder();
        if(common!=null)for(int i=0;i<common.length();i++)names.append("  @").append(common.optString(i));
        if(names.length()>0)h.add(box,label(c,"دوستان مشترک"+names,13,0xffa4d5ff));
        long when=m.optLong("met");
        if(when>0)h.add(box,label(c,"آخرین بازی مشترک • "+GameCatalog.socialGame(m.optString("metGame"))[1]+" • "+android.text.format.DateFormat.format("yyyy/MM/dd  HH:mm",when*1000),12,0xffb5c3de));
        h.add(box,NetplayUiKit.button(c,h.flag("pin:"+u)?"برداشتن سنجاق":"سنجاق گفت‌وگو",NetplayUiKit.BTN_GHOST,v->{
            h.db.edit().putBoolean(h.key("pin:"+u),!h.flag("pin:"+u)).apply();dialog.dismiss();h.refresh(f);
        }));
        h.add(box,NetplayUiKit.button(c,"اعلان‌های این دوست",NetplayUiKit.BTN_GHOST,v->settings(c,u)));
    }
    void chat(NetplayOnlineFlowDialogFragment f,LinearLayout p,LinearLayout bar){
        Context c=f.requireContext();String u=f.mDmWith;
        quoted=label(c,"",12,0xff74e5e2);quoted.setMaxLines(1);quoted.setVisibility(View.GONE);
        quoted.setOnClickListener(v->clearReply());p.addView(quoted,p.getChildCount()-1);
        voice=NetplayUiKit.button(c,"صوت",NetplayUiKit.BTN_GHOST,v->record(f,u));bar.addView(voice,0);
    }
    void clearReply(){reply="";replyPeer="";if(quoted!=null)quoted.setVisibility(View.GONE);}
    void bubble(NetplayOnlineFlowDialogFragment f,JSONObject m,LinearLayout b,TextView text,boolean own){
        Context c=f.requireContext();String id=m.optString("id"),u=f.mDmWith;
        // The bubble and its contrast follow the shared chat theme.
        text.setTextColor(NetplayUiKit.T.txt);text.setTextIsSelectable(false);
        if(m.optBoolean("deleted")){b.removeAllViews();b.addView(label(c,"پیام حذف شد",12,0xffb8c5d5));b.setOnLongClickListener(null);b.setTag("");return;}
        String q=m.optString("quote");
        if(!q.isEmpty()){TextView qv=label(c,"↩ "+q,12,0xff93ede1);qv.setMaxLines(2);b.addView(qv,0);}
        String reactions=m.optString("reactions");if(!reactions.isEmpty())b.addView(label(c,reactions,16,Color.WHITE));
        if(m.optBoolean("voice")){
            text.setText("▶  پخش پیام صوتی");text.setOnClickListener(v->{audioId=id;h.plus.emit("sx_audio","to",u,"id",id);});
        }
        if(!id.isEmpty()&&h.plus.enabled)b.setOnClickListener(v->{
            String[] options=own?new String[]{"پاسخ","واکنش","حذف برای هر دو • تا ۵ دقیقه"}:new String[]{"پاسخ","واکنش"};
            new AlertDialog.Builder(c).setItems(options,(a,i)->{
                if(i==0){reply=id;replyPeer=u;quoted.setText("✕    پاسخ به  "+m.optString("text"));quoted.setVisibility(View.VISIBLE);return;}
                if(i==1){String[] reactions1={"👍","❤️","😂","🔥","😮","👏","حذف واکنش"};new AlertDialog.Builder(c).setItems(reactions1,(d,j)->h.plus.emit("sx_react","to",u,"id",id,"emoji",j==6?"":reactions1[j])).show();return;}
                new AlertDialog.Builder(c).setMessage("پیام برای هر دو نفر حذف شود؟").setNegativeButton("انصراف",null).setPositiveButton("حذف",(d,j)->h.plus.emit("sx_delete","to",u,"id",id)).show();
            }).show();
        });
    }
    void record(NetplayOnlineFlowDialogFragment f,String u){
        if(rec!=null){stop(true);return;}
        if(f.requireContext().checkSelfPermission("android.permission.RECORD_AUDIO")!=0){f.requestPermissions(new String[]{"android.permission.RECORD_AUDIO"},447);toast("بعد از دادن مجوز دوباره صوت را بزن");return;}
        if(h.client.currentRoomState()!=null){toast("برای جلوگیری از تداخل با صدای روم، بیرون اتاق ضبط کن");return;}
        stopPlayer();
        try{
            sound=File.createTempFile("dmv",".amr",h.ctx.getCacheDir());
            rec=new MediaRecorder();rec.setAudioSource(MediaRecorder.AudioSource.MIC);
            rec.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB);rec.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            rec.setAudioEncodingBitRate(12200);rec.setOutputFile(sound.getPath());rec.prepare();rec.start();
            start=SystemClock.elapsedRealtime();voice.setText("پایان");ui.postDelayed(timeout,12000);
            toast("ضبط تا ۱۲ ثانیه • برای پایان دوباره بزن");
        }catch(Exception e){stop(false);toast("ضبط صدا در دسترس نیست");}
    }
    void stop(boolean ask){
        ui.removeCallbacks(timeout);if(rec==null)return;
        try{rec.stop();}catch(Exception e){ask=false;}finally{rec.release();rec=null;if(voice!=null)voice.setText("صوت");}
        try{
            if(!ask||sound==null||sound.length()<10||sound.length()>24000)return;
            NetplayOnlineFlowDialogFragment f=h.plus.screen.get();if(f==null||!f.isResumed())return;
            byte[] data=new byte[(int)sound.length()];
            try(DataInputStream s=new DataInputStream(new FileInputStream(sound))){s.readFully(data);}
            String u=f.mDmWith;
            new AlertDialog.Builder(f.requireContext()).setMessage("ارسال پیام صوتی "+Math.max(1,(SystemClock.elapsedRealtime()-start)/1000)+" ثانیه‌ای به @"+u+"؟")
                .setPositiveButton("ارسال",(dialog,i)->{if(u.equals(h.reading)&&!h.send(u,"پیام صوتی",android.util.Base64.encodeToString(data,2)))toast("ارسال انجام نشد، وضعیت اتصال را بررسی کن");})
                .setNegativeButton("حذف",null).show();
        }catch(Exception e){toast("ضبط کامل نشد");}finally{if(sound!=null)sound.delete();sound=null;}
    }
    void stopPlayer(){if(player!=null){player.release();player=null;}if(playFile!=null)playFile.delete();playFile=null;audioId="";}
    void leave(){stop(false);stopPlayer();clearReply();voice=null;quoted=null;}
    void play(JSONObject m){
        if(!audioId.equals(m.optString("id"))||!h.visible||!h.reading.equals(m.optString("from")))return;
        stopPlayer();
        try{
            playFile=File.createTempFile("recv",".amr",h.ctx.getCacheDir());
            try(FileOutputStream s=new FileOutputStream(playFile)){s.write(android.util.Base64.decode(m.getString("audio"),2));}
            player=new MediaPlayer();player.setDataSource(playFile.getPath());player.setOnCompletionListener(mp->stopPlayer());
            player.setOnErrorListener((mp,x,y)->{stopPlayer();toast("صدا قابل پخش نیست");return true;});
            player.setOnPreparedListener(mp->{if(player==mp)mp.start();});player.prepareAsync();
        }catch(Exception e){stopPlayer();toast("صدا قابل پخش نیست");}
    }
}
