package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

/**
 * PS1App online multiplayer flow — the glass UI from design/online-ui-mockup.html:
 * gateway → login/register/recover → room browser → create room → room (chat,
 * roles, spectate). One full-screen fragment with swappable panels, styled
 * entirely through NetplayUiKit (12 themes, Vazirmatn, real blur on API 31+).
 */
public class NetplayOnlineFlowDialogFragment extends DialogFragment {

    enum Screen {GATEWAY, LOGIN, BROWSER, CREATE, ROOM, FRIENDS, DM}

    Screen mScreen = Screen.GATEWAY;
    FrameLayout mRoot;
    LinearLayout mCard;
    final Handler mUi = new Handler(Looper.getMainLooper());

    String mGame = "";
    JSONObject mRoomState;
    String mRoomPassword = "";
    String mSearchText = "";
    boolean mLaunching = false;
    int mLoginMode = 0; // 0=login 1=register 2=recover
    String mRecoverUser = "";
    String mRecoverQuestion = "";

    // friends / DM state
    Screen mFriendsFrom = Screen.GATEWAY; // where "بازگشت" in the friends panel goes
    int mAfterAuth = 0;                   // 1 = open friends right after login
    int mIncomingCount = 0;               // pending incoming friend requests
    int mLastBadgeShown = -1;             // last incoming count rendered on the gateway badge
    String mDmWith = "";                  // username of the open DM
    String mDmDisplay = "";
    final java.util.HashMap<String, java.util.ArrayList<JSONObject>> mDmHistory = new java.util.HashMap<>();

    // live views (rebuilt per screen)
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

    Runnable mBrowserRefresher;
    Runnable mLoginPoller;

