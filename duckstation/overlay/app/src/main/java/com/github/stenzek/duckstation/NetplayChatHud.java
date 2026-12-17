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
    private final float mDens;

    public NetplayChatHud(Context c) {
        super(c);
        setClickable(false); // pass-through root
        mDens = c.getResources().getDisplayMetrics().density;

        // fixed column under the ping HUD: COD-style roster + chat button
        mButtonColumn = new LinearLayout(c);
        mButtonColumn.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams colLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        colLp.topMargin = Math.round(100 * mDens);
        colLp.leftMargin = Math.round(12 * mDens);
        addView(mButtonColumn, colLp);

        mRoster = new RosterView(c);
        mButtonColumn.addView(mRoster, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View chatBtn = makeIcon(c, "💬", this::openChatPanel);
        LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbp.topMargin = NetplayUiKit.dpI(c, 8);
        mButtonColumn.addView(chatBtn, cbp);

        // PS1App: touch-pad model picker - fixed icon at the top center
        View padBtn = makeIcon(c, "🎮", this::openPadPicker);
        FrameLayout.LayoutParams pbp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        pbp.topMargin = Math.round(8 * mDens);
        addView(padBtn, pbp);

        // fading message pills (right of the roster column)
        mToastBox = new LinearLayout(c);
        mToastBox.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams tbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        tbLp.topMargin = Math.round(100 * mDens);
        tbLp.leftMargin = Math.round(58 * mDens);
        addView(mToastBox, tbLp);

        // chat panel (glass - the game stays visible underneath)
        mChatPanel = makePanel(c);
        LinearLayout chatCard = makeCard(c);
        mChatPanel.addView(chatCard, cardParams(c));
        chatCard.addView(makeHead(c, "چت اتاق", () -> mChatPanel.setVisibility(View.GONE)),
                rowParams());
        // PS1App: quick messages + input live on TOP of the card so the
        // keyboard / screen bottom can never hide them
        addQuickRow(c, chatCard);
        chatCard.addView(makeInputRow(c), rowParams());
        mList = new LinearLayout(c);
        mList.setOrientation(LinearLayout.VERTICAL);
        mScroll = new ScrollView(c);
        mScroll.addView(mList);
        chatCard.addView(mScroll, fillParams());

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
            mRoster.setMembers(st.optJSONArray("members"));
            if (mMembersPanel.getVisibility() == View.VISIBLE)
                renderMembers();
        });
    }

    // ------------------------------------------------------------ internals

    private boolean amHost() {
        JSONArray members = mRoomState == null ? null : mRoomState.optJSONArray("members");
        String me = mClient == null ? "" : mClient.savedUsername();
        if (members == null) return false;
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m != null && me.equals(m.optString("username", "")))
                return m.optBoolean("host", false);
        }
        return false;
    }

    private void renderMembers() {
        Context c = getContext();
        mMembersList.removeAllViews();
        JSONArray members = mRoomState == null ? null : mRoomState.optJSONArray("members");
        JSONArray preqs = mRoomState == null ? null : mRoomState.optJSONArray("preqs");
        boolean host = amHost();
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

    private View makeIcon(Context c, String glyph, Runnable onClick) {
        TextView b = NetplayUiKit.button(c, glyph, NetplayUiKit.BTN_GHOST, v -> onClick.run());
        b.setTextSize(17);
        return b;
    }

    private void openChatPanel() {
        mClient = NetplayOnlineClient.get(getContext());
        mChatPanel.setVisibility(View.VISIBLE);
    }

    /** PS1App: pick one of the editable touch-pad models in-game. */
    private void openPadPicker() {
        final android.content.Context ctx = getContext();
        final int active = PadStyles.indexOf(PadStyles.getActiveId(ctx));
        androidx.appcompat.app.AlertDialog.Builder b =
                new androidx.appcompat.app.AlertDialog.Builder(ctx);
        b.setTitle(R.string.ps1_pad_pick_title);

        final LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = NetplayUiKit.dpI(ctx, 10);
        list.setPadding(pad, pad, pad, pad);
        for (int i = 0; i < PadStyles.NAMES.length; i++) {
            final int which = i;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = NetplayUiKit.button(ctx,
                    (i == active ? "✔ " : "") + PadStyles.NAMES[which],
                    i == active ? NetplayUiKit.BTN_GREEN : NetplayUiKit.BTN_GHOST,
                    v -> selectPad(ctx, which));
            row.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView edit = NetplayUiKit.button(ctx, "✏️", NetplayUiKit.BTN_GHOST,
                    v -> editPad(ctx, which));
            row.addView(edit, new LinearLayout.LayoutParams(
                    NetplayUiKit.dpI(ctx, 52), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0)
                rlp.topMargin = NetplayUiKit.dpI(ctx, 6);
            list.addView(row, rlp);
        }
        ScrollView sc = new ScrollView(ctx);
        sc.addView(list);
        b.setView(sc);
        b.setNegativeButton("بستن", null);
        b.show();
    }

    private void selectPad(android.content.Context ctx, int which) {
        // PS1App: switching the pad mid-netplay rebuilds the input layer and
        // desyncs the GGPO session (constant Desync spam + heavy lag)
        if (ctx instanceof EmulationActivity && ((EmulationActivity) ctx).isNetplaySession()) {
            android.widget.Toast.makeText(ctx,
                    "در بازی آنلاین نمی‌توان مدل دسته را عوض کرد؛ از صفحه اصلی برنامه تغییر بدهید",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        PadStyles.setActive(ctx, PadStyles.IDS[which]);
        android.widget.Toast.makeText(ctx,
                "مدل «" + PadStyles.NAMES[which] + "» فعال شد",
                android.widget.Toast.LENGTH_SHORT).show();
        if (ctx instanceof EmulationActivity)
            ((EmulationActivity) ctx).updateControllers();
    }

    /** Pencil: select the model and drop straight into layout editing. */
    private void editPad(android.content.Context ctx, int which) {
        selectPad(ctx, which);
        if (!(ctx instanceof EmulationActivity))
            return;
        EmulationActivity ea = (EmulationActivity) ctx;
        if (ea.mTouchscreenController == null)
            return;
        android.widget.Toast.makeText(ctx,
                "دکمه‌ها را بکشید؛ از دکمه ویرایش (بالای صفحه) می‌توانی اندازه، شفافیت و هم حذف/افزودن دکمه‌ها را تنظیم کنی"
                        + " و در پایان «خروج از ویرایشگر» را بزن",
                android.widget.Toast.LENGTH_LONG).show();
        AndroidHostInterface.getInstance().pauseEmulationThread(true);
        ea.mTouchscreenController.startLayoutEditing(
                TouchscreenControllerView.EditMode.POSITION);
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
        // top-anchored card at 62% screen height: the keyboard overlay in the
        // fullscreen game window covers only the bottom, so typing stays usable
        LayoutParams lp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.62f));
        lp.gravity = Gravity.TOP;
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
        SoundManager.get(getContext()).playButtonClick();
    }

    // ---------------------------------------------------------------- roster

    /** COD-Mobile-like presence widget: up to four stacked avatars with pings. */
    private class RosterView extends View {
        private JSONArray mMembers = new JSONArray();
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
            mMembers = arr == null ? new JSONArray() : arr;
            requestLayout();
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int rows = Math.min(4, Math.max(1, countPlayersFirst()));
            float row = 34 * mDens;
            setMeasuredDimension(Math.round(36 * mDens), Math.round(rows * row));
        }

        private int countPlayersFirst() {
            int n = mMembers.length();
            return n;
        }

        @Override
        protected void onDraw(Canvas cv) {
            ArrayList<JSONObject> shown = new ArrayList<>();
            int cap = Math.min(4, mMembers.length());
            for (int i = 0; i < mMembers.length() && shown.size() < cap; i++) {
                JSONObject m = mMembers.optJSONObject(i);
                if (m != null && !"spectator".equals(m.optString("role", "player")))
                    shown.add(m);
            }
            for (int i = 0; i < mMembers.length() && shown.size() < cap; i++) {
                JSONObject m = mMembers.optJSONObject(i);
                if (m != null && "spectator".equals(m.optString("role", "player")))
                    shown.add(m);
            }

            float cx = 18 * mDens;
            for (int i = 0; i < shown.size(); i++) {
                JSONObject m = shown.get(i);
                String un = m.optString("username", "");
                String disp = m.optString("display", un);
                boolean offline = m.optBoolean("offline", false);
                int color = "system".equals(un) ? SYSTEM_COLOR : NetplayUiKit.colorFor(un);

                float cy = 18 * mDens + i * 34 * mDens;
                mFill.setStyle(Paint.Style.FILL);
                mFill.setColor(offline ? 0xFF3A4152 : NetplayUiKit.shade(color, 0.72f));
                cv.drawCircle(cx, cy, 15 * mDens, mFill);
                mStroke.setStyle(Paint.Style.STROKE);
                mStroke.setStrokeWidth(1.6f * mDens);
                mStroke.setColor(color);
                cv.drawCircle(cx, cy, 15 * mDens, mStroke);

                mText.setTextSize(12 * mDens);
                cv.drawText(disp.isEmpty() ? "؟" : disp.substring(0, 1), cx, cy + 4.2f * mDens, mText);

                // the small ping dot: green when present, red when offline
                mDot.setColor(offline ? 0xFFF87171 : 0xFF34D399);
                cv.drawCircle(cx + 12 * mDens, cy + 12 * mDens, 4.5f * mDens, mDot);
            }

            if (mMembers.length() > 4) {
                mText.setTextSize(11 * mDens);
                mText.setColor(0xFF9AA3B5);
                cv.drawText("+" + (mMembers.length() - 4), 18 * mDens,
                        18 * mDens + 4 * 34 * mDens, mText);
            }
        }
    }
}
