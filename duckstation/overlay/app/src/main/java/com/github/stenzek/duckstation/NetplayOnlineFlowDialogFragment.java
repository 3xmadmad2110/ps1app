package com.github.stenzek.duckstation;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Stack;

/**
 * PS1App online multiplayer flow — modern UI with:
 * - Full-screen dialog with slide-in hamburger menu from left
 * - Header with exit (left) and add friend (right)
 * - Back button (icon only) on top right
 * - Dedicated theme settings page
 * - Loading animation (3 pulsing dots)
 * - Remember password option
 * - Sound effects for key actions
 * - Navigation stack with proper back handling
 */
public class NetplayOnlineFlowDialogFragment extends DialogFragment {

    enum Screen {GATEWAY, LOGIN, REGISTER, RECOVER, BROWSER, CREATE, ROOM, FRIENDS, DM, THEME}

    Screen mScreen = Screen.GATEWAY;
    FrameLayout mRoot;
    LinearLayout mCard;
    LinearLayout mContentArea;
    LinearLayout mHeader;
    final Handler mUi = new Handler(Looper.getMainLooper());

    String mGame = "";
    JSONObject mRoomState;
    String mRoomPassword = "";
    String mSearchText = "";
    boolean mLaunching = false;
    int mLoginMode = 0;
    String mRecoverUser = "";
    String mRecoverQuestion = "";

    // friends / DM state
    Screen mFriendsFrom = Screen.GATEWAY;
    boolean arcFriends450,arcInbox,arcWallet,openVip,openSelf;
    int mAfterAuth = 0;
    int mIncomingCount = 0;
    int mLastBadgeShown = -1;
    String mDmWith = "";
    String mDmDisplay = "";
    final java.util.HashMap<String, java.util.ArrayList<JSONObject>> mDmHistory = new java.util.HashMap<>();

    // live views
    TextView mStatusChip;
    TextView mErrorLine;
    LinearLayout mRoomList;
    GameCatalog catalog;
    boolean catalogOpen=true;
    LinearLayout arcadeNav;
    int roomFilter,roomOrder;
    boolean roomSearch;
    JSONArray visibleRooms;
    void updateNav(){
        if(arcadeNav==null || !isAdded())return;
        TekkenFriends h=client().social;
        boolean visible=(mScreen==Screen.BROWSER||mScreen==Screen.FRIENDS)&&mRoomState==null&&h!=null;
        arcadeNav.setVisibility(visible?View.VISIBLE:View.GONE);
        if(!visible)return;
        boolean inbox="پیام‌ها".equals(h.page);
        if(mScreen==Screen.FRIENDS && mTitleView!=null)mTitleView.setText(inbox?"پیام‌ها":"دوستان");
        ArcadeUi.active(arcadeNav,mScreen==Screen.BROWSER?(catalogOpen?1:4):inbox?3:2,mIncomingCount,h.total());
    }
    private void tab(int index){
        if(!isAdded()||mRoomState!=null||client().social==null||!client().isAuthed())return;
        if(index==0){dismiss();return;}
        if(index==1||index==4){
            catalogOpen=index==1;
            if(mScreen==Screen.BROWSER&&catalog!=null)catalog.display();
            else resetTo(Screen.BROWSER);
        }else{
            TekkenFriends h=client().social;
            h.page=index==2?"دوستان":"پیام‌ها";h.query="";h.filter="همه";
            goFriends(Screen.BROWSER);
        }
    }
    LinearLayout mChatList;
    ScrollView mChatScroll;
    LinearLayout mMembersStrip;    // horizontal "who is here" row
    LinearLayout mMemberActions;   // info + host actions for the tapped member
    String mMemberActionTarget = "";
    TextView mReEnterBtn;
    TextView mReadyBtn;
    TextView mRoomStartedChip;
    boolean mBuiltAsHost = false;
    TextView mRoomSummary;
    TextView mStartBtn;
    LinearLayout mFriendsList;
    LinearLayout mDmList;
    ScrollView mDmScroll;
    final java.util.ArrayList<JSONObject> mChatMsgs = new java.util.ArrayList<>();
    String mBuiltRole = "";
    String mRoomViewCode = "";

    // navigation
    final Stack<Screen> mNavStack = new Stack<>();
    Screen mPreviousScreen = null;

    // UI components
    TextView mTitleView;
    LoadingDotsView mLoadingDots;
    FrameLayout mLoadingOverlay;
    SoundManager mSoundManager;
    boolean mRememberPassword = false;
    // Loading generation: explicit async holds bump it so scheduled auto-hides
    // from screen renders never kill a pending wait.
    int mLoadingGen = 0;

    // drawer/hamburger
    TextView mMenuBtn;
    TextView mBackBtn;
    FrameLayout mDrawerOverlay;
    LinearLayout mDrawerContent;
    boolean mDrawerOpen = false;

    // mini dialog content
    LinearLayout mMiniContent;
    EditText mMiniInput;

    // browser refresher
    Runnable mBrowserRefresher;

