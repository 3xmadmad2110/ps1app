package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.audiofx.*;
import android.os.*;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.security.KeyPair;
import java.util.concurrent.*;
import org.json.*;

final class RoomVoice {
    static final int REQUEST = 4261;
    private static final String MIC = android.Manifest.permission.RECORD_AUDIO;
    private static final int RATE=16000, N=RoomAudioPacket.SAMPLES;
    private final NetplayOnlineClient client;
    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService keys = Executors.newSingleThreadExecutor();
    private final ExecutorService recorder = Executors.newSingleThreadExecutor();
    private final ExecutorService speaker = Executors.newSingleThreadExecutor();
    private final ArrayBlockingQueue<String> audio = new ArrayBlockingQueue<>(3);
    private final java.util.Set<String> muted = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private volatile String code="", peer="", remoteKey="";
    private volatile boolean listening=true, visible, mic;
    private volatile int captureId, playId;
    private volatile long speakingUntil;
    private volatile int volume=90, micLevel=80;
    private final SharedPreferences mix;
    private int gameLevel;
    private PopupWindow mixer;
    private SeekBar selected;
    private final Runnable hideMixer=()->{if(mixer!=null)mixer.dismiss();};

    private void keepMixer(){
        ui.removeCallbacks(hideMixer);
        ui.postDelayed(hideMixer,4000);
    }
    void closeMixer(Activity owner){
        if(mixer!=null && mixer.getContentView().getContext()==owner)mixer.dismiss();
    }
    void applyGameLevel(){
        AndroidHostInterface hi=AndroidHostInterface.getInstance();
        if(hi!=null)hi.netplayGameVolume(gameLevel);
    }
    private void addLevel(Activity a,LinearLayout box,boolean game,boolean inGame){
        TextView label=new TextView(a);
        label.setTextSize(15);
        label.setGravity(Gravity.RIGHT);
        SeekBar bar=new SeekBar(a);
        bar.setMax(100);
        bar.setProgress(game?gameLevel:micLevel);
        String name=game?"صدای بازی":"میکروفون من";
        label.setText(name+"   "+bar.getProgress()+"٪");
        bar.setContentDescription(name);
        box.addView(label);
        box.addView(bar,-1,(int)(42*a.getResources().getDisplayMetrics().density));
        Runnable focus=()->{
            selected=bar;
            for(int i=0;i<box.getChildCount();i+=2)
                ((TextView)box.getChildAt(i)).setTextColor(box.getChildAt(i)==label?0xffffca42:0xffe7edff);
            keepMixer();
        };
        label.setOnClickListener(v->focus.run());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){focus.run();ui.removeCallbacks(hideMixer);}
            public void onStopTrackingTouch(SeekBar s){keepMixer();}
            public void onProgressChanged(SeekBar s,int value,boolean user){
                label.setText(name+"   "+value+"٪");
                if(game){gameLevel=value;if(inGame)applyGameLevel();}else micLevel=value;
                mix.edit().putInt(game?"game":"mic",value).apply();
            }
        });
        if(game==inGame)focus.run();
    }
    boolean volumeKey(Activity a,KeyEvent e,boolean inGame){
        int key=e.getKeyCode();
        if(key!=KeyEvent.KEYCODE_VOLUME_UP && key!=KeyEvent.KEYCODE_VOLUME_DOWN)return false;
        if(a==null || a.isFinishing() || a.isDestroyed())return false;
        if(e.getAction()!=KeyEvent.ACTION_DOWN)return true;
        if(mixer!=null && mixer.getContentView().getContext()!=a)mixer.dismiss();
        if(mixer==null){
            float dp=a.getResources().getDisplayMetrics().density;
            LinearLayout box=new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding((int)(16*dp),(int)(12*dp),(int)(16*dp),(int)(6*dp));
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xf21a2030);bg.setCornerRadius(18*dp);box.setBackground(bg);
            addLevel(a,box,true,inGame);
            addLevel(a,box,false,inGame);
            mixer=new PopupWindow(box,Math.min((int)(284*dp),a.getResources().getDisplayMetrics().widthPixels-(int)(24*dp)),-2,false);
            mixer.setElevation(10*dp);
            mixer.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            mixer.setOutsideTouchable(true);
            mixer.setOnDismissListener(()->{ui.removeCallbacks(hideMixer);mixer=null;selected=null;});
            try{mixer.showAtLocation(a.getWindow().getDecorView(),Gravity.TOP|Gravity.RIGHT,(int)(12*dp),(int)(18*dp));}
            catch(WindowManager.BadTokenException gone){ui.removeCallbacks(hideMixer);mixer=null;selected=null;return false;}
        }
        if(selected!=null)selected.incrementProgressBy(key==KeyEvent.KEYCODE_VOLUME_UP?5:-5);
        keepMixer();
        return true;
    }
    private volatile RoomAudioPacket tx, rx;
    private int generation;
    private boolean waitingMic;
    private java.lang.ref.WeakReference<Activity> permissionOwner;
    private boolean enableAfterGrant;
    private boolean denied;

    private boolean allowed() {
        return app.checkSelfPermission(MIC)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static void permissionResult(Activity activity) {
        NetplayOnlineClient c=NetplayOnlineClient.peek();
        if (c!=null) c.voice.finishPermission(activity);
    }

    private void finishPermission(Activity activity) {
        if (permissionOwner==null || permissionOwner.get()!=activity) return;
        permissionOwner=null;
        boolean enable=enableAfterGrant;
        enableAfterGrant=false;
        denied=!allowed();
        if (denied) {
            toast("مجوز میکروفون داده نشد. از تنظیمات برنامه می‌توانید فعالش کنید.");
        } else if (enable && visible && !activity.isFinishing() && !activity.isDestroyed()) {
            startMic(activity);
        }
    }
    private KeyPair pair;
    private final java.util.Set<View> controls = new java.util.HashSet<>();

    RoomVoice(NetplayOnlineClient c, Context ctx) { client=c; app=ctx;
        mix=ctx.getSharedPreferences("OnlineAudio",Context.MODE_PRIVATE);
        gameLevel=mix.getInt("game",80);
        micLevel=mix.getInt("mic",80);
        volume=mix.getInt("received",90); }
    private void toast(String msg) {
        ui.post(() -> Toast.makeText(app,msg,Toast.LENGTH_SHORT).show());
    }
    void reset() {
        if (Looper.myLooper()!=Looper.getMainLooper()) { ui.post(this::reset); return; }
        generation++;
        stopMic();
        code=peer=remoteKey="";
        pair=null; tx=rx=null;
        muted.clear(); listening=true;
        restartOutput();
    }
    void room(JSONObject room) {
        String next=room.optString("code");
        if (!room.optBoolean("voice") || next.isEmpty()) { reset(); return; }
        if (!next.equals(code)) {
            reset(); code=next;
            final int id=generation;
            keys.execute(() -> {
                try {
                    KeyPair kp=RoomAudioPacket.generate();
                    String pub=Base64.encodeToString(kp.getPublic().getEncoded(),Base64.NO_WRAP);
                    ui.post(() -> {
                        if (generation!=id) return;
                        pair=kp;
                        try { client.send(new JSONObject().put("op","voice_key").put("code",next).put("data",pub)); }
                        catch (JSONException ignored) {}
                        connect();
                    });
                } catch(Exception e) { toast("راه‌اندازی صدای اتاق ناموفق بود"); }
            });
        }
        String user="", key="";
        JSONArray members=room.optJSONArray("members");
        for (int i=0; members!=null && i<members.length(); i++) {
            JSONObject m=members.optJSONObject(i);
            if (m==null || m.optBoolean("offline") || client.savedUsername().equals(m.optString("username"))) continue;
            user=m.optString("username"); key=m.optString("voice_key"); break;
        }
        if (!user.equals(peer) || !key.equals(remoteKey)) {
            // A pending switch can wait for the first peer or their key.
            // A departure, replacement or key change always requires fresh consent.
            if (!peer.isEmpty() && (!peer.equals(user) || !remoteKey.isEmpty())) stopMic();
            tx=rx=null; peer=user; remoteKey=key;
            restartOutput(); connect();
        }
    }
    private void connect() {
        if (pair==null || peer.isEmpty() || remoteKey.isEmpty()) return;
        final KeyPair kp=pair;
        final String other=peer, pub=remoteKey, room=code, me=client.savedUsername();
        keys.execute(() -> {
            try {
                byte[] key=Base64.decode(pub,Base64.NO_WRAP);
                RoomAudioPacket send=new RoomAudioPacket(kp,key,room,me);
                RoomAudioPacket receive=new RoomAudioPacket(kp,key,room,other);
                ui.post(() -> {
                    if (pair!=kp || !remoteKey.equals(pub) || !peer.equals(other)) return;
                    tx=send; rx=receive; restartOutput();
                    if (waitingMic && visible && allowed()) startMic(app);
                });
            } catch(Exception e) { toast("اتصال صوتی به بازیکن برقرار نشد"); }
        });
    }

    private boolean audible() { return visible && listening && rx!=null && !muted.contains(peer); }
    void receive(JSONObject msg) {
        if (!audible() || !code.equals(msg.optString("code")) || !peer.equals(msg.optString("from"))) return;
        String packet=msg.optString("data");
        if (packet.length()==892 && !audio.offer(packet)) { audio.poll(); audio.offer(packet); }
    }
    private void restartOutput() {
        final int id=++playId;
        audio.clear(); speakingUntil=0;
        if (!audible()) return;
        final RoomAudioPacket decoder=rx;
        speaker.execute(() -> {
            AudioTrack track=null;
            try {
                while (id==playId && audible()) {
                    String packet=audio.poll(50,TimeUnit.MILLISECONDS);
                    if (packet==null) continue;
                    short[] pcm;
                    try { pcm=decoder.decode(Base64.decode(packet,Base64.NO_WRAP)); }
                    catch(Exception invalid) { continue; }
                    if (id!=playId || !audible()) break;
                    if (track==null) {
                        int min=AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
                        track=new AudioTrack(AudioManager.STREAM_MUSIC,RATE,AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,Math.max(min,N*4),AudioTrack.MODE_STREAM);
                        track.play();
                    }
                    track.setVolume(volume/100f);
                    speakingUntil=SystemClock.elapsedRealtime()+350;
                    if (track.write(pcm,0,N)<0) throw new IllegalStateException();
                }
            } catch(Exception e) { if (id==playId) toast("پخش صدای اتاق ممکن نشد"); }
            finally { if (track!=null) { try { track.pause(); track.flush(); } catch(Exception ignored) {} track.release(); } }
        });
    }
    private void stopMic() {
        mic=false; waitingMic=false; captureId++;
        enableAfterGrant=false; permissionOwner=null;
    }
    private void startMic(Context context) {
        startMic(context,false);
    }

    private void startMic(Context context, boolean temporary) {
        if (mic || !visible) return;
        if (code.isEmpty()) { toast("ابتدا به اتاق آنلاین وصل شوید"); return; }
        if (!allowed()) {
            Context c=context;
            while (!(c instanceof Activity) && c instanceof ContextWrapper) c=((ContextWrapper)c).getBaseContext();
            if (!(c instanceof Activity)) return;
            Activity activity=(Activity)c;
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (denied && !activity.shouldShowRequestPermissionRationale(MIC)) {
                new AlertDialog.Builder(activity).setTitle("اجازهٔ میکروفون")
                    .setMessage("در تنظیمات برنامه، بخش مجوزها، میکروفون را فعال کنید و دوباره کلید را بزنید.")
                    .setNegativeButton("انصراف",null)
                    .setPositiveButton("تنظیمات برنامه",(dialog,which)->{
                        try { activity.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:"+app.getPackageName()))); }
                        catch (ActivityNotFoundException e) { toast("تنظیمات برنامه را از تنظیمات گوشی باز کنید"); }
                    }).show();
                return;
            }
            if (permissionOwner!=null && permissionOwner.get()!=null) return;
            permissionOwner=new java.lang.ref.WeakReference<>(activity);
            enableAfterGrant=!temporary;
            activity.requestPermissions(new String[]{MIC},REQUEST);
            return;
        }
        if (tx==null) {
            if (temporary) toast("هنوز کسی برای گفت‌وگو متصل نشده است");
            else waitingMic=true;
            return;
        }
        waitingMic=false;
        final int id=++captureId;
        final RoomAudioPacket encoder=tx;
        final String room=code, dst=peer;
        mic=true;
        recorder.execute(() -> {
            AudioRecord in=null;
            AcousticEchoCanceler echo=null;
            NoiseSuppressor noise=null;
            try {
                if (id!=captureId) return;
                int min=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                in=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,Math.max(min,N*6));
                try {
                    if (AcousticEchoCanceler.isAvailable()) echo=AcousticEchoCanceler.create(in.getAudioSessionId());
                    if (echo!=null) echo.setEnabled(true);
                    if (NoiseSuppressor.isAvailable()) noise=NoiseSuppressor.create(in.getAudioSessionId());
                    if (noise!=null) noise.setEnabled(true);
                } catch(RuntimeException ignored) {}
                if (id!=captureId) return;
                in.startRecording();
                short[] pcm=new short[N];
                VoiceLevel processor=new VoiceLevel();
                while (mic && visible && id==captureId) {
                    int n=0;
                    while (n<N && id==captureId) {
                        int r=in.read(pcm,n,N-n);
                        if (r<=0) throw new IllegalStateException();
                        n+=r;
                    }
                    if(!processor.process(pcm,micLevel))continue;
                    String data=Base64.encodeToString(encoder.encode(pcm),Base64.NO_WRAP);
                    JSONObject m=new JSONObject().put("op","voice").put("code",room).put("to",dst).put("data",data);
                    if (id==captureId && mic && visible) client.offerVoice(m,id);
                }
            } catch(Exception e) {
                ui.post(() -> { if (id==captureId) { stopMic(); toast("میکروفون در دسترس نیست؛ مجوز و تنظیمات دستگاه را بررسی کنید"); } });
            } finally {
                if (echo!=null) echo.release();
                if (noise!=null) noise.release();
                if (in!=null) in.release();
            }
        });
    }
    boolean sending(int id) { return mic && visible && micLevel>0 && id==captureId; }

    private void visibility() {
        boolean now=false;
        for (View v:controls) if (v.isShown() && v.getWindowVisibility()==View.VISIBLE) now=true;
        if (now==visible) return;
        visible=now;
        if (!visible) stopMic();
        restartOutput();
    }
    View button(Context c, boolean hud) {
        TextView b=new TextView(c) {
            boolean held;
            final Runnable tick=new Runnable() {
                public void run() {
                    if (!isAttachedToWindow()) return;
                    visibility();
                    boolean talking=audible() && SystemClock.elapsedRealtime()<speakingUntil;
                    String label=mic ? "🎙 روشن" : waitingMic ? "🎙 آماده" : "🎙 خاموش";
                    if (talking) label+="  🔊";
                    else if (!listening || muted.contains(peer)) label+="  🔇";
                    if (!label.contentEquals(getText())) {
                        setText(label);
                        setBackground(NetplayUiKit.glassBg(c,12));
                        setTextColor(mic ? 0xff54f7aa : talking ? 0xff76dfff : 0xffffffff);
                    }
                    postDelayed(this,180);
                }
            };
            protected void onAttachedToWindow(){super.onAttachedToWindow();controls.add(this);tick.run();}
            protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);visibility();}
            protected void onDetachedFromWindow(){
                removeCallbacks(tick);controls.remove(this);
                if (held) stopMic();
                super.onDetachedFromWindow();visibility();
            }
            public boolean onTouchEvent(MotionEvent e){
                boolean handled=super.onTouchEvent(e);
                if (held && (e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL)) {
                    held=false;stopMic();
                }
                return handled;
            }
            {
                setOnLongClickListener(v -> {
                    if (!mic && !waitingMic) { startMic(c,true);held=mic; }
                    return true;
                });
            }
        };
        int pad=NetplayUiKit.dpI(c,8);
        b.setGravity(Gravity.CENTER); b.setTextSize(hud?11:12);
        b.setPadding(pad,pad,pad,pad);
        b.setContentDescription("صدای اتاق؛ برای صحبت موقت نگه دارید");
        b.setOnClickListener(v -> settings(c));
        return b;
    }
    private void settings(Context c) {
        LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
        int p=NetplayUiKit.dpI(c,18);box.setPadding(p,p,p,p);
        Switch self=new Switch(c), all=new Switch(c), one=new Switch(c);
        self.setText("میکروفون من"); all.setText("شنیدن صدای اتاق");
        final String user=peer;
        one.setText("شنیدن صدای «"+user+"»");
        self.setChecked(mic || waitingMic);all.setChecked(listening);one.setChecked(!muted.contains(user));
        self.setOnClickListener(v -> {
            boolean on=self.isChecked();
            if (on && user.equals(peer)) startMic(c); else stopMic();
            self.setChecked(mic || waitingMic);
        });
        all.setOnCheckedChangeListener((v,on)->{listening=on;restartOutput();});
        one.setOnCheckedChangeListener((v,on)->{
            if (on) muted.remove(user); else muted.add(user);
            restartOutput();
        });
        for (Switch sw:new Switch[]{self,all,one}) {
            if (sw==one && user.isEmpty()) continue;
            sw.setMinHeight(NetplayUiKit.dpI(c,48));box.addView(sw);
        }
        TextView level=new TextView(c);
        level.setText("بلندی صدای گفت‌وگو  "+volume+"٪");
        SeekBar slider=new SeekBar(c);
        slider.setMax(100);slider.setProgress(volume);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
            public void onProgressChanged(SeekBar s,int value,boolean userChange){
                volume=value; mix.edit().putInt("received",value).apply(); level.setText("بلندی صدای گفت‌وگو  "+value+"٪");
            }
        });
        box.addView(level);box.addView(slider);
        TextView hint=new TextView(c);
        hint.setText("برای صحبت موقت، دکمهٔ میکروفون را نگه دارید. قطع صدای دیگران فقط برای شماست.");
        box.addView(hint);
        ScrollView scroll=new ScrollView(c);
        scroll.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(c).setTitle("صدای اتاق").setView(scroll)
            .setPositiveButton("بستن",null).show();
        box.post(new Runnable() {
            public void run() {
                if (!dialog.isShowing()) return;
                if (!visible || !peer.equals(user)) { dialog.dismiss();return; }
                if (self.isChecked()!=(mic || waitingMic)) self.setChecked(mic || waitingMic);
                self.setText(waitingMic ? "میکروفون من • آماده" : "میکروفون من");
                hint.setText(code.isEmpty() ? "در انتظار اتصال به اتاق…" :
                    !allowed() && tx!=null ? "برای دادن اجازهٔ میکروفون، کلید را بزنید." :
                    tx==null ? (peer.isEmpty() ? "هنوز هم‌اتاقی متصل نیست. " : "منتظر اتصال صوتی هم‌اتاقی هستید. ") +
                    "اگر کلید روشن باشد، با اتصال هم‌اتاقی ارسال صدا شروع می‌شود." :
                    "برای صحبت موقت، دکمهٔ میکروفون را نگه دارید. قطع صدا فقط برای شماست.");
                box.postDelayed(this,300);
            }
        });
    }
}
