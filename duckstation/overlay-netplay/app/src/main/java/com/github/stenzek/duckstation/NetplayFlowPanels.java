package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Panel builders for NetplayOnlineFlowDialogFragment — pure view construction
 * in the glass design language (NetplayUiKit). Package-private on purpose:
 * they reach into the fragment's live state.
 */
final class NetplayFlowPanels {

    private NetplayFlowPanels() {
    }

    // ------------------------------------------------------------------ shared

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private static LinearLayout.LayoutParams marginTop(Context c, int dp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        l.topMargin = NetplayUiKit.dpI(c, dp);
        return l;
    }

    private static void margin(LinearLayout.LayoutParams p, int t, int s, int e, int b) {
        p.setMargins(s, t, e, b);
    }

    /** Header with back button (icon only, top right) and title. */
    static View header(NetplayOnlineFlowDialogFragment f, Context c, String title,
                       NetplayOnlineFlowDialogFragment.Screen target) {
        LinearLayout r = row(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(NetplayUiKit.dpI(c, 8), NetplayUiKit.dpI(c, 8), NetplayUiKit.dpI(c, 8), NetplayUiKit.dpI(c, 8));

        // Left spacer for back button position
        View leftSpacer = new View(f.requireContext());
        LinearLayout.LayoutParams lsp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(f.requireContext(), 48), LinearLayout.LayoutParams.MATCH_PARENT);
        r.addView(leftSpacer, lsp);

        // Title centered
        TextView t = NetplayUiKit.label(c, title, 17, NetplayUiKit.T.txt, "Bold");
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tl.gravity = Gravity.CENTER_VERTICAL;
        r.addView(t, tl);

        // Right: back button (icon only)
        TextView backBtn = NetplayUiKit.button(c, "←", NetplayUiKit.BTN_GHOST, v -> f.goBack());
        backBtn.setTextSize(22);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(f.requireContext(), 48), LinearLayout.LayoutParams.MATCH_PARENT);
        backBtn.setGravity(Gravity.CENTER);
        r.addView(backBtn, new LinearLayout.LayoutParams(
                NetplayUiKit.dpI(f.requireContext(), 48), LinearLayout.LayoutParams.MATCH_PARENT));

