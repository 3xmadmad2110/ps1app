package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * PS1App in-game room chat & presence (online netplay):
 *  - a COD-Mobile-style roster (up to four stacked mini avatars with a small
 *    green ping dot, red when offline) sits fixed under the ping HUD and opens
 *    the member list on tap — including approve buttons for promotion requests,
 *  - a fixed 💬 button opens the glass chat: quick messages, free typing and
 *    the whole history of all users stacked in one column,
 *  - incoming messages appear as pills that fade out after a few seconds,
 *  - panels are translucent so the running game stays visible underneath.
 *
 * Transport reuses the persistent lobby connection (NetplayOnlineClient.ChatHook).
 */
public class NetplayChatHud extends FrameLayout implements NetplayOnlineClient.ChatHook {

    private static final String[] QUICK_MESSAGES = {
            "سلام!", "خوبی؟", "ادامه بده", "مکث کن!", "عالی بود!",
            "دفعه بعد بُردم", "آماده‌ای؟", "برو بریم!"
    };

    private static final long TOAST_MS = 4000;
    private static final int SYSTEM_COLOR = 0xFF9AA3B5;

    private final LinearLayout mButtonColumn;
    private final RosterView mRoster;
    private final View padButton;
    private final TextView modeButton;
    private android.app.AlertDialog modeDialog;
    private static final String[] MODES={"اتوماتیک","سریع","استاندارد"};
    private int displayedMode=-1;
    private final Runnable modeTick=new Runnable(){
        public void run(){
            AndroidHostInterface hi=AndroidHostInterface.getInstance();
            boolean active=getContext() instanceof EmulationActivity && ((EmulationActivity)getContext()).isOnlineGame() && hi!=null && hi.netplayIsActive() && mClient.lastGameStartPort()>0;
            modeButton.setVisibility(active?VISIBLE:GONE);
            if(active){
                int mode=hi.netplayMode();if(mode<0||mode>=MODES.length)mode=0;
                boolean owner=amHost() && mClient.isAuthed() && !mClient.recoveringGame();
                if(displayedMode!=mode){displayedMode=mode;modeButton.setText(MODES[mode]);}
                modeButton.setClickable(owner);
                modeButton.setAlpha(owner?1f:0.8f);
                if(owner){postDelayed(this,500);return;}
            }
            if(modeDialog!=null)modeDialog.dismiss();
            postDelayed(this,500);
        }
    };
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        post(modeTick);
    }
    private void chooseMode(){
        AndroidHostInterface hi=AndroidHostInterface.getInstance();
        int port=mClient.lastGameStartPort();
        if(!amHost() || hi==null || !hi.netplayIsActive() || port<=0 || !mClient.isAuthed() || mClient.recoveringGame())return;
        String[] options={"اتوماتیک • تنظیم متناسب با هر دستگاه","سریع • نمایش سبک‌تر برای گوشی‌های قدیمی","استاندارد • نمایش همهٔ فریم‌ها"};
        modeDialog=new android.app.AlertDialog.Builder(getContext()).setTitle("حالت بازی برای همهٔ بازیکنان")
          .setSingleChoiceItems(options,hi.netplayMode(),(d,i)->{
              if(amHost() && port==mClient.lastGameStartPort() && mClient.isAuthed() && !mClient.recoveringGame())
                  hi.netplayChooseMode(port,i);
              d.dismiss();
          }).setNegativeButton("بستن",null).show();
    }
    private long nextPadRequest;
    private android.app.AlertDialog padDialog;
    private final LinearLayout mToastBox;
    private final LinearLayout mList;
    private final ScrollView mScroll;
    private final LinearLayout mMembersList;
    private final ScrollView mMembersScroll;
    private final FrameLayout mChatPanel;
    private final FrameLayout mMembersPanel;
    private EditText mInput;
    private final Handler mUi = new Handler(Looper.getMainLooper());
    private final NetplayOnlineClient mClient;
    private JSONObject mRoomState;
    private final float mDens;

    public NetplayChatHud(Context c) {
        super(c);
        NetplayUiKit.reload(c);
        mClient = NetplayOnlineClient.get(c);
        setClickable(false); // pass-through root
        mDens = c.getResources().getDisplayMetrics().density;

        // fixed column under the ping HUD: COD-style roster + chat button
        mButtonColumn = new LinearLayout(c);
        mButtonColumn.setOrientation(LinearLayout.HORIZONTAL);
        mButtonColumn.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        colLp.topMargin = Math.round(63 * mDens);
        colLp.setMarginStart(Math.round(10 * mDens));
        addView(mButtonColumn, colLp);

        modeButton=NetplayUiKit.label(c,"اتوماتیک",12,0xffffbf72,"Bold");
        modeButton.setCompoundDrawables(null,null,ArcadeUi.icon(c,"flash",0xffffbf72,16),null);
        modeButton.setSingleLine(true);modeButton.setContentDescription("حالت شبکه");
        modeButton.setPadding(NetplayUiKit.dpI(c,5),0,NetplayUiKit.dpI(c,6),0);
        modeButton.setGravity(Gravity.CENTER);
        modeButton.setBackground(NetplayUiKit.ripple(c,ArcadeUi.surface(c,0xe6422c3d,0xe61d192f,18)));
        modeButton.setVisibility(GONE);
        modeButton.setOnClickListener(v->chooseMode());
        FrameLayout.LayoutParams modeLp=new FrameLayout.LayoutParams(NetplayUiKit.dpI(c,96),NetplayUiKit.dpI(c,40),Gravity.TOP|Gravity.START);
        modeLp.topMargin=NetplayUiKit.dpI(c,12);
        modeLp.setMarginStart(NetplayUiKit.dpI(c,106));
        if(c.getResources().getConfiguration().screenWidthDp<320){
            modeButton.setTextSize(10);
            modeLp.width=NetplayUiKit.dpI(c,76);
        }
        addView(modeButton,modeLp);
        mRoster = new RosterView(c);
        mRoster.setContentDescription("بازیکنان و مدیریت اتاق");

        padButton = new View(c) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.scale(getWidth()/48f,getHeight()/48f);
                paint.setColor(isSelected()?0xff13834b:0xffc3293e);
                canvas.drawCircle(24,24,21,paint);
                paint.setColor(0xffffffff);
                canvas.drawRoundRect(10,15,38,31,8,8,paint);
                canvas.drawCircle(16,28,6,paint);
                canvas.drawCircle(32,28,6,paint);
                paint.setColor(0xff171c2e);
                canvas.drawRect(14,22,22,24,paint);
                canvas.drawRect(17,19,19,27,paint);
                canvas.drawCircle(29,25,1.8f,paint);
                canvas.drawCircle(33,21,1.8f,paint);
                canvas.restore();
            }
        };
        padButton.setContentDescription("کنترل دسته");
        padButton.setVisibility(View.GONE);
        padButton.setOnClickListener(v->padClick());
        JSONObject initial = mClient.currentRoomState();
        if (initial != null) onRoomState(initial);
        mButtonColumn.addView(mRoster, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int size=NetplayUiKit.dpI(c,44);
        mButtonColumn.addView(padButton,new LinearLayout.LayoutParams(size,size));
        android.widget.ImageButton chatBtn=new android.widget.ImageButton(c);
        chatBtn.setContentDescription("گفت‌وگوی اتاق");
        chatBtn.setImageDrawable(ArcadeUi.icon(c,"chat",0xfffaf8ff,21));
        chatBtn.setBackground(NetplayUiKit.ripple(c,ArcadeUi.surface(c,0xec312d46,0xe91d192f,16)));
        chatBtn.setOnClickListener(v->openChatPanel());
        LinearLayout.LayoutParams cbp=new LinearLayout.LayoutParams(size,size);
        cbp.setMarginStart(NetplayUiKit.dpI(c,5));cbp.setMarginEnd(NetplayUiKit.dpI(c,5));
        mButtonColumn.addView(chatBtn, cbp);
        mButtonColumn.addView(mClient.voice.button(c,true));


        LinearLayout slots=new LinearLayout(c);
        slots.setOrientation(LinearLayout.HORIZONTAL);
        slots.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slots.addView(slotIcon(c,false),new LinearLayout.LayoutParams(size,size));
        LinearLayout.LayoutParams saveLp=new LinearLayout.LayoutParams(size,size);
        saveLp.leftMargin=NetplayUiKit.dpI(c,8);
        slots.addView(slotIcon(c,true),saveLp);
        FrameLayout.LayoutParams slotLp=new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.END);
        slotLp.topMargin=NetplayUiKit.dpI(c,12);
        slotLp.setMarginEnd(NetplayUiKit.dpI(c,12));
        addView(slots,slotLp);

        // fading message pills (right of the roster column)
        mToastBox = new LinearLayout(c);
        mToastBox.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams tbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        tbLp.topMargin = Math.round(118 * mDens);
        tbLp.setMarginStart(Math.round(10 * mDens));
        addView(mToastBox, tbLp);

        // chat panel (glass - the game stays visible underneath)
        mChatPanel = makePanel(c);
        LinearLayout chatCard = makeCard(c);
        mChatPanel.addView(chatCard, cardParams(c));
        chatCard.addView(makeHead(c, "گفت‌وگوی اتاق",true, () -> closePanel()),
                rowParams());
        // PS1App: quick messages + input live on TOP of the card so the
        // keyboard / screen bottom can never hide them
        addQuickRow(c, chatCard);
        chatCard.addView(makeInputRow(c), rowParams());
        mList = new LinearLayout(c);
        mList.setOrientation(LinearLayout.VERTICAL);
        mScroll = new ScrollView(c);
        mScroll.setFillViewport(true);
        mList.setGravity(Gravity.BOTTOM);
        mScroll.addView(mList);
        chatCard.addView(mScroll, fillParams());

        // presence panel
        mMembersPanel = makePanel(c);
        LinearLayout peopleCard = makeCard(c);
        mMembersPanel.addView(peopleCard, cardParams(c));
        peopleCard.addView(makeHead(c, "حاضرین اتاق",false, () -> mMembersPanel.setVisibility(View.GONE)),
                rowParams());
        mMembersList = new LinearLayout(c);
        mMembersList.setOrientation(LinearLayout.VERTICAL);
        mMembersScroll = new ScrollView(c);
        mMembersScroll.addView(mMembersList);
        peopleCard.addView(mMembersScroll, fillParams());
    }

    // ------------------------------------------------------------ ChatHook

    @Override
    public void onChat(final JSONObject m) {
        post(() -> {
            addBubble(mList, mScroll, m);
            if(mChatPanel.getVisibility()!=VISIBLE)addToast(m);
        });
    }

    @Override
    public void onHistory(final JSONArray msgs) {
        post(() -> {
            mList.removeAllViews();
            for (int i = 0; i < msgs.length(); i++) {
                JSONObject m = msgs.optJSONObject(i);
                if (m != null) addBubble(mList, mScroll, m);
            }
            mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override
    public void onRoomState(final JSONObject st) {
        post(() -> {
            if(padDialog!=null && mRoomState!=null &&
                (!st.optString("pad_guest").equals(mRoomState.optString("pad_guest")) ||
                 !st.optString("code").equals(mRoomState.optString("code")) || !st.optBoolean("started")))
                padDialog.dismiss();
            mRoomState = st;
            updatePad(st);
            JSONArray people=st.optJSONArray("members");
            mRoster.setMembers(people);
            if(people!=null)mRoster.setContentDescription(ArcadeUi.digits(people.length())+" نفر • مدیریت اتاق");
            if (mMembersPanel.getVisibility() == View.VISIBLE)
                renderMembers();
        });
    }

    // ------------------------------------------------------------ internals

    private android.app.AlertDialog seatDialog;
    private String seatId = "";

    private boolean showPad(JSONObject room) {
        if(room==null || !room.optBoolean("single") || !room.optBoolean("started")) return false;
        JSONArray members=room.optJSONArray("members");
        String me=mClient.savedUsername();
        for(int i=0;members!=null && i<members.length();i++){
            JSONObject m=members.optJSONObject(i);
            if(m==null || !me.equals(m.optString("username"))) continue;
            return "player".equals(m.optString("role")) && !m.optBoolean("offline") && !m.optBoolean("rejoin")
                && (!m.optBoolean("host") || !room.optString("pad_guest").isEmpty());
        }
        return false;
    }

    private void updatePad(JSONObject room){
        boolean visible=showPad(room);
        padButton.setVisibility(visible?View.VISIBLE:View.GONE);
        if(!visible)return;
        String owner=room.optString("pad_guest");
        padButton.setSelected(owner.equals(mClient.savedUsername()));
        padButton.setContentDescription(owner.isEmpty()?"درخواست کنترل دسته":"کنترل دسته در دست "+owner);
        padButton.invalidate();
    }

    private void padClick(){
        JSONObject room=mClient.currentRoomState();
        if(!showPad(room) || !mClient.isAuthed() || mClient.recoveringGame())return;
        String owner=room.optString("pad_guest");
        if(owner.isEmpty()){
            long now=android.os.SystemClock.elapsedRealtime();
            if(now<nextPadRequest)return;
            nextPadRequest=now+1500;
            mClient.seatMessage("pad_request","",false);
            return;
        }
        if(padDialog!=null && padDialog.isShowing())return;
        boolean host=amHost();
        String code=room.optString("code");
        padDialog=new android.app.AlertDialog.Builder(getContext())
            .setTitle("کنترل دسته").setMessage("دسته در اختیار «"+owner+"» است.")
            .setNegativeButton("بستن",null)
            .setPositiveButton(host?"پس گرفتن دسته":"برگرداندن به میزبان",(d,w)->{
                JSONObject current=mClient.currentRoomState();
                if(showPad(current) && code.equals(current.optString("code")) && host==amHost()
                    && owner.equals(current.optString("pad_guest")) && mClient.isAuthed() && !mClient.recoveringGame())
                    mClient.seatMessage("pad_take","",false);
            }).show();
    }

    private boolean seatPad;
    private boolean liveSeat() {
        AndroidHostInterface hi = AndroidHostInterface.getInstance();
        if (!(getContext() instanceof android.app.Activity)) return false;
        android.app.Activity activity = (android.app.Activity)getContext();
        return isAttachedToWindow() && !activity.isFinishing() && !activity.isDestroyed()
            && mClient.isAuthed() && !mClient.recoveringGame() && amHost()
            && hi != null && (seatPad ? hi.netplayIsActive() : hi.netplayLiveHost());
    }

    @Override public void seatRequest(String id, String name) {
        if(name==null && !id.isEmpty() && id.equals(slotId)){endSlot(false);return;}
        showRequest(id,name,false);
    }
    @Override public void padRequest(String id,String name){ showRequest(id,name,true); }
    private void showRequest(String id,String name,boolean pad){
        if (name == null && !id.equals(seatId)) return;
        seatPad=pad;
        if (seatDialog != null) seatDialog.dismiss();
        seatDialog = null;
        seatId = name == null ? "" : id;
        if (name == null) return;
        if (!liveSeat()) {
            mClient.seatMessage("seat_reply", id, false);
            return;
        }
        try {
            seatDialog = new android.app.AlertDialog.Builder(getContext())
                .setTitle(pad?"درخواست کنترل دسته":"درخواست ادامه بازی")
                .setNeutralButton("رد و مسدودسازی ۵ دقیقه", (d,w)->replySeat(id,false,true))
                .setMessage(pad?"دسته به «"+name+"» واگذار شود؟":"بازیکن «" + name + "» به جای نفر قبلی وارد مسابقه شود؟")
                .setPositiveButton("پذیرفتن", (d,w) -> replySeat(id, true))
                .setNegativeButton("رد کردن", (d,w) -> replySeat(id, false))
                .setOnCancelListener(d -> replySeat(id, false)).show();
            postDelayed(() -> seatRequest(id, null), 20000);
        } catch (android.view.WindowManager.BadTokenException gone) {
            replySeat(id, false);
        }
    }

    private void replySeat(String id, boolean accept) { replySeat(id,accept,false); }
    private void replySeat(String id,boolean accept,boolean block){
        if (!id.equals(seatId)) return;
        seatId = "";
        seatDialog = null;
        mClient.seatMessage("seat_reply", id, accept && liveSeat(),block && liveSeat());
    }

    @Override protected void onDetachedFromWindow() {
        endSlot(true);
        if(padDialog!=null)padDialog.dismiss();
        if (seatDialog != null) {
            seatDialog.dismiss();
            replySeat(seatId, false);
        }
        removeCallbacks(modeTick);
        if(modeDialog!=null)modeDialog.dismiss();
        super.onDetachedFromWindow();
    }

    private boolean amHost() {
        JSONObject room = mClient.currentRoomState();
        JSONArray members = room == null ? null : room.optJSONArray("members");
        String me = mClient.savedUsername();
        if (members == null) return false;
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m != null && me.equals(m.optString("username", "")))
                return m.optBoolean("host", false);
        }
        return false;
    }

    private String slotId="";
    private java.io.File approvedFile;
    private boolean approvedSave;
    private android.app.AlertDialog slotDialog;
    private boolean slotReady(int port,boolean save){
        AndroidHostInterface hi=AndroidHostInterface.getInstance();
        JSONObject room=mClient.currentRoomState();
        if(!isAttachedToWindow() || !mClient.isAuthed() || mClient.recoveringGame() || mClient.gamePaused ||
           port<=0 || port!=mClient.lastGameStartPort() || hi==null || !hi.netplayIsActive() ||
           room==null || !room.optBoolean("started") || (!save && hi.isCheevosChallengeModeActive()))return false;
        JSONArray members=room.optJSONArray("members");
        for(int i=0;members!=null && i<members.length();i++){
            JSONObject m=members.optJSONObject(i);
            if(m!=null && mClient.savedUsername().equals(m.optString("username")))
                return "player".equals(m.optString("role")) && !m.optBoolean("offline") && !m.optBoolean("rejoin");
        }
        return false;
    }
    private void endSlot(boolean reject){
        String id=slotId;
        slotId="";
        approvedFile=null;
        if(slotDialog!=null)slotDialog.dismiss();
        slotDialog=null;
        if(reject&&!id.isEmpty())mClient.seatMessage("seat_reply",id,false);
    }
    private void slotTip(String text){android.widget.Toast.makeText(getContext(),text,0).show();}
    private View slotIcon(Context c,boolean save){
        android.widget.ImageButton icon=new android.widget.ImageButton(c);
        icon.setImageResource(save?R.drawable.ic_baseline_save_24:R.drawable.ic_baseline_folder_open_24);
        icon.setContentDescription(save?"ذخیره بازی":"بارگذاری بازی");
        icon.setColorFilter(save?0xFF63E6AF:0xFFFFCB55);
        int inset=NetplayUiKit.dpI(c,11);
        icon.setPadding(inset,inset,inset,inset);
        icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        GradientDrawable bg=ArcadeUi.surface(c,0xe6332b42,0xe61a172b,16);
        icon.setBackground(NetplayUiKit.ripple(c,bg));
        icon.setOnClickListener(v->onlineSlots(save));
        return icon;
    }

    void onlineSlots(boolean save){
        int port=mClient.lastGameStartPort();
        if(!slotReady(port,save)){slotTip("ابتدا بازی آنلاین را از حالت توقف خارج کنید و منتظر اتصال بمانید");return;}
        if(slotDialog!=null || !slotId.isEmpty()){slotTip("ابتدا درخواست قبلی را تعیین تکلیف کنید");return;}
        if(amHost()){chooseSlot(save,port,"","");return;}
        new android.app.AlertDialog.Builder(getContext()).setTitle(save?"درخواست ذخیره":"درخواست بارگذاری")
            .setMessage(save?"از میزبان بخواهید وضعیت فعلی بازی را ذخیره کند؟":"از میزبان بخواهید بازی را برای همه از یک ذخیره بازگرداند؟")
            .setNegativeButton("لغو",null).setPositiveButton("ارسال درخواست",(d,w)->{
                if(slotReady(port,save)&&!amHost())mClient.requestSlot(save,port);
                else slotTip("وضعیت اتاق تغییر کرده است");
            }).show();
    }
    @Override public void slotRequest(String id,String name,String action,int port){
        boolean save="save".equals(action);
        if(id.isEmpty() || (!save && !"load".equals(action)) || slotDialog!=null || !slotId.isEmpty()
            || !amHost() || !slotReady(port,save)){
            mClient.seatMessage("seat_reply",id,false);return;
        }
        slotId=id;
        try{chooseSlot(save,port,id,name);}
        catch(android.view.WindowManager.BadTokenException e){endSlot(true);return;}
        postDelayed(()->{if(id.equals(slotId))endSlot(true);},45000);
    }
    private void chooseSlot(boolean save,int port,String id,String name){
        Context c=getContext();
        boolean request=!id.isEmpty();
        String title=(request?"درخواست «"+name+"» برای ":"")+(save?"ذخیره بازی":"بارگذاری برای همه");
        String[] names=new String[3];
        java.io.File[] files=new java.io.File[3];
        for(int i=0;i<3;i++){
            files[i]=new java.io.File(c.getFilesDir(),"online-"+i+".state");
            names[i]="جایگاه "+(i+1)+"  •  "+(files[i].isFile()?java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(files[i].lastModified())):"خالی");
        }
        android.app.AlertDialog.Builder choices=new android.app.AlertDialog.Builder(c).setTitle(title)
            .setOnCancelListener(d->endSlot(true)).setNegativeButton(request?"رد درخواست":"لغو",(d,w)->endSlot(true));
        if(request)choices.setNeutralButton("رد و مسدودسازی ۵ دقیقه",(d,w)->{
            if(id.equals(slotId)){endSlot(false);mClient.seatMessage("seat_reply",id,false,true);}
        });
        slotDialog=choices.setItems(names,(d,i)->{
            if(!id.equals(slotId))return;
            if(!amHost() || !slotReady(port,save)){endSlot(true);slotTip("اتاق برای این عملیات آماده نیست");return;}
            if(!save&&!files[i].isFile()){slotTip("این جایگاه خالی است");chooseSlot(save,port,id,name);return;}
            slotDialog=new android.app.AlertDialog.Builder(c).setTitle(title)
                .setMessage(names[i]+"\n"+(save?(files[i].isFile()?"ذخیره قبلی جایگزین شود؟":"وضعیت فعلی ذخیره شود؟"):"همه بازیکنان به این لحظه برگردند؟"))
                .setOnCancelListener(a->endSlot(true)).setNegativeButton("لغو",(a,w)->endSlot(true))
                .setPositiveButton(request?"تأیید درخواست":"تأیید",(a,w)->{
                    if(!id.equals(slotId))return;
                    if(!amHost()||!slotReady(port,save)){endSlot(true);slotTip("وضعیت اتاق تغییر کرده است");return;}
                    if(request){
                        approvedFile=files[i];approvedSave=save;
                        mClient.seatMessage("seat_reply",id,true);
                    }else{
                        endSlot(false);
                        AndroidHostInterface.getInstance().netplaySlot(port,files[i].getAbsolutePath(),save);
                    }
                }).show();
        }).show();
    }
    @Override public void slotGo(String id,String action,int port){
        if(id.isEmpty() || !slotId.equals(id) || approvedFile==null || !(approvedSave?"save":"load").equals(action))return;
        java.io.File file=approvedFile;
        boolean save=approvedSave;
        endSlot(false);
        if(amHost() && slotReady(port,save))AndroidHostInterface.getInstance().netplaySlot(port,file.getAbsolutePath(),save);
    }
    private void action(String label,Runnable task){
        TextView v=NetplayUiKit.label(getContext(),label,15,NetplayUiKit.T.green1,"Medium");
        v.setGravity(Gravity.CENTER);
        v.setMinHeight((int)(46*getResources().getDisplayMetrics().density));
        v.setOnClickListener(x->task.run());
        mMembersList.addView(v);
    }
    private void renderMembers() {
        Context c = getContext();
        mMembersList.removeAllViews();
        JSONArray members = mRoomState == null ? null : mRoomState.optJSONArray("members");
        JSONArray preqs = mRoomState == null ? null : mRoomState.optJSONArray("preqs");
        boolean host = amHost();
        action(host?"ذخیره بازی":"درخواست ذخیره از میزبان",()->onlineSlots(true));
        action(host?"بازگردانی بازی برای همه":"درخواست بارگذاری از میزبان",()->onlineSlots(false));
        if(showPad(mRoomState)){
            String guest=mRoomState.optString("pad_guest");
            action(guest.isEmpty()?"درخواست کنترل دسته":"کنترل دسته • "+guest,this::padClick);
        }
        if (members == null || members.length() == 0) {
            TextView empty = NetplayUiKit.label(c, "اتاقی برای نمایش نیست", 13, NetplayUiKit.T.txt2, "Regular");
            empty.setGravity(Gravity.CENTER);
            mMembersList.addView(empty);
            return;
        }
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m == null) continue;
            String un = m.optString("username", "");
            String disp = m.optString("display", "");
            boolean offline = m.optBoolean("offline", false);
            boolean hostMember = m.optBoolean("host", false);
            boolean spect = "spectator".equals(m.optString("role", "player"));
            int color = "system".equals(un) ? SYSTEM_COLOR : NetplayUiKit.colorFor(un);

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pad = NetplayUiKit.dpI(c, 10);
            row.setPadding(pad, NetplayUiKit.dpI(c, 6), pad, NetplayUiKit.dpI(c, 6));
            row.setBackground(NetplayUiKit.glassBg(c, 14));

            LinearLayout av = NetplayUiKit.avatar(c, ArcadeAvatar.member(mClient,m),
                    color, NetplayUiKit.shade(color, 0.72f));
            row.addView(av, new LinearLayout.LayoutParams(
                    NetplayUiKit.dpI(c, 28), NetplayUiKit.dpI(c, 28)));

            TextView name = NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 13,
                    offline ? NetplayUiKit.T.txt3 : NetplayUiKit.T.txt, "Bold");
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nl.setMarginStart(NetplayUiKit.dpI(c, 8));
            row.addView(name, nl);

            // host: approve a queued promotion request right in the list
            boolean requested = false;
            if (preqs != null) {
                for (int j = 0; j < preqs.length(); j++) {
                    if (un.equals(preqs.optString(j, ""))) {
                        requested = true;
                        break;
                    }
                }
            }
            if (host && requested) {
                row.addView(NetplayUiKit.button(c, "موافقت", NetplayUiKit.BTN_GREEN,
                                v -> NetplayOnlineClient.get(c).promote(un)),
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            if(host && !hostMember && !un.isEmpty() && !un.equals(mClient.savedUsername())){
                TextView kick=NetplayUiKit.label(c,"اخراج",13,NetplayUiKit.T.red,"Bold");
                kick.setGravity(Gravity.CENTER);
                kick.setMinWidth(NetplayUiKit.dpI(c,52));
                kick.setMinHeight(NetplayUiKit.dpI(c,44));
                String code=mRoomState.optString("code");
                kick.setOnClickListener(v->new android.app.AlertDialog.Builder(c)
                    .setTitle("اخراج از اتاق")
                    .setMessage("«"+un+"» از بازی و اتاق خارج شود؟")
                    .setNegativeButton("لغو",null)
                    .setPositiveButton("اخراج",(d,w)->{
                        JSONObject current=mClient.currentRoomState();
                        if(!amHost() || current==null || !mClient.isAuthed() || !code.equals(current.optString("code")))return;
                        JSONArray all=current.optJSONArray("members");
                        for(int k=0;all!=null && k<all.length();k++){
                            JSONObject member=all.optJSONObject(k);
                            if(member!=null && !member.optBoolean("host") && un.equals(member.optString("username"))){
                                mClient.kick(un);
                                return;
                            }
                        }
                    }).show());
                row.addView(kick);
            }
            String mark = offline ? "قطع" : hostMember ? "👑" : spect ? "تماشاگر" : "بازیکن";
            TextView markView = NetplayUiKit.label(c, mark, 11,
                    offline ? NetplayUiKit.T.red : spect ? NetplayUiKit.T.txt3 : NetplayUiKit.T.green1, "Medium");
            row.addView(markView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            int ping = m.optInt("ping", -1);
            if (ping >= 0 && !offline) {
                TextView pv = NetplayUiKit.label(c, ping + "ms", 11, NetplayUiKit.T.txt2, "Regular");
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pl.setMarginStart(NetplayUiKit.dpI(c, 8));
                row.addView(pv, pl);
            }

            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = NetplayUiKit.dpI(c, 6);
            mMembersList.addView(row, rl);
        }
    }

    private void addBubble(LinearLayout list, ScrollView scroll, JSONObject m) {
        Context c = getContext();
        String from = m.optString("from_user", m.optString("from", ""));
        String disp = m.optString("from", from);
        String text = m.optString("text", "");
        boolean system = "system".equals(from);
        int color = system ? SYSTEM_COLOR : NetplayUiKit.colorFor(from);

        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        boolean mine=from.equals(mClient.savedUsername());
        LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-2,-2);
        ArcadeUi.bubble(b,bl,mine,system);
        if(!mine&&!system)b.addView(NetplayUiKit.label(c,disp,11,color,"Bold"));
        TextView txt = NetplayUiKit.label(c, text, 13, system ? NetplayUiKit.T.txt2 : NetplayUiKit.T.txt, "Regular");
        txt.setPadding(0, NetplayUiKit.dpI(c, 2), 0, 0);
        b.addView(txt);

        boolean follow=mine||!scroll.canScrollVertically(1);
        if(list.getChildCount()>=200)list.removeViewAt(0);
        list.addView(b,bl);
        if(follow&&mChatPanel.getVisibility()==VISIBLE)scroll.post(()->scroll.scrollTo(0,list.getHeight()));
    }

    private void addToast(JSONObject m) {
        if (mChatPanel.getVisibility() == View.VISIBLE)
            return;
        Context c = getContext();
        boolean system = "system".equals(m.optString("from_user", ""));
        String text = m.optString("from", "") + ": " + m.optString("text", "");
        int color = system ? SYSTEM_COLOR : NetplayUiKit.colorFor(m.optString("from_user", ""));

        TextView pill = new TextView(c);
        pill.setText(text);
        pill.setTextColor(system ? 0xFFD5DBE6 : Color.WHITE);
        pill.setTextSize(12);
        pill.setTypeface(NetplayUiKit.font(c, "Medium"));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 20));
        g.setColor(Color.argb(150, 8, 12, 24));
        g.setStroke(NetplayUiKit.dpI(c, 1), color);
        pill.setBackground(g);
        int hp = NetplayUiKit.dpI(c, 12);
        pill.setPadding(hp, NetplayUiKit.dpI(c, 6), hp, NetplayUiKit.dpI(c, 6));
        pill.setMaxLines(2);
        pill.setClickable(false);
        pill.setMaxWidth(Math.min(NetplayUiKit.dpI(c,280),c.getResources().getDisplayMetrics().widthPixels/2));
        pill.setEllipsize(android.text.TextUtils.TruncateAt.END);
        while(mToastBox.getChildCount()>=2)mToastBox.removeViewAt(0);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.topMargin = NetplayUiKit.dpI(c, 6);
        mToastBox.addView(pill, pl);

        mUi.postDelayed(() ->
                pill.animate().alpha(0f).setDuration(500).withEndAction(() ->
                        mToastBox.removeView(pill)).start(), TOAST_MS);
    }

    // ------------------------------------------------------------ view builders

    boolean closePanel() {
        if (mChatPanel.getVisibility() != View.VISIBLE && mMembersPanel.getVisibility() != View.VISIBLE)
            return false;
        if(mInput!=null&&mInput.hasFocus()){
            mInput.clearFocus();
            android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)
                getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if(keyboard!=null)keyboard.hideSoftInputFromWindow(mInput.getWindowToken(),0);
        }
        mChatPanel.setVisibility(View.GONE);
        mMembersPanel.setVisibility(View.GONE);
        return true;
    }

    private void openChatPanel() {
        mToastBox.removeAllViews();
        mChatPanel.setVisibility(View.VISIBLE);
        mScroll.post(()->mScroll.scrollTo(0,mList.getHeight()));
    }

    // PS1App: pad-model picking/editing moved to the main screen
    // (GameLauncherActivity + PadEditorActivity) so offline and online
    // sessions share the exact same saved layouts.

    @Override public void dismissSeat() {
        if (seatDialog != null) seatRequest(seatId, null);
    }

    private void openMembersPanel() {
        mMembersPanel.setVisibility(View.VISIBLE);
        renderMembers();
    }

    private FrameLayout makePanel(Context c) {
        FrameLayout p = new FrameLayout(c);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(120, 4, 6, 14)); // translucent scrim - game visible
        p.setBackground(g);
        p.setVisibility(View.GONE);
        p.setOnClickListener(v -> closePanel());
        addView(p, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return p;
    }

    private LinearLayout makeCard(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setClickable(true);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        card.setBackground(NetplayUiKit.opaqueBg(c, 20));
        card.setElevation(NetplayUiKit.dp(c, 14));
        int pad = NetplayUiKit.dpI(c, 10);
        card.setPadding(pad, pad, pad, pad);
        return card;
    }

    private static LayoutParams cardParams(Context c) {
        android.util.DisplayMetrics metrics=c.getResources().getDisplayMetrics();
        int m=NetplayUiKit.dpI(c,10);
        int width=Math.min(metrics.widthPixels-2*m,NetplayUiKit.dpI(c,410));
        int height=Math.min(metrics.heightPixels-2*m,Math.max(NetplayUiKit.dpI(c,300),Math.round(metrics.heightPixels*.72f)));
        LayoutParams lp=new LayoutParams(width,height);
        lp.gravity=Gravity.TOP|Gravity.END;
        lp.setMargins(m,m,m,m);
        return lp;
    }

    private LinearLayout makeHead(Context c, String title, boolean chat, Runnable onClose) {
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = NetplayUiKit.label(c, title, 16, NetplayUiKit.T.txt, "Bold");
        head.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close=NetplayUiKit.button(c,"✕",chat?NetplayUiKit.BTN_DANGER:NetplayUiKit.BTN_GHOST,v->onClose.run());
        if(chat){
            close.setTextColor(0xFFFF6068);
            close.setTextSize(20);
            close.setPadding(0,0,0,0);
            close.setContentDescription("بستن چت");
        }
        close.setMinHeight(0);close.setPadding(0,0,0,0);
        if(!chat)close.setContentDescription("بستن فهرست بازیکنان");
        head.addView(close,
                new LinearLayout.LayoutParams(NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 40)));
        return head;
    }

    private static LinearLayout.LayoutParams rowParams() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static LinearLayout.LayoutParams fillParams() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    }

    private void addQuickRow(Context c, LinearLayout card) {
        android.widget.HorizontalScrollView quick = new android.widget.HorizontalScrollView(c);
        quick.setHorizontalScrollBarEnabled(false);
        LinearLayout quickRow = new LinearLayout(c);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        for (String q : QUICK_MESSAGES) {
            TextView b = NetplayUiKit.button(c, q, NetplayUiKit.BTN_GHOST, v -> sendChat(q));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.setMarginStart(NetplayUiKit.dpI(c, 6));
            b.setMinHeight(NetplayUiKit.dpI(c,35));b.setTextSize(12);
            b.setPadding(NetplayUiKit.dpI(c,10),0,NetplayUiKit.dpI(c,10),0);
            quickRow.addView(b, bl);
        }
        quick.addView(quickRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams qlp = rowParams();
        qlp.topMargin = NetplayUiKit.dpI(c, 4);qlp.bottomMargin=qlp.topMargin;
        card.addView(quick, qlp);
    }

    private LinearLayout makeInputRow(Context c) {
        LinearLayout inputRow = new LinearLayout(c);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setBaselineAligned(false);inputRow.setGravity(Gravity.CENTER_VERTICAL);
        mInput = NetplayUiKit.input(c, "پیام…", false);
        mInput.setMaxLines(2);
        inputRow.addView(mInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View send=ArcadeUi.action(c,"send","ارسال پیام",NetplayUiKit.BTN_ACCENT,v->{
            String t = mInput.getText().toString().trim();
            if (!t.isEmpty()) {
                sendChat(t);
                mInput.setText("");
            }
        });
        ArcadeUi.send(send,mInput);
        int size=NetplayUiKit.dpI(c,46);
        LinearLayout.LayoutParams sendParams=new LinearLayout.LayoutParams(size,size);
        sendParams.setMarginStart(NetplayUiKit.dpI(c,6));inputRow.addView(send,sendParams);
        return inputRow;
    }

    private void sendChat(String text) {
        mClient.chat(text);
        SoundManager.get(getContext()).playButtonClick();
    }

    // ---------------------------------------------------------------- roster

    /** COD-Mobile-like presence widget: up to four stacked avatars with pings. */
    private class RosterView extends View {
        private final ArrayList<JSONObject> shown=new ArrayList<>(4);
        private final String[] faces=new String[4];
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mDot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);

        RosterView(Context c) {
            super(c);
            setClickable(true);
            setOnClickListener(v -> openMembersPanel());
            mText.setColor(Color.WHITE);
            mText.setTextAlign(Paint.Align.CENTER);
            mText.setTypeface(NetplayUiKit.font(c, "Bold"));
        }

        void setMembers(JSONArray arr) {
            shown.clear();
            if(arr!=null){
                for(int pass=0;pass<2;pass++){
                    for(int i=0;i<arr.length()&&shown.size()<4;i++){
                        JSONObject member=arr.optJSONObject(i);
                        if(member==null||"spectator".equals(member.optString("role"))!=(pass==1))continue;
                        faces[shown.size()]=ArcadeAvatar.member(mClient,member);
                        shown.add(member);
                    }
                }
            }
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(Math.round(44*mDens),Math.round(44*mDens));
        }

        @Override
        protected void onDraw(Canvas cv) {
            mFill.setColor(0xe92c273d);
            cv.drawRoundRect(0,0,getWidth(),getHeight(),14*mDens,14*mDens,mFill);
            cv.save();
            float factor=shown.size()>1?.57f:.92f;
            cv.translate((shown.size()>1?1.5f:5.5f)*mDens,(shown.size()>2?1.5f:shown.size()>1?11.5f:5.5f)*mDens);
            cv.scale(factor,factor);
            for (int i = 0; i < shown.size(); i++) {
                JSONObject m = shown.get(i);
                String un = m.optString("username", "");
                String disp = m.optString("display", un);
                boolean offline = m.optBoolean("offline", false);
                int color = "system".equals(un) ? SYSTEM_COLOR : NetplayUiKit.colorFor(un);

                float cx=(18+(i%2)*36)*mDens;
                float cy=(18+(i/2)*36)*mDens;
                mFill.setStyle(Paint.Style.FILL);
                mFill.setColor(offline ? 0xFF3A4152 : NetplayUiKit.shade(color, 0.72f));
                cv.drawCircle(cx, cy, 15 * mDens, mFill);
                mStroke.setStyle(Paint.Style.STROKE);
                mStroke.setStrokeWidth(1.6f * mDens);
                mStroke.setColor(color);
                cv.drawCircle(cx, cy, 15 * mDens, mStroke);

                mText.setTextSize(12 * mDens);
                if(!AvatarArt.draw(cv,faces[i],cx,cy,14*mDens)) cv.drawText(faces[i], cx, cy + 4.2f * mDens, mText);

                // the small ping dot: green when present, red when offline
                mDot.setColor(offline ? 0xFFF87171 : 0xFF34D399);
                cv.drawCircle(cx + 12 * mDens, cy + 12 * mDens, 4.5f * mDens, mDot);
            }

            cv.restore();

        }
    }
}
