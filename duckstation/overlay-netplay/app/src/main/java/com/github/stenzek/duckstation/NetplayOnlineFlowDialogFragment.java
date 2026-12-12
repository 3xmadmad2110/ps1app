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
    LinearLayout mChatList;
    ScrollView mChatScroll;
    LinearLayout mMembersBox;
    TextView mReEnterBtn;
    LinearLayout mFriendsList;
    LinearLayout mDmList;
    ScrollView mDmScroll;
    final java.util.ArrayList<JSONObject> mChatMsgs = new java.util.ArrayList<>();

    // navigation
    final Stack<Screen> mNavStack = new Stack<>();
    Screen mPreviousScreen = null;

    // UI components
    TextView mTitleView;
    LoadingDotsView mLoadingDots;
    FrameLayout mLoadingOverlay;
    SoundManager mSoundManager;
    boolean mRememberPassword = false;

    // drawer/hamburger
    FrameLayout mDrawerOverlay;
    LinearLayout mDrawerContent;
    boolean mDrawerOpen = false;

    // mini dialog content
    LinearLayout mMiniContent;

    // browser refresher
    Runnable mBrowserRefresher;

    private final NetplayOnlineClient.Listener mListener = new NetplayOnlineClient.Listener() {
        @Override
        public void onAuthOk(String token, String username, String display) {
            mSoundManager.playLoginSuccess();
            enterPostAuth();
        }

        @Override
        public void onAuthExpired() {
            if (mScreen == Screen.LOGIN) {
                setStatusChip(false, "اعتبار ورودی منقضی شد — دوباره وارد شو");
            } else {
                mLoginMode = 0;
                showScreen(Screen.LOGIN);
                toast("اعتبار ورودی منقضی شد");
            }
        }

        @Override
        public void onNeedUpdate() {
            toast("نسخه اپ برای بازی آنلاین قدیمی است؛ به‌روزرسانی کن");
            if (mScreen != Screen.LOGIN)
                showScreen(Screen.LOGIN);
        }

        @Override
        public void onSessionKicked() {
            mSoundManager.playError();
            toast("حسابت در دستگاه دیگری باز شد");
            mLoginMode = 0;
            showScreen(Screen.LOGIN);
        }

        @Override
        public void onError(String msg) {
            mSoundManager.playError();
            if (mScreen == Screen.LOGIN && mErrorLine != null) {
                mErrorLine.setVisibility(View.VISIBLE);
                mErrorLine.setText(msg);
            } else {
                toast(msg);
            }
        }

        @Override
        public void onServerState(boolean connected) {
            if (mScreen == Screen.LOGIN)
                setStatusChip(connected, connected ? "متصل" : "در حال اتصال…");
            if (connected && mScreen == Screen.LOGIN && client().isAuthed())
                enterPostAuth();
        }

        @Override
        public void onRoomList(JSONArray rooms) {
            if (mScreen == Screen.BROWSER && mRoomList != null)
                NetplayFlowPanels.renderRooms(NetplayOnlineFlowDialogFragment.this, rooms);
        }

        @Override
        public void onRoomState(JSONObject st) {
            mRoomState = st;
            if (mScreen == Screen.ROOM) {
                NetplayFlowPanels.buildRoom(NetplayOnlineFlowDialogFragment.this);
            } else if (mScreen == Screen.BROWSER) {
                NetplayFlowPanels.renderRooms(NetplayOnlineFlowDialogFragment.this,
                        new JSONArray().put(st));
            }
        }

        @Override
        public void onChat(JSONObject msg) {
            if (mScreen == Screen.ROOM && mChatList != null)
                NetplayFlowPanels.appendBubbleView(NetplayOnlineFlowDialogFragment.this, msg);
            else if (mScreen == Screen.DM && mDmList != null)
                NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this, msg);
        }

        @Override
        public void onChatHistory(JSONArray msgs) {
            if (mScreen == Screen.ROOM && mChatList != null) {
                mChatMsgs.clear();
                for (int i = 0; i < msgs.length(); i++) mChatMsgs.add(msgs.optJSONObject(i));
                mChatList.removeAllViews();
                for (JSONObject m : mChatMsgs)
                    NetplayFlowPanels.appendBubbleView(NetplayOnlineFlowDialogFragment.this, m);
                scrollChatToBottom();
            } else if (mScreen == Screen.DM && mDmList != null) {
                mDmHistory.put(mDmWith, new java.util.ArrayList<>());
                for (int i = 0; i < msgs.length(); i++)
                    mDmHistory.get(mDmWith).add(msgs.optJSONObject(i));
                mDmList.removeAllViews();
                for (JSONObject m : mDmHistory.get(mDmWith))
                    NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this, m);
                scrollDmToBottom();
            }
        }

        @Override
        public void onGameStart(String ip, int port, String role) {
            mSoundManager.playGameStart();
            mLaunching = true;
            NetplayAutoStart.Pending p;
            if ("host".equals(role)) {
                p = new NetplayAutoStart.Pending(true, "Host", null, roomPassword(), 8123, 0, null, 0, false);
            } else {
                p = new NetplayAutoStart.Pending(false, "Guest", ip, roomPassword(), port, 0, null, 0, false);
            }
            NetplayAutoStart.set(p);
            dismiss();
        }

        @Override
        public void onKicked() {
            mSoundManager.playUserKicked();
            mLaunching = false;
            mRoomState = null;
            showScreen(Screen.BROWSER);
            toast("از اتاق اخراج شدید");
        }

        @Override
        public void onRoomClosed() {
            mRoomState = null;
            showScreen(Screen.BROWSER);
            toast("اتاق بسته شد");
        }

        @Override
        public void onLeftRoom() {
            mRoomState = null;
            showScreen(Screen.BROWSER);
        }

        @Override
        public void onSecQuestion(String question) {
            mRecoverQuestion = question;
            if (mLoginMode == 2) showScreen(Screen.RECOVER);
        }

        // ------------------------------------------------------------ friends
        @Override
        public void onFriends(JSONObject data) {
            if (mScreen == Screen.FRIENDS && mFriendsList != null)
                NetplayFlowPanels.renderFriends(NetplayOnlineFlowDialogFragment.this, data);
            if (data.has("incoming")) {
                mIncomingCount = data.optInt("incoming", 0);
                updateGatewayBadge();
            }
        }

        @Override
        public void onFriendReq(String from, String display) {
            mSoundManager.playFriendRequest();
            mIncomingCount++;
            updateGatewayBadge();
            if (mScreen == Screen.FRIENDS && mFriendsList != null) {
                client().friendsList();
            }
            toast("درخواست دوستی از " + display);
        }

        @Override
        public void onFriendAdded(String username, String display) {
            mSoundManager.playFriendRequest();
            if (mScreen == Screen.FRIENDS && mFriendsList != null)
                client().friendsList();
        }

        @Override
        public void onDm(JSONObject msg) {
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
            mSoundManager.playUserJoined();
            NetplayFlowPanels.joinPrompt(NetplayOnlineFlowDialogFragment.this, inv);
        }

        @Override
        public void onJoinOk(JSONObject jo) {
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
        mCard = cardInner; // assign for panel builders

        // ===== TOP BAR =====
        mHeader = new LinearLayout(c);
        mHeader.setOrientation(LinearLayout.HORIZONTAL);
        mHeader.setGravity(Gravity.CENTER_VERTICAL);
        mHeader.setPadding(NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 8),
                NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 8));
        mHeader.setBackgroundColor(0x00000000);

        // LEFT: Exit button
        TextView exitBtn = NetplayUiKit.button(c, "✕", NetplayUiKit.BTN_GHOST, v -> dismiss());
        exitBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        LinearLayout.LayoutParams exitLp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 48), NetplayUiKit.dpI(c, 48));
        exitLp.gravity = Gravity.CENTER_VERTICAL;
        exitBtn.setLayoutParams(exitLp);
        exitBtn.setGravity(Gravity.CENTER);

        // CENTER: Title
        mTitleView = NetplayUiKit.label(c, "بازی مولتی‌پلیر", 18, NetplayUiKit.T.txt, "Bold");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.gravity = Gravity.CENTER_VERTICAL;
        mTitleView.setGravity(Gravity.CENTER);
        mTitleView.setLayoutParams(titleLp);

        // RIGHT: Add friend button
        TextView addFriendBtn = NetplayUiKit.button(c, "＋", NetplayUiKit.BTN_ACCENT, v -> goFriends(mScreen));
        addFriendBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        LinearLayout.LayoutParams afLp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 48), NetplayUiKit.dpI(c, 48));
        afLp.gravity = Gravity.CENTER_VERTICAL;
        addFriendBtn.setLayoutParams(afLp);
        addFriendBtn.setGravity(Gravity.CENTER);

        mHeader.addView(exitBtn);
        mHeader.addView(mTitleView);
        mHeader.addView(addFriendBtn);

        // Content area (fills remaining space)
        mContentArea = new LinearLayout(c);
        mContentArea.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        mContentArea.setLayoutParams(contentLp);

        // Card container assembly
        cardInner.addView(mHeader);
        cardInner.addView(mContentArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Loading overlay
        mLoadingOverlay = new FrameLayout(c);
        mLoadingOverlay.setBackgroundColor(0xCC000000);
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
        mDrawerOverlay.setBackgroundColor(0x88060B18);
        mDrawerOverlay.setVisibility(View.GONE);
        mDrawerOverlay.setOnClickListener(v -> closeDrawer());

        LinearLayout drawerBox = new LinearLayout(c);
        drawerBox.setOrientation(LinearLayout.VERTICAL);
        drawerBox.setBackground(NetplayUiKit.glassBg(c, 20));
        drawerBox.setPadding(NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 16),
                NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 16));
        drawerBox.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mDrawerContent = drawerBox;

        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(
                NetplayUiKit.dpI(c, 280), FrameLayout.LayoutParams.MATCH_PARENT);
        drawerLp.gravity = Gravity.START;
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

        NetplayUiKit.initDpScale(c);
        return mRoot;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        android.util.Log.i("NPOnline", "onViewCreated");
        super.onViewCreated(view, savedInstanceState);
        mSoundManager = SoundManager.get(requireContext());
        client().setListener(mListener);
        loadRememberMe();
        showScreen(Screen.GATEWAY);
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
    }

    @Override
    public void onDestroyView() {
        stopPollers();
        client().setListener(null);
        mSoundManager.release();
        super.onDestroyView();
    }

    @Override
    public void onCancel(@NonNull android.content.DialogInterface dialog) {
        if (mScreen == Screen.ROOM && !mLaunching)
            client().leaveRoom();
        super.onCancel(dialog);
    }

    // ------------------------------------------------------------------ nav & helpers

    NetplayOnlineClient client() {
        return NetplayOnlineClient.get(requireContext());
    }

    void showScreen(Screen s) {
        android.util.Log.i("NPOnline", "showScreen: " + s);
        if (!mNavStack.isEmpty() && mNavStack.peek() == s) return;

        if (!mNavStack.isEmpty() && mNavStack.size() >= 2) {
            Screen prev = mNavStack.get(mNavStack.size() - 2);
            if (prev == s) {
                mNavStack.pop(); // going back
            } else {
                mNavStack.push(s);
            }
        } else {
            mNavStack.push(s);
        }

        mScreen = s;
        stopPollers();
        if (s != Screen.ROOM) { mMembersBox = null; mReEnterBtn = null; mChatList = null; mChatScroll = null; }
        if (s != Screen.FRIENDS) mFriendsList = null;
        if (s != Screen.DM) { mDmList = null; mDmScroll = null; }

        if (mContentArea == null) return;
        mContentArea.removeAllViews();
        final Context c = requireContext();
        switch (s) {
            case GATEWAY: NetplayFlowPanels.buildGateway(this, c); break;
            case LOGIN:
                mStatusChip = null; mErrorLine = null;
                if (mLoginMode == 1) NetplayFlowPanels.buildRegister(this, c);
                else if (mLoginMode == 2) NetplayFlowPanels.buildRecover(this, c);
                else NetplayFlowPanels.buildLogin(this, c);
                break;
            case REGISTER: NetplayFlowPanels.buildRegister(this, c); break;
            case RECOVER: NetplayFlowPanels.buildRecover(this, c); break;
            case BROWSER: NetplayFlowPanels.buildBrowser(this, c); client().listRooms(currentSearch()); startBrowserRefresher(); break;
            case CREATE: NetplayFlowPanels.buildCreate(this, c); break;
            case ROOM: NetplayFlowPanels.buildRoom(this); break;
            case FRIENDS: NetplayFlowPanels.buildFriends(this, c); client().friendsList(); break;
            case DM: NetplayFlowPanels.buildDm(this, c); break;
            case THEME: NetplayFlowPanels.buildTheme(this, requireContext()); break;
        }
    }

    void goBack() {
        if (mNavStack.size() <= 1) { dismiss(); return; }
        mNavStack.pop(); Screen prev = mNavStack.peek(); showScreen(prev);
    }

    // --- Drawer ---
    private void openDrawer() {
        if (mDrawerOpen) return;
        mDrawerContent.removeAllViews();
        final Context c = requireContext();

        mDrawerContent.addView(NetplayUiKit.label(c, "منو", 18, NetplayUiKit.T.txt, "Bold"),
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView friendsBtn = NetplayUiKit.button(c, "👥  دوستان", NetplayUiKit.BTN_GHOST, v -> { closeDrawer(); goFriends(mScreen); });
        friendsBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fbp.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(friendsBtn, fbp);

        TextView themeBtn = NetplayUiKit.button(c, "🎨  تم رابط", NetplayUiKit.BTN_GHOST, v -> { closeDrawer(); showScreen(Screen.THEME); });
        themeBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tbp.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(themeBtn, tbp);

        TextView closeBtn = NetplayUiKit.button(c, "بستن", NetplayUiKit.BTN_GHOST, v -> closeDrawer());
        closeBtn.setGravity(Gravity.START);
        LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbp.setMargins(0, NetplayUiKit.dpI(c, 12), 0, 0);
        mDrawerContent.addView(closeBtn, cbp);

        mDrawerOverlay.setVisibility(View.VISIBLE);
        mDrawerContent.setTranslationX(-NetplayUiKit.dpI(c, 280));
        mDrawerContent.animate().translationX(0).setDuration(250).start();
        mDrawerOverlay.setVisibility(View.VISIBLE);
        mDrawerOverlay.animate().alpha(1f).setDuration(200).start();
        mDrawerOpen = true;
    }

    void closeDrawer() {
        if (!mDrawerOpen) return;
        mDrawerContent.animate().translationX(-NetplayUiKit.dpI(requireContext(), 280)).setDuration(200)
                .withEndAction(() -> mDrawerOverlay.setVisibility(View.GONE)).start();
        mDrawerOverlay.animate().alpha(0f).setDuration(150).start();
        mDrawerOpen = false;
    }

    // --- Loading ---
    void showLoading(boolean show) {
        if (mLoadingOverlay == null) return;
        if (show) {
            mLoadingOverlay.setVisibility(View.VISIBLE);
            if (mLoadingDots != null) mLoadingDots.start();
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
    void showMini(String title, String message, String hint, String positiveText,
                  Runnable onPositive, String negativeText, Runnable onNegative) {
        // Create a simple dialog-like view inside the fragment
        LinearLayout mini = new LinearLayout(requireContext());
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setBackground(NetplayUiKit.glassBg(requireContext(), 24));
        mini.setPadding(NetplayUiKit.dpI(requireContext(), 24), NetplayUiKit.dpI(requireContext(), 24),
                NetplayUiKit.dpI(requireContext(), 24), NetplayUiKit.dpI(requireContext(), 24));

        TextView titleView = NetplayUiKit.label(requireContext(), title, 18, NetplayUiKit.T.txt, "Bold");
        titleView.setGravity(Gravity.CENTER);
        mini.addView(titleView);

        TextView msgView = NetplayUiKit.label(requireContext(), message, 13, NetplayUiKit.T.txt2, "Regular");
        msgView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = NetplayUiKit.dpI(requireContext(), 8);
        mini.addView(msgView, msgLp);

        final EditText input = NetplayUiKit.input(requireContext(), hint != null ? hint : "", true);
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inLp.topMargin = NetplayUiKit.dpI(requireContext(), 16);
        mini.addView(input, inLp);

        LinearLayout btnRow = new LinearLayout(requireContext());
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = NetplayUiKit.dpI(requireContext(), 20);
        btnRow.setLayoutParams(btnRowLp);

        if (negativeText != null) {
            TextView negBtn = NetplayUiKit.button(requireContext(), negativeText, NetplayUiKit.BTN_GHOST, v -> {
                if (onNegative != null) onNegative.run();
                mMiniContent = null;
            });
            LinearLayout.LayoutParams negLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            negLp.setMarginEnd(NetplayUiKit.dpI(requireContext(), 8));
            btnRow.addView(negBtn, negLp);
        }

        TextView posBtn = NetplayUiKit.button(requireContext(), positiveText, NetplayUiKit.BTN_ACCENT, v -> {
            if (onPositive != null) onPositive.run();
            mMiniContent = null;
        });
        LinearLayout.LayoutParams posLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (negativeText == null) posLp.setMarginStart(0);
        btnRow.addView(posBtn, posLp);

        mini.addView(btnRow);

        mMiniContent = mini;
        mContentArea.removeAllViews();
        mContentArea.addView(mini, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    // --- Methods called from NetplayFlowPanels ---
    void enterPostAuth() {
        mAfterAuth++;
        mLoginMode = 0;
        mFriendsFrom = Screen.GATEWAY;
        showScreen(Screen.BROWSER);
    }

    void setStatusChip(boolean connected, String text) {
        if (mStatusChip != null) {
            mStatusChip.setText(text);
            mStatusChip.setTextColor(connected ? NetplayUiKit.T.green1 : NetplayUiKit.T.txt2);
        }
    }

    void toast(String msg) {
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
        return mRoomPassword;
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
            mChatScroll.post(() -> mChatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void scrollDmToBottom() {
        if (mDmScroll != null) {
            mDmScroll.post(() -> mDmScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void doFriendAdd(String username) {
        String u = username.trim();
        if (u.isEmpty()) {
            toast("یوزرنیم را وارد کن");
            return;
        }
        if (u.equals(client().savedUsername())) {
            toast("نمی‌توانی خودت را اضافه کنی");
            return;
        }
        client().friendAdd(u);
        mSoundManager.playButtonClick();
    }

    void updateGatewayBadge() {
        // Called when incoming friend requests change
        // Badge will update on next gateway render
    }

    LinearLayout getMiniContent() {
        return mMiniContent;
    }

    void setMiniContent(LinearLayout content) {
        mMiniContent = content;
    }
}