    private final NetplayOnlineClient.Listener mListener = new NetplayOnlineClient.Listener() {
        @Override
        public void onAuthOk(String token, String username, String display) {
            if (!isAdded()) return;
            mSoundManager.playLoginSuccess();
            enterPostAuth();
        }

        @Override
        public void onAuthExpired() {
            showLoading(false);
            if (mScreen == Screen.LOGIN) {
                setStatusChip(false, "اعتبار ورودی منقضی شد — دوباره وارد شو");
            } else {
                mLoginMode = 0;
                resetTo(Screen.LOGIN);
                toast("اعتبار ورودی منقضی شد");
            }
        }

        @Override
        public void onNeedUpdate() {
            toast("نسخه اپ برای بازی آنلاین قدیمی است؛ به‌روزرسانی کن");
            if (mScreen != Screen.LOGIN)
                resetTo(Screen.LOGIN);
        }

        @Override
        public void onSessionKicked() {
            mSoundManager.playError();
            toast("حسابت در دستگاه دیگری باز شد");
            mLoginMode = 0;
            resetTo(Screen.LOGIN);
        }

        @Override
        public void onError(String msg) {
            if (!isAdded()) return;
            mSoundManager.playError();
            showLoading(false);
            if (mScreen == Screen.LOGIN && mErrorLine != null) {
                mErrorLine.setVisibility(View.VISIBLE);
                mErrorLine.setText(msg);
            } else {
                toast(msg);
            }
        }

        @Override
        public void onServerState(boolean connected) {
            if (!isAdded()) return;
            // a dropped connection ends any pending wait (reconnect runs on its own)
            if (!connected) { closeSeat(false); showLoading(false); }
            if (mScreen == Screen.LOGIN)
                setStatusChip(connected, connected ? "متصل" : "در حال اتصال…");
            if (connected && mScreen == Screen.LOGIN && client().isAuthed())
                enterPostAuth();
        }

        @Override
        public void onCatalog(JSONObject data) {
            if (mScreen==Screen.BROWSER && catalog!=null) catalog.update(data);
        }

        @Override
        public void onRoomList(JSONArray rooms) {
            if (isAdded()&&rooms!=null&&mScreen == Screen.BROWSER && mRoomList != null)
                NetplayFlowPanels.renderRooms(NetplayOnlineFlowDialogFragment.this, rooms);
        }

        @Override
        public void seatWait(String id, String reason) {
            if (reason != null) {
                if (id.equals(waitingId)) {
                    closeSeat(false);
                    if (isAdded() && !reason.isEmpty()) toast(reason);
                }
                return;
            }
            if (!isAdded() || getActivity() == null || getActivity().isFinishing() || getActivity().isDestroyed()) {
                NetplayOnlineClient active = NetplayOnlineClient.peek();
                if (active != null) active.seatMessage("seat_cancel", id, false);
                return;
            }
            showLoading(false);
            closeSeat(false);
            waitingId = id;
            try {
                waitingSeat = new android.app.AlertDialog.Builder(getActivity())
                .setMessage("منتظر تأیید میزبان هستید…")
                .setNegativeButton("لغو درخواست", (d,w) -> closeSeat(true))
                .setOnCancelListener(d -> closeSeat(true)).show();
            } catch (android.view.WindowManager.BadTokenException gone) {
                waitingId = "";
                client().seatMessage("seat_cancel", id, false);
            }
        }

        @Override
        public void onRoomState(JSONObject st) {
            closeSeat(false);
            if (!isAdded()) return;
            boolean enteringSocialRoom=client().social!=null && mRoomState==null && (mScreen==Screen.DM||mScreen==Screen.FRIENDS);
            mRoomState = st;
            if(mScreen==Screen.CREATE && inviteAfterCreate!=null && isMeHost()){
                client().inviteFriend(inviteAfterCreate);
                inviteAfterCreate=null;
            }
            if(enteringSocialRoom){showScreen(Screen.ROOM);return;}
            if (mScreen == Screen.ROOM) {
                // Full rebuild only when the room itself changed; otherwise
                // refresh members in place so chat & input are preserved.
                String code = st == null ? "" : st.optString("code", "");
                if (!code.equals(mRoomViewCode)) {
                    mChatMsgs.clear();
                    renderScreen(Screen.ROOM);
                } else {
                    updateRoomMembers();
                }
            } else if (mScreen == Screen.BROWSER || mScreen == Screen.CREATE) {
                // Joined a room -> move to the room screen
                showScreen(Screen.ROOM);
            }
        }

        @Override
        public void onChat(JSONObject msg) {
            if (!isAdded()) return;
            if (mScreen == Screen.ROOM && mChatList != null) {
                NetplayFlowPanels.appendBubbleView(NetplayOnlineFlowDialogFragment.this, msg);
                mSoundManager.playChatMessage();
            } else if(mRoomState!=null&&client().social!=null){
                if(mChatMsgs.size()>=200)mChatMsgs.remove(0);
                mChatMsgs.add(msg);
            } else if (client().social==null && mScreen == Screen.DM && mDmList != null)
                NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this, msg);
        }

