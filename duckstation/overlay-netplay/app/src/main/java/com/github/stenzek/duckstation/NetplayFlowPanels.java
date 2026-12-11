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
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private static void margin(LinearLayout.LayoutParams p, int t, int s, int e, int b) {
        p.setMargins(s, t, e, b);
    }

    /** Header with title and an optional back ghost button. */
    private static View header(NetplayOnlineFlowDialogFragment f, Context c, String title,
                               NetplayOnlineFlowDialogFragment.Screen target) {
        LinearLayout r = row(c);
        TextView b = NetplayUiKit.button(c, "‹ بازگشت", NetplayUiKit.BTN_GHOST,
                v -> f.showScreen(target));
        r.addView(b, lp(NetplayUiKit.dpI(c, 84), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = NetplayUiKit.label(c, title, 17, NetplayUiKit.T.txt, "Bold");
        LinearLayout.LayoutParams tl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(NetplayUiKit.dpI(c, 6));
        r.addView(t, tl);
        return r;
    }

    private static int shade(int color, float k) {
        int r = Math.round(Color.red(color) * k);
        int g = Math.round(Color.green(color) * k);
        int b = Math.round(Color.blue(color) * k);
        return Color.argb(255, r, g, b);
    }

    private static int pingDotColor(int ms) {
        if (ms < 0)
            return NetplayUiKit.T.txt3;
        if (ms < 80)
            return NetplayUiKit.T.green1;
        if (ms < 150)
            return 0xFFFBBF24;
        return NetplayUiKit.T.red;
    }

    /** Server sends palette INDEX ints (0-9) as "color"; accept hex strings too. */
    private static int wireColor(JSONObject m, String key) {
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
        android.util.Log.i("NPOnline", "buildGateway called, screen=" + f.mScreen);
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad + NetplayUiKit.dpI(c, 6), pad, pad);

        TextView title = NetplayUiKit.label(c, "بازی مولتی‌پلیر", 19, NetplayUiKit.T.txt, "Bold");
        title.setGravity(Gravity.CENTER);
        p.addView(title, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView sub = NetplayUiKit.label(c, f.mGame.isEmpty() ? "با دوستانت بازی کن" : f.mGame + " — با دوستانت بازی کن",
                12, NetplayUiKit.T.txt2, "Regular");
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = NetplayUiKit.dpI(c, 3);
        p.addView(sub, sl);

        p.addView(gwCard(f, c, "🌐", "بازی آنلاین", "اتاق‌های سرور، چت، تماشاگر", true),
                marginTop(c, 16));
        p.addView(friendsCard(f, c), marginTop(c, 10));
        p.addView(gwCard(f, c, "📶", "بازی محلی (LAN)", "هات‌اسپات یا وای‌فای، بدون سرور", false),
                marginTop(c, 10));

        TextView themeBtn = NetplayUiKit.button(c, "🎨 تم رابط", NetplayUiKit.BTN_GHOST,
                v -> f.showThemePanel());
        LinearLayout.LayoutParams tl = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = NetplayUiKit.dpI(c, 16);
        p.addView(themeBtn, tl);

        f.mCard.addView(p);
    }

    /** Slim gateway card for the friends screen (own join logic). */
    private static LinearLayout friendsCard(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(NetplayUiKit.ripple(c, NetplayUiKit.glassBg(c, 18)));
        int pad = NetplayUiKit.dpI(c, 12);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout l = row(c);
        l.addView(NetplayUiKit.label(c, "👥", 17, NetplayUiKit.T.txt, "Regular"));
        LinearLayout col = column(c);
        LinearLayout.LayoutParams cl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 10));
        col.addView(NetplayUiKit.label(c, "دوستان", 14, NetplayUiKit.T.acc1, "Bold"));
        col.addView(NetplayUiKit.label(c, "لیست دوستان، پیام خصوصی، دعوت به بازی", 11, NetplayUiKit.T.txt2, "Regular"));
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
        GradientDrawable g = NetplayUiKit.glassBg(c, 18);
        if (online)
            g.setStroke(NetplayUiKit.dpI(c, 1), NetplayUiKit.T.acc1);
        card.setBackground(g);
        card.setForeground(NetplayUiKit.ripple(c, (GradientDrawable) (online
                ? NetplayUiKit.glassBg(c, 18) : NetplayUiKit.glassBg(c, 18))));
        int pad = NetplayUiKit.dpI(c, 14);
        card.setPadding(pad, pad, pad, pad);
        card.setOnClickListener(v -> {
            if (online) {
                f.client().connect();
                f.showScreen(NetplayOnlineFlowDialogFragment.Screen.LOGIN);
            } else {
                new NetplayLobbyDialogFragment().show(f.getParentFragmentManager(), "NetplayLobby");
            }
        });

        TextView e = NetplayUiKit.label(c, emoji, 20, NetplayUiKit.T.txt, "Regular");
        card.addView(e);
        TextView t = NetplayUiKit.label(c, title, 15, online ? NetplayUiKit.T.acc1 : NetplayUiKit.T.txt, "Bold");
        LinearLayout.LayoutParams tl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = NetplayUiKit.dpI(c, 4);
        card.addView(t, tl);
        TextView d = NetplayUiKit.label(c, desc, 11.5f, NetplayUiKit.T.txt2, "Regular");
        LinearLayout.LayoutParams dl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = NetplayUiKit.dpI(c, 2);
        card.addView(d, dl);
        return card;
    }

    // ------------------------------------------------------------------ login

    static void buildLogin(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "ورود به بازی آنلاین", NetplayOnlineFlowDialogFragment.Screen.GATEWAY));

        // connection status pill
        LinearLayout pill = new LinearLayout(c);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(NetplayUiKit.pillBg(c));
        int pp = NetplayUiKit.dpI(c, 10);
        pill.setPadding(pp, NetplayUiKit.dpI(c, 4), pp, NetplayUiKit.dpI(c, 4));
        View dot = NetplayUiKit.dot(c, f.client().isAuthed() ? NetplayUiKit.T.green1 : 0xFFFBBF24, 8);
        pill.addView(dot);
        ((LinearLayout.LayoutParams) dot.getLayoutParams()).setMarginEnd(NetplayUiKit.dpI(c, 6));
        TextView chip = NetplayUiKit.label(c, f.client().isAuthed() ? "متصل" : "در حال اتصال…",
                11.5f, NetplayUiKit.T.txt2, "Medium");
        f.mStatusChip = chip;
        pill.addView(chip);
        LinearLayout.LayoutParams pl = marginTop(c, 14);
        p.addView(pill, pl);

        final EditText user = NetplayUiKit.input(c, "یوزرنیم", false);
        user.setText(f.client().savedUsername());
        p.addView(user, marginTop(c, 12));
        final EditText pass = NetplayUiKit.input(c, "رمز", true);
        p.addView(pass, marginTop(c, 8));

        TextView err = NetplayUiKit.label(c, "", 12, NetplayUiKit.T.red, "Medium");
        err.setVisibility(View.GONE);
        f.mErrorLine = err;
        p.addView(err, marginTop(c, 6));

        TextView login = NetplayUiKit.button(c, "ورود", NetplayUiKit.BTN_ACCENT, v -> {
            String u = user.getText().toString().trim();
            String pw = pass.getText().toString();
            if (u.isEmpty() || pw.isEmpty()) {
                f.toast("یوزرنیم و رمز را وارد کن");
                return;
            }
            chip.setText("در حال ورود…");
            f.client().connect();
            f.client().login(u, pw);
        });
        p.addView(login, marginTop(c, 14));

        LinearLayout r = row(c);
        TextView reg = NetplayUiKit.button(c, "حساب نداری؟ ساخت حساب", NetplayUiKit.BTN_GHOST, v -> {
            f.mLoginMode = 1;
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.LOGIN);
        });
        r.addView(reg, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        p.addView(r, marginTop(c, 8));

        TextView rec = NetplayUiKit.label(c, "رمزت را فراموش کردی؟", 12, NetplayUiKit.T.acc1, "Medium");
        rec.setGravity(Gravity.CENTER);
        rec.setOnClickListener(v -> {
            f.mLoginMode = 2;
            f.mRecoverQuestion = "";
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.LOGIN);
        });
        rec.setPadding(0, NetplayUiKit.dpI(c, 8), 0, 0);
        p.addView(rec, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        f.mCard.addView(p);
    }

    static void buildRegister(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "ساخت حساب", NetplayOnlineFlowDialogFragment.Screen.LOGIN));

        ScrollView sc = new ScrollView(c);
        LinearLayout inner = column(c);
        sc.addView(inner);

        final EditText user = NetplayUiKit.input(c, "یوزرنیم (۳–۱۶ حرف انگلیسی)", false);
        inner.addView(user, marginTop(c, 12));
        final EditText disp = NetplayUiKit.input(c, "اسم نمایشی (فارسی اوکی)", false);
        inner.addView(disp, marginTop(c, 8));
        final EditText pass = NetplayUiKit.input(c, "رمز (حداقل ۴ کاراکتر)", true);
        inner.addView(pass, marginTop(c, 8));

        // Security question spinner (pre-defined 3 questions)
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
        LinearLayout.LayoutParams spLp = marginTop(c, 8);
        spLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        sp.setPadding(NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 10),
                NetplayUiKit.dpI(c, 12), NetplayUiKit.dpI(c, 10));
        inner.addView(sp, spLp);

        final EditText seca = NetplayUiKit.input(c, "پاسخ سؤال (برای بازیابی رمز)", false);
        inner.addView(seca, marginTop(c, 8));

        TextView err = NetplayUiKit.label(c, "", 12, NetplayUiKit.T.red, "Medium");
        err.setVisibility(View.GONE);
        f.mErrorLine = err;
        inner.addView(err, marginTop(c, 6));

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
            f.client().connect();
            f.client().register(u, d, pw, qIdx, a);
        });
        inner.addView(go, marginTop(c, 14));

        TextView note = NetplayUiKit.label(c, "پاسخ سؤال امنیتی را جایی یادداشت کن — تنها راه بازیابی رمز است.",
                11, NetplayUiKit.T.txt3, "Regular");
        note.setPadding(0, NetplayUiKit.dpI(c, 8), 0, 0);
        inner.addView(note, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams scl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scl.topMargin = NetplayUiKit.dpI(c, 4);
        p.addView(sc, scl);
        f.mCard.addView(p);
    }

    static void buildRecover(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "بازیابی رمز", NetplayOnlineFlowDialogFragment.Screen.LOGIN));

        final EditText user = NetplayUiKit.input(c, "یوزرنیم", false);
        user.setText(f.mRecoverUser);
        p.addView(user, marginTop(c, 12));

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
        p.addView(getq, marginTop(c, 8));

        if (!f.mRecoverQuestion.isEmpty()) {
            // Find the index of the question in our predefined list
            final String[] secQuestions = {
                    "نام اولین حیوان خانگی شما چه بود؟",
                    "نام مدرسه ابتدایی شما چیست؟",
                    "نام شهر متولد شما کجاست؟"
            };
            final int qIdx;
            if (f.mRecoverQuestion.equals(secQuestions[0])) qIdx = 0;
            else if (f.mRecoverQuestion.equals(secQuestions[1])) qIdx = 1;
            else if (f.mRecoverQuestion.equals(secQuestions[2])) qIdx = 2;
            else qIdx = -1;

            TextView q = NetplayUiKit.label(c, f.mRecoverQuestion, 13, NetplayUiKit.T.acc1, "Medium");
            p.addView(q, marginTop(c, 12));
            final EditText a = NetplayUiKit.input(c, "پاسخ سؤال", false);
            p.addView(a, marginTop(c, 8));
            final EditText np = NetplayUiKit.input(c, "رمز جدید (حداقل ۴ کاراکتر)", true);
            p.addView(np, marginTop(c, 8));
            TextView go = NetplayUiKit.button(c, "تغییر رمز و ورود", NetplayUiKit.BTN_ACCENT, v -> {
                String ans = a.getText().toString();
                String pw = np.getText().toString();
                if (ans.isEmpty() || pw.length() < 4) {
                    f.toast("پاسخ و رمز جدید (۴+ کاراکتر) را وارد کن");
                    return;
                }
                if (qIdx >= 0) {
                    f.client().resetPassword(f.mRecoverUser, qIdx, ans, pw);
                } else {
                    f.toast("سؤال امنیتی نامعتبر");
                }
            });
            p.addView(go, marginTop(c, 14));
        }

        TextView err = NetplayUiKit.label(c, "", 12, NetplayUiKit.T.red, "Medium");
        err.setVisibility(View.GONE);
        f.mErrorLine = err;
        p.addView(err, marginTop(c, 6));

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ browser

    static void buildBrowser(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 18);
        p.setPadding(pad, pad, pad, pad);

        // profile row
        LinearLayout top = row(c);
        String un = f.client().savedUsername();
        String disp = f.client().savedDisplay();
        int uc = NetplayUiKit.colorFor(un);
        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1), uc, shade(uc, 0.72f));
        top.addView(av, lp(NetplayUiKit.dpI(c, 36), NetplayUiKit.dpI(c, 36)));
        LinearLayout nameCol = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 8));
        nameCol.addView(NetplayUiKit.label(c, disp, 13.5f, NetplayUiKit.T.txt, "Bold"));
        nameCol.addView(NetplayUiKit.label(c, "@" + un, 10.5f, NetplayUiKit.T.txt3, "Regular"));
        top.addView(nameCol, ncl);

        LinearLayout pingChip = NetplayUiKit.chip(c, NetplayUiKit.msFa(f.client().lastRtt()), pingDotColor(f.client().lastRtt()));
        LinearLayout.LayoutParams pcl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcl.setMarginStart(NetplayUiKit.dpI(c, 6));
        top.addView(pingChip, pcl);

        TextView logout = NetplayUiKit.button(c, "خروج", NetplayUiKit.BTN_GHOST, v -> {
            f.client().logout();
            f.client().shutdown();
            f.mLoginMode = 0;
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.GATEWAY);
        });
        LinearLayout.LayoutParams ll = lp(NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.setMarginStart(NetplayUiKit.dpI(c, 6));
        top.addView(logout, ll);

        TextView fbtn = NetplayUiKit.button(c, "👥", NetplayUiKit.BTN_GHOST,
                v -> f.goFriends(NetplayOnlineFlowDialogFragment.Screen.BROWSER));
        LinearLayout.LayoutParams fl = lp(NetplayUiKit.dpI(c, 44), ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.setMarginStart(NetplayUiKit.dpI(c, 4));
        top.addView(fbtn, fl);
        p.addView(top);

        // search
        final EditText search = NetplayUiKit.input(c, "جستجو: کد اتاق، میزبان یا اسم بازی", false);
        search.setText(f.mSearchText);
        Runnable[] debounce = new Runnable[1];
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int cc) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int cc) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                f.mSearchText = s.toString();
                if (debounce[0] != null)
                    f.mUi.removeCallbacks(debounce[0]);
                debounce[0] = () -> {
                    if (f.mScreen == NetplayOnlineFlowDialogFragment.Screen.BROWSER)
                        f.client().listRooms(f.mSearchText);
                };
                f.mUi.postDelayed(debounce[0], 350);
            }
        });
        p.addView(search, marginTop(c, 12));

        TextView create = NetplayUiKit.button(c, "＋ اتاق جدید", NetplayUiKit.BTN_ACCENT,
                v -> f.showScreen(NetplayOnlineFlowDialogFragment.Screen.CREATE));
        p.addView(create, marginTop(c, 10));

        // list
        f.mRoomList = column(c);
        f.mRoomList.addView(NetplayUiKit.label(c, "در حال بارگیری…", 12, NetplayUiKit.T.txt3, "Regular"),
                marginTop(c, 16));
        ScrollView sc = new ScrollView(c);
        sc.addView(f.mRoomList);
        LinearLayout.LayoutParams scl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scl.topMargin = NetplayUiKit.dpI(c, 10);
        p.addView(sc, scl);

        f.mCard.addView(p);
    }

    static void renderRooms(NetplayOnlineFlowDialogFragment f, JSONArray rooms) {
        if (f.mRoomList == null || !f.isAdded())
            return;
        final Context c = f.requireContext();
        f.mRoomList.removeAllViews();
        if (rooms == null || rooms.length() == 0) {
            TextView e = NetplayUiKit.label(c, "اتاقی پیدا نشد — تو اولین را بساز!", 12.5f, NetplayUiKit.T.txt2, "Medium");
            e.setGravity(Gravity.CENTER);
            f.mRoomList.addView(e, marginTop(c, 18));
            return;
        }
        for (int i = 0; i < rooms.length(); i++) {
            JSONObject r = rooms.optJSONObject(i);
            if (r != null)
                f.mRoomList.addView(roomCard(f, c, r), marginTop(c, 8));
        }
    }

    private static LinearLayout roomCard(NetplayOnlineFlowDialogFragment f, Context c, JSONObject r) {
        String code = r.optString("code", "");
        boolean priv = r.optBoolean("priv", false);
        boolean started = r.optBoolean("started", false);
        int count = r.optInt("count", 0);
        int cap = r.optInt("cap", 2);
        int spec = r.optInt("spec", 0);
        int ping = r.optInt("ping", -1);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = NetplayUiKit.glassBg(c, 16);
        if (started)
            g.setStroke(NetplayUiKit.dpI(c, 1), NetplayUiKit.T.acc1);
        card.setBackground(NetplayUiKit.ripple(c, g));
        int pad = NetplayUiKit.dpI(c, 12);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout l1 = row(c);
        TextView game = NetplayUiKit.label(c, r.optString("game", "بدون اسم"), 14, NetplayUiKit.T.txt, "Bold");
        game.setMaxWidth(NetplayUiKit.dpI(c, 170));
        l1.addView(game, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (priv)
            l1.addView(NetplayUiKit.label(c, "🔒", 13, NetplayUiKit.T.txt2, "Regular"));
        if (started) {
            LinearLayout badge = NetplayUiKit.chip(c, "در حال بازی", NetplayUiKit.T.acc1);
            LinearLayout.LayoutParams bl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.setMarginStart(NetplayUiKit.dpI(c, 6));
            l1.addView(badge, bl);
        }
        card.addView(l1);

        TextView host = NetplayUiKit.label(c,
                "میزبان: " + r.optString("owner", "") + " (@" + r.optString("ouser", "") + ")",
                11.5f, NetplayUiKit.T.txt2, "Regular");
        LinearLayout.LayoutParams hl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = NetplayUiKit.dpI(c, 3);
        card.addView(host, hl);

        LinearLayout l3 = row(c);
        l3.addView(NetplayUiKit.chip(c, NetplayUiKit.msFa(ping), pingDotColor(ping)));
        LinearLayout c1 = NetplayUiKit.chip(c, count + "/" + cap + " بازیکن", count >= cap ? NetplayUiKit.T.red : NetplayUiKit.T.green1);
        marginL(c, c1, l3);
        if (spec > 0) {
            LinearLayout c2 = NetplayUiKit.chip(c, spec + " تماشاگر", NetplayUiKit.T.acc1);
            marginL(c, c2, l3);
        }
        card.addView(l3, marginTop(c, 8));

        card.setOnClickListener(v -> joinPrompt(f, r));
        return card;
    }

    private static void marginL(Context c, View child, LinearLayout parent) {
        LinearLayout.LayoutParams l = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.setMarginStart(NetplayUiKit.dpI(c, 6));
        parent.addView(child, l);
    }

    static void joinPrompt(NetplayOnlineFlowDialogFragment f, JSONObject r) {
        String code = r.optString("code", "");
        boolean priv = r.optBoolean("priv", false);
        boolean started = r.optBoolean("started", false);
        int count = r.optInt("count", 0);
        int cap = r.optInt("cap", 2);
        if (started) {
            if (count < cap && !priv) {
                // a player slot is free: let the user pick a side
                f.showMini("این اتاق در حال بازی است", "می‌خواهی بازیکن شوی یا فقط تماشا کنی؟",
                        null, "بازیکن می‌شوم", () -> f.doJoinRoom(code, "", false),
                        "فقط تماشا", () -> f.doJoinRoom(code, "", true));
            } else if (priv) {
                askPassword(f, code, true);
            } else {
                f.doJoinRoom(code, "", true);
            }
            return;
        }
        if (priv)
            askPassword(f, code, false);
        else
            f.doJoinRoom(code, "", false);
    }

    private static void askPassword(NetplayOnlineFlowDialogFragment f, String code, boolean spectate) {
        final Context c = f.requireContext();
        final EditText et = NetplayUiKit.input(c, "رمز اتاق", true);
        f.showMini("اتاق خصوصی 🔒", "رمز این اتاق را وارد کن:", et, "ورود",
                () -> f.doJoinRoom(code, et.getText().toString(), spectate), "لغو");
    }

    // ------------------------------------------------------------------ create

    static void buildCreate(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "اتاق جدید", NetplayOnlineFlowDialogFragment.Screen.BROWSER));

        final EditText game = NetplayUiKit.input(c, "اسم بازی", false);
        game.setText(f.mGame);
        p.addView(game, marginTop(c, 14));

        LinearLayout privRow = row(c);
        privRow.addView(NetplayUiKit.label(c, "اتاق خصوصی (با رمز)", 13.5f, NetplayUiKit.T.txt, "Medium"),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final NetplayUiKit.GlassSwitch privSwitch = new NetplayUiKit.GlassSwitch(c);
        privRow.addView(privSwitch);
        p.addView(privRow, marginTop(c, 12));

        final EditText pass = NetplayUiKit.input(c, "رمز اتاق", true);
        pass.setVisibility(View.GONE);
        privSwitch.setListener(() -> pass.setVisibility(privSwitch.isChecked() ? View.VISIBLE : View.GONE));
        p.addView(pass, marginTop(c, 8));

        LinearLayout capRow = row(c);
        capRow.addView(NetplayUiKit.label(c, "ظرفیت بازیکنان", 13.5f, NetplayUiKit.T.txt2, "Medium"),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        capRow.addView(NetplayUiKit.chip(c, "۲ نفر (فعلاً)", NetplayUiKit.T.acc1));
        p.addView(capRow, marginTop(c, 12));

        TextView err = NetplayUiKit.label(c, "", 12, NetplayUiKit.T.red, "Medium");
        err.setVisibility(View.GONE);
        f.mErrorLine = err;
        p.addView(err, marginTop(c, 6));

        TextView go = NetplayUiKit.button(c, "ساخت اتاق", NetplayUiKit.BTN_GREEN, v -> {
            String g = game.getText().toString().trim();
            if (g.isEmpty()) {
                f.toast("اسم بازی را وارد کن");
                return;
            }
            f.doCreateRoom(privSwitch.isChecked(), pass.getText().toString(), g);
        });
        p.addView(go, marginTop(c, 16));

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
        int pad = NetplayUiKit.dpI(c, 18);
        p.setPadding(pad, pad, pad, pad);

        // header: code + copy + game + status
        LinearLayout head = row(c);
        TextView codeT = NetplayUiKit.label(c, code, 17, NetplayUiKit.T.acc1, "Bold");
        codeT.setOnClickListener(v -> f.copyRoomCode(code));
        head.addView(codeT);
        head.addView(NetplayUiKit.label(c, "  (کپی)", 10.5f, NetplayUiKit.T.txt3, "Regular"));
        View spacer = new View(c);
        head.addView(spacer, lp(0, 1, 1f));
        if (started)
            head.addView(NetplayUiKit.chip(c, "در حال بازی", NetplayUiKit.T.acc1));
        TextView fbtn = NetplayUiKit.button(c, "👥", NetplayUiKit.BTN_GHOST,
                v -> f.goFriends(NetplayOnlineFlowDialogFragment.Screen.ROOM));
        LinearLayout.LayoutParams fl = lp(NetplayUiKit.dpI(c, 40), ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.setMarginStart(NetplayUiKit.dpI(c, 6));
        head.addView(fbtn, fl);
        p.addView(head);
        TextView g = NetplayUiKit.label(c, game + (host ? "  —  تو میزبانی" : ""), 12, NetplayUiKit.T.txt2, "Medium");
        p.addView(g, marginTop(c, 2));

        // members
        f.mMembersBox = column(c);
        f.mMembersBox.setBackground(NetplayUiKit.glassBg(c, 16));
        int mp = NetplayUiKit.dpI(c, 8);
        f.mMembersBox.setPadding(mp, mp, mp, mp);
        fillMembers(f, c);
        ScrollView msScroll = new ScrollView(c);
        msScroll.addView(f.mMembersBox);
        int rowH = NetplayUiKit.dpI(c, 46);
        int mh = Math.min(rowH * Math.max(f.members().length(), 1) + NetplayUiKit.dpI(c, 6), NetplayUiKit.dpI(c, 150));
        LinearLayout.LayoutParams msl = lp(ViewGroup.LayoutParams.MATCH_PARENT, mh);
        msl.topMargin = NetplayUiKit.dpI(c, 10);
        p.addView(msScroll, msl);

        // chat
        f.mChatList = column(c);
        f.mChatScroll = new ScrollView(c);
        f.mChatScroll.addView(f.mChatList);
        LinearLayout chatBox = column(c);
        chatBox.setBackground(NetplayUiKit.glassBg(c, 16));
        chatBox.setPadding(mp, mp, mp, mp);
        LinearLayout.LayoutParams csl = lp(ViewGroup.LayoutParams.MATCH_PARENT, NetplayUiKit.dpI(c, 150));
        csl.topMargin = NetplayUiKit.dpI(c, 8);
        chatBox.addView(f.mChatScroll, csl);

        LinearLayout chatInput = row(c);
        final EditText et = NetplayUiKit.input(c, "پیام…", false);
        et.setMaxLines(1);
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        chatInput.addView(et, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "ارسال", NetplayUiKit.BTN_ACCENT, v -> {
            String t = et.getText().toString().trim();
            if (!t.isEmpty()) {
                f.doChat(t);
                et.setText("");
            }
        });
        LinearLayout.LayoutParams sdl = lp(NetplayUiKit.dpI(c, 74), ViewGroup.LayoutParams.WRAP_CONTENT);
        sdl.setMarginStart(NetplayUiKit.dpI(c, 6));
        chatInput.addView(send, sdl);
        chatBox.addView(chatInput, marginTop(c, 6));
        p.addView(chatBox, marginTop(c, 8));

        // re-enter running game
        if (started && f.client().lastGameStartIp() != null && !f.mLaunching) {
            String lbl = "spectator".equals(f.client().lastGameStartRole()) ? "تماشای بازی" : "ورود به بازی";
            f.mReEnterBtn = NetplayUiKit.button(c, lbl, NetplayUiKit.BTN_GREEN, v -> f.reEnterGame());
            p.addView(f.mReEnterBtn, marginTop(c, 10));
        } else {
            f.mReEnterBtn = null;
        }

        // bottom bar
        LinearLayout bottom = row(c);
        if (host) {
            TextView start = NetplayUiKit.button(c, "شروع بازی", NetplayUiKit.BTN_GREEN, v -> {
                if (f.playerCount() < 2) {
                    f.toast("برای شروع، ۲ بازیکن لازم است");
                    return;
                }
                f.doStart();
            });
            bottom.addView(start, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView close = NetplayUiKit.button(c, "حذف اتاق", NetplayUiKit.BTN_DANGER, v ->
                    f.showMini("حذف اتاق؟", "اتاق برای همه بسته می‌شود.", null,
                            "حذف قطعی", () -> f.client().closeRoom(), "لغو"));
            LinearLayout.LayoutParams cl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cl.setMarginStart(NetplayUiKit.dpI(c, 6));
            bottom.addView(close, cl);
        } else if ("spectator".equals(role)) {
            TextView note = NetplayUiKit.label(c, "در حال تماشا — بدون کنترل", 12, NetplayUiKit.T.txt2, "Medium");
            note.setGravity(Gravity.CENTER);
            bottom.addView(note, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            TextView rl = NetplayUiKit.label(c, "آماده", 13.5f, NetplayUiKit.T.txt, "Medium");
            bottom.addView(rl);
            JSONObject me = f.findMe();
            NetplayUiKit.GlassSwitch sw = new NetplayUiKit.GlassSwitch(c);
            sw.setChecked(me != null && me.optBoolean("ready", false), false);
            sw.setListener(() -> f.doReady(sw.isChecked()));
            LinearLayout.LayoutParams swl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            swl.setMarginStart(NetplayUiKit.dpI(c, 10));
            bottom.addView(sw, swl);
            View sp = new View(c);
            bottom.addView(sp, lp(0, 1, 1f));
        }
        TextView leave = NetplayUiKit.button(c, "خروج", NetplayUiKit.BTN_GHOST, v -> f.doLeave());
        LinearLayout.LayoutParams lel = lp(NetplayUiKit.dpI(c, 66), ViewGroup.LayoutParams.WRAP_CONTENT);
        lel.setMarginStart(NetplayUiKit.dpI(c, 6));
        bottom.addView(leave, lel);
        p.addView(bottom, marginTop(c, 12));

        f.mCard.addView(p);
        for (JSONObject m : f.mChatMsgs)
            appendBubbleView(f, m);
        f.scrollChatDown();
    }

    /** Partial room refresh: re-render member rows + re-enter button only,
     *  so chat content and the input focus survive state broadcasts. */
    static void updateRoomMembers(NetplayOnlineFlowDialogFragment f) {
        if (f.mMembersBox == null || !f.isAdded())
            return;
        fillMembers(f, f.requireContext());
        if (f.mReEnterBtn != null) {
            boolean show = f.mRoomState != null && f.mRoomState.optBoolean("started", false)
                    && f.client().lastGameStartIp() != null && !f.mLaunching;
            f.mReEnterBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private static void fillMembers(NetplayOnlineFlowDialogFragment f, Context c) {
        f.mMembersBox.removeAllViews();
        JSONArray ms = f.members();
        for (int i = 0; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m != null)
                f.mMembersBox.addView(memberRow(f, c, m));
        }
    }

    private static LinearLayout memberRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject m) {
        String username = m.optString("username", "");
        String display = m.optString("display", username);
        String role = m.optString("role", "player");
        boolean host = m.optBoolean("host", false);
        boolean ready = m.optBoolean("ready", false);
        int ping = m.optInt("ping", -1);
        int color = wireColor(m, "color");
        boolean me = username.equals(f.client().savedUsername());

        LinearLayout wrap = column(c);

        LinearLayout r = row(c);
        int pad = NetplayUiKit.dpI(c, 6);
        r.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, display.isEmpty() ? "؟" : display.substring(0, 1),
                color, shade(color, 0.72f));
        r.addView(av, lp(NetplayUiKit.dpI(c, 32), NetplayUiKit.dpI(c, 32)));

        LinearLayout col = column(c);
        LinearLayout.LayoutParams cl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        LinearLayout l1 = row(c);
        l1.addView(NetplayUiKit.label(c, display + (me ? " (تو)" : ""), 13, color, "Bold"));
        if (host)
            marginL(c, NetplayUiKit.chip(c, "میزبان", NetplayUiKit.T.acc1), l1);
        else if ("spectator".equals(role))
            marginL(c, NetplayUiKit.chip(c, "تماشاگر", NetplayUiKit.T.txt3), l1);
        col.addView(l1);
        LinearLayout l2 = row(c);
        if (host || "spectator".equals(role)) {
            l2.addView(NetplayUiKit.label(c, host ? "کنترل کامل" : "بدون کنترل", 10.5f, NetplayUiKit.T.txt3, "Regular"));
        } else {
            l2.addView(NetplayUiKit.label(c, ready ? "✓ آماده" : "آماده نشده", 10.5f,
                    ready ? NetplayUiKit.T.green1 : NetplayUiKit.T.txt3, "Medium"));
        }
        l2.addView(NetplayUiKit.label(c, "  •  پینگ " + NetplayUiKit.msFa(ping), 10.5f, NetplayUiKit.T.txt3, "Regular"));
        col.addView(l2);
        r.addView(col, cl);
        wrap.addView(r);

        // host-only inline actions
        if (f.isMeHost() && !me) {
            final LinearLayout actions = row(c);
            actions.setVisibility(View.GONE);
            int ap = NetplayUiKit.dpI(c, 4);
            actions.setPadding(NetplayUiKit.dpI(c, 40), ap, ap, ap);
            TextView kick = NetplayUiKit.button(c, "کیک", NetplayUiKit.BTN_DANGER, v -> f.doKick(username));
            kick.setPadding(NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 7), NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 7));
            actions.addView(kick, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (!"player".equals(role)) {
                TextView prom = NetplayUiKit.button(c, "ارتقا به بازیکن", NetplayUiKit.BTN_ACCENT,
                        v -> f.doPromote(username));
                prom.setPadding(NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 7), NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 7));
                LinearLayout.LayoutParams pl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f);
                pl.setMarginStart(NetplayUiKit.dpI(c, 4));
                actions.addView(prom, pl);
            }
            r.setOnClickListener(v -> actions.setVisibility(
                    actions.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
            wrap.addView(actions);
        }

        return wrap;
    }

    // ------------------------------------------------------------------ chat

    static void appendBubbleView(NetplayOnlineFlowDialogFragment f, JSONObject msg) {
        bubbleInto(f, f.mChatList, msg);
    }

    /** DM bubble into the private-conversation list. */
    static void appendDmBubble(NetplayOnlineFlowDialogFragment f, JSONObject msg) {
        bubbleInto(f, f.mDmList, msg);
    }

    private static void bubbleInto(NetplayOnlineFlowDialogFragment f, LinearLayout list, JSONObject msg) {
        if (list == null || !f.isAdded())
            return;
        final Context c = f.requireContext();
        String from = msg.optString("from", "");
        String fromUser = msg.optString("from_user", "");
        String text = msg.optString("text", "");
        boolean mine = fromUser.equals(f.client().savedUsername());
        int color = wireColor(msg, "color");

        LinearLayout line = row(c);
        // Persian chat apps: own bubbles on the left (END in RTL), others on the right
        line.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout bubble = column(c);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 14));
        if (mine) {
            g.setColors(new int[]{NetplayUiKit.T.acc1, NetplayUiKit.T.acc2});
            g.setOrientation(GradientDrawable.Orientation.TL_BR);
        } else {
            g.setColors(new int[]{NetplayUiKit.T.glass2, NetplayUiKit.T.glass2});
            g.setStroke(NetplayUiKit.dpI(c, 1), NetplayUiKit.T.strokeSoft);
        }
        bubble.setBackground(g);
        int bp = NetplayUiKit.dpI(c, 8);
        bubble.setPadding(bp, NetplayUiKit.dpI(c, 5), bp, NetplayUiKit.dpI(c, 5));

        TextView n = NetplayUiKit.label(c, mine ? "تو" : from, 10.5f, mine ? 0xFF06231E : color, "Bold");
        bubble.addView(n);
        TextView t = NetplayUiKit.label(c, text, 13, mine ? 0xFF06231E : NetplayUiKit.T.txt, "Regular");
        t.setMaxWidth(NetplayUiKit.dpI(c, 190));
        bubble.addView(t);

        LinearLayout.LayoutParams bl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = NetplayUiKit.dpI(c, 3);
        if (mine)
            bl.setMarginStart(NetplayUiKit.dpI(c, 40)); // gap on the right side
        else
            bl.setMarginEnd(NetplayUiKit.dpI(c, 40));   // gap on the left side
        line.addView(bubble, bl);
        list.addView(line);
    }

    // ------------------------------------------------------------------ theme panel

    static LinearLayout themePanel(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout box = column(c);
        int pad = NetplayUiKit.dpI(c, 16);
        box.setBackground(NetplayUiKit.glassBg(c, 20));
        box.setPadding(pad, pad, pad, pad);
        box.addView(NetplayUiKit.label(c, "تم رابط", 15, NetplayUiKit.T.txt, "Bold"));
        box.addView(NetplayUiKit.label(c, "حالت", 11, NetplayUiKit.T.txt2, "Medium"), marginTop(c, 10));

        LinearLayout modes = row(c);
        addChip(f, c, modes, "نیمه‌شب", "dark", NetplayUiKit.mode, m -> NetplayUiKit.mode = m);
        addChip(f, c, modes, "OLED", "oled", NetplayUiKit.mode, m -> NetplayUiKit.mode = m);
        addChip(f, c, modes, "روشن", "light", NetplayUiKit.mode, m -> NetplayUiKit.mode = m);
        box.addView(modes, marginTop(c, 6));

        box.addView(NetplayUiKit.label(c, "رنگ", 11, NetplayUiKit.T.txt2, "Medium"), marginTop(c, 10));
        LinearLayout accents = row(c);
        addChip(f, c, accents, "فیروزه‌ای", "teal", NetplayUiKit.accent, a -> NetplayUiKit.accent = a);
        addChip(f, c, accents, "بنفش", "violet", NetplayUiKit.accent, a -> NetplayUiKit.accent = a);
        addChip(f, c, accents, "کهربایی", "amber", NetplayUiKit.accent, a -> NetplayUiKit.accent = a);
        addChip(f, c, accents, "مرجانی", "rose", NetplayUiKit.accent, a -> NetplayUiKit.accent = a);
        box.addView(accents, marginTop(c, 6));

        TextView done = NetplayUiKit.button(c, "اعمال", NetplayUiKit.BTN_ACCENT, v -> {
            NetplayUiKit.saveTheme(f.requireContext());
            f.dismissMini();
            f.showScreen(f.mScreen);
            NetplayUiKit.animateIn(f.mCard);
        });
        box.addView(done, marginTop(c, 14));
        return box;
    }

    interface Assign {
        void set(String v);
    }

    private static void addChip(NetplayOnlineFlowDialogFragment f, Context c, LinearLayout row,
                                String label, String value, String current, Assign assign) {
        TextView chip = NetplayUiKit.label(c, label, 11.5f, NetplayUiKit.T.txt, "Medium");
        chip.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 999));
        boolean sel = value.equals(current);
        g.setColor(sel ? NetplayUiKit.T.acc1 : (NetplayUiKit.T.glass));
        g.setStroke(NetplayUiKit.dpI(c, 1), sel ? NetplayUiKit.T.acc1 : NetplayUiKit.T.strokeSoft);
        chip.setTextColor(sel ? 0xFF06231E : NetplayUiKit.T.txt2);
        chip.setBackground(g);
        int hp = NetplayUiKit.dpI(c, 4);
        chip.setPadding(hp, NetplayUiKit.dpI(c, 6), hp, NetplayUiKit.dpI(c, 6));
        LinearLayout.LayoutParams cl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.setMarginStart(NetplayUiKit.dpI(c, 4));
        chip.setOnClickListener(v -> {
            assign.set(value);
            NetplayUiKit.saveTheme(c);
            NetplayUiKit.reload(c);
            f.showScreen(f.mScreen);   // live-restyle the panel behind
            f.showThemePanel();        // rebuild the theme panel itself
        });
        row.addView(chip, cl);
    }

    // ------------------------------------------------------------------ friends

    private static TextView sectionTitle(Context c, String text) {
        return NetplayUiKit.label(c, text, 11.5f, NetplayUiKit.T.txt2, "Medium");
    }

    static void buildFriends(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);
        p.addView(header(f, c, "دوستان", f.friendsBackTarget()));

        // add-friend row
        LinearLayout addRow = row(c);
        final EditText et = NetplayUiKit.input(c, "یوزرنیم دوست", false);
        et.setMaxLines(1);
        addRow.addView(et, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = NetplayUiKit.button(c, "＋ افزودن", NetplayUiKit.BTN_ACCENT, v -> {
            f.doFriendAdd(et.getText().toString());
            et.setText("");
        });
        LinearLayout.LayoutParams al = lp(NetplayUiKit.dpI(c, 92), ViewGroup.LayoutParams.WRAP_CONTENT);
        al.setMarginStart(NetplayUiKit.dpI(c, 6));
        addRow.addView(add, al);
        p.addView(addRow, marginTop(c, 12));

        f.mErrorLine = null;
        f.mFriendsList = column(c);
        renderFriends(f, f.client().lastFriends());
        ScrollView sc = new ScrollView(c);
        sc.addView(f.mFriendsList);
        LinearLayout.LayoutParams scl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scl.topMargin = NetplayUiKit.dpI(c, 10);
        p.addView(sc, scl);
        f.mCard.addView(p);
    }

    static void renderFriends(NetplayOnlineFlowDialogFragment f, JSONObject data) {
        if (f.mFriendsList == null || !f.isAdded())
            return;
        final Context c = f.requireContext();
        f.mFriendsList.removeAllViews();
        if (data == null) {
            f.mFriendsList.addView(sectionTitle(c, "در حال بارگیری…"), marginTop(c, 4));
            return;
        }

        JSONArray inc = data.optJSONArray("incoming");
        if (inc != null && inc.length() > 0) {
            f.mFriendsList.addView(sectionTitle(c, "درخواست‌های دوستی (" + inc.length() + ")"),
                    marginTop(c, 4));
            for (int i = 0; i < inc.length(); i++) {
                JSONObject u = inc.optJSONObject(i);
                if (u != null)
                    f.mFriendsList.addView(requestRow(f, c, u), marginTop(c, 6));
            }
        }

        JSONArray out = data.optJSONArray("outgoing");
        if (out != null && out.length() > 0) {
            f.mFriendsList.addView(sectionTitle(c, "در انتظار پاسخ (" + out.length() + ")"),
                    marginTop(c, 12));
            for (int i = 0; i < out.length(); i++) {
                String un = out.optString(i, "");
                if (un.isEmpty())
                    continue;
                f.mFriendsList.addView(outgoingRow(f, c, un), marginTop(c, 6));
            }
        }

        JSONArray frs = data.optJSONArray("friends");
        int n = frs == null ? 0 : frs.length();
        f.mFriendsList.addView(sectionTitle(c, "دوستان (" + n + ")"), marginTop(c, 12));
        if (frs == null || n == 0) {
            TextView e = NetplayUiKit.label(c, "هنوز دوستی نداری — یوزرنیم دوستت را بالا وارد کن",
                    12, NetplayUiKit.T.txt3, "Regular");
            f.mFriendsList.addView(e, marginTop(c, 6));
        } else {
            for (int i = 0; i < n; i++) {
                JSONObject fr = frs.optJSONObject(i);
                if (fr != null)
                    f.mFriendsList.addView(friendRow(f, c, fr), marginTop(c, 6));
            }
        }

        JSONArray bl = data.optJSONArray("blocked");
        if (bl != null && bl.length() > 0) {
            f.mFriendsList.addView(sectionTitle(c, "بلاک‌شده‌ها (" + bl.length() + ")"), marginTop(c, 14));
            for (int i = 0; i < bl.length(); i++) {
                JSONObject u = bl.optJSONObject(i);
                if (u != null)
                    f.mFriendsList.addView(blockedRow(f, c, u), marginTop(c, 6));
            }
        }
    }

    private static LinearLayout personRow(Context c, JSONObject u) {
        String un = u.optString("username", "");
        String disp = u.optString("display", un);
        LinearLayout wrap = column(c);
        LinearLayout r = row(c);
        int pad = NetplayUiKit.dpI(c, 6);
        r.setPadding(pad, pad, pad, pad);
        int color = wireColor(u, "color");
        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1),
                color, shade(color, 0.72f));
        r.addView(av, lp(NetplayUiKit.dpI(c, 32), NetplayUiKit.dpI(c, 32)));
        LinearLayout col = column(c);
        LinearLayout.LayoutParams cl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        col.addView(NetplayUiKit.label(c, disp, 13, NetplayUiKit.T.txt, "Bold"));
        col.addView(NetplayUiKit.label(c, "@" + un, 10.5f, NetplayUiKit.T.txt3, "Regular"));
        r.addView(col, cl);
        wrap.addView(r);
        wrap.setTag(un);
        return wrap;
    }

    private static LinearLayout requestRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject u) {
        LinearLayout wrap = personRow(c, u);
        LinearLayout r = (LinearLayout) wrap.getChildAt(0);
        String un = u.optString("username", "");
        TextView ok = NetplayUiKit.button(c, "✓ پذیرش", NetplayUiKit.BTN_GREEN,
                v -> f.doFriendAccept(un));
        ok.setPadding(NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 8), NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 8));
        LinearLayout.LayoutParams ol = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ol.setMarginStart(NetplayUiKit.dpI(c, 6));
        r.addView(ok, ol);
        TextView no = NetplayUiKit.button(c, "✗", NetplayUiKit.BTN_GHOST, v -> f.doFriendDeny(un));
        r.addView(no, lp(NetplayUiKit.dpI(c, 40), ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private static LinearLayout outgoingRow(NetplayOnlineFlowDialogFragment f, Context c, String un) {
        JSONObject u = new JSONObject();
        try {
            u.put("username", un);
            u.put("display", un);
        } catch (Exception ignored) {
        }
        LinearLayout wrap = personRow(c, u);
        LinearLayout r = (LinearLayout) wrap.getChildAt(0);
        TextView wait = NetplayUiKit.label(c, "در انتظار پاسخ…", 10.5f, NetplayUiKit.T.txt3, "Regular");
        LinearLayout.LayoutParams wl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wl.setMarginStart(NetplayUiKit.dpI(c, 6));
        r.addView(wait, wl);
        TextView cancel = NetplayUiKit.button(c, "لغو", NetplayUiKit.BTN_GHOST, v -> f.doFriendCancel(un));
        cancel.setPadding(NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 8), NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 8));
        r.addView(cancel, lp(NetplayUiKit.dpI(c, 46), ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private static LinearLayout blockedRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject u) {
        LinearLayout wrap = personRow(c, u);
        LinearLayout r = (LinearLayout) wrap.getChildAt(0);
        TextView unblock = NetplayUiKit.button(c, "رفع بلاک", NetplayUiKit.BTN_GHOST,
                v -> f.doFriendUnblock(u.optString("username", "")));
        unblock.setPadding(NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 8), NetplayUiKit.dpI(c, 10), NetplayUiKit.dpI(c, 8));
        LinearLayout.LayoutParams ul = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ul.setMarginStart(NetplayUiKit.dpI(c, 6));
        r.addView(unblock, ul);
        return wrap;
    }

    private static LinearLayout friendRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject fr) {
        String un = fr.optString("username", "");
        String disp = fr.optString("display", un);
        String state = fr.optString("state", "off");
        String game = fr.optString("game", "");

        LinearLayout wrap = personRow(c, fr);
        LinearLayout r = (LinearLayout) wrap.getChildAt(0);

        // status chip
        int dot;
        String label;
        switch (state) {
            case "playing":
                dot = NetplayUiKit.T.acc1;
                label = game.isEmpty() ? "🎮 در حال بازی" : "🎮 " + game;
                break;
            case "room":
                dot = NetplayUiKit.T.green2;
                label = game.isEmpty() ? "در اتاق" : "اتاق: " + game;
                break;
            case "online":
                dot = NetplayUiKit.T.green1;
                label = "آنلاین";
                break;
            default:
                dot = NetplayUiKit.T.txt3;
                label = "آفلاین";
                break;
        }
        LinearLayout chip = NetplayUiKit.chip(c, label, dot);
        LinearLayout.LayoutParams cl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl.setMarginStart(NetplayUiKit.dpI(c, 6));
        r.addView(chip, cl);

        r.setOnClickListener(v -> showFriendActions(f, c, un, disp, state));
        return wrap;
    }

    private static void showFriendActions(NetplayOnlineFlowDialogFragment f, Context c,
                                          String un, String disp, String state) {
        java.util.List<View> rows = new java.util.ArrayList<>();
        rows.add(NetplayUiKit.button(c, "💬 پیام خصوصی", NetplayUiKit.BTN_ACCENT,
                v -> f.openDm(un, disp)));
        if ("room".equals(state) || "playing".equals(state)) {
            rows.add(NetplayUiKit.button(c, "🎮 ورود به بازیِ او", NetplayUiKit.BTN_GREEN, v -> {
                f.dismissMini();
                f.client().joinFriend(un);
            }));
        }
        if (f.mScreen == NetplayOnlineFlowDialogFragment.Screen.ROOM && f.mRoomState != null) {
            rows.add(NetplayUiKit.button(c, "📨 دعوت به اتاق من", NetplayUiKit.BTN_ACCENT, v -> {
                f.dismissMini();
                f.client().inviteFriend(un);
                f.toast("دعوت فرستاده شد");
            }));
        }
        rows.add(NetplayUiKit.button(c, "🗑 حذف دوستی", NetplayUiKit.BTN_GHOST, v ->
                f.showMini("حذف دوستی؟", disp + " از لیست دوستانت حذف می‌شود.", null,
                        "حذف", () -> f.doFriendRemove(un), "لغو")));
        rows.add(NetplayUiKit.button(c, "🚫 بلاک", NetplayUiKit.BTN_DANGER, v ->
                f.showMini("بلاک " + disp + "؟", "دوستی حذف و پیام‌ها/درخواست‌هایش مسدود می‌شود.", null,
                        "بلاک", () -> f.doFriendBlock(un), "لغو")));
        rows.add(NetplayUiKit.button(c, "بستن", NetplayUiKit.BTN_GHOST, v -> f.dismissMini()));
        f.showSheet(disp.isEmpty() ? un : disp, rows);
    }

    // ------------------------------------------------------------------ dm

    static void buildDm(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 18);
        p.setPadding(pad, pad, pad, pad);
        String who = f.mDmDisplay.isEmpty() ? f.mDmWith : f.mDmDisplay;
        p.addView(header(f, c, "گفتگو با " + who, NetplayOnlineFlowDialogFragment.Screen.FRIENDS));

        f.mDmList = column(c);
        f.mDmScroll = new ScrollView(c);
        f.mDmScroll.addView(f.mDmList);
        LinearLayout chatBox = column(c);
        chatBox.setBackground(NetplayUiKit.glassBg(c, 16));
        int mp = NetplayUiKit.dpI(c, 8);
        chatBox.setPadding(mp, mp, mp, mp);
        LinearLayout.LayoutParams csl = lp(ViewGroup.LayoutParams.MATCH_PARENT, NetplayUiKit.dpI(c, 200));
        chatBox.addView(f.mDmScroll, csl);
        p.addView(chatBox, marginTop(c, 12));

        LinearLayout inputRow = row(c);
        final EditText et = NetplayUiKit.input(c, "پیام خصوصی…", false);
        et.setMaxLines(1);
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        inputRow.addView(et, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "ارسال", NetplayUiKit.BTN_ACCENT, v -> {
            f.sendDm(et.getText().toString());
            et.setText("");
        });
        LinearLayout.LayoutParams sdl = lp(NetplayUiKit.dpI(c, 74), ViewGroup.LayoutParams.WRAP_CONTENT);
        sdl.setMarginStart(NetplayUiKit.dpI(c, 6));
        inputRow.addView(send, sdl);
        p.addView(inputRow, marginTop(c, 8));

        f.mCard.addView(p);
        java.util.ArrayList<JSONObject> hist = f.mDmHistory.get(f.mDmWith);
        if (hist != null) {
            for (JSONObject m : hist)
                appendDmBubble(f, m);
        }
        f.scrollDmDown();
        et.requestFocus();
    }
}
