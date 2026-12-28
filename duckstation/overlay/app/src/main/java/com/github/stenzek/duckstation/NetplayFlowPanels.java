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

    /**
     * Slim sub-header: back button only. The screen title lives in the main
     * top bar. In RTL the first child renders at the right edge, which is where
     * Android puts the (mirrored) back arrow.
     */
    static View header(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout r = row(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = NetplayUiKit.dpI(c, 4);
        r.setPadding(p, p, p, p);

        TextView backBtn = NetplayUiKit.backButton(c, v -> f.goBack());
        backBtn.setGravity(Gravity.CENTER);
        r.addView(backBtn, lp(NetplayUiKit.dpI(c, 44), NetplayUiKit.dpI(c, 40)));

        // Spacer keeps the row balanced (title is centered in the main top bar)
        View spacer = new View(c);
        r.addView(spacer, lp(NetplayUiKit.dpI(c, 44), 1));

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
        p.addView(gwCard(f, c, "📶", "بازی آنلاین با هات‌اسپت", "هات‌اسپات یا وای‌فای، بدون سرور", false),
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
            TextView badge = NetplayUiKit.chip(c, "🔔 " + f.mIncomingCount + " درخواست", NetplayUiKit.T.acc1);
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
                if (f.client().isAuthed()) {
                    // Session still valid -> go straight to the rooms, never show login again
                    f.enterPostAuth();
                } else if (!f.client().token().isEmpty()) {
                    // Have a stored token -> resume silently while the dots spin
                    f.showScreen(NetplayOnlineFlowDialogFragment.Screen.LOGIN);
                    f.showLoading(true);
                } else {
                    f.showScreen(NetplayOnlineFlowDialogFragment.Screen.LOGIN);
                }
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
        // Prefill the remembered password so the user never types it again
        if (f.isRememberPassword()) pass.setText(f.client().savedPassword());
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
            // Remember/clear the password right away so the next open prefills it
            if (rememberCb.isChecked()) {
                f.client().setSavedPassword(pw);
            } else {
                f.client().setSavedPassword("");
            }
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

        p.addView(sc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ recover

    static void buildRecover(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);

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
                // Find the security question index
                final String[] secQuestions = {
                        "نام اولین حیوان خانگی شما چه بود؟",
                        "نام مدرسه ابتدایی شما چیست؟",
                        "نام شهر متولد شما کجاست؟"
                };
                int secqIndex = 0;
                for (int i = 0; i < secQuestions.length; i++) {
                    if (secQuestions[i].equals(f.mRecoverQuestion)) {
                        secqIndex = i;
                        break;
                    }
                }
                f.mSoundManager.playButtonClick();
                f.client().resetPassword(f.mRecoverUser, secqIndex, ans.trim(), pw);
                f.showLoading(true);
            });
            p.addView(go, marginTop(c, 18));
        }

        f.mCard.addView(p);
    }

    // ------------------------------------------------------------------ browser

    static void buildBrowser(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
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
        // Debounced live search — mSearchText must follow typing or the
        // periodic refresher keeps listing the unfiltered rooms.
        final Runnable[] searchDebounce = new Runnable[1];
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable s) {
                f.mSearchText = s.toString().trim();
                if (searchDebounce[0] != null) f.mUi.removeCallbacks(searchDebounce[0]);
                searchDebounce[0] = () -> {
                    if (f.mScreen == NetplayOnlineFlowDialogFragment.Screen.BROWSER)
                        f.client().listRooms(f.mSearchText);
                };
                f.mUi.postDelayed(searchDebounce[0], 350);
            }
        });
        TextView clear = NetplayUiKit.button(c, "✕", NetplayUiKit.BTN_GHOST, v -> {
            search.setText("");
            f.mSearchText = "";
            f.client().listRooms("");
        });
        LinearLayout.LayoutParams cl = lp(NetplayUiKit.dpI(c, 44), ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        searchRow.addView(clear, cl);
        p.addView(searchRow, marginTop(c, 12));

        if(TekkenFriends.active(c)) TekkenAdCheck.attach(c,p,f.client());
        // create room button
        TextView create = NetplayUiKit.button(c, "＋  اتاق جدید", NetplayUiKit.BTN_ACCENT, v ->
                f.showScreen(NetplayOnlineFlowDialogFragment.Screen.CREATE));
        GradientDrawable createBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFFFB34C, 0xFFFFDB7A});
        createBg.setCornerRadius(NetplayUiKit.dpI(c, 16));
        create.setBackground(NetplayUiKit.ripple(c, createBg));
        create.setTextColor(0xFF322000);
        if(f.client().social!=null){
            LinearLayout actions=row(c);
            actions.addView(create,lp(0,-2,1f));
            f.socialButton=NetplayUiKit.button(c,f.fIncomingLabel(),NetplayUiKit.BTN_GHOST,v->f.goFriends(f.mScreen));
            actions.addView(f.socialButton,lp(0,-2,1f));
            p.addView(actions,marginTop(c,10));
        }else p.addView(create, marginTop(c, 12));
        TextView logs = NetplayUiKit.button(c, "گزارش اتصال", NetplayUiKit.BTN_GHOST,
                v -> f.client().showReport(c));
        p.addView(logs, marginTop(c, 6));

        // room list
        f.mRoomList = column(c);
        p.addView(f.mRoomList, marginTop(c, 8));
        f.catalog=new GameCatalog(f,c,p);
        TekkenPlacements.lobby(f.requireActivity(),p);
    }

    static void renderRooms(NetplayOnlineFlowDialogFragment f, JSONArray rooms) {
        if (f.mRoomList == null) return;
        f.mRoomList.removeAllViews();
        Context c = f.requireContext();
        int added = 0;
        for (int i = 0; i < rooms.length(); i++) {
            JSONObject r = rooms.optJSONObject(i);
            if (r == null) continue;
            f.mRoomList.addView(roomCard(f, c, r), marginTop(c, 10));
            added++;
        }
        if (added == 0) {
            // Empty state so the screen never looks broken
            TextView empty = NetplayUiKit.label(c, "اتاقی پیدا نشد — اولین اتاق را بساز!",
                    13, NetplayUiKit.T.txt3, "Medium");
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, NetplayUiKit.dpI(c, 32), 0, NetplayUiKit.dpI(c, 32));
            f.mRoomList.addView(empty, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static LinearLayout roomCard(NetplayOnlineFlowDialogFragment f, Context c, JSONObject r) {
        String code = r.optString("code", "");
        String game = r.optString("game", "");
        boolean priv = r.optBoolean("priv", false);
        boolean started = r.optBoolean("started", false);
        boolean spectOk = r.optBoolean("spect_ok", true);
        int players = r.optInt("count", 0);
        int capacity = r.optInt("cap", 2);
        int ping = r.optInt("ping", -1);
        String host = r.optString("owner", "");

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
            TextView privView = NetplayUiKit.chip(c, "خصوصی", NetplayUiKit.T.txt3);
            top.addView(privView, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(top, marginTop(c, 4));

        LinearLayout info = row(c);
        info.addView(NetplayUiKit.label(c, game + (r.optBoolean("single") ? " • داستانی و تغییر دسته" : " • چندنفره"), 12, NetplayUiKit.T.txt, "Medium"),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(NetplayUiKit.label(c, host + " • " + players + "/" + capacity, 11, NetplayUiKit.T.txt2, "Regular"));
        if (ping >= 0) {
            TextView pingView = NetplayUiKit.label(c, ping + " ms", 11, pingDotColor(ping), "Medium");
            info.addView(pingView, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(info, marginTop(c, 4));

        TextView join;
        if (started && players < capacity && r.optBoolean("join_live")) {
            join = NetplayUiKit.button(c, "درخواست ادامه بازی", NetplayUiKit.BTN_GREEN,
                    v -> joinPrompt(f, r, "player"));
        } else if (started) {
            join = NetplayUiKit.button(c, "بازی در حال اجراست…", NetplayUiKit.BTN_GHOST, v -> { });
            join.setEnabled(false);
        } else {
            join = NetplayUiKit.button(c, "ورود به اتاق", NetplayUiKit.BTN_ACCENT,
                    v -> joinPrompt(f, r, "player"));
        }
        card.addView(join, marginTop(c, 12));

        return card;
    }

    // ------------------------------------------------------------------ join prompt

    static void joinPrompt(NetplayOnlineFlowDialogFragment f, JSONObject r) {
        joinPrompt(f, r, "player");
    }

    static void joinPrompt(NetplayOnlineFlowDialogFragment f, JSONObject r, String role) {
        String code = r.optString("code", "");
        String game = r.optString("game", "");
        boolean priv = r.optBoolean("priv", false);
        f.mRoomPassword = "";
        if (priv) {
            f.showMini("اتاق خصوصی", "رمز اتاق «" + game + "» را وارد کن:",
                    "رمز اتاق", role.equals("spectator") ? "تماشا" : "ورود", () -> {
                        EditText et = f.mMiniInput;
                        if (et != null) {
                            String pw = et.getText().toString();
                            f.mRoomPassword = pw;
                            f.client().joinRoom(code, pw, role);
                            f.showLoading(true);
                        }
                    }, "انصراف", null);
        } else {
            f.client().joinRoom(code, "", role);
            f.showLoading(true);
        }
    }

    // ------------------------------------------------------------------ create

    static void buildCreate(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);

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

        int count=f.client().naturalPlayers;
        final int maxSeats=Math.min(4,Math.max(2,count));
        final int[] selectedSeats={maxSeats};
        android.widget.RadioGroup modes = new android.widget.RadioGroup(c);
        modes.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        android.widget.RadioButton multi = new android.widget.RadioButton(c);
        android.widget.RadioButton story = new android.widget.RadioButton(c);
        multi.setText("چندنفره • هر بازیکن یک دسته");
        story.setText("داستانی • دو نفر با امکان تغییر دسته");
        for (android.widget.RadioButton mode : new android.widget.RadioButton[]{multi,story}) {
            if (count==1 && mode==multi) continue;
            mode.setId(View.generateViewId());
            mode.setTextColor(NetplayUiKit.T.txt);
            mode.setButtonTintList(android.content.res.ColorStateList.valueOf(NetplayUiKit.T.acc1));
            mode.setTextSize(14);
            mode.setMinHeight(NetplayUiKit.dpI(c,44));
            modes.addView(mode);
        }
        modes.check(count==1 ? story.getId() : multi.getId());
        p.addView(modes,marginTop(c,12));
        TextView capacity=new TextView(c);
        capacity.setGravity(Gravity.CENTER);
        capacity.setTextSize(15);
        capacity.setTextColor(0xffffd36a);
        capacity.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.addView(capacity,marginTop(c,12));
        LinearLayout seats=row(c);
        seats.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        p.addView(seats,marginTop(c,6));
        Runnable paintSeats=()->{
            boolean shared=story.isChecked();
            capacity.setText(shared?"ظرفیت داستانی  •  ۲ نفر با یک دسته":maxSeats==2?"ظرفیت اتاق  •  ۲ نفر":"تعداد بازیکنان اتاق");
            seats.removeAllViews();
            seats.setVisibility(shared?View.GONE:View.VISIBLE);
            if(shared)return;
            for(int i=2;i<=maxSeats;i++){
                final int n=i;
                boolean checked=n==selectedSeats[0];
                TextView chip=new TextView(c);
                chip.setText((checked?"✓  ":"")+new String[]{"","","۲ نفر","۳ نفر","۴ نفر"}[n]);
                chip.setGravity(Gravity.CENTER);
                chip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                chip.setTextSize(15);
                chip.setTextColor(checked?0xff152036:0xffe6f0ff);
                chip.setSelected(checked);
                android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
                bg.setColor(checked?0xffffc442:0xff253652);
                bg.setStroke(NetplayUiKit.dpI(c,2),checked?0xffffdf87:0xff5476a6);
                bg.setCornerRadius(NetplayUiKit.dpI(c,13));
                chip.setBackground(bg);
                chip.setOnClickListener(v->{selectedSeats[0]=n;seats.post((Runnable)seats.getTag());});
                LinearLayout.LayoutParams opt=new LinearLayout.LayoutParams(0,NetplayUiKit.dpI(c,48),1f);
                opt.setMarginStart(NetplayUiKit.dpI(c,3));
                opt.setMarginEnd(NetplayUiKit.dpI(c,3));
                seats.addView(chip,opt);
            }
        };
        seats.setTag(paintSeats);
        modes.setOnCheckedChangeListener((group,id)->paintSeats.run());
        paintSeats.run();

        TextView go = NetplayUiKit.button(c, f.inviteAfterCreate==null?"ساخت اتاق":"ساخت و دعوت "+f.inviteAfterCreate, NetplayUiKit.BTN_ACCENT, v -> {
            String g = game.getText().toString().trim();
            if (g.isEmpty()) g = "بازی";
            boolean priv = privSwitch.isChecked();
            String pw = priv ? pass.getText().toString() : "";
            f.mSoundManager.playRoomCreated();
            f.client().createRoom(priv, pw, story.isChecked()?2:selectedSeats[0], g, false,story.isChecked());
            f.showLoading(true);
        });
        p.addView(go, marginTop(c, 16));
        ScrollView form = new ScrollView(c);
        form.addView(p);
        f.mCard.addView(form);
    }

    // ------------------------------------------------------------------ room

    static void buildRoom(NetplayOnlineFlowDialogFragment f) {
        final Context c = f.requireContext();
        JSONObject rs = f.mRoomState;
        if (rs == null) {
            f.resetTo(NetplayOnlineFlowDialogFragment.Screen.BROWSER);
            return;
        }
        String code = rs.optString("code", "");
        String game = rs.optString("game", "");
        boolean started = rs.optBoolean("started", false);
        boolean host = f.isMeHost();
        String role = f.myRole();
        f.mStartBtn = f.mReadyBtn = null;
        f.mBuiltRole = role;
        f.mRoomViewCode = code; // used to skip full rebuilds on room-state updates
        f.mBuiltAsHost = host;  // host migration -> rebuild so the new host gets start controls

        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 20);
        p.setPadding(pad, pad, pad, pad);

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
            f.mRoomStartedChip = live;
            info.addView(live, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        p.addView(info, marginTop(c, 8));

        // live occupancy summary: players / capacity / spectators
        TextView summary = NetplayUiKit.label(c, "", 11.5f, NetplayUiKit.T.txt2, "Medium");
        f.mRoomSummary = summary;
        p.addView(summary, marginTop(c, 2));

        // members: one horizontal strip - everyone's name side by side
        android.widget.HorizontalScrollView stripScroll = new android.widget.HorizontalScrollView(c);
        stripScroll.setHorizontalScrollBarEnabled(false);
        f.mMembersStrip = row(c);
        stripScroll.addView(f.mMembersStrip, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(stripScroll, marginTop(c, 12));

        // info + host actions for the member tapped in the strip (filled on demand)
        f.mMemberActions = row(c);
        f.mMemberActions.setGravity(Gravity.CENTER_VERTICAL);
        f.mMemberActions.setVisibility(View.GONE);
        p.addView(f.mMemberActions, marginTop(c, 8));

        // rejoin: this device dropped from a running game and came back
        { // The exit acknowledgement may arrive after the room view is built.
            TextView rejoin = NetplayUiKit.button(c, "پیوستن مجدد", NetplayUiKit.BTN_GREEN, v -> {
                if (f.mRoomState != null && f.mRoomState.optBoolean("priv")
                        && f.client().lastRoomPassword().isEmpty()) {
                    f.showMini("اتاق خصوصی", "رمز اتاق را وارد کن:", null, "بازگشت", () -> {
                        if (f.mMiniInput == null) return;
                        f.client().setLastRoomPassword(f.mMiniInput.getText().toString());
                        f.client().rejoin();
                        f.showLoading(true);
                    }, "انصراف", null);
                    return;
                }
                f.client().rejoin();
                f.showLoading(true);
            });
            rejoin.setVisibility(f.isMyRejoin() ? View.VISIBLE : View.GONE);
            f.mReEnterBtn = rejoin;
            p.addView(rejoin, marginTop(c, 10));
        }

        f.updateRoomMembers();

        // chat - takes all the remaining height and really scrolls
        f.mChatScroll = new ScrollView(c);
        f.mChatList = column(c);
        f.mChatScroll.addView(f.mChatList);
        LinearLayout chatBox = column(c);
        chatBox.setBackground(NetplayUiKit.glassBg(c, 16));
        int mp = NetplayUiKit.dpI(c, 10);
        chatBox.setPadding(mp, mp, mp, mp);
        chatBox.addView(f.mChatScroll,
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams cbl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        cbl.topMargin = NetplayUiKit.dpI(c, 10);
        p.addView(chatBox, cbl);

        // input - pinned to the bottom, like a regular chat app
        LinearLayout inputRow = row(c);
        inputRow.setGravity(Gravity.BOTTOM);
        final EditText input = NetplayUiKit.input(c, "پیام…", false);
        input.setMaxLines(3);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "➤", NetplayUiKit.BTN_ACCENT, v -> {
            String text = input.getText().toString().trim();
            if (!text.isEmpty()) {
                f.client().chat(text);
                input.setText("");
            }
        });
        inputRow.addView(f.client().voice.button(c,false));
        inputRow.addView(send, lp(NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(inputRow, marginTop(c, 10));

        // controls - one row under the input
        LinearLayout ctl = row(c);
        if (host) {
            TextView start = NetplayUiKit.button(c, started ? "شروع مجدد" : "شروع بازی",
                    NetplayUiKit.BTN_ACCENT, v -> {
                f.client().preflight(c, () -> { if (f.isAdded() && v == f.mStartBtn && v.isAttachedToWindow() && f.isMeHost()) f.client().startGame(); });
            });
            f.mStartBtn = start;
            LinearLayout.LayoutParams stl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            stl.setMarginEnd(NetplayUiKit.dpI(c, 8));
            ctl.addView(start, stl);
            TextView close = NetplayUiKit.button(c, "بستن اتاق", NetplayUiKit.BTN_DANGER, v -> {
                f.client().closeRoom();
            });
            ctl.addView(close, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            if (!role.equals("spectator")) {
                TextView readyBtn = NetplayUiKit.button(c, "", NetplayUiKit.BTN_ACCENT, v -> {
                    // the server broadcasts room_state; the button refreshes there
                    if (f.isMeReady()) f.client().setReady(false);
                    else f.client().preflight(c, () -> { if (f.isAdded() && v == f.mReadyBtn && v.isAttachedToWindow() && !f.isMeHost() && !f.isMeReady()) f.client().setReady(true); });
                });
                NetplayUiKit.styleReady(readyBtn, c, f.isMeReady());
                f.mReadyBtn = readyBtn;
                LinearLayout.LayoutParams rl = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rl.setMarginEnd(NetplayUiKit.dpI(c, 8));
                ctl.addView(readyBtn, rl);
            }
            if (role.equals("spectator")) {
                TextView req = NetplayUiKit.button(c, "درخواست ارتقا", NetplayUiKit.BTN_GHOST, v -> {
                    f.client().promoteRequest();
                    f.toast("درخواست ارتقا ارسال شد");
                });
                LinearLayout.LayoutParams rql = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rql.setMarginEnd(NetplayUiKit.dpI(c, 8));
                ctl.addView(req, rql);
            }
            TextView leave = NetplayUiKit.button(c, "خروج از اتاق", NetplayUiKit.BTN_GHOST, v -> {
                f.client().leaveRoom();
            });
            ctl.addView(leave, role.equals("spectator")
                    ? lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        p.addView(ctl, marginTop(c, 10));

        // The panel needs a definite height, otherwise the weighted chat box
        // would only wrap its content instead of filling the screen.
        f.mCard.addView(p, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    static void updateRoomMembers(NetplayOnlineFlowDialogFragment f) {
        if (f.mMembersStrip == null) return;
        f.mMembersStrip.removeAllViews();
        Context c = f.requireContext();
        JSONObject rs = f.mRoomState;
        if (rs == null) return;
        JSONArray members = rs.optJSONArray("members");
        if (members == null) return;

        // the host changed (migration): rebuild so the new host sees the
        // start controls instead of the ready toggle
        if (f.isMeHost() != f.mBuiltAsHost || !f.myRole().equals(f.mBuiltRole)) {
            f.renderScreen(NetplayOnlineFlowDialogFragment.Screen.ROOM);
            return;
        }

        // keep the "in game" chip in sync with the latest state
        if (f.mRoomStartedChip != null)
            f.mRoomStartedChip.setVisibility(rs.optBoolean("started", false) ? View.VISIBLE : View.GONE);

        // refresh the occupancy summary and the restart label
        if (f.mRoomSummary != null) {
            int players = 0, specs = 0;
            for (int i = 0; i < members.length(); i++) {
                JSONObject m = members.optJSONObject(i);
                if (m == null) continue;
                if ("spectator".equals(m.optString("role", "player"))) specs++;
                else players++;
            }
            f.mRoomSummary.setText(players + "/" + rs.optInt("cap", players) + " بازیکن • "
                    + specs + " تماشاگر");
        }
        if (f.mStartBtn != null) {
            boolean startedNow = rs.optBoolean("started", false);
            f.mStartBtn.setText(startedNow ? "شروع مجدد" : "شروع بازی");
        }

        // keep the rejoin button in sync with the latest state
        if (f.mReEnterBtn != null) {
            f.mReEnterBtn.setVisibility(f.isMyRejoin() ? View.VISIBLE : View.GONE);
            if (!f.isMyRejoin()) f.showLoading(false);
        }

        // keep the ready toggle in sync with the latest state
        if (f.mReadyBtn != null) {
            boolean ready = f.isMeReady();
            NetplayUiKit.styleReady(f.mReadyBtn, c, ready);
        }

        // everyone's name side by side, in one horizontally scrolling row
        for (int i = 0; i < members.length(); i++) {
            JSONObject m = members.optJSONObject(i);
            if (m == null) continue;
            LinearLayout chip = memberChip(f, c, m);
            LinearLayout.LayoutParams clp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMarginStart(NetplayUiKit.dpI(c, 6));
            f.mMembersStrip.addView(chip, clp);
        }

        // keep the action row in sync with the (possibly changed) member list
        if (f.mMemberActions == null || f.mMemberActionTarget.isEmpty()) {
            if (f.mMemberActions != null) f.mMemberActions.setVisibility(View.GONE);
        } else {
            fillMemberActions(f, f.mMemberActionTarget);
        }
    }

    /** One pill in the members strip: avatar + name + host / spectator / ready mark. */
    private static LinearLayout memberChip(NetplayOnlineFlowDialogFragment f, Context c, JSONObject m) {
        final String un = m.optString("username", "");
        String disp = m.optString("display", "");
        int color = NetplayUiKit.colorFor(un);

        LinearLayout chip = row(c);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackground(NetplayUiKit.ripple(c, NetplayUiKit.glassBg(c, 999)));
        int hp = NetplayUiKit.dpI(c, 10);
        chip.setPadding(hp, NetplayUiKit.dpI(c, 5), hp, NetplayUiKit.dpI(c, 5));

        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1),
                color, NetplayUiKit.shade(color, 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 26), NetplayUiKit.dpI(c, 26));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 7));
        chip.addView(av, avp);

        TextView name = NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 12.5f, color, "Bold");
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setMaxWidth(NetplayUiKit.dpI(c, 156));
        chip.addView(name);

        // host is always ready; the host mark already says so
        boolean offline = m.optBoolean("offline", false);
        boolean spectator = "spectator".equals(m.optString("role", "player"));
        String mark = offline ? "  قطع"
                : m.optBoolean("host", false) ? "👑"
                : spectator ? "  تماشاگر"
                : "";
        if (mark.isEmpty()) {
            int size = NetplayUiKit.dpI(c, 20);
            LinearLayout.LayoutParams status = lp(size, size);
            status.setMarginStart(NetplayUiKit.dpI(c, 5));
            chip.addView(NetplayUiKit.readiness(c, m.optBoolean("ready", false)), status);
        }
        if (!mark.isEmpty())
            chip.addView(NetplayUiKit.label(c, mark, 11,
                    offline ? NetplayUiKit.T.red
                            : spectator ? NetplayUiKit.T.txt3 : NetplayUiKit.T.green1, "Medium"));

        // tap -> info (ping) and, for the host, kick / promote
        chip.setOnClickListener(v -> {
            if (un.equals(f.mMemberActionTarget)) {
                f.mMemberActionTarget = "";
                if (f.mMemberActions != null) f.mMemberActions.setVisibility(View.GONE);
            } else {
                f.mMemberActionTarget = un;
                fillMemberActions(f, un);
            }
        });
        return chip;
    }

    /** Fills the action row for a member tapped in the strip. */
    private static void fillMemberActions(NetplayOnlineFlowDialogFragment f, String username) {
        if (f.mMemberActions == null) return;
        Context c = f.requireContext();
        LinearLayout box = f.mMemberActions;
        box.removeAllViews();

        JSONObject target = null;
        JSONArray members = f.mRoomState == null ? null : f.mRoomState.optJSONArray("members");
        if (members != null) {
            for (int i = 0; i < members.length(); i++) {
                JSONObject m = members.optJSONObject(i);
                if (m != null && username.equals(m.optString("username", ""))) {
                    target = m;
                    break;
                }
            }
        }
        if (target == null) {
            // that member left the room - drop the selection
            f.mMemberActionTarget = "";
            box.setVisibility(View.GONE);
            return;
        }

        boolean self = username.equals(f.client().savedUsername());
        String disp = target.optString("display", "");

        // host: approve a queued promotion request
        boolean requested = false;
        JSONArray preqs = f.mRoomState == null ? null : f.mRoomState.optJSONArray("preqs");
        if (preqs != null) {
            for (int i = 0; i < preqs.length(); i++) {
                if (username.equals(preqs.optString(i, ""))) {
                    requested = true;
                    break;
                }
            }
        }
        if (f.isMeHost() && requested) {
            TextView approve = NetplayUiKit.button(c, "موافقت", NetplayUiKit.BTN_GREEN,
                    v -> f.client().promote(username));
            LinearLayout.LayoutParams apl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            apl.setMarginStart(NetplayUiKit.dpI(c, 8));
            box.addView(approve, apl);
        }

        TextView info = NetplayUiKit.label(c, disp.isEmpty() ? username : disp, 13, userTextColor(username), "Bold");
        info.setMaxLines(1);
        info.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(info, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int pingVal = target.optInt("ping", -1);
        TextView ping = NetplayUiKit.label(c, pingVal >= 0 ? pingVal + " ms" : "—", 11,
                pingDotColor(pingVal), "Medium");
        LinearLayout.LayoutParams pl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pl.setMarginStart(NetplayUiKit.dpI(c, 8));
        box.addView(ping, pl);

        if (f.isMeHost() && !self) {
            TextView kick = NetplayUiKit.button(c, "اخراج", NetplayUiKit.BTN_DANGER,
                    v -> f.client().kick(username));
            LinearLayout.LayoutParams kl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            kl.setMarginStart(NetplayUiKit.dpI(c, 8));
            box.addView(kick, kl);

            if (!target.optBoolean("host", false)) {
                TextView prom = NetplayUiKit.button(c, "ارتقا", NetplayUiKit.BTN_GHOST,
                        v -> f.client().promote(username));
                LinearLayout.LayoutParams prl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                prl.setMarginStart(NetplayUiKit.dpI(c, 8));
                box.addView(prom, prl);
            }
        }

        // add friend (anyone except me) and host transfer (host, before start)
        if (!self) {
            TextView addFriend = NetplayUiKit.button(c, "👤 دوستی", NetplayUiKit.BTN_GHOST,
                    v -> {
                        f.client().friendAdd(username);
                        f.toast("درخواست دوستی ارسال شد");
                    });
            LinearLayout.LayoutParams afl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            afl.setMarginStart(NetplayUiKit.dpI(c, 8));
            box.addView(addFriend, afl);
        }
        boolean startedRoom = f.mRoomState != null && f.mRoomState.optBoolean("started", false);
        if (f.isMeHost() && !self && !target.optBoolean("host", false) && !startedRoom) {
            TextView mkHost = NetplayUiKit.button(c, "👑 میزبان", NetplayUiKit.BTN_GREEN,
                    v -> f.client().makeHost(username));
            LinearLayout.LayoutParams mhl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mhl.setMarginStart(NetplayUiKit.dpI(c, 8));
            box.addView(mkHost, mhl);
        }
        box.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ chat

    static void appendBubbleView(NetplayOnlineFlowDialogFragment f, JSONObject msg) {
        if (f.mChatList == null) return;
        // keep the message so re-rendering the room restores the chat
        f.mChatMsgs.add(msg);
        appendChatBubble(f, msg, f.mChatList, f.mChatScroll, false);
    }

    /** Sender's own color (same palette/hash as the server), darkened on light themes. */
    private static int userTextColor(String username) {
        int col = NetplayUiKit.colorFor(username);
        return "light".equals(NetplayUiKit.mode) ? NetplayUiKit.shade(col, 0.62f) : col;
    }

    /**
     * One chat bubble. Identity comes from "from_user" (username): the server sends
     * "from" as the DISPLAY name, so it must never be compared against the username.
     * Name and text are drawn in the sender's own color.
     */
    private static void appendChatBubble(NetplayOnlineFlowDialogFragment f, JSONObject msg,
                                         LinearLayout list, ScrollView scroll, boolean dm) {
        if (list == null) return;
        Context c = f.requireContext();
        String from = msg.optString("from_user", msg.optString("from", ""));
        String fromDisp = msg.optString("from", from);
        String text = msg.optString("text", "");
        boolean me = from.equals(f.client().savedUsername());
        boolean system = "system".equals(from);
        int color = system ? 0xFF9AA3B5 : userTextColor(from);

        LinearLayout bubble = new LinearLayout(c);
        bubble.setOrientation(LinearLayout.VERTICAL);
        // one uniform column: every user's messages fall under each other
        bubble.setGravity(Gravity.START);
        int mp = NetplayUiKit.dpI(c, 12);
        bubble.setPadding(mp, mp, mp, mp);

        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(NetplayUiKit.dp(c, 16));
        g.setColor(NetplayUiKit.T.glass);
        // own messages get a stroke in the own color; system notices no border
        g.setStroke(NetplayUiKit.dpI(c, system ? 0 : (me ? 2 : 1)),
                system ? 0x00000000 : (me ? NetplayUiKit.colorFor(from) : NetplayUiKit.T.strokeSoft));
        bubble.setBackground(g);

        LinearLayout.LayoutParams bl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.gravity = dm && me ? Gravity.END : Gravity.START;
        bl.setMargins(NetplayUiKit.dpI(c, 48), NetplayUiKit.dpI(c, 4),
                NetplayUiKit.dpI(c, 48), NetplayUiKit.dpI(c, 4));
        list.addView(bubble, bl);

        if (!me && !system) {
            TextView name = NetplayUiKit.label(c, fromDisp.isEmpty() ? from : fromDisp, 10, color, "Bold");
            name.setPadding(NetplayUiKit.dpI(c, 4), 0, 0, NetplayUiKit.dpI(c, 2));
            bubble.addView(name);
        }
        TextView txt = NetplayUiKit.label(c, text, 13.5f, color, "Regular");
        txt.setPadding(NetplayUiKit.dpI(c, 4), NetplayUiKit.dpI(c, 2), NetplayUiKit.dpI(c, 4), 0);
        bubble.addView(txt);
        if(dm && f.client().social!=null){
            bubble.setTag(text);
            bubble.setOnLongClickListener(v->{
                android.content.ClipboardManager cm=(android.content.ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("پیام",text));
                f.toast("پیام کپی شد");return true;
            });
            long time=msg.optLong("ts");
            if(time<100000000000L)time*=1000;
            String stamp=time<=0?"":android.text.format.DateFormat.format(android.text.format.DateUtils.isToday(time)?"HH:mm":"MM/dd  HH:mm",time).toString();
            bubble.addView(NetplayUiKit.label(c,stamp+(me?(msg.optBoolean("read")?" • خوانده شد":msg.optBoolean("delivered")?" • تحویل شد":msg.optBoolean("offline")?" • در صف تحویل":" • ارسال شد"):""),10,NetplayUiKit.T.txt2,"Regular"));
        }

        if(dm&&f.client().social!=null){
            f.client().social.pro.bubble(f,msg,bubble,txt,me);
            if(list.isShown()&&!me){bubble.setAlpha(0f);bubble.setTranslationY(mp);bubble.animate().alpha(1f).translationY(0).setDuration(170).start();}
        }
        if (scroll != null && (!dm || me || !scroll.canScrollVertically(1))) {
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    // ------------------------------------------------------------------ DM

    static void appendDmBubble(NetplayOnlineFlowDialogFragment f, JSONObject msg) {
        if (f.mDmList == null) return;
        appendChatBubble(f, msg, f.mDmList, f.mDmScroll, true);
    }

    // ------------------------------------------------------------------ theme panel

    static void buildTheme(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);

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
        TekkenFriends h=f.client().social;
        if(h!=null){
            p.setPadding(pad/2,0,pad/2,pad/2);
            p.removeView(fs);
            android.widget.FrameLayout floatBox=new android.widget.FrameLayout(c);
            floatBox.addView(fs,new android.widget.FrameLayout.LayoutParams(-1,-1));
            fs.setPadding(0,0,0,NetplayUiKit.dpI(c,62));fs.setClipToPadding(false);
            addRow.removeView(add);
            int size=NetplayUiKit.dpI(c,50);
            android.widget.FrameLayout.LayoutParams fab=new android.widget.FrameLayout.LayoutParams(size,size,Gravity.BOTTOM|Gravity.END);
            fab.setMargins(10,6,10,8);
            add.setGravity(Gravity.CENTER);add.setPadding(0,0,0,0);add.setTextSize(25);add.setTextColor(android.graphics.Color.WHITE);
            add.setBackground(h.pro.bg(0xff6863fb,0xff07a7ce,50));add.setElevation(NetplayUiKit.dpI(c,7));
            add.setContentDescription("افزودن دوست");
            add.setOnClickListener(v->{
                EditText username=NetplayUiKit.input(c,"نام کاربری دوست",false);username.setText(et.getText());
                new android.app.AlertDialog.Builder(c).setTitle("درخواست دوستی").setView(username).setNegativeButton("انصراف",null)
                  .setPositiveButton("ارسال",(d,i)->{f.doFriendAdd(username.getText().toString());et.setText("");}).show();
            });
            floatBox.addView(add,fab);p.addView(floatBox,fsl);
            et.setHint("جستجو در دوستان و درخواست‌ها");
            et.setText(h.query);
            et.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence a,int b,int x,int y){}
                public void onTextChanged(CharSequence a,int b,int x,int y){}
                public void afterTextChanged(android.text.Editable a){h.query=a.toString().trim();h.refresh(f);}
            });
            h.refresh(f);
        }
    }

    static void renderFriends(NetplayOnlineFlowDialogFragment f, JSONObject data) {
        if (f.mFriendsList == null) return;
        f.mFriendsList.removeAllViews();
        Context c = f.requireContext();
        TekkenFriends hub=f.client().social;
        if(hub!=null && hub.render(f,data))return;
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

    static LinearLayout friendRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject fr) {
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

        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0,disp.offsetByCodePoints(0,1)), NetplayUiKit.colorFor(un),
                NetplayUiKit.shade(NetplayUiKit.colorFor(un), 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 14, NetplayUiKit.T.txt, "Bold"));

        LinearLayout meta = row(c);
        TextView stateView;
        int stateColor;
        switch (state) {
            case "online":
                stateView = NetplayUiKit.label(c, "آنلاین", 11, NetplayUiKit.T.green1, "Medium");
                break;
            case "room":
                stateView = NetplayUiKit.label(c, "در اتاق", 11, NetplayUiKit.T.acc1, "Medium");
                break;
            case "playing":
                stateView = NetplayUiKit.label(c, "در بازی", 11, NetplayUiKit.T.red, "Medium");
                break;
            default:
                stateView = NetplayUiKit.label(c, "آفلاین", 11, NetplayUiKit.T.txt3, "Regular");
                break;
        }
        meta.addView(stateView);
        meta.addView(NetplayUiKit.label(c, "@" + un, 11, NetplayUiKit.T.txt2, "Regular"));
        col.addView(meta);

        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 10));
        card.addView(col, ncl2);

        TekkenFriends h=f.client().social;
        if(h!=null){
            int n=h.number("new:"+un);
            card.setBackground(h.pro.bg(0xff1a2841,0xff182336,17));
            ((TextView)col.getChildAt(0)).setTextColor(0xfff0f5ff);
            stateView.setTextColor(Pro447.color(fr));
            if(n>0){TextView badge=h.pro.label(c,String.valueOf(n),11,0xffffffff);badge.setBackground(h.pro.bg(0xffed345c,0xffc8294b,18));card.addView(badge,lp(h.pro.d(27),h.pro.d(27)));}
            if(h.plus.enabled){
                ((TextView)col.getChildAt(0)).setText(Social447.label(fr));
                stateView.setText(Social447.detail(fr));
                meta.setOrientation(LinearLayout.VERTICAL);
            }
            card.setOnClickListener(v->{if(h.page.equals("پیام‌ها"))h.open(f,fr);else h.profile(f,fr);});
            av.setOnClickListener(v->h.profile(f,fr));
            if(h.flag("mute:"+un))stateView.append(" • بی‌صدا");
            card.setPadding(pad/2,pad,pad/2,pad);
            if(h.flag("pin:"+un))((TextView)col.getChildAt(0)).append("  📌");
            if(h.flag("fav:"+un))((TextView)col.getChildAt(0)).append("  ★");
            JSONArray a=h.list("dm:"+un);
            JSONObject last=a.optJSONObject(a.length()-1);
            String draft=h.drafts.get(h.key("draft:"+un));
            if(last!=null || draft!=null){
                TextView preview=NetplayUiKit.label(c,draft!=null?"پیش‌نویس • "+draft:(un.equals(last.optString("from_user"))?"":"شما • ")+last.optString("text"),12,NetplayUiKit.T.txt2,"Regular");
                preview.setSingleLine(); preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(preview);
            }
            card.addView(NetplayUiKit.button(c,"پیام",n>0?NetplayUiKit.BTN_ACCENT:NetplayUiKit.BTN_GHOST,v->h.open(f,fr)),lp(-2,-2));
            if(fr.optBoolean("can_notify")||!TekkenFriends.status(fr).equals("آفلاین"))
                card.addView(NetplayUiKit.button(c,Social447.other(fr)?"بازی دوست":f.mRoomState==null&&fr.has("code")?"ورود":"دعوت",NetplayUiKit.BTN_ACCENT,v->h.invite(f,fr)),lp(-2,-2));
            return card;
        }
        // actions: DM, remove
        TextView dm = NetplayUiKit.button(c, "پیام", NetplayUiKit.BTN_GHOST, v -> {
            f.mDmWith = un;
            f.mDmDisplay = disp;
            f.showScreen(NetplayOnlineFlowDialogFragment.Screen.DM);
            // DM history will be loaded when screen opens (server pushes on dm)
        });
        LinearLayout.LayoutParams dmLp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dmLp.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(dm, dmLp);

        TextView remove = NetplayUiKit.button(c, "حذف", NetplayUiKit.BTN_DANGER, v -> {
            f.client().friendRemove(un);
            f.mSoundManager.playButtonClick();
        });
        LinearLayout.LayoutParams rmLp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rmLp.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(remove, rmLp);

        return card;
    }

    static LinearLayout requestRow(NetplayOnlineFlowDialogFragment f, Context c, JSONObject req) {
        String un = req.optString("username", "");
        String disp = req.optString("display", "");
        int color = NetplayUiKit.colorFor(un);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 16));
        int pad = NetplayUiKit.dpI(c, 12);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout av = NetplayUiKit.avatar(c, disp.isEmpty() ? "؟" : disp.substring(0, 1), color,
                NetplayUiKit.shade(color, 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, disp.isEmpty() ? un : disp, 14, NetplayUiKit.T.txt, "Bold"));
        col.addView(NetplayUiKit.label(c, "می‌خواهد دوست شما شود", 12, NetplayUiKit.T.txt2, "Regular"));
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 10));
        card.addView(col, ncl2);

        TextView accept = NetplayUiKit.button(c, "قبول", NetplayUiKit.BTN_ACCENT, v -> {
            f.client().friendAccept(un);
            f.mSoundManager.playButtonClick();
        });
        LinearLayout.LayoutParams al = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(accept, al);

        TextView decline = NetplayUiKit.button(c, "رد", NetplayUiKit.BTN_DANGER, v -> {
            f.client().friendDeny(un); if(f.client().social!=null)f.client().social.cancel("friend",un);
            f.mSoundManager.playButtonClick();
        });
        LinearLayout.LayoutParams dl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(decline, dl);

        return card;
    }

    static LinearLayout outgoingRow(NetplayOnlineFlowDialogFragment f, Context c, String un) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 16));
        int pad = NetplayUiKit.dpI(c, 12);
        card.setPadding(pad, pad, pad, pad);

        int color = NetplayUiKit.colorFor(un);
        LinearLayout av = NetplayUiKit.avatar(c, un.substring(0, 1), color,
                NetplayUiKit.shade(color, 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, un, 14, NetplayUiKit.T.txt, "Bold"));
        col.addView(NetplayUiKit.label(c, "درخواست ارسال شده", 12, NetplayUiKit.T.txt2, "Regular"));
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 10));
        card.addView(col, ncl2);

        TextView cancel = NetplayUiKit.button(c, "لغو", NetplayUiKit.BTN_GHOST, v -> {
            f.client().friendCancel(un);
            f.mSoundManager.playButtonClick();
        });
        LinearLayout.LayoutParams cl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(cancel, cl);

        return card;
    }

    static LinearLayout blockedRow(NetplayOnlineFlowDialogFragment f, Context c, String un) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(NetplayUiKit.glassBg(c, 16));
        int pad = NetplayUiKit.dpI(c, 12);
        card.setPadding(pad, pad, pad, pad);

        int color = NetplayUiKit.colorFor(un);
        LinearLayout av = NetplayUiKit.avatar(c, un.substring(0, 1), color,
                NetplayUiKit.shade(color, 0.72f));
        LinearLayout.LayoutParams avp = lp(NetplayUiKit.dpI(c, 40), NetplayUiKit.dpI(c, 40));
        avp.setMarginEnd(NetplayUiKit.dpI(c, 12));
        card.addView(av, avp);

        LinearLayout col = column(c);
        LinearLayout.LayoutParams ncl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncl.setMarginStart(NetplayUiKit.dpI(c, 12));
        col.addView(NetplayUiKit.label(c, un, 14, NetplayUiKit.T.txt, "Bold"));
        col.addView(NetplayUiKit.label(c, "مسدود شده", 12, NetplayUiKit.T.red, "Medium"));
        LinearLayout.LayoutParams ncl2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ncl2.setMarginStart(NetplayUiKit.dpI(c, 10));
        card.addView(col, ncl2);

        TextView unblock = NetplayUiKit.button(c, "باز کردن", NetplayUiKit.BTN_ACCENT, v -> {
            f.client().friendUnblock(un);
            f.mSoundManager.playButtonClick();
        });
        LinearLayout.LayoutParams ul = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ul.setMarginStart(NetplayUiKit.dpI(c, 8));
        card.addView(unblock, ul);

        return card;
    }

    // ------------------------------------------------------------------ DM screen

    static void buildDm(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        int pad = NetplayUiKit.dpI(c, 24);
        p.setPadding(pad, pad, pad, pad);

        // messages
        f.mDmScroll = new ScrollView(c);
        f.mDmList = column(c);
        f.mDmScroll.addView(f.mDmList);
        LinearLayout.LayoutParams dsl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        dsl.topMargin = NetplayUiKit.dpI(c, 12);
        p.addView(f.mDmScroll, dsl);

        // input
        LinearLayout inputRow = row(c);
        final EditText input = NetplayUiKit.input(c, "پیام…", false);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView send = NetplayUiKit.button(c, "➤", NetplayUiKit.BTN_ACCENT, v -> {
            String text = input.getText().toString().trim();
            if (!text.isEmpty()) {
                if(f.client().social!=null){
                    if(!f.client().social.send(f.mDmWith,text)){f.toast("اتصال و طول پیام را بررسی کن یا منتظر تأیید پیام قبلی بمان");return;}
                }else {f.client().dm(f.mDmWith, text);input.setText("");}
            }
        });
        if(f.client().social!=null){
            f.client().social.chatTools(f,p,input);
            if(f.client().social.plus.enabled)f.client().social.pro.chat(f,p,inputRow);
            p.setPadding(pad/2,0,pad/2,pad/2);
            inputRow.addView(NetplayUiKit.button(c,f.client().social.peer(f.mDmWith)!=null&&Social447.other(f.client().social.peer(f.mDmWith))?"بازی دوست":f.mRoomState==null&&f.client().social.peer(f.mDmWith)!=null&&f.client().social.peer(f.mDmWith).has("code")?"ورود":"دعوت",NetplayUiKit.BTN_GHOST,v->{
                JSONObject peer=f.client().social.peer(f.mDmWith);
                if(peer!=null)f.client().social.invite(f,peer);else f.toast("دوستت در فهرست نیست");
            }),lp(-2,-2));
        }
        inputRow.addView(send, lp(NetplayUiKit.dpI(c, 56), ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(inputRow, marginTop(c, 10));

        f.mCard.addView(p);
    }
}