        return r;
    }

    private static int shade(int color, float k) {
        int r = Math.round(Color.red(color) * k);
        int g = Math.round(Color.green(color) * k);
        int b = Math.round(Color.blue(color) * k);
        return Color.argb(255, r, g, b);
    }

    private static int pingDotColor(int ms) {
        if (ms < 0) return NetplayUiKit.T.txt3;
        if (ms < 80) return NetplayUiKit.T.green1;
        if (ms < 150) return 0xFFFBBF24;
        return NetplayUiKit.T.red;
    }

    /** Server sends palette INDEX ints (0-9) as "color"; accept hex strings too. */
    static int wireColor(JSONObject m, String key) {
        int idx = m.optInt(key, -1);
        if (idx >= 0) {
            int[] pal = NetplayUiKit.PLAYER_COLORS;
            return pal[idx % pal.length];
        }
        try {
            return Color.parseColor(m.optString(key, "#4FC3F7"));
        } catch (Exception e) {
            return 0xFF4FC3F7;
        }
    }

    // ------------------------------------------------------------------ gateway

    static void buildGateway(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);

        TextView title = NetplayUiKit.label(c, "بازی مولتی‌پلیر", 22, NetplayUiKit.T.txt, "Bold");
        title.setGravity(Gravity.CENTER);
        p.addView(title, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView sub = NetplayUiKit.label(c, f.mGame.isEmpty() ? "با دوستانت بازی کن" : f.mGame + " — با دوستانت بازی کن",
                13, NetplayUiKit.T.txt2, "Regular");
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = NetplayUiKit.dpI(c, 4);
        p.addView(sub, sl);

        // Only two options: Online multiplayer and LAN/Hotspot
        p.addView(gwCard(f, c, "🌐", "بازی چند نفره آنلاین", "اتاق‌های سرور، چت، تماشاگر", true),
                marginTop(c, 24));
        p.addView(gwCard(f, c, "📶", "بازی آنلاین با هاست‌اسپت", "هات‌اسپات یا وای‌فای، بدون سرور", false),
                marginTop(c, 12));

        f.mCard.addView(p);
    }

    /** Slim gateway card for the friends screen (own join logic). */
    private static LinearLayout friendsCard(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(NetplayUiKit.ripple(c, NetplayUiKit.glassBg(c, 18)));
        int pad = NetplayUiKit.dpI(c, 16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout l = row(c);
        l.addView(NetplayUiKit.label(c, "👥", 20, NetplayUiKit.T.txt, "Regular"));
        LinearLayout col = column(c);
        LinearLayout.LayoutParams cl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, "دوستان", 15, NetplayUiKit.T.acc1, "Bold"));
        col.addView(NetplayUiKit.label(c, "لیست دوستان، پیام خصوصی، دعوت به بازی", 12, NetplayUiKit.T.txt2, "Regular"));
        l.addView(col, cl);
        if (f.mIncomingCount > 0) {
            LinearLayout badge = NetplayUiKit.chip(c, "🔔 " + f.mIncomingCount + " درخواست", NetplayUiKit.T.acc1);
            LinearLayout.LayoutParams bl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            bl.gravity = Gravity.CENTER_VERTICAL;
            bl.setMarginStart(NetplayUiKit.dpI(c, 8));
            l.addView(badge, bl);
        }
        f.mLastBadgeShown = f.mIncomingCount;
        card.addView(l);
        card.setOnClickListener(v -> f.goFriends(NetplayOnlineFlowDialogFragment.Screen.GATEWAY));
        return card;
    }

    private static LinearLayout.LayoutParams marginTop(Context c, int dp) {
        LinearLayout.LayoutParams l = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = NetplayUiKit.dpI(c, dp);
        return l;
    }

    private static LinearLayout gwCard(NetplayOnlineFlowDialogFragment f, Context c, String emoji,
                                       String title, String desc, boolean online) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = NetplayUiKit.glassBg(c, 20);
        if (online)
            g.setStroke(NetplayUiKit.dpI(c, 2), NetplayUiKit.T.acc1);
        card.setBackground(g);
        card.setForeground(NetplayUiKit.ripple(c, g));
        int pad = NetplayUiKit.dpI(c, 18);
        card.setPadding(pad, pad, pad, pad);
        card.setOnClickListener(v -> {
            if (online) {
                f.client().connect();
                f.showScreen(NetplayOnlineFlowDialogFragment.Screen.LOGIN);
            } else {
                new NetplayLobbyDialogFragment().show(f.getParentFragmentManager(), "NetplayLobby");
            }
        });

        TextView e = NetplayUiKit.label(c, emoji, 28, NetplayUiKit.T.txt, "Regular");
        card.addView(e);
        TextView t = NetplayUiKit.label(c, title, 16, NetplayUiKit.T.acc1, "Bold");
        LinearLayout.LayoutParams tl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = NetplayUiKit.dpI(c, 6);
        card.addView(t, tl);
        TextView d = NetplayUiKit.label(c, desc, 12, NetplayUiKit.T.txt2, "Regular");
        LinearLayout.LayoutParams dl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = NetplayUiKit.dpI(c, 4);
        card.addView(d, dl);
        return card;
    }

    // ------------------------------------------------------------------ login

    static void buildLogin(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "ورود به بازی آنلاین", NetplayOnlineFlowDialogFragment.Screen.GATEWAY));

        // connection status pill
        LinearLayout pill = new LinearLayout(c);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(NetplayUiKit.pillBg(c));
        int pp = NetplayUiKit.dpI(c, 12);
        pill.setPadding(pp, NetplayUiKit.dpI(c, 6), pp, NetplayUiKit.dpI(c, 6));
        View dot = NetplayUiKit.dot(c, f.client().isAuthed() ? NetplayUiKit.T.green1 : 0xFFFBBF24, 8);
        pill.addView(dot);
        ((LinearLayout.LayoutParams) dot.getLayoutParams()).setMarginEnd(NetplayUiKit.dpI(c, 8));
        TextView chip = NetplayUiKit.label(c, f.client().isAuthed() ? "متصل" : "در حال اتصال…",
                12, NetplayUiKit.T.txt2, "Medium");
        f.mStatusChip = chip;
        pill.addView(chip);
        LinearLayout.LayoutParams pl = marginTop(c, 16);
        p.addView(pill, pl);

        final EditText user = NetplayUiKit.input(c, "یوزرنیم", false);
        user.setText(f.client().savedUsername());
        p.addView(user, marginTop(c, 16));
        final EditText pass = NetplayUiKit.input(c, "رمز", true);
        p.addView(pass, marginTop(c, 10));

        // Remember password checkbox
        LinearLayout rememberRow = row(c);
        rememberRow.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.CheckBox rememberCb = new android.widget.CheckBox(c);
        rememberCb.setText("یادآوری رمز");
        rememberCb.setTextSize(13);
        rememberCb.setTextColor(NetplayUiKit.T.txt);
        rememberCb.setChecked(f.isRememberPassword());
        rememberCb.setOnCheckedChangeListener((btn, checked) -> f.saveRememberMe(checked));
        rememberRow.addView(rememberCb);
        p.addView(rememberRow, marginTop(c, 12));

        TextView err = NetplayUiKit.label(c, "", 12, NetplayUiKit.T.red, "Medium");
        err.setVisibility(View.GONE);
        f.mErrorLine = err;
        p.addView(err, marginTop(c, 8));

        TextView login = NetplayUiKit.button(c, "ورود", NetplayUiKit.BTN_ACCENT, v -> {
            String u = user.getText().toString().trim();
            String pw = pass.getText().toString();
            if (u.isEmpty() || pw.isEmpty()) {
                f.toast("یوزرنیم و رمز را وارد کن");
                return;
            }
            f.mSoundManager.playButtonClick();
            chip.setText("در حال ورود…");
            f.client().connect();
            f.client().login(u, pw);
            f.showLoading(true);
        });
        p.addView(login, marginTop(c, 20));

        LinearLayout r = row(c);
        TextView reg = NetplayUiKit.button(c, "حساب نداری؟ ساخت حساب", NetplayUiKit.BTN_GHOST, v -> {
            f.mLoginMode = 1;
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.REGISTER);
        });
        r.addView(reg, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        p.addView(r, marginTop(c, 10));

        TextView rec = NetplayUiKit.label(c, "رمزت را فراموش کردی؟", 12, NetplayUiKit.T.acc1, "Medium");
        rec.setGravity(Gravity.CENTER);
        rec.setOnClickListener(v -> {
            f.mLoginMode = 2;
            f.mRecoverQuestion = "";
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.RECOVER);
        });
        rec.setPadding(0, NetplayUiKit.dpI(c, 8), 0, 0);
        p.addView(rec, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ register

    static void buildRegister(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "ساخت حساب", NetplayOnlineFlowDialogFragment.Screen.LOGIN));

        ScrollView sc = new ScrollView(c);
        LinearLayout inner = column(c);
        sc.addView(inner);

        final EditText user = NetplayUiKit.input(c, "یوزرنیم (۳–۱۶ حرف انگلیسی)", false);
        inner.addView(user, marginTop(c, 16));
        final EditText disp = NetplayUiKit.input(c, "اسم نمایشی (فارسی اوکی)", false);
        inner.addView(disp, marginTop(c, 10));
        final EditText pass = NetplayUiKit.input(c, "رمز (حداقل ۴ کاراکتر)", true);
        inner.addView(pass, marginTop(c, 10));

        // Security question spinner
        final String[] secQuestions = {
                "نام اولین حیوان خانگی شما چه بود؟",
                "نام مدرسه ابتدایی شما چیست؟",
                "نام شهر متولد شما کجاست؟"
        };
        android.widget.Spinner sp = new android.widget.Spinner(c);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                c, android.R.layout.simple_spinner_dropdown_item, secQuestions);
        sp.setAdapter(adapter);
        sp.setBackground(NetplayUiKit.inputBg(c, false));
        LinearLayout.LayoutParams spLp = marginTop(c, 10);
        spLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        sp.setPadding(NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 12),
                NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 12));
        inner.addView(sp, spLp);

        final EditText seca = NetplayUiKit.input(c, "پاسخ سؤال (برای بازیابی رمز)", false);
        inner.addView(seca, marginTop(c, 10));

        TextView err = NetplayUiKit.label(c, "", 12, NetplayUiKit.T.red, "Medium");
        err.setVisibility(View.GONE);
        f.mErrorLine = err;
        inner.addView(err, marginTop(c, 8));

        TextView go = NetplayUiKit.button(c, "ساخت حساب", NetplayUiKit.BTN_ACCENT, v -> {
            String u = user.getText().toString().trim();
            String d = disp.getText().toString().trim();
            String pw = pass.getText().toString();
            int qIdx = sp.getSelectedItemPosition();
            String a = seca.getText().toString().trim();
            if (u.isEmpty() || d.isEmpty() || pw.isEmpty() || a.isEmpty()) {
                f.toast("همه‌ی فیلدها را پر کن");
                return;
            }
            f.mSoundManager.playButtonClick();
            f.client().connect();
            f.client().register(u, d, pw, qIdx, a);
            f.showLoading(true);
        });
        inner.addView(go, marginTop(c, 20));

        TextView note = NetplayUiKit.label(c, "پاسخ سؤال امنیتی را جایی یادداشت کن — تنها راه بازیابی رمز است.",
                11, NetplayUiKit.T.txt3, "Regular");
        note.setPadding(0, NetplayUiKit.dpI(c, 8), 0, 0);
        inner.addView(note, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams scl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scl.topMargin = NetplayUiKit.dpI(c, 4);
        ScrollView.LayoutParams scl2 = new ScrollView.LayoutParams(scl);
        scl2.topMargin = NetplayUiKit.dpI(c, 4);
        ScrollView sc = new ScrollView(c);
        sc.addView(inner);
        LinearLayout p2 = column(f.requireContext());
        int pad = NetplayUiKit.dpI(f.requireContext(), 24);
        p2.setPadding(pad, pad, pad, pad);
        p2.addView(header(f, c, "ساخت حساب", NetplayOnlineFlowDialogFragment.Screen.LOGIN));
        p2.addView(sc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        f.mCard.addView(p2);
    }

    // ------------------------------------------------------------------ recover

    static void buildRecover(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "بازیابی رمز", NetplayOnlineFlowDialogFragment.Screen.LOGIN));

        final EditText user = NetplayUiKit.input(c, "یوزرنیم", false);
        user.setText(f.mRecoverUser);
        p.addView(user, marginTop(c, 16));

        TextView getq = NetplayUiKit.button(c, "نمایش سؤال امنیتی", NetplayUiKit.BTN_GHOST, v -> {
            String u = user.getText().toString().trim();
            if (u.isEmpty()) {
                f.toast("یوزرنیم را وارد کن");
                return;
            }
            f.mRecoverUser = u;
            f.client().connect();
            f.client().getSecQuestion(u);
        });
        p.addView(getq, marginTop(c, 10));

        if (!f.mRecoverQuestion.isEmpty()) {
            TextView q = NetplayUiKit.label(c, f.mRecoverQuestion, 14, NetplayUiKit.T.acc1, "Medium");
            q.setTextColor(NetplayUiKit.T.txt); // ensure visible
            p.addView(q, marginTop(c, 16));
            final EditText a = NetplayUiKit.input(c, "پاسخ سؤال", false);
            a.setHintTextColor(NetplayUiKit.T.txt2); // visible hint
            p.addView(a, marginTop(c, 10));
            final EditText np = NetplayUiKit.input(c, "رمز جدید (حداقل ۴ کاراکتر)", true);
            p.addView(np, marginTop(c, 10));
            TextView go = NetplayUiKit.button(c, "تغییر رمز و ورود", NetplayUiKit.BTN_ACCENT, v -> {
                String ans = a.getText().toString();
                String pw = np.getText().toString();
                if (ans.isEmpty() || pw.length() < 4) {
                    f.toast("پاسخ و رمز جدید (۴+ کاراکتر) را وارد کن");
                    return;
                }
                f.mSoundManager.playButtonClick();
                f.client().resetPassword(f.mRecoverUser, a.getText().toString().trim(), pw);
                f.showLoading(true);
            });
            p.addView(go, marginTop(c, 18));
        }

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ browser

    static void buildBrowser(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "اتاق‌های آنلاین", NetplayOnlineFlowDialogFragment.Screen.GATEWAY));

        // profile row
        LinearLayout top = row(c);
        String un = f.client().savedUsername();
        String disp = f.client().savedDisplay();
        int uc = NetplayUiKit.colorFor(un);
        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1), uc, shade(uc, 0.72f));
        top.addView(av, lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40)));
        LinearLayout nameCol = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        nameCol.addView(NetplayUiKit.label(c, disp, 14, NetplayUiKit.T.txt, "Bold"));
        nameCol.addView(NetplayUiKit.label(c, "@" + un, 11, NetplayUiKit.T.txt2, "Regular"));
        top.addView(nameCol, ncl);
        p.addView(top, marginTop(c, 6));

        // search
        LinearLayout searchRow = row(c);
        final EditText search = NetplayUiKit.input(c, "جستجوی اتاق…", false);
        search.setText(f.mSearchText);
        searchRow.addView(search, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = NetplayUiKit.button(c, "✕", NetplayUiKit.BTN_GHOST, v -> {
            search.setText("");
            f.mSearchText = "";
            f.client().listRooms("");
        });
        LinearLayout.LayoutParams cl = lp(NetplayUiKit.dpI(c, 44), ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        searchRow.addView(clear, cl);
        p.addView(searchRow, marginTop(c, 12));

        // create room button
        TextView create = NetplayUiKit.button(c, "＋  اتاق جدید", NetplayUiKit.BTN_ACCENT, v ->
                f.showScreen(NetplayOnlineFlowDialogFragment.Screen.CREATE));
        p.addView(create, marginTop(c, 12));

        // room list
        f.mRoomList = column(c);
        ScrollView sc = new ScrollView(f.requireContext());
        sc.addView(f.mRoomList);
        LinearLayout.LayoutParams scl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scl.topMargin = NetplayUiKit.dpI(c, 12);
        p.addView(sc, scl);

        f.mCard.addView(p);
    }

    static void renderRooms(NetplayOnlineFlowDialogFragment f, JSONArray rooms) {
        if (f.mRoomList == null) return;
        f.mRoomList.removeAllViews();
        Context c = f.requireContext();
        for (int i = 0; i < rooms.length(); i++) {
            JSONObject r = rooms.optJSONObject(i);
            if (r == null) continue;
            f.mRoomList.addView(roomCard(f, c, r), marginTop(c, 10));
        }
    }

    private static LinearLayout roomCard(NetplayOnlineFlowDialogFragment f, Context c, JSONObject r) {
        String code = r.optString("code", "");
        String game = r.optString("game", "");
        boolean priv = r.optBoolean("priv", false);
        int players = r.optInt("players", 0);
        int capacity = r.optInt("capacity", 2);
        boolean started = r.optBoolean("started", false);
        int ping = r.optInt("ping", -1);
        String host = r.optString("host", "");

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = NetplayUiKit.glassBg(c, 18);
        card.setBackground(g);
        card.setForeground(NetplayUiKit.ripple(c, g));
        int pad = NetplayUiKit.dpI(c, 16);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout top = row(c);
        TextView codeView = NetplayUiKit.label(c, code, 16, NetplayUiKit.T.acc1, "Bold");
        LinearLayout.LayoutParams clp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        top.addView(codeView, clp);
        if (started) {
            TextView live = NetplayUiKit.chip(c, "در حال بازی", NetplayUiKit.T.red);
            top.addView(live, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (priv) {
            TextView priv = NetplayUiKit.chip(c, "خصوصی", NetplayUiKit.T.txt3);
            top.addView(priv, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(top, marginTop(c, 4));

        LinearLayout info = row(c);
        info.addView(NetplayUiKit.label(c, game, 12, NetplayUiKit.T.txt, "Medium"),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(NetplayUiKit.label(c, players + "/" + capacity + " بازیکن", 11, NetplayUiKit.T.txt2, "Regular"));
        if (ping >= 0) {
            TextView pingView = NetplayUiKit.label(c, ping + " ms", 11, pingDotColor(ping), "Medium");
            info.addView(pingView, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(info, marginTop(c, 4));

        TextView join = NetplayUiKit.button(c, "ورود به اتاق", NetplayUiKit.BTN_ACCENT, v -> {
            NetplayFlowPanels.joinPrompt(NetplayOnlineFlowDialogFragment.this, r);
        });
        card.addView(join, marginTop(c, 12));

        return card;
    }

    // ------------------------------------------------------------------ join prompt

    static void joinPrompt(NetplayOnlineFlowDialogFragment f, JSONObject r) {
        String code = r.optString("code", "");
        String game = r.optString("game", "");
        boolean priv = r.optBoolean("priv", false);
        f.mRoomPassword = "";
        if (priv) {
            f.showMini("اتاق خصوصی", "رمز اتاق «" + game + "» را وارد کن:",
                    null, "ورود", () -> {
                        String pw = ((EditText) f.mMiniContent).getText().toString();
                        f.mRoomPassword = pw;
                        f.client().joinRoom(r.optString("code"), pw, "player");
                        f.showLoading(true);
                    }, "انصراف", null);
        } else {
            f.client().joinRoom(r.optString("code"), "", "player");
            f.showLoading(true);
        }
    }

    private static void askPassword(NetplayOnlineFlowDialogFragment f, String code, boolean spectate) {
        f.mRoomPassword = "";
        f.showMini("رمز اتاق", "رمز اتاق را وارد کن:",
                null, "ورود", () -> {
                    String pw = ((EditText) f.mMiniContent).getText().toString();
                    f.mRoomPassword = pw;
                    f.client().joinRoom(code, pw, spectate ? "spectator" : "player");
                    f.showLoading(true);
                }, "انصراف", null);
    }

    // ------------------------------------------------------------------ create

    static void buildCreate(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "اتاق جدید", NetplayOnlineFlowDialogFragment.Screen.BROWSER));

        final EditText game = NetplayUiKit.input(c, "اسم بازی", false);
        game.setText(f.mGame);
        p.addView(game, marginTop(c, 16));

        LinearLayout privRow = row(c);
        privRow.addView(NetplayUiKit.label(c, "اتاق خصوصی (با رمز)", 14, NetplayUiKit.T.txt, "Medium"),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final NetplayUiKit.GlassSwitch privSwitch = new NetplayUiKit.GlassSwitch(c);
        privRow.addView(privSwitch);
        p.addView(privRow, marginTop(c, 14));

        final EditText pass = NetplayUiKit.input(c, "رمز اتاق", true);
        pass.setVisibility(View.GONE);
        privSwitch.setListener(() -> pass.setVisibility(privSwitch.isChecked() ? View.VISIBLE : View.GONE));
        p.addView(pass, marginTop(c, 10));

        TextView go = NetplayUiKit.button(c, "ساخت اتاق", NetplayUiKit.BTN_ACCENT, v -> {
            String g = game.getText().toString().trim();
            if (g.isEmpty()) g = "بازی";
            boolean priv = privSwitch.isChecked();
            String pw = priv ? pass.getText().toString() : "";
            f.mSoundManager.playRoomCreated();
            f.client().createRoom(priv, pw, 2, g);
            f.showLoading(true);
        });
        p.addView(go, marginTop(c, 24));

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ room

    static void buildRoom(NetplayOnlineFlowDialogFragment f) {
        final Context c = f.requireContext();
        JSONObject rs = f.mRoomState;
        if (rs == null) {
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.BROWSER);
            return;
        }
        String code = rs.optString("code", "");
        String game = rs.optString("game", "");
        boolean started = rs.optBoolean("started", false);
        boolean host = f.isMeHost();
        String role = f.myRole();

        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "اتاق بازی", NetplayOnlineFlowDialogFragment.Screen.BROWSER));

        // header: code + copy + game + status
        LinearLayout head = row(c);
        TextView codeView = NetplayUiKit.label(c, code, 18, NetplayUiKit.T.acc1, "Bold");
        LinearLayout.LayoutParams clp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(codeView, clp);
        TextView copy = NetplayUiKit.button(c, "📋 کپی", NetplayUiKit.BTN_GHOST, v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    c.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("room", code));
            f.toast("کد کپی شد");
        });
        LinearLayout.LayoutParams cpl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpl.setMarginStart(NetplayUiKit.dpI(c, 8));
        head.addView(copy, cpl);
        p.addView(head, marginTop(c, 6));

        LinearLayout info = row(c);
        info.addView(NetplayUiKit.label(c, game, 13, NetplayUiKit.T.txt, "Medium"));
        if (started) {
            TextView live = NetplayUiKit.chip(c, "در حال بازی", NetplayUiKit.T.red);
            info.addView(live, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        p.addView(info, marginTop(c, 8));

        // members
        f.mMembersBox = column(c);
        ScrollView ms = new ScrollView(c);
        ms.addView(f.mMembersBox);
        LinearLayout.LayoutParams msl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        msl.topMargin = NetplayUiKit.dpI(c, 12);
        p.addView(ms, msl);

        f.updateRoomMembers();

        // chat
        f.mChatScroll = new ScrollView(c);
        f.mChatList = column(c);
        f.mChatScroll.addView(f.mChatList);
        LinearLayout.LayoutParams csl = lp(ViewGroup.LayoutParams.MATCH_PARENT, NetplayUiKit.dpI(c, 200));
        f.mChatScroll.addView(f.mChatList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, NetplayUiKit.dpI(c, 200)));
        LinearLayout chatBox = column(c);
        chatBox.setBackground(NetplayUiKit.glassBg(c, 16));
        int mp = NetplayUiKit.dpI(c, 10);
        chatBox.setPadding(mp, mp, mp, mp);
        f.mChatScroll.addView(f.mChatList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, NetplayUiKit.dpI(c, 200)));
        chatBox.addView(f.mChatScroll, csl);
        p.addView(chatBox, marginTop(c, 12));

        // input
        LinearLayout inputRow = row(c);
        final EditText input = NetplayUiKit.input(c, "پیام…", false);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "➤", NetplayUiKit.BTN_ACCENT, v -> {
            String text = input.getText().toString().trim();
            if (!text.isEmpty()) {
                f.client().chat(text);
                input.setText("");
            }
        });
        inputRow.addView(send, lp(NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(inputRow, marginTop(c, 10));

        // host controls
        if (host) {
            LinearLayout hostRow = row(c);
            TextView start = NetplayUiKit.button(c, "شروع بازی", NetplayUiKit.BTN_ACCENT, v -> {
                f.mSoundManager.playGameStart();
                f.client().startGame();
            });
            hostRow.addView(start, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView close = NetplayUiKit.button(c, "بستن اتاق", NetplayUiKit.BTN_DANGER, v -> {
                f.client().closeRoom();
            });
            hostRow.addView(close, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            p.addView(hostRow, marginTop(c, 10));
        } else {
            TextView leave = NetplayUiKit.button(c, "خروج از اتاق", NetplayUiKit.BTN_GHOST, v -> {
                f.client().leaveRoom();
            });
            p.addView(leave, marginTop(c, 10));
        }

        f.mCard.addView(p);
    }

    static void updateRoomMembers(NetplayOnlineFlowDialogFragment f) {
        if (f.mMembersBox == null) return;
        f.mMembersBox.removeAllViews();
        Context c = f.requireContext();
        JSONObject rs = f.mRoomState;
        if (rs == null) return;
        JSONArray members = rs.optJSONArray("members");
        if (members == null) return;
        boolean host = f.isMeHost();
        String me = f.client().savedUsername();

        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m == null) continue;
            String un = m.optString("username", "");
            String disp = m.optString("display", "");
            int color = NetplayUiKit.colorFor(un);
            boolean isHost = m.optBoolean("host", false);
            int ping = m.optInt("ping", -1);
            String role = m.optString("role", "player");
            boolean isMe = un.equals(me);

            LinearLayout row = memberRow(f, c, m);
            f.mMembersBox.addView(row, marginTop(c, 6));
        }
    }

    private static LinearLayout memberRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject m) {
        String un = m.optString("username", "");
        String disp = m.optString("display", "");
        int color = NetplayUiKit.colorFor(un);
        boolean isHost = m.optBoolean("host", false);
        int ping = m.optInt("ping", -1);
        String role = m.optString("role", "player");
        String unMe = f.client().savedUsername();
        boolean isMe = un.equals(unMe);

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(NetplayUiKit.glassBg(c, 16));
        int pad = NetplayUiKit.dpI(c, 12);
        row.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1),
                NetplayUiKit.colorFor(un), NetplayUiKit.shade(NetplayUiKit.colorFor(un), 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 36), NetplayUiKit.dpI(c, 36));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 10));
        row.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 10));
        col.addView(NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 13.5f, NetplayUiKit.T.txt, "Bold"));
        LinearLayout meta = row(c);
        meta.addView(NetplayUiKit.label(c, un, 11, NetplayUiKit.T.txt2, "Regular"));
        if (m.optBoolean("host", false))
            meta.addView(NetplayUiKit.chip(c, "میزبان", NetplayUiKit.T.acc1));
        if (m.optString("role", "player").equals("spectator"))
            meta.addView(NetplayUiKit.chip(c, "تماشاگر", NetplayUiKit.T.txt3));
        int ping = m.optInt("ping", -1);
        if (ping >= 0)
            meta.addView(NetplayUiKit.label(c, ping + " ms", 11, pingDotColor(ping), "Medium"));
        col.addView(meta);
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 10));
        row.addView(col, ncl2);

        // host actions
        if (f.isMeHost() && !m.optString("username", "").equals(f.client().savedUsername())) {
            TextView kick = NetplayUiKit.button(c, "اخراج", NetplayUiKit.BTN_DANGER, v -> {
                f.client().kick(m.optString("username"));
            });
            LinearLayout.LayoutParams klp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            klp.setMarginStart(NetplayUiKit.dpI(c, 8));
            row.addView(kick, klp);

            if (!m.optBoolean("host", false)) {
                TextView prom = NetplayUiKit.button(c, "ارتقا", NetplayUiKit.BTN_GHOST, v -> {
                    f.client().promote(m.optString("username"));
                });
                LinearLayout.LayoutParams plp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                plp.setMarginStart(NetplayUiKit.dpI(c, 8));
                row.addView(prom, plp);
            }
        }

        return row;
    }

    // ------------------------------------------------------------------ chat

    static void appendBubbleView(NetplayOnlineFlowDialogFragment f, JSONObject msg) {
        if (f.mChatList == null) return;
        Context c = f.requireContext();
        String from = msg.optString("from", "");
        String fromDisp = msg.optString("from_display", "");
        String text = msg.optString("text", "");
        boolean me = from.equals(f.client().savedUsername());

        LinearLayout bubble = new LinearLayout(c);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setGravity(me ? Gravity.END : Gravity.START);
        int mp = NetplayUiKit.dpI(c, 12);
        bubble.setPadding(mp, mp, mp, mp);

        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 16));
        if (me) {
            g.setColor(NetplayUiKit.T.acc1);
        } else {
            g.setColor(NetplayUiKit.T.glass);
            g.setStroke(NetplayUiKit.dpI(c, 1), NetplayUiKit.T.strokeSoft);
        }
        bubble.setBackground(g);

        LinearLayout.LayoutParams bl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = me ? Gravity.END : Gravity.START;
        bl.setMargins(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 4),
                NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 4));
        f.mChatList.addView(bubble, bl);

        if (!f.client().savedUsername().equals(msg.optString("from"))) {
            TextView name = NetplayUiKit.label(c, msg.optString("from_display", from), 10, NetplayUiKit.T.txt3, "Medium");
            name.setPadding(NetplayUiKit.dpI(c, 4), 0, 0, NetplayUiKit.dpI(c, 2));
            bubble.addView(name);
        }
        TextView txt = NetplayUiKit.label(c, text, 13.5f, NetplayUiKit.T.txt, "Regular");
        txt.setPadding(NetplayUiKit.dpI(c, 4), NetplayUiKit.dpI(c, 2), NetplayUiKit.dpI(c, 4), 0);
        bubble.addView(txt);

        if (f.mChatScroll != null) {
            f.mChatScroll.post(() -> f.mChatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void scrollChatToBottom() {
        if (mChatScroll != null) {
            mChatScroll.post(() -> mChatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    // ------------------------------------------------------------------ DM

    static void appendDmBubble(NetplayOnlineFlowDialogFragment f, JSONObject msg) {
        if (f.mDmList == null) return;
        Context c = f.requireContext();
        String from = msg.optString("from", "");
        String text = msg.optString("text", "");
        boolean me = from.equals(f.client().savedUsername());

        LinearLayout bubble = new LinearLayout(c);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setGravity(me ? Gravity.END : Gravity.START);
        int mp = NetplayUiKit.dpI(c, 12);
        bubble.setPadding(mp, mp, mp, mp);

        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 16));
        if (me) {
            g.setColor(NetplayUiKit.T.acc1);
        } else {
            g.setColor(NetplayUiKit.T.glass);
            g.setStroke(NetplayUiKit.dpI(c, 1), NetplayUiKit.T.strokeSoft);
        }
        bubble.setBackground(g);

        LinearLayout.LayoutParams bl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = me ? Gravity.END : Gravity.START;
        bl.setMargins(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 4),
                NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 4));
        f.mDmList.addView(bubble, bl);

        if (!me) {
            TextView name = NetplayUiKit.label(c, msg.optString("from_display", msg.optString("from")), 10, NetplayUiKit.T.txt3, "Medium");
            name.setPadding(NetplayUiKit.dpI(c, 4), 0, 0, NetplayUiKit.dpI(c, 2));
            bubble.addView(name);
        }
        TextView txt = NetplayUiKit.label(c, msg.optString("text", ""), 13.5f, NetplayUiKit.T.txt, "Regular");
        txt.setPadding(NetplayUiKit.dpI(c, 4), NetplayUiKit.dpI(c, 2), NetplayUiKit.dpI(c, 4), 0);
        bubble.addView(txt);

        if (f.mDmScroll != null) {
            f.mDmScroll.post(() -> f.mDmScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void scrollDmToBottom() {
        if (mDmScroll != null) {
            mDmScroll.post(() -> mDmScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    // ------------------------------------------------------------------ theme panel

    static void buildTheme(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "تنظیمات تم", NetplayOnlineFlowDialogFragment.Screen.GATEWAY));

        p.addView(NetplayUiKit.label(c, "حالت", 12, NetplayUiKit.T.txt2, "Medium"), marginTop(c, 16));

        LinearLayout modes = row(c);
        addThemeChip(f, c, modes, "نیمه‌شب", "dark");
        addThemeChip(f, c, modes, "OLED", "oled");
        addThemeChip(f, c, modes, "روشن", "light");
        p.addView(modes, marginTop(c, 8));

        p.addView(NetplayUiKit.label(c, "رنگ اکسنت", 12, NetplayUiKit.T.txt2, "Medium"), marginTop(c, 16));

        LinearLayout accents = row(c);
        addAccentChip(f, c, accents, "فیروزه‌ای", "teal");
        addAccentChip(f, c, accents, "بنفش", "violet");
        addAccentChip(f, c, accents, "کهربایی", "amber");
        addAccentChip(f, c, accents, "مرجانی", "rose");
        p.addView(accents, marginTop(c, 8));

        TextView done = NetplayUiKit.button(c, "بازگشت", NetplayUiKit.BTN_ACCENT, v -> {
            NetplayUiKit.saveTheme(c);
            f.goBack();
        });
        p.addView(done, marginTop(c, 24));

        f.mCard.addView(p);
    }

    private static void addThemeChip(NetplayOnlineFlowDialogFragment f, Context c, LinearLayout row,
                                     String label, String value) {
        boolean sel = value.equals(NetplayUiKit.mode);
        TextView chip = NetplayUiKit.label(c, label, 13, sel ? 0xFF06231E : NetplayUiKit.T.txt, sel ? "Bold" : "Medium");
        chip.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 999));
        g.setColor(sel ? NetplayUiKit.T.acc1 : NetplayUiKit.T.glass);
        g.setStroke(NetplayUiKit.dpI(c, 2), sel ? NetplayUiKit.T.acc1 : NetplayUiKit.T.strokeSoft);
        chip.setBackground(g);
        chip.setPadding(NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 10),
                NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 10));
        chip.setTextColor(sel ? 0xFF06231E : NetplayUiKit.T.txt);
        LinearLayout.LayoutParams cl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        chip.setOnClickListener(v -> {
            NetplayUiKit.mode = value;
            NetplayUiKit.saveTheme(f.requireContext());
            NetplayUiKit.reload(f.requireContext());
            f.showScreen(f.mScreen); // live restyle
        });
        row.addView(chip, cl);
    }

    private static void addAccentChip(NetplayOnlineFlowDialogFragment f, Context c, LinearLayout row,
                                      String label, String value) {
        boolean sel = value.equals(NetplayUiKit.accent);
        TextView chip = NetplayUiKit.label(c, label, 13, sel ? 0xFF06231E : NetplayUiKit.T.txt, sel ? "Bold" : "Medium");
        chip.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 999));
        g.setColor(sel ? NetplayUiKit.T.acc1 : NetplayUiKit.T.glass);
        g.setStroke(NetplayUiKit.dpI(c, 2), sel ? NetplayUiKit.T.acc1 : NetplayUiKit.T.strokeSoft);
        chip.setBackground(g);
        chip.setPadding(NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 10),
                NetplayUiKit.dpI(c, 16), NetplayUiKit.dpI(c, 10));
        chip.setTextColor(sel ? 0xFF06231E : NetplayUiKit.T.txt);
        LinearLayout.LayoutParams cl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        chip.setOnClickListener(v -> {
            NetplayUiKit.accent = value;
            NetplayUiKit.saveTheme(f.requireContext());
            NetplayUiKit.reload(f.requireContext());
            f.showScreen(f.mScreen); // live restyle
        });
        row.addView(chip, cl);
    }

    // ------------------------------------------------------------------ friends

    static void buildFriends(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "دوستان", NetplayOnlineFlowDialogFragment.Screen.GATEWAY));

        // add-friend row
        LinearLayout addRow = row(c);
        final EditText et = NetplayUiKit.input(c, "یوزرنیم دوست", false);
        et.setMaxLines(1);
        addRow.addView(et, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = NetplayUiKit.button(c, "＋", NetplayUiKit.BTN_ACCENT, v -> {
            f.mSoundManager.playButtonClick();
            f.doFriendAdd(et.getText().toString());
            et.setText("");
        });
        LinearLayout.LayoutParams al = lp(NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT);
        al.setMarginStart(NetplayUiKit.dpI(c, 8));
        addRow.addView(add, al);
        p.addView(addRow, marginTop(c, 12));

        f.mFriendsList = column(c);
        ScrollView fs = new ScrollView(c);
        fs.addView(f.mFriendsList);
        LinearLayout.LayoutParams fsl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        fsl.topMargin = NetplayUiKit.dpI(c, 12);
        p.addView(fs, fsl);

        f.mCard.addView(p);
    }

    static void renderFriends(NetplayOnlineFlowDialogFragment f, JSONObject data) {
        if (f.mFriendsList == null) return;
        f.mFriendsList.removeAllViews();
        Context c = f.requireContext();
        JSONArray friends = data.optJSONArray("friends");
        if (friends != null) {
            for (int i = 0; i < friends.length(); i++) {
                JSONObject fr = friends.optJSONObject(i);
                if (fr != null) {
                    f.mFriendsList.addView(friendRow(f, c, fr), marginTop(c, 8));
                }
            }
        }
        JSONArray incoming = data.optJSONArray("incoming");
        if (incoming != null) {
            for (int i = 0; i < incoming.length(); i++) {
                JSONObject req = incoming.optJSONObject(i);
                if (req != null) {
                    f.mFriendsList.addView(requestRow(f, c, req), marginTop(c, 8));
                }
            }
        }
        JSONArray outgoing = data.optJSONArray("outgoing");
        if (outgoing != null) {
            for (int i = 0; i < outgoing.length(); i++) {
                String un = outgoing.optString(i, "");
                if (!un.isEmpty()) {
                    f.mFriendsList.addView(outgoingRow(f, c, un), marginTop(c, 8));
                }
            }
        }
        JSONArray blocked = data.optJSONArray("blocked");
        if (blocked != null) {
            for (int i = 0; i < blocked.length(); i++) {
                String un = blocked.optString(i, "");
                if (!un.isEmpty()) {
                    f.mFriendsList.addView(blockedRow(f, c, un), marginTop(c, 8));
                }
            }
        }
    }

    private static LinearLayout personRow(Context c, JSONObject u) {
        String un = u.optString("username", "");
        String disp = u.optString("display", "");
        String state = u.optString("state", "offline");
        int color = NetplayUiKit.colorFor(un);

        LinearLayout row = new LinearLayout(u.getContext() != null ? u.getContext() : u.optString("context", "").isEmpty() ? null : null);
        return null; // stub
    }

    private static LinearLayout friendRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject fr) {
        String un = fr.optString("username", "");
        String disp = fr.optString("display", "");
        String state = fr.optString("state", "offline");
        int color = NetplayUiKit.colorFor(un);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 16));
        int pad = NetplayUiKit.dpI(c, 12);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1), NetplayUiKit.colorFor(un),
                NetplayUiKit.shade(NetplayUiKit.colorFor(un), 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 14, NetplayUiKit.T.txt, "Bold"));

        LinearLayout meta = row(c);
        meta.addView(NetplayUiKit.label(c, un, 11, NetplayUiKit.T.txt2, "Regular"));
        String st = fr.optString("state", "offline");
        int stateColor;
        if ("online".equals(state)) stateColor = NetplayUiKit.T.green1;
        else if ("playing".equals(state)) stateColor = NetplayUiKit.T.acc1;
        else if ("room".equals(state)) stateColor = NetplayUiKit.T.acc1;
        else stateColor = NetplayUiKit.T.txt3;
        meta.addView(NetplayUiKit.label(c, state.equals("offline") ? "آفلاین" : state.equals("online") ? "آنلاین" : state, 11, stateColor, "Medium"));
        col.addView(meta);
        LinearLayout.LayoutParams ncl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        card.addView(col, ncl);

        // actions
        LinearLayout actions = column(c);
        LinearLayout.LayoutParams alp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.END;
        actions.setGravity(Gravity.END);

        TextView dm = NetplayUiKit.button(c, "💬", NetplayUiKit.BTN_GHOST, v -> {
            f.openDm(fr.optString("username"), fr.optString("display"));
        });
        dm.setTextSize(18);
        LinearLayout.LayoutParams dmlp = lp(NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 44));
        dmlp.setMarginStart(NetplayUiKit.dpI(c, 4));
        actions.addView(dm, dmlp);

        TextView invite = NetplayUiKit.button(c, "🎮", NetplayUiKit.BTN_GHOST, v -> {
            f.client().inviteFriend(fr.optString("username"));
        });
        invite.setTextSize(18);
        LinearLayout.LayoutParams ilp = lp(NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 44));
        ilp.setMarginStart(NetplayUiKit.dpI(c, 4));
        actions.addView(invite, ilp);

        TextView more = NetplayUiKit.button(c, "⋮", NetplayUiKit.BTN_GHOST, v -> {
            f.showFriendActions(fr.optString("username"), fr.optString("display"));
        });
        more.setTextSize(18);
        LinearLayout.LayoutParams mlp = lp(NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 44));
        mlp.setMarginStart(NetplayUiKit.dpI(c, 4));
        actions.addView(more, mlp);

        LinearLayout.LayoutParams alp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.END;
        card.addView(actions, alp);

        return card;
    }

    private static LinearLayout requestRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject u) {
        String un = u.optString("username", "");
        String disp = u.optString("display", "");
        int color = NetplayUiKit.colorFor(un);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 18));
        int pad = NetplayUiKit.dpI(c, 14);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1), NetplayUiKit.colorFor(un),
                NetplayUiKit.shade(NetplayUiKit.colorFor(un), 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 14, NetplayUiKit.T.acc1, "Bold"));
        col.addView(NetplayUiKit.label(c, "می‌خواهد دوستت شود", 11, NetplayUiKit.T.txt2, "Regular"));
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 12));
        card.addView(col, ncl2);

        LinearLayout actions = row(c);
        actions.setGravity(Gravity.END);
        TextView accept = NetplayUiKit.button(c, "پذیرش", NetplayUiKit.BTN_ACCENT, v -> {
            f.client().friendAccept(un);
        });
        actions.addView(accept, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView deny = NetplayUiKit.button(c, "انکار", NetplayUiKit.BTN_DANGER, v -> {
            f.client().friendDeny(un);
        });
        actions.addView(deny, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams alp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.END;
        card.addView(actions, alp);

        return card;
    }

    private static LinearLayout outgoingRow(NetplayOnlineFlowDialogFragment f, Context c, String un) {
        String disp = un; // will be updated when accepted
        int color = NetplayUiKit.colorFor(un);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 18));
        int pad = NetplayUiKit.dpI(c, 14);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, "؟", NetplayUiKit.colorFor(un),
                NetplayUiKit.shade(NetplayUiKit.colorFor(un), 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, un, 14, NetplayUiKit.T.txt, "Bold"));
        col.addView(NetplayUiKit.label(c, "درخواست ارسال شده", 11, NetplayUiKit.T.txt2, "Regular"));
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 12));
        card.addView(col, ncl2);

        TextView cancel = NetplayUiKit.button(c, "انصراف", NetplayUiKit.BTN_DANGER, v -> {
            f.client().friendCancel(un);
        });
        LinearLayout.LayoutParams clp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(cancel, clp);

        return card;
    }

    private static LinearLayout blockedRow(NetplayOnlineFlowDialogFragment f, Context c, String un) {
        int color = NetplayUiKit.colorFor(un);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 18));
        int pad = NetplayUiKit.dpI(c, 14);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, "⛔", color, NetplayUiKit.shade(color, 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, un, 14, NetplayUiKit.T.txt, "Bold"));
        col.addView(NetplayUiKit.label(c, "مسدود شده", 11, NetplayUiKit.T.txt2, "Regular"));
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 12));
        card.addView(col, ncl2);

        TextView unblock = NetplayUiKit.button(c, "رفع مسدودیت", NetplayUiKit.BTN_ACCENT, v -> {
            f.client().friendUnblock(un);
        });
        LinearLayout.LayoutParams ulp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(unblock, ulp);

        return card;
    }

    // ------------------------------------------------------------------ DM

    static void buildDm(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        String who = f.mDmDisplay.isEmpty() ? f.mDmWith : f.mDmDisplay;
        p.addView(header(f, c, "گفتگو با " + who, NetplayOnlineFlowDialogFragment.Screen.FRIENDS));

        f.mDmList = column(c);
        f.mDmScroll = new ScrollView(c);
        f.mDmScroll.addView(f.mDmList);
        LinearLayout chatBox = column(c);
        chatBox.setBackground(NetplayUiKit.glassBg(c, 16));
        int mp = NetplayUiKit.dpI(c, 10);
        chatBox.setPadding(mp, mp, mp, mp);
        LinearLayout.LayoutParams csl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        chatBox.addView(f.mDmScroll, csl);
        f.mDmScroll.addView(f.mDmList);
        p.addView(chatBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // input
        LinearLayout inputRow = row(c);
        final EditText input = NetplayUiKit.input(c, "پیام…", false);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "➤", NetplayUiKit.BTN_ACCENT, v -> {
            String text = input.getText().toString().trim();
            if (!text.isEmpty()) {
                f.client().dm(f.mDmWith, text.trim());
                input.setText("");
            }
        });
        inputRow.addView(send, lp(NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(inputRow, marginTop(c, 12));

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ helpers

    static void wireColor(TextView v, int color) {
        v.setTextColor(color);
    }

    // ------------------------------------------------------------------ join prompt

    static void joinPrompt(NetplayOnlineFlowDialogFragment f, JSONObject r) {
        f.mRoomPassword = "";
        if (r.optBoolean("priv", false)) {
            f.showMini("اتاق خصوصی", "رمز اتاق را وارد کن:",
                    null, "ورود", () -> {
                        String pw = ((EditText) f.mMiniContent).getText().toString();
                        f.mRoomPassword = pw;
                        f.client().joinRoom(r.optString("code"), pw, "player");
                        f.showLoading(true);
                    }, "انصراف", null);
        } else {
            f.client().joinRoom(r.optString("code"), "", "player");
            f.showLoading(true);
        }
    }

    private static void askPassword(NetplayOnlineFlowDialogFragment f, String code, boolean spectate) {
        f.mRoomPassword = "";
        f.showMini("رمز اتاق", "رمز اتاق را وارد کن:",
                null, "ورود", () -> {
                    String pw = ((EditText) f.mMiniContent).getText().toString();
                    f.mRoomPassword = pw;
                    f.client().joinRoom(code, pw, spectate ? "spectator" : "player");
                    f.showLoading(true);
                }, "انصراف", null);
    }
}