    private final NetplayOnlineClient.Listener mListener = new NetplayOnlineClient.Listener() {
        @Override
        public void onAuthOk(String token, String username, String display) {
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
            toast("حسابت در دستگاه دیگری باز شد");
            mLoginMode = 0;
            showScreen(Screen.LOGIN);
        }

        @Override
        public void onError(String msg) {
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
            if (mScreen != Screen.ROOM) {
                showScreen(Screen.ROOM);
                if (mCard != null)
                    NetplayUiKit.animateIn(mCard);
            } else if (mMembersBox != null) {
                // partial refresh: keep chat + input focus intact
                NetplayFlowPanels.updateRoomMembers(NetplayOnlineFlowDialogFragment.this);
            } else if (mCard != null) {
                NetplayFlowPanels.buildRoom(NetplayOnlineFlowDialogFragment.this);
            }
        }

        @Override
        public void onChatHistory(JSONArray msgs) {
            mChatMsgs.clear();
            if (msgs != null) {
                for (int i = 0; i < msgs.length(); i++) {
                    JSONObject m = msgs.optJSONObject(i);
                    if (m != null)
                        mChatMsgs.add(m);
                }
            }
            if (mChatList != null) {
                mChatList.removeAllViews();
                for (JSONObject m : mChatMsgs)
                    NetplayFlowPanels.appendBubbleView(NetplayOnlineFlowDialogFragment.this, m);
                scrollChatDown();
            }
        }

        @Override
        public void onChat(JSONObject msg) {
            onChatMsg(msg);
        }

        @Override
        public void onGameStart(String ip, int port, String role) {
            launchFromGameStart(ip, port, role);
        }

        @Override
        public void onKicked() {
            toast("از اتاق بیرون انداختی شدی");
            goBrowser();
        }

        @Override
        public void onRoomClosed() {
            toast("میزبان اتاق را حذف کرد");
            goBrowser();
        }

        @Override
        public void onLeftRoom() {
            goBrowser();
        }

        @Override
        public void onSecQuestion(String question) {
            mRecoverQuestion = question;
            if (mScreen == Screen.LOGIN)
                showScreen(Screen.LOGIN);
        }

        @Override
        public void onFriends(JSONObject data) {
            JSONArray inc = data.optJSONArray("incoming");
            mIncomingCount = inc == null ? 0 : inc.length();
            if (mScreen == Screen.FRIENDS && mFriendsList != null)
                NetplayFlowPanels.renderFriends(NetplayOnlineFlowDialogFragment.this, data);
            else if (mScreen == Screen.GATEWAY && mIncomingCount != mLastBadgeShown)
                showScreen(Screen.GATEWAY); // refresh the pending-requests badge
        }

        @Override
        public void onFriendReq(String from, String display) {
            toast("درخواست دوستی از " + (display.isEmpty() ? from : display));
        }

        @Override
        public void onFriendAdded(String username, String display) {
            toast("حالا با " + (display.isEmpty() ? username : display) + " دوست هستید");
        }

        @Override
        public void onDm(JSONObject msg) {
            String fromUser = msg.optString("from_user", "");
            if (fromUser.isEmpty())
                return;
            java.util.ArrayList<JSONObject> hist = mDmHistory.get(fromUser);
            if (hist == null) {
                hist = new java.util.ArrayList<>();
                mDmHistory.put(fromUser, hist);
            }
            hist.add(msg);
            while (hist.size() > 100)
                hist.remove(0);
            if (mScreen == Screen.DM && mDmWith.equals(fromUser)) {
                NetplayFlowPanels.appendDmBubble(NetplayOnlineFlowDialogFragment.this, msg);
                scrollDmDown();
            } else {
                toast("💬 " + msg.optString("from", fromUser) + ": " + msg.optString("text", ""));
            }
        }

        @Override
        public void onRoomInvite(JSONObject inv) {
            if (mLaunching)
                return;
            String from = inv.optString("from_display", inv.optString("from", ""));
            // route through the normal join flow (password / spectator choice)
            JSONObject r = new JSONObject();
            try {
                r.put("code", inv.optString("code", ""));
                r.put("priv", inv.optBoolean("priv", false));
                r.put("started", inv.optBoolean("started", false));
                r.put("count", inv.optInt("count", 0));
                r.put("cap", inv.optInt("cap", 2));
                r.put("game", inv.optString("game", ""));
            } catch (Exception ignored) {
            }
            toast("📨 " + from + " به اتاقش دعوتت کرد");
            NetplayFlowPanels.joinPrompt(NetplayOnlineFlowDialogFragment.this, r);
        }

        @Override
        public void onJoinOk(JSONObject jo) {
            toast("اتاقِ " + jo.optString("friend", "دوستت") + " پیدا شد");
            NetplayFlowPanels.joinPrompt(NetplayOnlineFlowDialogFragment.this, jo);
        }
    };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NO_FRAME, R.style.EmulationActivityOverlay);
        Bundle a = getArguments();
        if (a != null)
            mGame = a.getString("game", "");
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        final Context c = requireContext();
        NetplayUiKit.reload(c);
        mRoot = new FrameLayout(c);
        mRoot.setBackground(NetplayUiKit.scrimBg(c));
        mRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // Full-screen card with hamburger menu
        LinearLayout cardContainer = new LinearLayout(c);
        cardContainer.setOrientation(LinearLayout.VERTICAL);
        cardContainer.setBackground(NetplayUiKit.glassBg(c, 24));
        cardContainer.setElevation(NetplayUiKit.dp(c, 14));

        // Top bar with hamburger menu
        LinearLayout topBar = new LinearLayout(c);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 8),
                NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 8));

        // Hamburger menu button
        TextView hamburgerBtn = NetplayUiKit.button(c, "☰", NetplayUiKit.BTN_GHOST, v -> showHamburgerMenu());
        hamburgerBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 44));
        hbLp.gravity = Gravity.CENTER_VERTICAL;
        topBar.addView(hamburgerBtn, hbLp);

        // Title
        TextView title = NetplayUiKit.label(c, "بازی مولتی‌پلیر", 18, NetplayUiKit.T.txt, "Bold");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.gravity = Gravity.CENTER_VERTICAL;
        title.setGravity(Gravity.CENTER);
        topBar.addView(title, titleLp);

        // Spacer for symmetry
        View spacer = new View(c);
        LinearLayout.LayoutParams spacerLp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 44));
        topBar.addView(spacer, spacerLp);

        NetplayUiKit.initDpScale(c);
        mCard = new LinearLayout(c);
        mCard.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mCard.setBackgroundResource(0); // transparent, container has glassBg

        // Full-screen dialog
        FrameLayout.LayoutParams containerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int margin = NetplayUiKit.dpI(c, 12);
        containerLp.setMargins(margin, margin, margin, margin);

        LinearLayout.LayoutParams containerInnerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        cardContainer.addView(topBar);
        cardContainer.addView(mCard, containerInnerLp);

        mRoot = new FrameLayout(c);
        mRoot.setBackground(NetplayUiKit.scrimBg(c));
        mRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mRoot.addView(cardContainer, containerLp);
        return mRoot;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        android.util.Log.i("NPOnline", "onViewCreated, mCard=" + mCard);
        super.onViewCreated(view, savedInstanceState);
        client().setListener(mListener);
        showScreen(Screen.GATEWAY);
        NetplayUiKit.animateIn(mCard);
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
        super.onDestroyView();
    }

    @Override
    public void onCancel(@NonNull android.content.DialogInterface dialog) {
        if (mScreen == Screen.ROOM && !mLaunching)
            client().leaveRoom();
        super.onCancel(dialog);
    }

    // ------------------------------------------------------------------ nav

    NetplayOnlineClient client() {
        return NetplayOnlineClient.get(requireContext());
    }

    // Navigation history for back button
    final java.util.Stack<Screen> mNavStack = new java.util.Stack<>();

    void showScreen(Screen s) {
        android.util.Log.i("NPOnline", "showScreen called: " + s + ", mCard=" + mCard);
        // Don't push to stack if same screen or going back
        if (!mNavStack.isEmpty() && mNavStack.peek() == s) {
            return;
        }
        if (!mNavStack.isEmpty() && mNavStack.size() >= 2) {
            Screen prev = mNavStack.get(mNavStack.size() - 2);
            if (prev == s) {
                // Going back - pop current
                mNavStack.pop();
            } else {
                mNavStack.push(s);
            }
        } else {
            mNavStack.push(s);
        }

        mScreen = s;
        stopPollers();
        if (s != Screen.ROOM) {
            mMembersBox = null;
            mReEnterBtn = null;
            mChatList = null;
            mChatScroll = null;
        }
        if (s != Screen.FRIENDS)
            mFriendsList = null;
        if (s != Screen.DM) {
            mDmList = null;
            mDmScroll = null;
        }
        if (mCard == null)
            return;
        mCard.removeAllViews();
        final Context c = requireContext();
        switch (s) {
            case GATEWAY:
                NetplayFlowPanels.buildGateway(this, c);
                break;
            case LOGIN:
                mStatusChip = null;
                mErrorLine = null;
                if (mLoginMode == 1)
                    NetplayFlowPanels.buildRegister(this, c);
                else if (mLoginMode == 2)
                    NetplayFlowPanels.buildRecover(this, c);
                else
                    NetplayFlowPanels.buildLogin(this, c);
                break;
            case BROWSER:
                NetplayFlowPanels.buildBrowser(this, c);
                client().listRooms(currentSearch());
                startBrowserRefresher();
                break;
            case CREATE:
                NetplayFlowPanels.buildCreate(this, c);
                break;
            case ROOM:
                NetplayFlowPanels.buildRoom(this);
                break;
            case FRIENDS:
                NetplayFlowPanels.buildFriends(this, c);
                client().friendsList();
                break;
            case DM:
                NetplayFlowPanels.buildDm(this, c);
                break;
        }
    }

    void goBack() {
        if (mNavStack.size() <= 1) {
            dismiss(); // at root, dismiss dialog
            return;
        }
        mNavStack.pop(); // remove current
        Screen prev = mNavStack.peek();
        showScreen(prev); // this will not push to stack again
    }

    /** Show hamburger menu with Friends and Theme options. */
    void showHamburgerMenu() {
        final Context c = requireContext();
        dismissMini();

        mMiniOverlay = new FrameLayout(c);
        mMiniOverlay.setBackgroundColor(0x88060B18);
        mMiniOverlay.setOnClickListener(v -> dismissMini());

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(NetplayUiKit.glassBg(c, 20));
        int pad = NetplayUiKit.dpI(c, 16);
        box.setPadding(pad, pad, pad, pad);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        box.addView(NetplayUiKit.label(c, "منو", 16, NetplayUiKit.T.txt, "Bold"),
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));

        // Friends option
        TextView friendsBtn = NetplayUiKit.button(c, "👥 دوستان", NetplayUiKit.BTN_GHOST, v -> {
            dismissMini();
            goFriends(mScreen);
        });
        box.addView(friendsBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f));

        // Theme option
        TextView themeBtn = NetplayUiKit.button(c, "🎨 تم رابط", NetplayUiKit.BTN_GHOST, v -> {
            dismissMini();
            showThemePanel();
        });
        box.addView(themeBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f));

        // Close option
        TextView closeBtn = NetplayUiKit.button(c, "بستن", NetplayUiKit.BTN_GHOST, v -> dismissMini());
        box.addView(closeBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f));

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                NetplayUiKit.dpI(c, 280), ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = Gravity.END | Gravity.TOP;
        bl.setMargins(0, NetplayUiKit.dpI(c, 56), NetplayUiKit.dpI(c, 12), 0);
        mMiniOverlay.addView(box, bl);
        mRoot.addView(mMiniOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        NetplayUiKit.animateIn(box);
    }

    /** Where "بازگشت" in the friends panel goes. */
    Screen friendsBackTarget() {
        if (mFriendsFrom == Screen.BROWSER)
            return Screen.BROWSER;
        if (mFriendsFrom == Screen.ROOM)
            return Screen.ROOM;
        return Screen.GATEWAY;
    }

    /** Open the friends screen; auth first if needed. */
    void goFriends(Screen from) {
        mFriendsFrom = from;
        if (client().isAuthed()) {
            showScreen(Screen.FRIENDS);
        } else {
            mAfterAuth = 1;
            mLoginMode = 0;
            mErrorLine = null;
            client().connect();
            showScreen(Screen.LOGIN);
        }
    }

    /** Open a private conversation with a friend. */
    void openDm(String username, String display) {
        mDmWith = username == null ? "" : username;
        mDmDisplay = display == null ? "" : display;
        dismissMini();
        showScreen(Screen.DM);
    }

    void enterPostAuth() {
        if (mAfterAuth == 1) {
            mAfterAuth = 0;
            showScreen(Screen.FRIENDS);
            client().friendsList();
            return;
        }
        final NetplayOnlineClient c = client();
        c.friendsList(); // warm the friends cache (gateway badge + later opens)
        JSONObject room = c.currentRoomState();
        if (room != null) {
            mRoomState = room;
            showScreen(Screen.ROOM);
        } else {
            showScreen(Screen.BROWSER);
        }
    }

    void goBrowser() {
        mRoomState = null;
        if (mScreen == Screen.ROOM || mScreen == Screen.CREATE || mScreen == Screen.LOGIN)
            showScreen(Screen.BROWSER);
        else
            client().listRooms(currentSearch());
    }

    String currentSearch() {
        return mSearchText;
    }

    void stopPollers() {
        if (mBrowserRefresher != null) {
            mUi.removeCallbacks(mBrowserRefresher);
            mBrowserRefresher = null;
        }
        if (mLoginPoller != null) {
            mUi.removeCallbacks(mLoginPoller);
            mLoginPoller = null;
        }
    }

    void startBrowserRefresher() {
        mBrowserRefresher = new Runnable() {
            @Override
            public void run() {
                if (mScreen == Screen.BROWSER) {
                    client().listRooms(currentSearch());
                    mUi.postDelayed(this, 8000);
                }
            }
        };
        mUi.postDelayed(mBrowserRefresher, 8000);
    }

    void setStatusChip(boolean ok, String text) {
        if (mStatusChip == null)
            return;
        mStatusChip.setText(text);
        mStatusChip.setTextColor(ok ? NetplayUiKit.T.green1 : NetplayUiKit.T.txt2);
    }

    void toast(String msg) {
        if (getContext() == null)
            return;
        Toast t = Toast.makeText(getContext(), msg, Toast.LENGTH_SHORT);
        TextView tv = new TextView(getContext());
        tv.setText(msg);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(NetplayUiKit.font(getContext(), "Medium"));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(getContext(), 16));
        g.setColor(0xE6141B2E);
        g.setStroke(NetplayUiKit.dpI(getContext(), 1), 0x33FFFFFF);
        tv.setBackground(g);
        tv.setPadding(NetplayUiKit.dpI(getContext(), 16), NetplayUiKit.dpI(getContext(), 10),
                NetplayUiKit.dpI(getContext(), 16), NetplayUiKit.dpI(getContext(), 10));
        t.setView(tv);
        t.setGravity(android.view.Gravity.CENTER, 0, NetplayUiKit.dpI(getContext(), 40));
        t.show();
    }

    // ------------------------------------------------------------------ room helpers

    boolean isMeHost() {
        return findMe() != null && findMe().optBoolean("host", false);
    }

    String myRole() {
        JSONObject me = findMe();
        return me == null ? "player" : me.optString("role", "player");
    }

    int playerCount() {
        int n = 0;
        JSONArray ms = members();
        for (int i = 0; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m != null && !"spectator".equals(m.optString("role")))
                n++;
        }
        return n;
    }

    int specCount() {
        JSONArray ms = members();
        return ms.length() - playerCount();
    }

    JSONArray members() {
        return mRoomState == null ? new JSONArray() : mRoomState.optJSONArray("members");
    }

    JSONObject findMe() {
        String un = client().savedUsername();
        JSONArray ms = members();
        for (int i = 0; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m != null && un.equals(m.optString("username")))
                return m;
        }
        return null;
    }

    String roomPassword() {
        return mRoomPassword == null ? "" : mRoomPassword;
    }

    // ------------------------------------------------------------------ actions

    void doJoinRoom(String code, String pass, boolean spectate) {
        mRoomPassword = pass == null ? "" : pass;
        client().setLastRoomPassword(mRoomPassword);
        client().joinRoom(code, mRoomPassword, spectate ? "spectator" : "player");
    }

    void doCreateRoom(boolean priv, String pass, String game) {
        mRoomPassword = pass == null ? "" : pass;
        client().setLastRoomPassword(mRoomPassword);
        client().createRoom(priv, mRoomPassword, 2, game);
    }

    void doStart() {
        client().startGame();
    }

    void doLeave() {
        client().leaveRoom();
    }

    void doKick(String username) {
        client().kick(username);
    }

    void doPromote(String username) {
        client().promote(username);
    }

    void doReady(boolean v) {
        client().setReady(v);
    }

    void doChat(String text) {
        client().chat(text);
    }

    void clearChat() {
        mChatMsgs.clear();
        if (mChatList != null)
            mChatList.removeAllViews();
    }

    /** Server chat message (or history) → persist + append view if visible. */
    void onChatMsg(JSONObject msg) {
        mChatMsgs.add(msg);
        while (mChatMsgs.size() > 60)
            mChatMsgs.remove(0);
        if (mChatList != null) {
            NetplayFlowPanels.appendBubbleView(this, msg);
            while (mChatList.getChildCount() > 60)
                mChatList.removeViewAt(0);
            scrollChatDown();
        }
    }

    void scrollChatDown() {
        if (mChatScroll != null)
            mChatScroll.post(() -> mChatScroll.fullScroll(View.FOCUS_DOWN));
    }

    void scrollDmDown() {
        if (mDmScroll != null)
            mDmScroll.post(() -> mDmScroll.fullScroll(View.FOCUS_DOWN));
    }

    /** Optimistically add my own DM bubble, then send. */
    void sendDm(String text) {
        if (mDmWith.isEmpty() || text.trim().isEmpty())
            return;
        String me = client().savedUsername();
        JSONObject m = new JSONObject();
        try {
            m.put("op", "dm");
            m.put("from", client().savedDisplay().isEmpty() ? me : client().savedDisplay());
            m.put("from_user", me);
            m.put("color", NetplayUiKit.colorIndexFor(me));
            m.put("text", text.trim());
            m.put("ts", System.currentTimeMillis() / 1000);
        } catch (Exception ignored) {
        }
        java.util.ArrayList<JSONObject> hist = mDmHistory.get(mDmWith);
        if (hist == null) {
            hist = new java.util.ArrayList<>();
            mDmHistory.put(mDmWith, hist);
        }
        hist.add(m);
        while (hist.size() > 100)
            hist.remove(0);
        if (mDmList != null) {
            NetplayFlowPanels.appendDmBubble(this, m);
            scrollDmDown();
        }
        client().dm(mDmWith, text.trim());
    }

    /** Vertical glass action sheet (friend actions etc.). */
    void showSheet(String title, java.util.List<View> rows) {
        dismissMini();
        final Context c = requireContext();
        mMiniOverlay = new FrameLayout(c);
        mMiniOverlay.setBackgroundColor(0x88060B18);
        mMiniOverlay.setOnClickListener(v -> dismissMini());

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(NetplayUiKit.glassBg(c, 20));
        box.setElevation(NetplayUiKit.dp(c, 16));
        int pad = NetplayUiKit.dpI(c, 16);
        box.setPadding(pad, pad, pad, pad);
        TextView t = NetplayUiKit.label(c, title, 15, NetplayUiKit.T.txt, "Bold");
        box.addView(t);

        int y = NetplayUiKit.dpI(c, 8);
        for (View b : rows) {
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.topMargin = y / 2;
            box.addView(b, bl);
        }
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = Gravity.CENTER;
        bl.setMargins(NetplayUiKit.dpI(c, 24), 0, NetplayUiKit.dpI(c, 24), 0);
        mMiniOverlay.addView(box, bl);
        mRoot.addView(mMiniOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        NetplayUiKit.animateIn(box);
    }

    // ------------------------------------------------------------------ friend actions

    void doFriendAdd(String username) {
        String u = username == null ? "" : username.trim().toLowerCase();
        if (u.isEmpty()) {
            toast("یوزرنیم را وارد کن");
            return;
        }
        client().friendAdd(u);
    }

    void doFriendAccept(String username) {
        client().friendAccept(username);
    }

    void doFriendDeny(String username) {
        client().friendDeny(username);
        client().friendsList();
    }

    void doFriendCancel(String username) {
        client().friendCancel(username);
        client().friendsList();
    }

    void doFriendRemove(String username) {
        client().friendRemove(username);
        client().friendsList();
    }

    void doFriendBlock(String username) {
        client().friendBlock(username);
        client().friendsList();
        toast("بلاک شد");
    }

    void doFriendUnblock(String username) {
        client().friendUnblock(username);
        client().friendsList();
    }

    // ------------------------------------------------------------------ launching

    void launchFromGameStart(String ip, int port, String role) {
        if (mLaunching || !isAdded())
            return;
        final boolean spect = "spectator".equals(role);
        final NetplayOnlineClient c = client();
        final String nick;
        String d = c.savedDisplay();
        if (d.isEmpty())
            d = c.savedUsername();
        nick = d;
        final boolean host = isMeHost();
        final NetplayAutoStart.Pending p;
        if (host)
            p = new NetplayAutoStart.Pending(true, nick, null, roomPassword(),
                    8123, 1, ip, port, false);
        else
            p = new NetplayAutoStart.Pending(false, nick, ip, roomPassword(),
                    port, 1, null, 0, spect);
        NetplayAutoStart.set(p);
        mLaunching = true;
        NetplayUiKit.animateOut(mCard, () -> {
            if (getActivity() instanceof GameLauncherActivity) {
                ((GameLauncherActivity) getActivity()).launchGameForNetplay();
                dismissAllowingStateLoss();
            } else {
                mLaunching = false;
                toast("برای شروع بازی به صفحه اصلی برگرد");
            }
        });
    }

    /** Re-entry button: relaunch using the last game_start the client saw. */
    void reEnterGame() {
        NetplayOnlineClient c = client();
        if (c.lastGameStartIp() == null)
            return;
        launchFromGameStart(c.lastGameStartIp(), c.lastGameStartPort(), c.lastGameStartRole());
    }

    // ------------------------------------------------------------------ mini dialogs

    FrameLayout mMiniOverlay;

    void dismissMini() {
        if (mMiniOverlay != null) {
            mRoot.removeView(mMiniOverlay);
            mMiniOverlay = null;
        }
    }

    /** Small glass action dialog over the current screen. */
    void showMini(String title, String message, EditText content,
                  String okLabel, Runnable onOk, String cancelLabel) {
        showMini(title, message, content, okLabel, onOk, cancelLabel, null);
    }

    /** Small glass action dialog with an optional cancel-side action too. */
    void showMini(String title, String message, EditText content,
                  String okLabel, Runnable onOk, String cancelLabel, Runnable onCancel) {
        dismissMini();
        final Context c = requireContext();
        mMiniOverlay = new FrameLayout(c);
        mMiniOverlay.setBackgroundColor(0x88060B18);
        mMiniOverlay.setOnClickListener(v -> dismissMini());

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(NetplayUiKit.glassBg(c, 20));
        box.setElevation(NetplayUiKit.dp(c, 16));
        int pad = NetplayUiKit.dpI(c, 18);
        box.setPadding(pad, pad, pad, pad);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = Gravity.CENTER;
        bl.setMargins(NetplayUiKit.dpI(c, 24), 0, NetplayUiKit.dpI(c, 24), 0);
        mMiniOverlay.addView(box, bl);

        TextView t = NetplayUiKit.label(c, title, 16, NetplayUiKit.T.txt, "Bold");
        box.addView(t);
        if (message != null && !message.isEmpty()) {
            TextView msg = NetplayUiKit.label(c, message, 12.5f, NetplayUiKit.T.txt2, "Regular");
            msg.setLineSpacing(NetplayUiKit.dp(c, 2), 1f);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ml.topMargin = NetplayUiKit.dpI(c, 6);
            box.addView(msg, ml);
        }
        if (content != null) {
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            il.topMargin = NetplayUiKit.dpI(c, 12);
            box.addView(content, il);
        }
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = NetplayUiKit.dpI(c, 16);
        box.addView(row, rl);
        if (cancelLabel != null) {
            TextView cb = NetplayUiKit.button(c, cancelLabel, NetplayUiKit.BTN_GHOST, v -> {
                dismissMini();
                if (onCancel != null)
                    onCancel.run();
            });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cl.setMarginStart(NetplayUiKit.dpI(c, 4));
            row.addView(cb, cl);
        }
        if (okLabel != null) {
            TextView ob = NetplayUiKit.button(c, okLabel, NetplayUiKit.BTN_ACCENT, v -> {
                dismissMini();
                if (onOk != null)
                    onOk.run();
            });
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (cancelLabel != null)
                ol.setMarginEnd(NetplayUiKit.dpI(c, 4));
            row.addView(ob, ol);
        }
        mRoot.addView(mMiniOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        NetplayUiKit.animateIn(box);
    }

    void showThemePanel() {
        final Context c = requireContext();
        dismissMini();
        mMiniOverlay = new FrameLayout(c);
        mMiniOverlay.setBackgroundColor(0x88060B18);
        mMiniOverlay.setOnClickListener(v -> dismissMini());

        LinearLayout box = NetplayFlowPanels.themePanel(this, c);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                NetplayUiKit.dpI(c, 316), ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = Gravity.CENTER;
        mMiniOverlay.addView(box, bl);
        mRoot.addView(mMiniOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        NetplayUiKit.animateIn(box);
    }

    void copyRoomCode(String code) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("room", code));
            toast("کد اتاق کپی شد: " + code);
        } catch (Throwable ignored) {
        }
    }
}