        @Override
        public void onChatHistory(JSONArray msgs) {
            if (!isAdded()) return;
            if (mScreen == Screen.ROOM && mChatList != null) {
                mChatMsgs.clear();
                mChatList.removeAllViews();
                for (int i = 0; i < msgs.length(); i++) {
                    JSONObject m = msgs.optJSONObject(i);
                    if (m != null) NetplayFlowPanels.appendBubbleView(NetplayOnlineFlowDialogFragment.this, m);
                }
                scrollChatToBottom();
            } else if (client().social==null && mScreen == Screen.DM && mDmList != null) {
                java.util.ArrayList<JSONObject> h = new java.util.ArrayList<>();
                for (int i = 0; i < msgs.length(); i++) h.add(msgs.optJSONObject(i));
                mDmHistory.put(mDmWith, h);
                mDmList.removeAllViews();
                for (JSONObject m : h)
                    NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this, m);
                scrollDmToBottom();
            }
        }

        @Override
        public void onGameStart(String ip, int port, String role) {
            if (!isAdded()) return;
            mSoundManager.playGameStart();
            mLaunching = true;
            // game_start is authoritative; room_state may still list the previous host.
            boolean host = "host".equals(role);
            boolean spect = !host && "spectator".equals(role);
            NetplayAutoStart.Pending p;
            if (host) {
                // Bind a local session AND announce it to the room's UDP relay —
                // the relay learns our endpoint from the announce and can then
                // cross-forward the guest's packets to us.
                p = new NetplayAutoStart.Pending(true, "Host", null, roomPassword(),
                        8123, 1, ip, port, false);
            } else {
                p = new NetplayAutoStart.Pending(false, spect ? "Spectator" : "Guest",
                        ip, roomPassword(), port, 1, ip, port, spect);
            }
            NetplayAutoStart.set(p);
            android.util.Log.i("NPOnline", "game_start role=" + role + " host=" + host
                    + " relay=" + ip + ":" + port);
            // Boot the game now — EmulationActivity consumes the Pending once
            // emulation is running (same hand-off as the LAN lobby).
            if (getActivity() instanceof GameLauncherActivity)
                ((GameLauncherActivity) getActivity()).launchGameForNetplay();
            dismiss();
        }

        @Override
        public void onKicked() {
            if (!isAdded()) return;
            mSoundManager.playUserKicked();
            mLaunching = false;
            mRoomState = null;
            resetTo(Screen.BROWSER);
            toast("از اتاق اخراج شدید");
        }

        @Override
        public void onRoomClosed() {
            mRoomState = null;
            resetTo(Screen.BROWSER);
            toast("اتاق بسته شد");
        }

        @Override
        public void onLeftRoom() {
            mRoomState = null;
            resetTo(Screen.BROWSER);
        }

        @Override
        public void onSecQuestion(String question) {
            mRecoverQuestion = question;
            if (mLoginMode == 2) showScreen(Screen.RECOVER);
        }

        // ------------------------------------------------------------ friends
        @Override
        public void onFriends(JSONObject data) {
            if (!isAdded() || data == null) return;
            if(routeKind!=null)openRoute();
            if (mScreen == Screen.FRIENDS && mFriendsList != null)
                NetplayFlowPanels.renderFriends(NetplayOnlineFlowDialogFragment.this, data);
            if (data.has("incoming")) {
                JSONArray requests = data.optJSONArray("incoming");
                mIncomingCount = requests != null ? requests.length() : data.optInt("incoming", 0);
                updateNav();
                updateGatewayBadge();
            }
        }

        @Override
        public void onFriendReq(String from, String display) {
            if (!isAdded()) return;
            if(client().social==null)mSoundManager.playFriendRequest();
            mIncomingCount++;updateNav();
            updateGatewayBadge();
            if (mScreen == Screen.FRIENDS && mFriendsList != null) {
                client().friendsList();
            }
            toast("درخواست دوستی از " + display);
        }

        @Override
        public void onFriendAdded(String username, String display) {
            if(client().social==null)mSoundManager.playFriendRequest();
            else toast("دوست جدید • "+display);
            if (mScreen == Screen.FRIENDS && mFriendsList != null)
                client().friendsList();
        }

        @Override
        public void socialAck(String op,JSONObject m){
            if(!isAdded())return;
            String to=m.optString("to");
            if(op.equals("invite_sent")){
                JSONObject room=client().currentRoomState();
                SocialNotice.banner(NetplayOnlineFlowDialogFragment.this,to,
                    m.optBoolean("queued")?"دعوت در صف ارسال برای @"+to:"دعوت ارسال شد   •   @"+to,
                    room==null?"تیکن ۳":SocialNotice.details(room),true);
                return;
            }
            if(!client().social.acknowledged)return;
            if(mScreen==Screen.DM && mDmWith.equals(m.optString("to"))){
                JSONArray a=client().social.list("dm:"+mDmWith);
                JSONObject last=a.optJSONObject(a.length()-1);
                if(last!=null)NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this,last);
            }else {
                client().social.refresh(NetplayOnlineFlowDialogFragment.this);
                SocialNotice.banner(NetplayOnlineFlowDialogFragment.this,to,"پیام برای @"+to,
                    m.optBoolean("offline")?"در صف تحویل":"ارسال شد",false);
            }
        }
        @Override public void onDm(JSONObject msg) {
            if (!isAdded()) return;
            TekkenFriends hub=client().social;
            if(hub!=null){
                String u=msg.optString("from_user");
                if(mScreen==Screen.DM && u.equals(mDmWith))NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this,msg);
                else{
                    if(!SocialNotice.muted(hub,"chat",u))SocialNotice.banner(NetplayOnlineFlowDialogFragment.this,u,
                        msg.optString("from",u)+"   •   "+ArcadeUi.digits(hub.number("new:"+u))+" پیام جدید",SocialNotice.preview(msg),false);
                    hub.refresh(NetplayOnlineFlowDialogFragment.this);
                    updateNav();
                }
                return;
            }
            mSoundManager.playDmReceived();
            if (mScreen == Screen.DM && mDmList != null) {
                NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this, msg);
                scrollDmToBottom();
            } else {
                toast("پیام جدید از " + msg.optString("from_display", ""));
            }
        }

        @Override
        public void onRoomInvite(JSONObject inv) {
            if (!isAdded()) return;
            if(client().social!=null){if(client().social.invitation==inv&&!client().social.pro.quiet()&&!client().social.flag("silence-invite:"+inv.optString("from")))client().social.prompt(NetplayOnlineFlowDialogFragment.this,inv);return;}
            mSoundManager.playUserJoined();
            NetplayFlowPanels.joinPrompt(NetplayOnlineFlowDialogFragment.this, inv);
        }

        @Override
        public void onPromoteRequest(String from, String display) {
            if (!isAdded()) return;
            mSoundManager.playFriendRequest();
            if (isMeHost() && mScreen == Screen.ROOM) {
                showMini("درخواست ارتقا", "«" + display + "» می‌خواهد بازیکن شود:",
                        null, "موافقم", () -> client().promote(from), "رد", null);
            } else {
                toast("«" + display + "» درخواست ارتقا داد");
            }
        }

        @Override
        public void onJoinOk(JSONObject jo) {
            if(client().social!=null){NetplayFlowPanels.joinPrompt(NetplayOnlineFlowDialogFragment.this,jo);return;}
            String code = jo.optString("code", "");
            client().joinRoom(code, "", "player");
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        final Context c = requireContext();
        NetplayUiKit.initDpScale(c);
        NetplayUiKit.reload(c);
        mSoundManager = SoundManager.get(c);

        // Root FrameLayout with scrim background
        mRoot = new FrameLayout(c);
        mRoot.setBackground(NetplayUiKit.scrimBg(c));
        mRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // Card with margins (the main glass panel)
        FrameLayout cardFrame = new FrameLayout(c);
        FrameLayout.LayoutParams cardFrameLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        int margin = NetplayUiKit.dpI(c, 12);
        cardFrameLp.setMargins(margin, margin, margin, margin);

        // Main vertical layout inside card
        LinearLayout cardInner = new LinearLayout(c);
        cardInner.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cardInnerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT);
        cardInner.setLayoutParams(cardInnerLp);
        cardInner.setBackground(NetplayUiKit.glassBg(c, 24));
        cardInner.setElevation(NetplayUiKit.dp(c, 14));

        // ===== TOP BAR =====
        // RTL row: the first child renders at the RIGHT edge, so [title | ☰]
        // puts the hamburger at the top-left. There is no exit / add-friend
        // button here (removed on request); the hamburger is only shown on
        // post-login screens — see renderScreen().
        mHeader = new LinearLayout(c);
        mHeader.setOrientation(LinearLayout.HORIZONTAL);
        mHeader.setGravity(Gravity.CENTER_VERTICAL);
        mHeader.setPadding(NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 8),
                NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 8));
        mHeader.setBackgroundColor(0x00000000);

        // Title first (right side, weight fills) — text is updated per screen
        mTitleView = NetplayUiKit.label(c, "بازی مولتی‌پلیر", 18, NetplayUiKit.T.txt, "Bold");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.gravity = Gravity.CENTER_VERTICAL;
        mTitleView.setGravity(Gravity.CENTER);
        mTitleView.setSingleLine(true);mTitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mTitleView.setLayoutParams(titleLp);

        // RTL row: the first child renders at the RIGHT edge — the back button
        // sits top-right, exactly across from the hamburger at the top-left.
        mBackBtn = NetplayUiKit.backButton(c, v -> goBack());
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 48), NetplayUiKit.dpI(c, 48));
        backLp.gravity = Gravity.CENTER_VERTICAL;
        mBackBtn.setLayoutParams(backLp);
        mBackBtn.setGravity(Gravity.CENTER);

        // Hamburger menu (friends / theme / sign out) — top-left
        TextView menuBtn = NetplayUiKit.button(c, "☰", NetplayUiKit.BTN_GHOST, v -> openDrawer());
        menuBtn.setText("");
        menuBtn.setContentDescription("منوی لابی");
        menuBtn.setPadding(0,NetplayUiKit.dpI(c,13),0,0);
        menuBtn.setCompoundDrawables(null,ArcadeUi.icon(c,"menu",NetplayUiKit.T.txt,22),null,null);
        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 48), NetplayUiKit.dpI(c, 48));
        menuLp.gravity = Gravity.CENTER_VERTICAL;
        menuBtn.setLayoutParams(menuLp);
        menuBtn.setGravity(Gravity.CENTER_HORIZONTAL);

        mMenuBtn = menuBtn;
        mMenuBtn.setVisibility(View.GONE); // the gateway and login screens have no menu

        mHeader.addView(mBackBtn);
        mHeader.addView(mTitleView);
        mHeader.addView(menuBtn);

        // Content area (fills remaining space). Panels attach here.
        mContentArea = new LinearLayout(c);
        mContentArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        mContentArea.setLayoutParams(contentLp);
        mCard = mContentArea; // panel builders call f.mCard.addView(...)

        // Card container assembly
        cardInner.addView(mHeader);
        cardInner.addView(mContentArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        arcadeNav=ArcadeUi.nav(c,this::tab);
        arcadeNav.setVisibility(View.GONE);
        cardInner.addView(arcadeNav,new LinearLayout.LayoutParams(-1,NetplayUiKit.dpI(c,62)));

        // Loading overlay
        mLoadingOverlay = new FrameLayout(c);
        mLoadingOverlay.setBackgroundColor(0x98201830);
        mLoadingOverlay.setClickable(true);
        mLoadingOverlay.setVisibility(View.GONE);
        LoadingDotsView dots = new LoadingDotsView(c);
        dots.setColor(NetplayUiKit.T.acc1);
        FrameLayout.LayoutParams dotsLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        dotsLp.gravity = Gravity.CENTER;
        mLoadingOverlay.addView(dots, dotsLp);
        mLoadingDots = dots;

        // Drawer overlay
        mDrawerOverlay = new FrameLayout(c);
        // Near-opaque curtain: with the menu open, the page behind must not show through
        mDrawerOverlay.setBackgroundColor("light".equals(NetplayUiKit.mode) ? 0xF2EEF2FA : 0xF2060B18);
        mDrawerOverlay.setVisibility(View.GONE);
        mDrawerOverlay.setOnClickListener(v -> closeDrawer());

        LinearLayout drawerBox = new LinearLayout(c);
        drawerBox.setOrientation(LinearLayout.VERTICAL);
        drawerBox.setBackground(NetplayUiKit.opaqueBg(c, 20));
        drawerBox.setPadding(NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 16),
                NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 16));
        drawerBox.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mDrawerContent = drawerBox;

        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(
                NetplayUiKit.dpI(c, 280), FrameLayout.LayoutParams.MATCH_PARENT);
        // In RTL, END = left edge — the hamburger lives top-left, so the
        // drawer slides in from the LEFT; hidden state shifts it off-screen (-X)
        drawerLp.gravity = Gravity.END;
        mDrawerOverlay.addView(drawerBox, drawerLp);

        // Root assembly: cardFrame -> cardInner, then mRoot has cardFrame + overlays
        cardFrame.addView(cardInner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        mRoot.addView(cardFrame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        mRoot.addView(mLoadingOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        mRoot.addView(mDrawerOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        return mRoot;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        android.util.Log.i("NPOnline", "onViewCreated");
        super.onViewCreated(view, savedInstanceState);
        Bundle args = getArguments();
        if (args != null) mGame = args.getString("game", "");
        mSoundManager = SoundManager.get(requireContext());
        client().setListener(mListener);
        loadRememberMe();
        boolean fromHome=args!=null&&args.getBoolean("arcRooms",false);
        if(!fromHome||routeKind!=null)showScreen(Screen.GATEWAY);
        if(routeKind!=null)mUi.post(this::openRoute);
        else if(fromHome){
            openVip=args.getBoolean("openVip");openSelf=args.getBoolean("openSelf");arcInbox=args.getBoolean("arcInbox");arcWallet=args.getBoolean("arcWallet");arcFriends450=args.getBoolean("arcFriends",false);
            client().connect();
            if(client().isAuthed())enterPostAuth();
            else{
                showScreen(Screen.LOGIN);
                if(!client().token().isEmpty())showLoading(true);
            }
        }
        // PS1App: coming back from a game into a still-running room -> land
        // directly on the room screen (no fresh room_state will arrive, the
        // client connection never dropped)
        try {
            org.json.JSONObject rs = client().currentRoomState();
            if (client().isAuthed() && rs != null && rs.optBoolean("started", false)) {
                mRoomState = rs;
                resetTo(Screen.ROOM);
            }
        } catch (Throwable ignored) {
        }
        // Animate the card (first child of mRoot is cardFrame)
        if (mRoot.getChildCount() > 0) {
            NetplayUiKit.animateIn(mRoot.getChildAt(0));
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        Window w = requireDialog().getWindow();
        if (w != null) {
            NetplayUiKit.styleWindow(requireDialog());
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            w.setAttributes(lp);
        }
        // Hardware Back pops ONE screen; at the root it closes the dialog
        // (onCancel still runs, so leaving the room is handled there).
        requireDialog().setOnKeyListener((d, keyCode, event) -> {
            if(client().currentRoomState()!=null && client().voice.volumeKey(getActivity(),event,false))return true;
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK
                    && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                if (mNavStack.size() > 1 || (mScreen==Screen.BROWSER&&!catalogOpen)) {
                    goBack();
                    return true;
                }
            }
            return false;
        });
    }

    @Override
    public void onDestroyView() {
        if(getActivity()!=null)client().voice.closeMixer(getActivity());
        closeSeat(true);
        stopPollers();
        if(client().social!=null)client().social.dismiss();
        client().clearListener(mListener);
        // NOTE: SoundManager is an app-wide singleton — never release it here,
        // otherwise sounds stop working after the dialog is reopened.
        mSoundManager = null;
        super.onDestroyView();
    }

    @Override
    public void onCancel(@NonNull android.content.DialogInterface dialog) {
        if (mRoomState!=null && !mLaunching)
            client().leaveRoom();
        super.onCancel(dialog);
    }

    // ------------------------------------------------------------------ nav & helpers

    private android.app.AlertDialog waitingSeat;
    private String waitingId = "";
    private void closeSeat(boolean cancel) {
        if (waitingSeat == null) return;
        if (cancel) client().seatMessage("seat_cancel", waitingId, false);
        waitingSeat.dismiss();
        waitingSeat = null;
        waitingId = "";
    }

    NetplayOnlineClient client() {
        return NetplayOnlineClient.get(requireContext());
    }

    /** Screens that only exist for a signed-in user (the hamburger lives there). */
    private static boolean isPostAuth(Screen s) {
        return s == Screen.BROWSER || s == Screen.CREATE || s == Screen.ROOM
                || s == Screen.FRIENDS || s == Screen.DM || s == Screen.THEME;
    }

    private static String screenTitle(Screen s) {
        switch (s) {
            case LOGIN: return "ورود به بازی آنلاین";
            case REGISTER: return "ساخت حساب";
            case RECOVER: return "بازیابی رمز";
            case BROWSER: return "لابی بازی‌ها";
            case CREATE: return "اتاق جدید";
            case ROOM: return "اتاق بازی";
            case FRIENDS: return "دوستان";
            case DM: return "پیام خصوصی";
            case THEME: return "تنظیمات تم";
            default: return "بازی مولتی‌پلیر";
        }
    }

    /** Navigate forward: pushes onto the stack (unless already current) and renders. */
    void showScreen(Screen s) {
        if (mNavStack.isEmpty() || mNavStack.peek() != s) mNavStack.push(s);
        renderScreen(s);
    }

    /** Hard navigation: clears the stack so Back from the target exits/dismisses. */
    void resetTo(Screen s) {
        mNavStack.clear();
        mNavStack.push(s);
        renderScreen(s);
    }

    void goBack() {
        if(mScreen==Screen.BROWSER&&!catalogOpen&&catalog!=null){
            catalogOpen=true;catalog.display();return;
        }
        if (mNavStack.size() <= 1) {
            // From the rooms list, Back goes to the gateway instead of closing;
            // the gateway (and login) Back closes the whole flow.
            if (mNavStack.peek() == Screen.BROWSER && (getArguments()==null||!getArguments().getBoolean("arcRooms"))) {
                resetTo(Screen.GATEWAY);
                return;
            }
            if(mScreen==Screen.ROOM&&!mLaunching)client().leaveRoom();
            dismiss();
            return;
        }
        // Leaving the room screen via back also leaves the room on the server
        if (mScreen == Screen.ROOM && !mLaunching){
            client().leaveRoom();
            if(mScreen!=Screen.ROOM)return;
        }
        mNavStack.pop();
        Screen prev = mNavStack.peek();
        if (prev == Screen.LOGIN) mLoginMode = 0;
        renderScreen(prev);
    }

    /** (Re)builds the current screen's panel. Never touches the nav stack. */
    TextView socialButton;
    long routeExpiry;
    String routeKind,routePeer,routeAccount;
    void openRoute(){
        if(routeKind==null||routePeer==null||client().social==null||!isAdded())return;
        if(!client().isAuthed()){resetTo(Screen.LOGIN);client().connect();return;}
        if(!"profile".equals(routeKind)&&!client().savedUsername().equals(routeAccount)){routeKind=null;return;}
        if(client().lastFriends()==null){client().friendsList();return;}
        String kind=routeKind;routeKind=null;
        TekkenFriends h=client().social;
        h.query="";h.filter="همه";h.page="friend".equals(kind)?"درخواست‌ها":"دوستان";
        goFriends(Screen.BROWSER);
        JSONObject user=h.peer(routePeer);
        if("profile".equals(kind)){
            if(user!=null)h.profile(this,user);
            else if(!routePeer.equals(client().savedUsername()))new android.app.AlertDialog.Builder(requireContext()).setMessage("درخواست دوستی برای @"+routePeer+" فرستاده شود؟").setNegativeButton("انصراف",null).setPositiveButton("ارسال",(d,i)->doFriendAdd(routePeer)).show();
            return;
        }
        if("chat".equals(kind)&&user!=null)h.open(this,user);
        if("invite_history".equals(kind)||("invite".equals(kind)&&!InviteExpiry.active(routeExpiry,System.currentTimeMillis()))){
            toast("دعوت منقضی شد");return;
        }
        if("invite".equals(kind)&&user!=null){
            if(h.invitation!=null&&routePeer.equals(h.invitation.optString("from"))&&h.expires==routeExpiry)h.prompt(this,h.invitation);
            else if(user.has("code")&&routeExpiry>System.currentTimeMillis()){
                try{
                    JSONObject inv=new JSONObject(user.toString()).put("from",routePeer).put("from_display",user.optString("display",routePeer));
                    h.invitation=inv;h.expires=routeExpiry;
                    mUi.postDelayed(()->{if(h.invitation==inv){h.invitation=null;h.dismiss();if(isAdded())h.refresh(this);}},Math.max(1,routeExpiry-System.currentTimeMillis()));
                    h.prompt(this,inv);
                }catch(org.json.JSONException invalid){toast("دعوت دیگر در دسترس نیست");}
            }
            else toast("دعوت دیگر در دسترس نیست");
        }
    }
    String inviteAfterCreate;
    @Override public void onResume(){
        super.onResume();
        TekkenFriends h=client().social;
        if(h!=null){h.visible=true;if(mScreen==Screen.DM)h.read(mDmWith);if(h.invitation!=null&&!h.pro.quiet()&&!h.flag("silence-invite:"+h.invitation.optString("from")))h.prompt(this,h.invitation);}
    }
    @Override public void onPause(){
        TekkenFriends h=client().social;
        if(h!=null){h.visible=false;h.pro.stop(false);h.pro.stopPlayer();}
        super.onPause();
    }
    void renderScreen(Screen s) {
        socialButton=null;
        if(s!=Screen.CREATE)inviteAfterCreate=null;
        if(client().social!=null){client().social.pro.leave();client().social.reading="";}
        mScreen = s;
        stopPollers();
        closeDrawer();
        if (s != Screen.ROOM) {
            mMembersStrip = null; mMemberActions = null; mMemberActionTarget = "";
            mReEnterBtn = null; mReadyBtn = null; mChatList = null; mChatScroll = null;
            mRoomStartedChip = null; mRoomSummary = null; mStartBtn = null;
            if(mRoomState==null)mChatMsgs.clear();
        }
        if (s != Screen.FRIENDS) mFriendsList = null;
        if (s != Screen.DM) { mDmList = null; mDmScroll = null; }
        if (s != Screen.LOGIN) { mStatusChip = null; mErrorLine = null; }

        if (mContentArea == null || !isAdded()) return;

        // The hamburger menu only exists once the user is signed in
        if (mMenuBtn != null)
            mMenuBtn.setVisibility(isPostAuth(s) ? View.VISIBLE : View.GONE);
        // The back arrow lives on every screen, top-right across the hamburger
        if (mBackBtn != null)
            mBackBtn.setVisibility(View.VISIBLE);

        // Live theme: re-apply card/scrim backgrounds on every render
        if (mRoot != null) mRoot.setBackground(NetplayUiKit.scrimBg(requireContext()));
        if (mCard != null && mCard.getParent() instanceof View)
            ((View) mCard.getParent()).setBackground(NetplayUiKit.opaqueBg(requireContext(), 0));

        visibleRooms=null;
        catalog=null;
        mRoomList=null;
        mContentArea.removeAllViews();
        if (mTitleView != null) {
            mTitleView.setText(Screen.DM == s && !mDmDisplay.isEmpty() ? mDmDisplay : screenTitle(s));
        }
        final Context c = requireContext();
        switch (s) {
            case GATEWAY: NetplayFlowPanels.buildGateway(this, c); break;
            case LOGIN: NetplayFlowPanels.buildLogin(this, c); break;
            case REGISTER: NetplayFlowPanels.buildRegister(this, c); break;
            case RECOVER: NetplayFlowPanels.buildRecover(this, c); break;
            case BROWSER:
                NetplayFlowPanels.buildBrowser(this, c);
                client().listRooms(currentSearch());
                startBrowserRefresher();
                break;
            case CREATE: NetplayFlowPanels.buildCreate(this, c); break;
            case ROOM:
                NetplayFlowPanels.buildRoom(this);
                // appendBubbleView() re-adds every message to mChatMsgs, so restore
                // from a copy of the list (iterating it while adding would throw)
                java.util.ArrayList<JSONObject> restore = new java.util.ArrayList<>(mChatMsgs);
                mChatMsgs.clear();
                for (JSONObject m : restore)
                    NetplayFlowPanels.appendBubbleView(this, m);
                scrollChatToBottom();
                break;
            case FRIENDS: NetplayFlowPanels.buildFriends(this, c); client().friendsList(); break;
            case DM:
                NetplayFlowPanels.buildDm(this, c);
                if(client().social!=null){
                    client().social.read(mDmWith);
                    JSONArray history=client().social.list("dm:"+mDmWith);
                    for(int i=0;i<history.length();i++)if(history.optJSONObject(i)!=null)
                        NetplayFlowPanels.appendDmBubble(this,history.optJSONObject(i));
                    break;
                }
                java.util.ArrayList<JSONObject> h = mDmHistory.get(mDmWith);
                if (h != null) for (JSONObject m : h) NetplayFlowPanels.appendDmBubble(this, m);
                scrollDmToBottom();
                break;
            case THEME: NetplayFlowPanels.buildTheme(this, requireContext()); break;
        }
        // Local transitions are synchronous. Network requests manage their own overlay.
        showLoading(false);
        updateNav();
    }

    // --- Drawer ---
    private void openDrawer() {
        if (mDrawerOpen || mDrawerContent == null || mDrawerOverlay == null) return;
        mDrawerContent.removeAllViews();
        final Context c = requireContext();

        mDrawerContent.addView(NetplayUiKit.label(c, "منو", 18, NetplayUiKit.T.txt, "Bold"),
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // App version — helps identify which build is installed
        TextView verLabel = NetplayUiKit.label(c, "نسخه " + BuildConfig.VERSION_NAME,
                12.5f, NetplayUiKit.T.txt, "Bold");
        verLabel.setPadding(0, NetplayUiKit.dpI(c, 2), 0, 0);
        mDrawerContent.addView(verLabel,
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        String friendsLabel = fIncomingLabel();
        TextView friendsBtn = NetplayUiKit.button(c, friendsLabel, NetplayUiKit.BTN_GHOST, v -> { closeDrawer(); goFriends(mScreen); });
        friendsBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fbp.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(friendsBtn, fbp);

        TextView themeBtn = NetplayUiKit.button(c, "🎨  تم رابط", NetplayUiKit.BTN_GHOST, v -> { closeDrawer(); showScreen(Screen.THEME); });
        themeBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tbp.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(themeBtn, tbp);

        // Sign out: wipes the stored session and lands back on the gateway
        TextView signOutBtn = NetplayUiKit.button(c, "ساین اوت", NetplayUiKit.BTN_DANGER, v -> {
            closeDrawer();
            client().shutdown();
            client().logout();
            mRoomState = null;
            mNavStack.clear();
            showScreen(Screen.GATEWAY);
            toast("از حساب خارج شدید");
        });
        signOutBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams sop = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sop.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(signOutBtn, sop);

        TextView closeBtn = NetplayUiKit.button(c, "بستن منو", NetplayUiKit.BTN_GHOST, v -> closeDrawer());
        closeBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbp.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(closeBtn, cbp);

        // Drawer sits at the END edge (left in RTL); start fully off-screen, then slide in
        int w = NetplayUiKit.dpI(c, 280);
        mDrawerOverlay.setAlpha(0f);
        mDrawerOverlay.setVisibility(View.VISIBLE);
        mDrawerContent.setTranslationX(-w);
        mDrawerContent.animate().translationX(0).setDuration(250).start();
        mDrawerOverlay.animate().alpha(1f).setDuration(200).start();
        mDrawerOpen = true;
    }

    String fIncomingLabel() {
        String base = "👥  دوستان";
        if(client().social!=null && client().social.total()>0)base+=" • "+client().social.total()+" پیام";
        if (mIncomingCount > 0) base += "   🔔" + mIncomingCount;
        return base;
    }

    void closeDrawer() {
        if (!mDrawerOpen || mDrawerContent == null || mDrawerOverlay == null || !isAdded()) return;
        mDrawerOpen = false;
        int w = NetplayUiKit.dpI(requireContext(), 280);
        mDrawerContent.animate().translationX(-w).setDuration(200)
                .withEndAction(() -> {
                    if (mDrawerOverlay != null && !mDrawerOpen)
                        mDrawerOverlay.setVisibility(View.GONE);
                }).start();
        mDrawerOverlay.animate().alpha(0f).setDuration(150).start();
    }

    // --- Loading ---
    void showLoading(boolean show) {
        if (mLoadingOverlay == null) return;
        if (show) {
            mLoadingGen++;
            final int gen = mLoadingGen;
            mLoadingOverlay.setVisibility(View.VISIBLE);
            if (mLoadingDots != null) mLoadingDots.start();
            // Failsafe: a wait that never gets an answer (e.g. an unreachable
            // server reports nothing at all) must not leave the overlay stuck.
            mUi.postDelayed(() -> { if (gen == mLoadingGen) showLoading(false); }, 12000);
        } else {
            mLoadingOverlay.setVisibility(View.GONE);
            if (mLoadingDots != null) mLoadingDots.stop();
        }
    }

    // --- Remember me ---
    private void loadRememberMe() {
        SharedPreferences prefs = requireContext().getSharedPreferences("NetplayOnline", Context.MODE_PRIVATE);
        mRememberPassword = prefs.getBoolean("remember_password", false);
    }

    void saveRememberMe(boolean remember) {
        mRememberPassword = remember;
        SharedPreferences prefs = requireContext().getSharedPreferences("NetplayOnline", Context.MODE_PRIVATE);
        prefs.edit().putBoolean("remember_password", remember).apply();
    }

    boolean isRememberPassword() { return mRememberPassword; }

    // --- Mini dialog helper ---
    // Renders an inline modal inside the content area. On ANY button press the
    // underlying screen is re-rendered first (so it never stays blank), then the
    // action runs — the action may read the (detached) input view safely.
    void showMini(String title, String message, String hint, String positiveText,
                  Runnable onPositive, String negativeText, Runnable onNegative) {
        final Context c = requireContext();
        LinearLayout mini = new LinearLayout(c);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setBackground(NetplayUiKit.glassBg(c, 24));
        mini.setElevation(NetplayUiKit.dp(c, 12));
        mini.setPadding(NetplayUiKit.dpI(c, 24), NetplayUiKit.dpI(c, 24),
                NetplayUiKit.dpI(c, 24), NetplayUiKit.dpI(c, 24));

        TextView titleView = NetplayUiKit.label(c, title, 18, NetplayUiKit.T.txt, "Bold");
        titleView.setGravity(Gravity.CENTER);
        mini.addView(titleView);

        TextView msgView = NetplayUiKit.label(c, message, 13, NetplayUiKit.T.txt2, "Regular");
        msgView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = NetplayUiKit.dpI(c, 8);
        mini.addView(msgView, msgLp);

        final EditText input = NetplayUiKit.input(c, hint != null ? hint : "", true);
        mMiniInput = input;
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inLp.topMargin = NetplayUiKit.dpI(c, 16);
        mini.addView(input, inLp);

        LinearLayout btnRow = new LinearLayout(c);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = NetplayUiKit.dpI(c, 20);
        btnRow.setLayoutParams(btnRowLp);

        if (negativeText != null) {
            TextView negBtn = NetplayUiKit.button(c, negativeText, NetplayUiKit.BTN_GHOST, v -> {
                mMiniContent = null;
                renderScreen(mScreen);
                if (onNegative != null) onNegative.run();
            });
            LinearLayout.LayoutParams negLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            negLp.setMarginEnd(NetplayUiKit.dpI(c, 8));
            btnRow.addView(negBtn, negLp);
        }

        TextView posBtn = NetplayUiKit.button(c, positiveText, NetplayUiKit.BTN_ACCENT, v -> {
            // Re-render first (hides the mini), then run the action which may
            // show the loading overlay or navigate away.
            mMiniContent = null;
            renderScreen(mScreen);
            if (onPositive != null) onPositive.run();
        });
        LinearLayout.LayoutParams posLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(posBtn, posLp);

        mini.addView(btnRow);

        mMiniContent = mini;
        mContentArea.removeAllViews();
        // Center the modal in the content area
        FrameLayout center = new FrameLayout(c);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        FrameLayout.LayoutParams miniLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        int hm = NetplayUiKit.dpI(c, 20);
        miniLp.setMargins(hm, 0, hm, 0);
        center.addView(mini, miniLp);
        mContentArea.addView(center, clp);
    }

    // --- Methods called from NetplayFlowPanels ---
    void enterPostAuth() {
        mAfterAuth++;
        mLoginMode = 0;
        mFriendsFrom = Screen.GATEWAY;
        if(arcWallet)catalogOpen=true;
        if(!openVip&&!openSelf&&routeKind==null)mUi.post(()->{
            if(isResumed()&&mRoomState==null&&client().social!=null&&client().social.invitation==null)
                AlertOptions.firstLogin(getActivity(),client().social);
        });
        resetTo(Screen.BROWSER);
        if((openVip||openSelf)&&client().social!=null){
            boolean shop=openVip;openVip=openSelf=false;
            if(getArguments()!=null){getArguments().remove("openVip");getArguments().remove("openSelf");}
            mUi.post(()->{
                if(!isAdded()||!client().isAuthed()||getDialog()==null)return;
                if(shop)VipStore.open(requireActivity(),client(),null);
                else PlayerProfile.open(requireContext(),client().social);
            });
        }
        if(arcFriends450){arcFriends450=false;if(client().social!=null){client().social.page=arcInbox?"پیام‌ها":"دوستان";client().social.query="";client().social.filter="همه";}goFriends(Screen.BROWSER);}
    }

    void setStatusChip(boolean connected, String text) {
        if (mStatusChip != null) {
            mStatusChip.setText(text);
            mStatusChip.setTextColor(connected ? NetplayUiKit.T.green1 : NetplayUiKit.T.txt2);
        }
    }

    void toast(String msg) {
        if (!isAdded()) return;
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
    }

    void goFriends(Screen from) {
        mFriendsFrom = from;
        showScreen(Screen.FRIENDS);
    }

    String currentSearch() {
        return mSearchText;
    }

    void startBrowserRefresher() {
        if (mBrowserRefresher != null) {
            mUi.removeCallbacks(mBrowserRefresher);
        }
        mBrowserRefresher = () -> {
            if (mScreen == Screen.BROWSER) {
                client().listRooms(currentSearch());
                mUi.postDelayed(mBrowserRefresher, 3000);
            }
        };
        mUi.postDelayed(mBrowserRefresher, 3000);
    }

    void stopPollers() {
        if (mBrowserRefresher != null) {
            mUi.removeCallbacks(mBrowserRefresher);
            mBrowserRefresher = null;
        }
    }

    String roomPassword() {
        return client().lastRoomPassword();
    }

    boolean isMeHost() {
        if (mRoomState == null) return false;
        String me = client().savedUsername();
        JSONArray members = mRoomState.optJSONArray("members");
        if (members == null) return false;
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m != null && me.equals(m.optString("username", ""))) {
                return m.optBoolean("host", false);
            }
        }
        return false;
    }

    boolean isMeReady() {
        if (mRoomState == null) return false;
        String me = client().savedUsername();
        JSONArray members = mRoomState.optJSONArray("members");
        if (members == null) return false;
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m != null && me.equals(m.optString("username", ""))) {
                return m.optBoolean("ready", false);
            }
        }
        return false;
    }

    /** Started room: this device dropped and must explicitly rejoin the game. */
    boolean isMyRejoin() {
        if (mRoomState == null) return false;
        String me = client().savedUsername();
        JSONArray members = mRoomState.optJSONArray("members");
        if (members == null) return false;
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m != null && me.equals(m.optString("username", ""))) {
                return m.optBoolean("rejoin", false);
            }
        }
        return false;
    }

    String myRole() {
        if (mRoomState == null) return "player";
        String me = client().savedUsername();
        JSONArray members = mRoomState.optJSONArray("members");
        if (members == null) return "player";
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m != null && me.equals(m.optString("username", ""))) {
                return m.optString("role", "player");
            }
        }
        return "player";
    }

    void updateRoomMembers() {
        NetplayFlowPanels.updateRoomMembers(this);
    }

    void scrollChatToBottom() {
        if (mChatScroll != null) {
            ScrollView view=mChatScroll;
            view.post(()->{if(view.isAttachedToWindow()&&view.getChildCount()>0)view.scrollTo(0,view.getChildAt(0).getHeight());});
        }
    }

    void scrollDmToBottom() {
        if (mDmScroll != null) {
            ScrollView view=mDmScroll;
            view.post(()->{if(view.isAttachedToWindow()&&view.getChildCount()>0)view.scrollTo(0,view.getChildAt(0).getHeight());});
        }
    }

    void doFriendAdd(String username) {
        String u = username.trim();
        if(client().social!=null){
            u=u.replaceFirst("^@","").toLowerCase(java.util.Locale.ROOT);
            if(client().social.peer(u)!=null){toast("این کاربر در فهرست دوستانت هست");return;}
        }
        if (u.isEmpty()) {
            toast("یوزرنیم را وارد کن");
            return;
        }
        if (u.equals(client().savedUsername())) {
            toast("نمی‌توانی خودت را اضافه کنی");
            return;
        }
        client().friendAdd(u);
        if(client().social!=null){client().social.page="درخواست‌ها";client().social.query="";}
        mSoundManager.playButtonClick();
    }

    void updateGatewayBadge() {
        if(socialButton!=null)socialButton.setText(fIncomingLabel());
        // Live badge: rebuild the gateway so the friends card shows the count
        if (mScreen == Screen.GATEWAY && mContentArea != null && isAdded())
            renderScreen(Screen.GATEWAY);
    }

    LinearLayout getMiniContent() {
        return mMiniContent;
    }

    void setMiniContent(LinearLayout content) {
        mMiniContent = content;
    }
}