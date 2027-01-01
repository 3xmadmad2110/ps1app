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
        l.setBaselineAligned(false);
        l.setGravity(Gravity.CENTER_VERTICAL);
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

        TextView title = NetplayUiKit.label(c, "انتخاب نوع بازی", 22, NetplayUiKit.T.txt, "Bold");
        title.setGravity(Gravity.CENTER);
        p.addView(title, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView sub = NetplayUiKit.label(c, f.mGame.isEmpty() ? "با دوستانت بازی کن" : f.mGame + " — با دوستانت بازی کن",
                13, NetplayUiKit.T.txt2, "Regular");
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = NetplayUiKit.dpI(c, 4);
        p.addView(sub, sl);

        // Only two options: Online multiplayer and LAN/Hotspot
        p.addView(gwCard(f, c, "🌐", "بازی آنلاین", "اتاق‌های سرور، چت، تماشاگر", true),
                marginTop(c, 24));
        p.addView(gwCard(f, c, "📶", "شبکهٔ محلی", "وای‌فای مشترک یا هات‌اسپات", false),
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

        LinearLayout welcome=row(c);welcome.setGravity(Gravity.CENTER_VERTICAL);
        welcome.setBackground(NetplayUiKit.glassBg(c,16));
        int gap=NetplayUiKit.dpI(c,12);welcome.setPadding(gap,gap,gap,gap);
        android.widget.ImageView logo=new android.widget.ImageView(c);
        logo.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        logo.setImageResource(R.drawable.ps1_cover);logo.setBackground(NetplayUiKit.opaqueBg(c,12));logo.setClipToOutline(true);
        welcome.addView(logo,lp(gap*4,gap*4));
        TextView intro=NetplayUiKit.label(c,"برای ورود به اتاق‌ها و گفت‌وگو با دوستان وارد حسابت شو.",13,NetplayUiKit.T.txt,"Medium");
        intro.setPadding(gap,0,0,0);welcome.addView(intro,lp(0,-2,1));p.addView(welcome);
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

        final EditText user = NetplayUiKit.input(c, "نام کاربری", false);
        user.setText(f.client().savedUsername());
        p.addView(user, marginTop(c, 16));
        final EditText pass = NetplayUiKit.input(c, "رمز عبور", true);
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

        ScrollView viewport=new ScrollView(c);
        viewport.setFillViewport(true);
        viewport.addView(p);f.mCard.addView(viewport,lp(-1,-1));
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

        ScrollView viewport=new ScrollView(c);
        viewport.setFillViewport(true);
        viewport.addView(p);f.mCard.addView(viewport,lp(-1,-1));
    }

    // ------------------------------------------------------------------ browser

    static void buildBrowser(NetplayOnlineFlowDialogFragment f, Context c) {
        LinearLayout p = column(c);
        if(TekkenFriends.active(c)){
            LinearLayout wallet=column(c);
            TextView time=NetplayUiKit.button(c,"زمان آنلاین و اشتراک",NetplayUiKit.BTN_GHOST,v->{
                boolean open=wallet.getVisibility()!=View.VISIBLE;
                wallet.setVisibility(open?View.VISIBLE:View.GONE);
                if(open)TekkenAdCheck.sync(c,f.client());
            });
            time.setTextColor("light".equals(NetplayUiKit.mode)?0xff734425:0xffffbf78);
            time.setCompoundDrawables(ArcadeUi.icon(c,"clock",time.getCurrentTextColor(),18),null,null,null);
            p.addView(time,marginTop(c,0));p.addView(wallet,marginTop(c,4));
            TekkenAdCheck.attach(c,wallet,f.client());wallet.setVisibility(f.arcWallet?View.VISIBLE:View.GONE);f.arcWallet=false;
        }
        LinearLayout actions=row(c);
        TextView quick=NetplayUiKit.button(c,"ورود سریع",NetplayUiKit.BTN_ACCENT,v->quickJoin(f));
        TextView create=NetplayUiKit.button(c,"ساخت اتاق",NetplayUiKit.BTN_GHOST,
            v->f.showScreen(NetplayOnlineFlowDialogFragment.Screen.CREATE));
        create.setTextColor(0xff29162a);
        create.setBackground(NetplayUiKit.ripple(c,ArcadeUi.surface(c,0xffffda70,0xffff9363,16)));
        quick.setCompoundDrawables(null,null,ArcadeUi.icon(c,"flash",quick.getCurrentTextColor(),18),null);
        create.setCompoundDrawables(null,null,ArcadeUi.icon(c,"plus",create.getCurrentTextColor(),18),null);
        actions.addView(quick,lp(0,-2,1));
        LinearLayout.LayoutParams cp=lp(0,-2,1);cp.setMarginStart(NetplayUiKit.dpI(c,8));
        actions.addView(create,cp);p.addView(actions,marginTop(c,6));
        LinearLayout filters=row(c);
        String[] names={"همه","آزاد","داستانی","در بازی"};
        TextView[] tabs=new TextView[4];
        for(int i=0;i<tabs.length;i++){
            int index=i;
            TextView b=NetplayUiKit.button(c,names[i],i==f.roomFilter?0:2,v->{
                f.roomFilter=index;
                for(int k=0;k<tabs.length;k++)NetplayUiKit.styleButton(tabs[k],c,k==index?0:2);
                if(f.visibleRooms!=null)renderRooms(f,f.visibleRooms);
            });
            b.setTextSize(12);b.setPadding(0,0,0,0);b.setMaxLines(2);
            b.setMinHeight(NetplayUiKit.dpI(c,46));b.setIncludeFontPadding(false);
            LinearLayout.LayoutParams fp=lp(0,-2,1);fp.setMarginEnd(NetplayUiKit.dpI(c,4));
            filters.addView(b,fp);tabs[i]=b;
        }
        p.addView(filters,marginTop(c,12));
        // search
        LinearLayout searchRow = row(c);
        final EditText search = NetplayUiKit.input(c, "جستجوی اتاق…", false);
        search.setText(f.mSearchText);
        searchRow.addView(search, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout options=column(c);
        View find=ArcadeUi.action(c,"search","جستجو و مرتب‌سازی",NetplayUiKit.BTN_GHOST,v->{
            f.roomSearch=!f.roomSearch;
            options.setVisibility(f.roomSearch?View.VISIBLE:View.GONE);
            if(f.roomSearch)search.requestFocus();
            else if(search.length()>0)search.setText("");
        });
        filters.addView(find,lp(NetplayUiKit.dpI(c,46),NetplayUiKit.dpI(c,46)));
        options.setVisibility(f.roomSearch||search.length()>0?View.VISIBLE:View.GONE);
        // Debounced live search — mSearchText must follow typing or the
        // periodic refresher keeps listing the unfiltered rooms.
        final Runnable[] searchDebounce = new Runnable[1];
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }
            @Override public void afterTextChanged(Editable s) {
                f.mSearchText = s.toString().trim();
                f.visibleRooms=null;
                if (searchDebounce[0] != null) f.mUi.removeCallbacks(searchDebounce[0]);
                searchDebounce[0] = () -> {
                    if (f.isAdded()&&search.isAttachedToWindow()&&f.mScreen == NetplayOnlineFlowDialogFragment.Screen.BROWSER)
                        f.client().listRooms(f.mSearchText);
                };
                f.mUi.postDelayed(searchDebounce[0], 350);
            }
        });
        TextView clear = NetplayUiKit.button(c, "✕", NetplayUiKit.BTN_GHOST, v -> {
            search.setText("");
        });
        LinearLayout.LayoutParams cl = lp(NetplayUiKit.dpI(c, 44), ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(NetplayUiKit.dpI(c, 8));
        searchRow.addView(clear, cl);
        clear.setContentDescription("پاک کردن جستجو");
        options.addView(searchRow,marginTop(c,6));
        LinearLayout tools=row(c);
        String[] sort={"پیشنهادی","کمترین پینگ","خلوت‌ترین"};
        TextView order=NetplayUiKit.button(c,sort[f.roomOrder],2,v->
            new android.app.AlertDialog.Builder(c).setTitle("ترتیب اتاق‌ها").setItems(sort,(dialog,k)->{
                f.roomOrder=k;((TextView)v).setText(sort[k]);
                if(f.visibleRooms!=null)renderRooms(f,f.visibleRooms);
            }).show());
        tools.addView(order,lp(0,-2,1));
        tools.addView(NetplayUiKit.button(c,"گزارش اتصال",2,v->f.client().showReport(c)),lp(0,-2,1));
        options.addView(tools,marginTop(c,6));p.addView(options,marginTop(c,0));
        // room list
        f.mRoomList = column(c);
        p.addView(f.mRoomList, marginTop(c, 8));
        f.catalog=new GameCatalog(f,c,p);
        f.catalog.lobbyAd=TekkenPlacements.lobby(f.requireActivity(),p);
    }

    static void renderRooms(NetplayOnlineFlowDialogFragment f, JSONArray rooms) {
        if (f.mRoomList == null) return;
        f.mRoomList.removeAllViews();
        Context c = f.requireContext();
        f.visibleRooms=rooms;
        java.util.ArrayList<JSONObject> results=new java.util.ArrayList<>();
        for(int i=0;i<rooms.length();i++){
            JSONObject r=rooms.optJSONObject(i);
            if(r!=null&&matches(r,f.roomFilter))results.add(r);
        }
        if(f.roomOrder!=0)java.util.Collections.sort(results,(a,b)->Integer.compare(rank(a,f.roomOrder),rank(b,f.roomOrder)));
        for(JSONObject r:results)f.mRoomList.addView(roomCard(f,c,r),marginTop(c,8));
        if(results.isEmpty()){
            String msg=f.roomFilter==0&&f.mSearchText.isEmpty()?"هنوز اتاقی نیست. اولین اتاق را بساز!":"اتاقی با این مشخصات پیدا نشد.";
            TextView empty=NetplayUiKit.label(c,msg,13,NetplayUiKit.T.txt2,"Medium");
            empty.setGravity(Gravity.CENTER);int d=NetplayUiKit.dpI(c,22);
            empty.setPadding(d,d,d,d);empty.setBackground(NetplayUiKit.glassBg(c,16));f.mRoomList.addView(empty);
        }
    }
    static boolean free(JSONObject r){
        return !r.optBoolean("priv")&&!r.optBoolean("started")&&!r.optString("code").isEmpty()
            &&r.optInt("count",0)<r.optInt("cap",2);
    }
    static boolean matches(JSONObject r,int mode){
        return mode==1?free(r):mode==2?r.optBoolean("single"):mode==3?r.optBoolean("started"):true;
    }
    static int rank(JSONObject r,int order){
        if(order==2)return r.optInt("count",0);
        int p=r.optInt("ping",-1);
        return p<0?Integer.MAX_VALUE:p;
    }
    private static void quickJoin(NetplayOnlineFlowDialogFragment f){
        if(!f.client().isAuthed()){f.toast("اتصال به لابی را بررسی کن");return;}
        if(f.visibleRooms==null){f.toast("در حال دریافت اتاق‌ها");return;}
        JSONObject best=null;
        for(int i=0;i<f.visibleRooms.length();i++){
            JSONObject r=f.visibleRooms.optJSONObject(i);
            if(r!=null&&free(r)&&matches(r,f.roomFilter)&&
               (best==null||rank(r,1)<rank(best,1)))best=r;
        }
        if(best==null){f.toast("اتاق عمومی آزاد پیدا نشد. فیلترها را تغییر بده یا اتاق بساز.");return;}
        joinPrompt(f,best,"player");
    }

    private static LinearLayout roomCard(NetplayOnlineFlowDialogFragment f, Context c, JSONObject r) {
        String code = r.optString("code", "");
        String game = r.optString("game", "");
        boolean priv = r.optBoolean("priv", false);
        boolean started = r.optBoolean("started", false);
        int players=r.optInt("count",0), capacity=r.optInt("cap",2), ping=r.optInt("ping",-1);
        String host=r.optString("owner","");
        boolean full=players>=capacity;
        boolean request=started&&!full&&r.optBoolean("join_live");
        boolean enabled=!full&&(!started||request);
        LinearLayout card=column(c);
        card.setBackground(NetplayUiKit.glassBg(c,17));
        int pad=NetplayUiKit.dpI(c,12);
        card.setPadding(pad,pad,pad,pad);
        LinearLayout top=row(c);top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=column(c);
        TextView title=NetplayUiKit.label(c,(game.isEmpty()?code:game)+"  ·  "+(r.optBoolean("single")?"داستانی":"چندنفره"),14,NetplayUiKit.T.txt,"Bold");
        title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(title);
        TextView details=NetplayUiKit.label(c,host+"   •   #"+code,12,NetplayUiKit.T.txt2,"Medium");
        details.setSingleLine(true);details.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(details,marginTop(c,3));
        top.addView(info,lp(0,-2,1));
        String state=started?"در بازی":full?"تکمیل":priv?"خصوصی":"آزاد";
        top.addView(NetplayUiKit.chip(c,state,started?NetplayUiKit.T.red:full||priv?NetplayUiKit.T.acc1:NetplayUiKit.T.green1));
        card.addView(top);
        LinearLayout bar=row(c);bar.setGravity(Gravity.CENTER_VERTICAL);
        String seats=ArcadeUi.digits(players)+" از "+ArcadeUi.digits(capacity);
        bar.addView(NetplayUiKit.label(c,seats,13,NetplayUiKit.T.txt,"Medium"),lp(0,-2,1));
        if(ping>=0)bar.addView(NetplayUiKit.label(c,ping+" ms",12,pingDotColor(ping),"Bold"),lp(0,-2,1));
        TextView join=NetplayUiKit.button(c,request?"درخواست ورود":full?"ظرفیت تکمیل":started?"در حال بازی":priv?"ورود با رمز":"ورود به اتاق",
            enabled?NetplayUiKit.BTN_ACCENT:NetplayUiKit.BTN_GHOST,v->joinPrompt(f,r,"player"));
        join.setTextSize(13);join.setEnabled(enabled);join.setAlpha(enabled?1:0.65f);
        bar.addView(join,lp(-2,-2));
        card.addView(bar,marginTop(c,9));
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

        p.addView(NetplayUiKit.label(c,"نام اتاق",14,NetplayUiKit.T.txt2,"Bold"));
        final EditText game = NetplayUiKit.input(c, "نام اتاق", false);
        game.setText(f.mGame);
        p.addView(game, marginTop(c, 6));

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
            mode.setTypeface(NetplayUiKit.font(c,"Medium"));
            mode.setPadding(NetplayUiKit.dpI(c,6),0,NetplayUiKit.dpI(c,6),0);
            modes.addView(mode);
        }
        modes.check(count==1 ? story.getId() : multi.getId());
        p.addView(modes,marginTop(c,12));
        TextView capacity=new TextView(c);
        capacity.setGravity(Gravity.CENTER);
        capacity.setTextSize(15);
        capacity.setTextColor(NetplayUiKit.T.txt);
        capacity.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.addView(capacity,marginTop(c,12));
        LinearLayout seats=row(c);
        seats.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        p.addView(seats,marginTop(c,6));
        Runnable paintSeats=()->{
            boolean shared=story.isChecked();
            for(android.widget.RadioButton button:new android.widget.RadioButton[]{story,multi}){
                GradientDrawable card=NetplayUiKit.glassBg(c,14);
                if(button.isChecked())card.setStroke(NetplayUiKit.dpI(c,1),NetplayUiKit.T.acc1);
                button.setBackground(card);
            }
            capacity.setText(shared?"ظرفیت داستانی  •  ۲ نفر با یک دسته":maxSeats==2?"ظرفیت اتاق  •  ۲ نفر":"تعداد بازیکنان اتاق");
            seats.removeAllViews();
            seats.setVisibility(shared||maxSeats==2?View.GONE:View.VISIBLE);
            if(shared||maxSeats==2)return;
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
        int pad=NetplayUiKit.dpI(c,12);
        p.setPadding(pad,0,pad,pad);
        LinearLayout head=row(c);head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackground(NetplayUiKit.glassBg(c,16));head.setPadding(pad,pad/2,pad,pad/2);
        LinearLayout details=column(c);
        TextView title=NetplayUiKit.label(c,game+"  ·  "+(rs.optBoolean("single")?"داستانی":"چندنفره"),14,NetplayUiKit.T.txt,"Bold");
        title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);details.addView(title);
        title.setGravity(Gravity.RIGHT);
        details.setPadding(pad/2,0,pad/2,0);
        f.mRoomSummary=NetplayUiKit.label(c,"",12,NetplayUiKit.T.txt2,"Medium");
        f.mRoomSummary.setGravity(Gravity.RIGHT);
        details.addView(f.mRoomSummary);
        head.addView(details,lp(0,-2,1));
        TextView copy=NetplayUiKit.button(c,"#"+code,NetplayUiKit.BTN_GHOST,v->{
            android.content.ClipboardManager cm=(android.content.ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
            if(cm!=null){cm.setPrimaryClip(android.content.ClipData.newPlainText("room",code));f.toast("کد اتاق کپی شد");}
        });
        copy.setContentDescription("کپی کد اتاق "+code);
        copy.setTextColor("light".equals(NetplayUiKit.mode)?0xff734425:NetplayUiKit.T.acc1);
        copy.setTextDirection(View.TEXT_DIRECTION_LTR);copy.setTextSize(13);head.addView(copy,lp(-2,-2));
        if(f.client().social!=null){
            TextView invite=NetplayUiKit.button(c,"دعوت",NetplayUiKit.BTN_GHOST,v->{
                f.client().social.page="دوستان";f.client().social.filter="همه";f.client().social.query="";
                f.goFriends(NetplayOnlineFlowDialogFragment.Screen.ROOM);
            });
            LinearLayout.LayoutParams ip=lp(-2,-2);ip.setMarginStart(pad/2);
            head.addView(invite,ip);
        }
        p.addView(head);
        f.mRoomStartedChip=null;

        // members: one horizontal strip - everyone's name side by side
        android.widget.HorizontalScrollView stripScroll = new android.widget.HorizontalScrollView(c);
        stripScroll.setHorizontalScrollBarEnabled(false);
        f.mMembersStrip = row(c);
        stripScroll.addView(f.mMembersStrip, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        p.addView(stripScroll, marginTop(c, 6));

        // info + host actions for the member tapped in the strip (filled on demand)
        f.mMemberActions = row(c);
        f.mMemberActions.setGravity(Gravity.CENTER_VERTICAL);
        f.mMemberActions.setVisibility(View.GONE);
        android.widget.HorizontalScrollView actionsScroll=new android.widget.HorizontalScrollView(c);
        actionsScroll.addView(f.mMemberActions);p.addView(actionsScroll,marginTop(c,3));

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
        f.mChatScroll.setFillViewport(true);
        f.mChatList.setGravity(Gravity.BOTTOM);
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
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = NetplayUiKit.input(c, "پیام به اتاق…", false);
        input.setMaxLines(3);
        input.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View send=ArcadeUi.action(c,"send","ارسال پیام",NetplayUiKit.BTN_ACCENT,v->{
            String text = input.getText().toString().trim();
            if (!text.isEmpty()) {
                f.client().chat(text);
                input.setText("");
            }
        });
        LinearLayout.LayoutParams voiceParams=lp(-2,-2);
        voiceParams.setMarginStart(NetplayUiKit.dpI(c,6));
        inputRow.addView(f.client().voice.button(c,false),voiceParams);
        ArcadeUi.send(send,input);
        LinearLayout.LayoutParams sendParams=lp(NetplayUiKit.dpI(c,46),NetplayUiKit.dpI(c,46));
        sendParams.setMarginStart(NetplayUiKit.dpI(c,5));inputRow.addView(send,sendParams);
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
                new android.app.AlertDialog.Builder(c).setTitle("اتاق بسته شود؟")
                    .setMessage("همهٔ بازیکن‌ها از اتاق خارج می‌شوند.")
                    .setNegativeButton("انصراف",null).setPositiveButton("بستن اتاق",(dialog,index)->{
                        if(f.isAdded()&&f.mRoomState!=null&&code.equals(f.mRoomState.optString("code"))&&f.isMeHost())
                            f.client().closeRoom();
                    }).show();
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
            f.mRoomSummary.setText(ArcadeUi.digits(players)+" از "+ArcadeUi.digits(rs.optInt("cap",players))+" بازیکن"
                    +(specs>0?"  •  "+ArcadeUi.digits(specs)+" تماشاگر":"")
                    +(rs.optBoolean("started")?"  •  در بازی":""));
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
        chip.setBackground(NetplayUiKit.ripple(c, NetplayUiKit.glassBg(c, 15)));
        int hp = NetplayUiKit.dpI(c, 10);
        chip.setPadding(hp, NetplayUiKit.dpI(c, 5), hp, NetplayUiKit.dpI(c, 5));

        LinearLayout av = NetplayUiKit.avatar(c, ArcadeAvatar.member(f.client(),m),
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
                : m.optBoolean("host", false) ? "  میزبان"
                : spectator ? "  تماشاگر"
                : "";
        if (mark.isEmpty()) {
            int size = NetplayUiKit.dpI(c, 20);
            LinearLayout.LayoutParams status = lp(size, size);
            status.setMarginStart(NetplayUiKit.dpI(c, 5));
            chip.addView(NetplayUiKit.readiness(c, m.optBoolean("ready", false)), status);
        }
        if(!mark.isEmpty()){
            TextView role=NetplayUiKit.label(c,mark.trim(),11,offline?NetplayUiKit.T.red:
                spectator?NetplayUiKit.T.txt2:NetplayUiKit.T.green1,"Medium");
            int space=NetplayUiKit.dpI(c,6);
            role.setPadding(space,space/2,space,space/2);
            role.setBackground(NetplayUiKit.glassBg(c,9));
            LinearLayout.LayoutParams roleParams=lp(-2,-2);roleParams.setMarginStart(space);
            chip.addView(role,roleParams);
        }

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
        if(f.mChatMsgs.size()>=200){
            f.mChatMsgs.remove(0);
            if(f.mChatList.getChildCount()>0)f.mChatList.removeViewAt(0);
        }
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
        int mp=NetplayUiKit.dpI(c,10);
        LinearLayout.LayoutParams bl=lp(-2,-2);
        ArcadeUi.bubble(bubble,bl,me,system);
        list.addView(bubble, bl);

        if (!me && !system) {
            TextView name = NetplayUiKit.label(c, fromDisp.isEmpty() ? from : fromDisp, 10, color, "Bold");
            name.setPadding(NetplayUiKit.dpI(c, 4), 0, 0, NetplayUiKit.dpI(c, 2));
            bubble.addView(name);
        }
        TextView txt = NetplayUiKit.label(c,text,system?12:14,system?NetplayUiKit.T.txt2:NetplayUiKit.T.txt,"Regular");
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
            String status=msg.optBoolean("read")?"✓✓ خوانده شد":msg.optBoolean("delivered")?"✓✓ تحویل شد":msg.optBoolean("offline")?"◷ در صف تحویل":"✓ ارسال شد";
            TextView receipt=NetplayUiKit.label(c,me?status+"   •   "+stamp:stamp,11,
                me&&msg.optBoolean("read")?("light".equals(NetplayUiKit.mode)?0xff126653:0xff7af8cc):NetplayUiKit.T.txt2,"Medium");
            receipt.setGravity(Gravity.RIGHT);bubble.addView(receipt);

        }

        if(dm&&f.client().social!=null){
            f.client().social.pro.bubble(f,msg,bubble,txt,me);
            if(list.isShown()&&!me){bubble.setAlpha(0f);bubble.setTranslationY(mp);bubble.animate().alpha(1f).translationY(0).setDuration(170).start();}
        }
        if (scroll != null && (me || !scroll.canScrollVertically(1))) {
            scroll.post(()->{if(scroll.isAttachedToWindow())scroll.scrollTo(0,list.getHeight());});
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

        ScrollView viewport=new ScrollView(c);
        viewport.setFillViewport(true);
        viewport.addView(p);f.mCard.addView(viewport,lp(-1,-1));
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

        f.mCard.addView(p,lp(-1,0,1f));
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
            add.setGravity(Gravity.CENTER);add.setPadding(0,0,0,0);add.setTextSize(25);add.setTextColor(0xff21142a);
            add.setBackground(h.pro.bg(0xffffb558,0xffff846a,50));add.setElevation(NetplayUiKit.dpI(c,7));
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

        LinearLayout av = NetplayUiKit.avatar(c, ArcadeAvatar.face(fr,un), NetplayUiKit.colorFor(un),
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
            card.setBackground(h.pro.bg(0xff302a42,0xff232037,17));
            TextView display=(TextView)col.getChildAt(0);
            display.setSingleLine(true);display.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView handle=(TextView)meta.getChildAt(1);
            handle.setSingleLine(true);handle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            handle.setTextColor(0xffc5bfd7);
            stateView.setMaxLines(2);stateView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            ((TextView)col.getChildAt(0)).setTextColor(0xfff0f5ff);
            stateView.setTextColor(Pro447.color(fr));
            if(n>0){TextView badge=h.pro.label(c,n>99?"۹۹+":ArcadeUi.digits(n),11,0xffffffff);badge.setBackground(h.pro.bg(0xffed345c,0xffc8294b,18));card.addView(badge,lp(h.pro.d(27),h.pro.d(27)));}
            if(h.plus.enabled){
                display.setText(Social447.nameOnly(fr));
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
                preview.setTextColor(0xffded8ed);preview.setSingleLine(); preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(preview);
            }
            LinearLayout actions=column(c);
            actions.setGravity(Gravity.CENTER);actions.setPadding(pad/2,0,pad/2,0);
            card.addView(actions,lp(-2,-2));
            if(!"پیام‌ها".equals(h.page))actions.addView(NetplayUiKit.button(c,"پیام",n>0?NetplayUiKit.BTN_ACCENT:NetplayUiKit.BTN_GHOST,v->h.open(f,fr)),lp(-2,-2));
            if(fr.optBoolean("can_notify")||!TekkenFriends.status(fr).equals("آفلاین"))
                actions.addView(NetplayUiKit.button(c,Social447.other(fr)?"بازی دوست":f.mRoomState==null&&fr.has("code")?"ورود":"دعوت",NetplayUiKit.BTN_ACCENT,v->h.invite(f,fr)),marginTop(c,actions.getChildCount()==0?0:4));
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

        LinearLayout av = NetplayUiKit.avatar(c, ArcadeAvatar.face(req,un), color,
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
        LinearLayout av = NetplayUiKit.avatar(c, ArcadeAvatar.initial(un), color,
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
        LinearLayout av = NetplayUiKit.avatar(c, ArcadeAvatar.initial(un), color,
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
        f.mDmScroll.setFillViewport(true);
        f.mDmScroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        f.mDmList.setGravity(Gravity.BOTTOM);
        f.mDmScroll.addView(f.mDmList);
        LinearLayout.LayoutParams dsl = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        dsl.topMargin = NetplayUiKit.dpI(c, 12);
        p.addView(f.mDmScroll, dsl);

        // input
        LinearLayout inputRow = row(c);
        final EditText input = NetplayUiKit.input(c, "پیام…", false);
        input.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        inputRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View send=ArcadeUi.action(c,"send","ارسال پیام",NetplayUiKit.BTN_ACCENT,v->{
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
        ArcadeUi.send(send,input);
        LinearLayout.LayoutParams sendParams=lp(NetplayUiKit.dpI(c,46),NetplayUiKit.dpI(c,46));
        sendParams.setMarginStart(NetplayUiKit.dpI(c,5));inputRow.addView(send,sendParams);
        for(int i=0;i<inputRow.getChildCount()-1;i++){
            View child=inputRow.getChildAt(i);
            ((LinearLayout.LayoutParams)child.getLayoutParams()).setMarginEnd(NetplayUiKit.dpI(c,4));
        }
        p.addView(inputRow, marginTop(c, 8));

        f.mCard.addView(p,lp(-1,0,1f));
    }
}