package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * PS1App in-game room chat & presence (online netplay):
 *  - an always-visible 👤 button under the ping HUD lists who is present
 *    (players, spectators, offline members) live from room_state,
 *  - tapping the ping HUD slides a 💬 button out from under the person icon;
 *    it opens the glass chat: quick messages, free typing, whole history,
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
    private final View mChatButton;
    private final LinearLayout mToastBox;
    private final LinearLayout mList;
    private final ScrollView mScroll;
    private final LinearLayout mMembersList;
    private final ScrollView mMembersScroll;
    private final FrameLayout mChatPanel;
    private final FrameLayout mMembersPanel;
    private EditText mInput;
    private final Handler mUi = new Handler(Looper.getMainLooper());
    private NetplayOnlineClient mClient;
    private JSONObject mRoomState;

    public NetplayChatHud(Context c) {
        super(c);
        setClickable(false); // pass-through root

        // buttons under the ping HUD: 👤 (presence) always, 💬 (chat) on demand
        mButtonColumn = new LinearLayout(c);
        mButtonColumn.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        float d = c.getResources().getDisplayMetrics().density;
        colLp.topMargin = Math.round(100 * d);
        colLp.leftMargin = Math.round(12 * d);
        addView(mButtonColumn, colLp);

        View peopleBtn = makeIcon(c, "👤", this::openMembersPanel);
        mButtonColumn.addView(peopleBtn, colParams(c));

        mChatButton = makeIcon(c, "💬", this::openChatPanel);
        mChatButton.setVisibility(View.GONE);
        mButtonColumn.addView(mChatButton, colParams(c));

        // fading message pills
        mToastBox = new LinearLayout(c);
        mToastBox.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams tbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        tbLp.topMargin = Math.round(100 * d);
        tbLp.leftMargin = Math.round(70 * d);
        addView(mToastBox, tbLp);

        // chat panel (glass - the game stays visible underneath)
        mChatPanel = makePanel(c);
        LinearLayout chatCard = makeCard(c);
        mChatPanel.addView(chatCard, cardParams(c));
        LinearLayout head = makeHead(c, "چت اتاق", () -> mChatPanel.setVisibility(View.GONE));
        chatCard.addView(head, rowParams());
        mList = new LinearLayout(c);
        mList.setOrientation(LinearLayout.VERTICAL);
        mScroll = new ScrollView(c);
        mScroll.addView(mList);
        chatCard.addView(mScroll, fillParams());
        addQuickRow(c, chatCard);
        chatCard.addView(makeInputRow(c), rowParams());

        // presence panel
        mMembersPanel = makePanel(c);
        LinearLayout peopleCard = makeCard(c);
        mMembersPanel.addView(peopleCard, cardParams(c));
        peopleCard.addView(makeHead(c, "حاضرین اتاق", () -> mMembersPanel.setVisibility(View.GONE)),
                rowParams());
        mMembersList = new LinearLayout(c);
        mMembersList.setOrientation(LinearLayout.VERTICAL);
        mMembersScroll = new ScrollView(c);
        mMembersScroll.addView(mMembersList);
        peopleCard.addView(mMembersScroll, fillParams());
    }

    /** Called when the (already expanded) ping HUD is tapped again: slide 💬 out. */
    public void showChatButton() {
        if (mChatButton.getVisibility() == View.VISIBLE)
            return;
        mChatButton.setVisibility(View.VISIBLE);
        AlphaAnimation a = new AlphaAnimation(0f, 1f);
        a.setDuration(220);
        mChatButton.startAnimation(a);
    }

    private View makeIcon(Context c, String glyph, Runnable onClick) {
        TextView b = NetplayUiKit.button(c, glyph, NetplayUiKit.BTN_GHOST, v -> onClick.run());
        b.setTextSize(17);
        return b;
    }

    private static LinearLayout.LayoutParams colParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = NetplayUiKit.dpI(c, 6);
        return lp;
    }

    private void openChatPanel() {
        mClient = NetplayOnlineClient.get(getContext());
        mChatPanel.setVisibility(View.VISIBLE);
    }

    private void openMembersPanel() {
        mMembersPanel.setVisibility(View.VISIBLE);
        renderMembers();
    }

    // ------------------------------------------------------------ ChatHook

    @Override
    public void onChat(final JSONObject m) {
        post(() -> {
            addBubble(mList, mScroll, m);
            addToast(m);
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
            mRoomState = st;
            if (mMembersPanel.getVisibility() == View.VISIBLE)
                renderMembers();
        });
    }

    // ------------------------------------------------------------ internals

    private void renderMembers() {
        Context c = getContext();
        mMembersList.removeAllViews();
        JSONArray members = mRoomState == null ? null : mRoomState.optJSONArray("members");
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
            boolean host = m.optBoolean("host", false);
            boolean offline = m.optBoolean("offline", false);
            boolean spect = "spectator".equals(m.optString("role", "player"));
            int color = "system".equals(un) ? SYSTEM_COLOR : NetplayUiKit.colorFor(un);

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pad = NetplayUiKit.dpI(c, 10);
            row.setPadding(pad, NetplayUiKit.dpI(c, 6), pad, NetplayUiKit.dpI(c, 6));
            row.setBackground(NetplayUiKit.glassBg(c, 14));

            LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1),
                    color, NetplayUiKit.shade(color, 0.72f));
            row.addView(av, new LinearLayout.LayoutParams(
                    NetplayUiKit.dpI(c, 28), NetplayUiKit.dpI(c, 28)));

            TextView name = NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 13,
                    offline ? NetplayUiKit.T.txt3 : NetplayUiKit.T.txt, "Bold");
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nl.setMarginStart(NetplayUiKit.dpI(c, 8));
            row.addView(name, nl);

            String mark = offline ? "قطع" : host ? "👑" : spect ? "تماشاگر" : "بازیکن";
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
        int mp = NetplayUiKit.dpI(c, 10);
        b.setPadding(mp, mp, mp, mp);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 14));
        g.setColor(NetplayUiKit.T.glass);
        g.setStroke(NetplayUiKit.dpI(c, 1), system ? 0x00000000 : NetplayUiKit.T.strokeSoft);
        b.setBackground(g);

        TextView name = NetplayUiKit.label(c, disp, 10.5f, color, "Bold");
        b.addView(name);
        TextView txt = NetplayUiKit.label(c, text, 13, system ? NetplayUiKit.T.txt2 : NetplayUiKit.T.txt, "Regular");
        txt.setPadding(0, NetplayUiKit.dpI(c, 2), 0, 0);
        b.addView(txt);

        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = NetplayUiKit.dpI(c, 6);
        list.addView(b, bl);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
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
        pill.setClickable(true);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.topMargin = NetplayUiKit.dpI(c, 6);
        mToastBox.addView(pill, pl);

        mUi.postDelayed(() ->
                pill.animate().alpha(0f).setDuration(500).withEndAction(() ->
                        mToastBox.removeView(pill)).start(), TOAST_MS);
    }

    // ------------------------------------------------------------ view builders

    private FrameLayout makePanel(Context c) {
        FrameLayout p = new FrameLayout(c);
        // translucent scrim: the running game stays visible underneath
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(120, 4, 6, 14));
        p.setBackground(g);
        p.setVisibility(View.GONE);
        p.setClickable(true);
        addView(p, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return p;
    }

    private LinearLayout makeCard(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 22));
        card.setElevation(NetplayUiKit.dp(c, 14));
        int pad = NetplayUiKit.dpI(c, 14);
        card.setPadding(pad, pad, pad, pad);
        return card;
    }

    private static LayoutParams cardParams(Context c) {
        LayoutParams lp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int m = NetplayUiKit.dpI(c, 14);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private LinearLayout makeHead(Context c, String title, Runnable onClose) {
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = NetplayUiKit.label(c, title, 16, NetplayUiKit.T.txt, "Bold");
        head.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(NetplayUiKit.button(c, "✕", NetplayUiKit.BTN_GHOST, v -> onClose.run()),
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
            quickRow.addView(b, bl);
        }
        quick.addView(quickRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams qlp = rowParams();
        qlp.topMargin = NetplayUiKit.dpI(c, 10);
        card.addView(quick, qlp);
    }

    private LinearLayout makeInputRow(Context c) {
        LinearLayout inputRow = new LinearLayout(c);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        mInput = NetplayUiKit.input(c, "پیام…", false);
        mInput.setMaxLines(2);
        inputRow.addView(mInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "➤", NetplayUiKit.BTN_ACCENT, v -> {
            String t = mInput.getText().toString().trim();
            if (!t.isEmpty()) {
                sendChat(t);
                mInput.setText("");
            }
        });
        inputRow.addView(send, new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams ilp = rowParams();
        ilp.topMargin = NetplayUiKit.dpI(c, 8);
        return inputRow;
    }

    private void sendChat(String text) {
        if (mClient == null)
            mClient = NetplayOnlineClient.get(getContext());
        mClient.chat(text);
    }
}
