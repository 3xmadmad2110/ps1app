package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.Color;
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

/**
 * PS1App in-game room chat (online netplay):
 *  - incoming room messages appear as small pills that fade out after a few seconds,
 *  - tapping the green ping icon opens the full chat: quick messages, free typing
 *    and the whole chat history of all users stacked in one column.
 *
 * Transport reuses the persistent lobby connection (NetplayOnlineClient.ChatHook),
 * so it works while emulation is running with the netplay dialog dismissed.
 */
public class NetplayChatHud extends FrameLayout implements NetplayOnlineClient.ChatHook {

    private static final String[] QUICK_MESSAGES = {
            "سلام!", "خوبی؟", "ادامه بده", "مکث کن!", "عالی بود!",
            "دفعه بعد بُردم", "آماده‌ای؟", "برو بریم!"
    };

    private static final long TOAST_MS = 4000;

    private final LinearLayout mToastBox;
    private final LinearLayout mList;
    private final ScrollView mScroll;
    private final FrameLayout mPanel;
    private final EditText mInput;
    private final Handler mUi = new Handler(Looper.getMainLooper());
    private NetplayOnlineClient mClient;

    public NetplayChatHud(Context c) {
        super(c);
        // pass-through root: touches that hit no child fall through to the game
        setClickable(false);

        // fading message pills (top-left, under the status HUD)
        mToastBox = new LinearLayout(c);
        mToastBox.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams tbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        float d = c.getResources().getDisplayMetrics().density;
        tbLp.topMargin = Math.round(96 * d);
        tbLp.leftMargin = Math.round(12 * d);
        addView(mToastBox, tbLp);

        // full chat panel (hidden until the ping icon is tapped)
        mPanel = new FrameLayout(c);
        mPanel.setBackground(dimBg(c));
        mPanel.setVisibility(View.GONE);
        mPanel.setClickable(true); // swallow touches while open
        addView(mPanel, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(NetplayUiKit.opaqueBg(c, 22));
        card.setElevation(d * 14);
        int pad = Math.round(14 * d);
        card.setPadding(pad, pad, pad, pad);
        LayoutParams cardLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        cardLp.setMargins(Math.round(16 * d), Math.round(60 * d), Math.round(16 * d), Math.round(60 * d));
        mPanel.addView(card, cardLp);

        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(c);
        title.setText("چت اتاق");
        title.setTextColor(NetplayUiKit.T.txt);
        title.setTextSize(16);
        title.setTypeface(NetplayUiKit.font(c, "Bold"));
        head.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = NetplayUiKit.button(c, "✕", NetplayUiKit.BTN_GHOST, v -> closePanel());
        head.addView(close, new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 40)));
        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mList = new LinearLayout(c);
        mList.setOrientation(LinearLayout.VERTICAL);
        mScroll = new ScrollView(c);
        mScroll.addView(mList);
        card.addView(mScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // quick messages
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
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = NetplayUiKit.dpI(c, 10);
        card.addView(quick, qlp);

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
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = NetplayUiKit.dpI(c, 8);
        card.addView(inputRow, ilp);
    }

    /** Called by EmulationActivity when the ping icon is tapped a second time. */
    public void togglePanel() {
        if (mPanel.getVisibility() == View.VISIBLE) {
            closePanel();
        } else {
            mClient = NetplayOnlineClient.get(getContext());
            mPanel.setVisibility(View.VISIBLE);
        }
    }

    public void closePanel() {
        mPanel.setVisibility(View.GONE);
    }

    private void sendChat(String text) {
        if (mClient == null)
            mClient = NetplayOnlineClient.get(getContext());
        mClient.chat(text);
    }

    // ------------------------------------------------------------ ChatHook

    @Override
    public void onChat(final JSONObject m) {
        // arrives on the lobby reader thread
        post(() -> {
            addBubble(m);
            addToast(m);
        });
    }

    @Override
    public void onHistory(final JSONArray msgs) {
        post(() -> {
            mList.removeAllViews();
            for (int i = 0; i < msgs.length(); i++) {
                JSONObject m = msgs.optJSONObject(i);
                if (m != null) addBubble(m);
            }
            mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    // ------------------------------------------------------------ internals

    private void addBubble(JSONObject m) {
        Context c = getContext();
        String from = m.optString("from_user", m.optString("from", ""));
        String disp = m.optString("from", from);
        String text = m.optString("text", "");
        int color = NetplayUiKit.colorFor(from);

        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        int mp = NetplayUiKit.dpI(c, 10);
        b.setPadding(mp, mp, mp, mp);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 14));
        g.setColor(NetplayUiKit.T.glass);
        g.setStroke(NetplayUiKit.dpI(c, 1), NetplayUiKit.T.strokeSoft);
        b.setBackground(g);

        TextView name = NetplayUiKit.label(c, disp, 10.5f, color, "Bold");
        b.addView(name);
        TextView txt = NetplayUiKit.label(c, text, 13, NetplayUiKit.T.txt, "Regular");
        txt.setPadding(0, NetplayUiKit.dpI(c, 2), 0, 0);
        b.addView(txt);

        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = NetplayUiKit.dpI(c, 6);
        mList.addView(b, bl);
        mScroll.post(() -> mScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void addToast(JSONObject m) {
        if (mPanel.getVisibility() == View.VISIBLE)
            return; // the full list is open; no fading pills needed
        Context c = getContext();
        String disp = m.optString("from", "");
        String text = disp + ": " + m.optString("text", "");
        int color = NetplayUiKit.colorFor(m.optString("from_user", disp));

        TextView pill = new TextView(c);
        pill.setText(text);
        pill.setTextColor(Color.WHITE);
        pill.setTextSize(12);
        pill.setTypeface(NetplayUiKit.font(c, "Medium"));
        pill.getPaint().setFakeBoldText(true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 20));
        g.setColor(Color.argb(190, 8, 12, 24));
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

        mUi.postDelayed(() -> {
            // fade out, then remove
            pill.animate().alpha(0f).setDuration(500).withEndAction(() ->
                    mToastBox.removeView(pill)).start();
        }, TOAST_MS);
    }

    private static GradientDrawable dimBg(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(200, 4, 6, 14));
        return g;
    }
}
