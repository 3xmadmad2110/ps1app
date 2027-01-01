package com.github.stenzek.duckstation;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * PS1App netplay UI kit — the "modern glass" design language for all
 * multiplayer windows (matches design/online-ui-mockup.html 1:1).
 *
 * Themes: 3 base modes (dark midnight / pure black OLED / light) x 4 accent
 * colors (teal / violet / amber / rose) = 12 combinations, persisted in
 * SharedPreferences ("NetplayUiKit") and applied instantly. On Android 12+
 * dialogs get real blur-behind; older devices (BlueStacks API 24) fall back
 * to a stronger dim + brighter glass fill so it still looks premium.
 * The Vazirmatn font family ships in assets/fonts/.
 */
public final class NetplayUiKit {

    private NetplayUiKit() {
    }

    /** Same 10-color palette as the server (netlobby.go) — colors must agree. */
    public static final int[] PLAYER_COLORS = {
            0xFF4FC3F7, 0xFFFFB74D, 0xFF81C784, 0xFFE57373, 0xFFBA68C8,
            0xFFFFF176, 0xFF4DB6AC, 0xFFF06292, 0xFFAED581, 0xFFFF8A65
    };

    /** FNV-1a, same as server colorFor(). */
    public static int colorIndexFor(String username) {
        int f = 0x811c9dc5;
        for (int i = 0; i < username.length(); i++) {
            f ^= username.charAt(i);
            f *= 0x01000193;
        }
        // unsigned-32 mod, identical to Go's uint32 → int64 % len(palette)
        return (int) ((f & 0xFFFFFFFFL) % PLAYER_COLORS.length);
    }

    public static int colorFor(String username) {
        return PLAYER_COLORS[colorIndexFor(username)];
    }

    // ------------------------------------------------------------------ theme

    public static class Theme {
        public int bg1, bg2, scrim, glass, glass2, stroke, strokeSoft;
        public int txt, txt2, txt3, acc1, acc2, green1, green2, red;
    }

    public static final Theme T = new Theme();
    public static String mode = "dark";
    public static String accent = "teal";

    public static void reload(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("NetplayUiKit", Context.MODE_PRIVATE);
        mode = p.getString("mode", "dark");
        accent = p.getString("accent", "amber");

        // base mode
        if ("oled".equals(mode)) {
            T.bg1 = 0xFF000000;
            T.bg2 = 0xFF070B14;
            T.glass = 0x0FFFFFFF;
            T.glass2 = 0x08FFFFFF;
            T.stroke = 0x21FFFFFF;
            T.strokeSoft = 0x12FFFFFF;
            T.txt = 0xFFEDF1F9;
            T.txt2 = 0x94EDF1F9;
            T.txt3 = 0x57EDF1F9;
        } else if ("light".equals(mode)) {
            T.bg1 = 0xFFF2F5FC;
            T.bg2 = 0xFFDEE7F6;
            T.glass = 0x99FFFFFF;
            T.glass2 = 0x61FFFFFF;
            T.stroke = 0x29101828;
            T.strokeSoft = 0x17101828;
            T.txt = 0xFF101828;
            T.txt2 = 0xA3101828;
            T.txt3 = 0x6B101828;
        } else { // dark (midnight) — default
            T.bg1 = 0xFF241E36;
            T.bg2 = 0xFF121220;
            T.glass = 0x16FFFFFF;
            T.glass2 = 0x0BFFFFFF;
            T.stroke = 0x29FFFFFF;
            T.strokeSoft = 0x17FFFFFF;
            T.txt = 0xFFF3F6FB;
            T.txt2 = 0xFFBDB7D2;
            T.txt3 = 0xFFABA4C2;
        }
        T.scrim = "light".equals(mode) ? 0xB32A3550 : 0xC4060B18;

        // accent
        if ("violet".equals(accent)) {
            T.acc1 = 0xFFA78BFA;
            T.acc2 = 0xFF6366F1;
        } else if ("amber".equals(accent)) {
            T.acc1 = 0xFFFFB558;
            T.acc2 = 0xFFFF846A;
        } else if ("rose".equals(accent)) {
            T.acc1 = 0xFFFB7185;
            T.acc2 = 0xFFE11D48;
        } else { // teal — default
            T.acc1 = 0xFF2DD4BF;
            T.acc2 = 0xFF38BDF8;
        }
        T.green1 = 0xFF34D399;
        T.green2 = 0xFF0EA968;
        T.red = 0xFFF87171;
    }

    public static void saveTheme(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("NetplayUiKit", Context.MODE_PRIVATE);
        p.edit().putString("mode", mode).putString("accent", accent).apply();
    }

    // ------------------------------------------------------------------ font

    private static final Map<String, Typeface> FONTS = new HashMap<>();

    public static Typeface font(Context ctx, String weight) {
        String key = "Vazirmatn-" + weight;
        synchronized (FONTS) {
            Typeface tf = FONTS.get(key);
            if (tf == null) {
                try {
                    tf = Typeface.createFromAsset(ctx.getAssets(), "fonts/" + key + ".ttf");
                } catch (Exception e) {
                    tf = null;
                }
                if (tf == null)
                    tf = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
                FONTS.put(key, tf);
            }
            return tf;
        }
    }

    /** Recursively applies the Vazirmatn base font to all text views that do
     *  not carry an explicit kit-set weight (marked via single-arg tag). */
    public static void setFontDeep(View v) {
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            if (!"npFont".equals(tv.getTag()))
                tv.setTypeface(font(tv.getContext(), "Regular"));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++)
                setFontDeep(g.getChildAt(i));
        }
    }

    // ------------------------------------------------------------------ utils

    public static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static int dpI(Context c, float v) {
        return Math.round(dp(c, v));
    }

    public static int dpToPx(Context c, int dp) {
        return dpI(c, dp);
    }

    public static int shade(int color, float k) {
        int r = Math.round(Color.red(color) * k);
        int g = Math.round(Color.green(color) * k);
        int b = Math.round(Color.blue(color) * k);
        return Color.argb(255, r, g, b);
    }

    public static String msFa(int ms) {
        if (ms < 0)
            return "—";
        String s = String.valueOf(ms);
        StringBuilder b = new StringBuilder();
        String fa = "۰۱۲۳۴۵۶۷۸۹";
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            b.append(ch >= '0' && ch <= '9' ? fa.charAt(ch - '0') : ch);
        }
        return b.append("ms").toString();
    }

    // ------------------------------------------------------------------ drawables

    /** Frosted panel: vertical glass gradient + hairline stroke + 22dp radius. */
    public static GradientDrawable glassBg(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{T.glass, T.glass2});
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(dpI(c, 1), T.stroke);
        return g;
    }

    private static GradientDrawable grad(Context c, int c1, int c2, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{c1, c2});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static RippleDrawable ripple(Context c, GradientDrawable content) {
        return new RippleDrawable(ColorStateList_dot(c, 0x33FFFFFF), content, content.getConstantState() != null
                ? content.getConstantState().newDrawable() : content);
    }

    private static android.content.res.ColorStateList ColorStateList_dot(Context c, int color) {
        return android.content.res.ColorStateList.valueOf(color);
    }

    public static Drawable buttonBg(Context c, int style) {
        GradientDrawable g;
        switch (style) {
            case 1: // GREEN
                g = grad(c, T.green1, T.green2, 17);
                break;
            case 2: // GHOST
                g = grad(c, T.glass, T.glass2, 17);
                g.setStroke(dpI(c, 1), T.stroke);
                break;
            case 3: // DANGER
                g = grad(c, 0x1FF87171, 0x14F87171, 17);
                g.setStroke(dpI(c, 1), 0x59F87171);
                break;
            default: // ACCENT
                g = grad(c, T.acc1, T.acc2, 17);
                break;
        }
        return ripple(c, g);
    }

    public static GradientDrawable inputBg(Context c, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 14));
        g.setColor(focused ? 0x14FFFFFF : 0x0FFFFFFF);
        if ("light".equals(mode))
            g.setColor(focused ? 0x66FFFFFF : 0x40FFFFFF);
        g.setStroke(dpI(c, 1), focused ? T.acc1 : T.strokeSoft);
        return g;
    }

    public static GradientDrawable pillBg(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 999));
        g.setColor(0x12FFFFFF);
        if ("light".equals(mode))
            g.setColor(0x4DFFFFFF);
        g.setStroke(dpI(c, 1), T.strokeSoft);
        return g;
    }

    public static GradientDrawable ovalDot(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    public static Drawable avatarBg(int c1, int c2) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dpI_cached(14));
        return g;
    }

    private static float sDpScale = 2.0f;

    private static int dpI_cached(float v) {
        return Math.round(v * sDpScale);
    }

    /** Call once per dialog so avatarBg() works without a context. */
    public static void initDpScale(Context c) {
        sDpScale = c.getResources().getDisplayMetrics().density;
    }

    public static Drawable scrimBg(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{T.bg1, T.bg2});
        return g;
    }

    /** Solid, non-transparent panel (theme background gradient + hairline stroke). */
    public static GradientDrawable opaqueBg(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{T.bg1, T.bg2});
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(dpI(c, 1), T.stroke);
        return g;
    }

    // ------------------------------------------------------------------ views

    public static final int BTN_ACCENT = 0, BTN_GREEN = 1, BTN_GHOST = 2, BTN_DANGER = 3;

    static void styleReady(TextView b, Context c, boolean ready) {
        b.setText(ready ? "لغو آمادگی" : "اعلام آمادگی");
        int fill = ready ? 0xFFBD2636 : 0xFF087944;
        b.setBackground(ripple(c, grad(c, fill, fill, 14)));
        b.setTextColor(0xFFFFFFFF);
    }

    static TextView backButton(Context c, View.OnClickListener click) {
        TextView b = symbol(c, 0, T.txt);
        b.setContentDescription("برگشت");
        b.setBackground(ripple(c, grad(c, 0x18000000, 0x18000000, 24)));
        b.setOnClickListener(click);
        b.setFocusable(true);
        return b;
    }

    static TextView readiness(Context c, boolean ready) {
        TextView v = symbol(c, ready ? 1 : 2, ready ? 0xFF19BC68 : 0xFFEF414B);
        v.setContentDescription(ready ? "آماده" : "آماده نیست");
        return v;
    }

    private static TextView symbol(Context c, int kind, int color) {
        return new TextView(c) {
            final android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                canvas.save();
                canvas.translate(getWidth()/2f, getHeight()/2f);
                float unit = Math.min(dpI(c, 24), Math.min(getWidth(), getHeight())) / 24f;
                canvas.scale(unit, unit);
                pen.setColor(color);
                pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                pen.setStrokeWidth(kind == 0 ? 2.2f : 3f);
                if (kind == 0) {
                    canvas.drawLine(-9,0,9,0,pen);
                    canvas.drawLine(1,-8,9,0,pen);
                    canvas.drawLine(1,8,9,0,pen);
                } else if (kind == 1) {
                    canvas.drawLine(-8,0,-3,5,pen);
                    canvas.drawLine(-3,5,8,-6,pen);
                } else {
                    canvas.drawLine(-6,-6,6,6,pen);
                    canvas.drawLine(-6,6,6,-6,pen);
                }
                canvas.restore();
            }
        };
    }

    public static TextView button(Context c, String text, int style, View.OnClickListener onClick) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTypeface(font(c, "Bold"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setTag("npFont");
        styleButton(tv, c, style);
        tv.setPadding(dpI(c, 10), dpI(c, 8), dpI(c, 10), dpI(c, 8));
        tv.setMinHeight(dpI(c,46));
        tv.setOnClickListener(onClick);
        tv.setStateListAnimator(null);
        return tv;
    }

    /** (Re)applies a button style to an existing view — used for live toggles. */
    public static void styleButton(TextView tv, Context c, int style) {
        tv.setTextColor(style == BTN_ACCENT || style == BTN_GREEN ? 0xFF06231E
                : style == BTN_DANGER ? 0xFFFCA5A5 : T.txt);
        tv.setBackground(buttonBg(c, style));
        tv.setElevation(0);
    }

    public static TextView label(Context c, String text, float sp, int color, String weight) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(font(c, weight));
        tv.setTag("npFont");
        return tv;
    }

    public static EditText input(Context c, String hint, boolean password) {
        EditText et = new EditText(c);
        et.setHint(hint);
        et.setTextColor(T.txt);
        et.setHintTextColor(T.txt3);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        et.setTypeface(font(c, "Regular"));
        et.setTag("npFont");
        et.setBackground(inputBg(c, false));
        et.setPadding(dpI(c, 12), dpI(c, 8), dpI(c, 12), dpI(c, 8));
        et.setMinHeight(dpI(c,46));
        et.setMaxLines(1);
        if (password)
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setOnFocusChangeListener((v, has) -> et.setBackground(inputBg(c, has)));
        return et;
    }

    public static LinearLayout panel(Context c, float radiusDp, int padDp) {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(glassBg(c, radiusDp));
        p.setPadding(dpI(c, padDp), dpI(c, padDp), dpI(c, padDp), dpI(c, padDp));
        p.setElevation(dp(c, 8));
        return p;
    }

    public static View hline(Context c) {
        View v = new View(c);
        v.setBackgroundColor(T.strokeSoft);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpI(c, 1));
        lp.setMargins(dpI(c, 8), dpI(c, 4), dpI(c, 8), dpI(c, 4));
        v.setLayoutParams(lp);
        return v;
    }

    public static View dot(Context c, int color, float sizeDp) {
        View v = new View(c);
        v.setBackground(ovalDot(color));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dpI(c, sizeDp), dpI(c, sizeDp));
        v.setLayoutParams(lp);
        return v;
    }

    /** Small pill chip with a colored status dot and text (ping, capacity...). Returns TextView for simple chips. */
    public static TextView chip(Context c, String text, int dotColor) {
        // For simple text chips used in room list (privacy, live status)
        // Return a TextView with background for better compatibility
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextColor(T.txt);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(font(c, "Medium"));
        tv.setTag("npFont");
        tv.setBackground(pillBg(c));
        tv.setPadding(dpI(c, 9), dpI(c, 3), dpI(c, 9), dpI(c, 3));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        if (dotColor != 0) {
            // Add dot as compound drawable
            GradientDrawable dotDrawable = ovalDot(dotColor);
            dotDrawable.setBounds(0, 0, dpI(c, 7), dpI(c, 7));
            tv.setCompoundDrawables(dotDrawable, null, null, null);
            tv.setCompoundDrawablePadding(dpI(c, 5));
        }
        return tv;
    }

    public static LinearLayout avatar(Context c, String letter, int c1, int c2) {
        LinearLayout a = new LinearLayout(c);
        a.setGravity(Gravity.CENTER);
        a.setBackground(avatarBg(c1, c2));
        TextView t = label(c, letter, 16, 0xFF08131F, "Bold");
        AvatarArt.bind(t,letter,32);
        t.setGravity(Gravity.CENTER);
        a.addView(t,-1,-1);
        return a;
    }

    // ------------------------------------------------------------------ switch

    /** Modern pill switch (ready toggle etc.). */
    public static class GlassSwitch extends FrameLayout {
        private boolean mChecked = false;
        private View mKnob;
        private Runnable mListener;

        public GlassSwitch(Context c) {
            super(c);
            GradientDrawable track = new GradientDrawable();
            track.setCornerRadius(dp(c, 999));
            track.setColor(0x1FFFFFFF);
            if ("light".equals(mode))
                track.setColor(0x40FFFFFF);
            setBackground(track);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dpI(c, 44), dpI(c, 25));
            setLayoutParams(lp);
            mKnob = new View(c);
            GradientDrawable k = new GradientDrawable();
            k.setShape(GradientDrawable.OVAL);
            k.setColor(0xFFFFFFFF);
            mKnob.setBackground(k);
            mKnob.setElevation(dp(c, 3));
            // absolute LEFT so the knob slide direction is RTL-independent
            addView(mKnob, new FrameLayout.LayoutParams(dpI(c, 19), dpI(c, 19),
                    Gravity.CENTER_VERTICAL | Gravity.LEFT));
            int pad = dpI(c, 3);
            setPadding(pad, pad, pad, pad);
            setChecked(false, false);
            setOnClickListener(v -> setChecked(!mChecked, true));
        }

        public void setListener(Runnable r) {
            mListener = r;
        }

        public boolean isChecked() {
            return mChecked;
        }

        public void setChecked(boolean on, boolean fire) {
            mChecked = on;
            GradientDrawable track = (GradientDrawable) getBackground();
            track.setColor(on ? T.green1 : ("light".equals(mode) ? 0x40FFFFFF : 0x1FFFFFFF));
            // slide the KNOB, not the whole switch
            mKnob.animate().translationX(on ? dp(getContext(), 19) : 0).setDuration(140).start();
            if (fire && mListener != null)
                mListener.run();
        }
    }

    // ------------------------------------------------------------------ dialogs

    /** Full-screen glass fragment root: gradient scrim + centered card. */
    public static FrameLayout dialogRoot(Context c, LinearLayout card) {
        initDpScale(c);
        FrameLayout root = new FrameLayout(c);
        root.setBackground(scrimBg(c));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(dpI(c, 340),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.gravity = Gravity.CENTER;
        int m = dpI(c, 12);
        cl.setMargins(m, m, m, m);
        root.addView(card, cl);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return root;
    }

    /** Real blur-behind on Android 12+, deeper dim otherwise. */
    public static void styleWindow(Dialog d) {
        if (d == null || d.getWindow() == null)
            return;
        WindowManager.LayoutParams lp = d.getWindow().getAttributes();
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                lp.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                // Use reflection for blurBehindRadius (added in API 31)
                try {
                    java.lang.reflect.Field f = WindowManager.LayoutParams.class.getField("blurBehindRadius");
                    f.setInt(lp, dpI(d.getContext(), 36));
                } catch (Throwable ignored) {
                }
                lp.dimAmount = 0.35f;
            } else {
                lp.dimAmount = 0.62f;
            }
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            d.getWindow().setAttributes(lp);
            d.getWindow().setBackgroundDrawable(new ColorDrawable(0x00000000));
        } catch (Throwable ignored) {
        }
    }

    public static void animateIn(View card) {
        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(230)
                .setInterpolator(new DecelerateInterpolator(1.7f)).start();
    }

    public static void animateOut(View card, Runnable end) {
        card.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(150)
                .setInterpolator(new DecelerateInterpolator(1.4f))
                .withEndAction(end).start();
    }
}