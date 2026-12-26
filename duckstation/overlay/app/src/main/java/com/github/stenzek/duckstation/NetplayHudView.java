package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;

/**
 * PS1App: live netplay status HUD, drawn over the game surface.
 *
 * A small Wi-Fi-style icon pinned to a top corner that shows, at a glance:
 *  - signal arcs lit according to live ping (like a Wi-Fi signal icon),
 *  - the current ping in ms,
 * and when tapped, expands into a details pill (state, players, ping, role).
 *
 * Hidden entirely while no netplay session is active, so offline play is
 * unaffected. Non-interactive except for taps on the pill itself.
 */
public class NetplayHudView extends View {

    private static final long POLL_MS = 1000;

    // SessionState codes (netplay_packets.h)
    private static final int STATE_INITIALIZING = 1;
    private static final int STATE_CONNECTING = 2;
    private static final int STATE_RESETTING = 3;
    private static final int STATE_RUNNING = 4;
    private static final int STATE_CLOSING = 5;

    private final Paint mBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mSubTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mPoller = new Runnable() {
        @Override
        public void run() {
            pollOnce();
            if (isAttachedToWindow())
                mHandler.postDelayed(this, mState==STATE_RESETTING ? 160 : POLL_MS);
        }
    };

    // Latest snapshot (UI thread)
    private boolean mActive = false;
    private int mState = 0;
    private int mPlayers = 0;
    private int mPing = -1;
    private final int performanceMode = getContext().getSharedPreferences("NetplayOnline",0).getInt("online_mode",0);
    private final String modeLabel=performanceMode==1?"سریع":performanceMode==2?"استاندارد":"اتوماتیک";
    private final android.graphics.Path bolt=new android.graphics.Path();
    private void drawMode(Canvas canvas,float x,float y){
        canvas.save();
        canvas.translate(x,y);
        canvas.scale(dp(1),dp(1));
        bolt.rewind();
        bolt.moveTo(9,0); bolt.lineTo(1,10); bolt.lineTo(6,10); bolt.lineTo(4,18);
        bolt.lineTo(14,7); bolt.lineTo(9,7); bolt.close();
        mTextPaint.setColor(0xFFFFC43D);
        canvas.drawPath(bolt,mTextPaint);
        canvas.restore();
        mTextPaint.setTextSize(dp(11));
        mTextPaint.setColor(Color.WHITE);
        canvas.drawText(modeLabel,x+dp(43),y+dp(13),mTextPaint);
    }
    private int mQuality = -1, progress = -1;
    private boolean direct;
    private static final String[] FAILURES = {"", "تفاوت نسخهٔ بازی", "پایان مهلت اتصال",
            "رد درخواست ورود", "دادهٔ همگام‌سازی نامعتبر", "خطای ذخیره یا بازیابی وضعیت",
            "قطع ارتباط با میزبان", "خطای نشست بازی"};
    private String previousPause = "";
    private long lastWarning;
    private NetplayOnlineClient online() {
        return getContext() instanceof EmulationActivity && ((EmulationActivity)getContext()).isOnlineGame()
                ? NetplayOnlineClient.get(getContext()) : null;
    }
    private boolean mExpanded = false;

    // Derived metrics, updated in pollOnce()
    private int mArcsLit = 0;
    private int mColor = Color.argb(255, 130, 220, 160);

    private float mDensity = 1f;

    public NetplayHudView(Context context) {
        super(context);
        mDensity = getResources().getDisplayMetrics().density;
        mBgPaint.setStyle(Paint.Style.FILL);
        mBarPaint.setStyle(Paint.Style.FILL);
        // software layer so the bar glow (setShadowLayer) renders on canvas
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        mTextPaint.setColor(Color.WHITE);
        mTextPaint.setFakeBoldText(true);
        mTextPaint.setTextAlign(Paint.Align.CENTER);
        mSubTextPaint.setColor(Color.WHITE);
        mSubTextPaint.setTextAlign(Paint.Align.RIGHT);
        setFocusable(false);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("نمایش جزئیات پینگ");
    }

    //////////////////////////////////////////////////////////////////////////
    // Polling
    //////////////////////////////////////////////////////////////////////////

    private void pollOnce() {
        int state = 0;
        int failure = 0;
        boolean active = false;
        int players = 0;
        int ping = -1;
        try {
            final AndroidHostInterface hi = AndroidHostInterface.getInstance();
            if (hi != null) {
                active = hi.netplayIsActive();
                int snapshot = hi.netplayProgress();
                failure = snapshot >>> 9;
                if (active) {
                    state = hi.netplayGetSessionState();
                    players = hi.netplayGetConnectedPlayerCount();
                    ping = hi.netplayGetPing();
                    mQuality = hi.netplayOnlineStats();
                    progress = (snapshot & 255) - 1;
                    direct = (snapshot & 256) != 0;
                }
            }
        } catch (Throwable ignored) {
            active = false;
        }

        NetplayOnlineClient client = online();
        if (client != null) {
            if (active && (state != mState || players != mPlayers)) {
                mPlayers = players;
                client.record("وضعیت " + stateLabel(state) + (ping < 0 ? "" : " • " + ping + " ms"));
            }
            if (!active && mActive)
                client.record((failure > 0 && failure < FAILURES.length ? FAILURES[failure] : "پایان اتصال بازی")
                        + (progress < 0 ? "" : " • پیشرفت " + progress + "٪")
                        + (mPing < 0 ? "" : " • " + mPing + " ms"));
            if (active && mQuality >= 0 && (ping >= 200 || ((mQuality >> 10)&1023) >= 50)
                    && android.os.SystemClock.elapsedRealtime()-lastWarning > 15000) {
                lastWarning = android.os.SystemClock.elapsedRealtime();
                client.record("افت کیفیت • " + ping + " ms • افت بسته " + ((mQuality>>10)&1023)/10.0 + "٪");
            }
            if (active && !client.pauseBy.equals(previousPause) && !client.pauseBy.isEmpty()
                    && !client.pauseBy.equals(client.savedUsername()) && !client.gamePaused)
                setExpanded(true);
            previousPause=client.pauseBy;
        }
        boolean resized = mActive != active;
        mActive = active;
        mState = state;
        mPlayers = players;
        mPing = ping;

        if (active) {
            computeIndicator(state, ping);
            setVisibility(VISIBLE);
        } else {
            setVisibility(GONE);
            collapse();
        }
        if (resized) requestLayout();
        invalidate();
    }

    /** Signal strength + color from the live ping, like a Wi-Fi icon. */
    private void computeIndicator(int state, int ping) {
        mColor = Color.argb(255, 130, 220, 160);
        if (state == STATE_RUNNING) {
            if (ping <= 0) {
                mArcsLit = 0;
                mColor = Color.LTGRAY;
            } else if (ping >= 400) {
                mArcsLit = 1;
                mColor = Color.argb(255, 240, 110, 110);
            } else if (ping >= 250) {
                mArcsLit = 2;
                mColor = Color.argb(255, 245, 160, 70);
            } else if (ping >= 120) {
                mArcsLit = 3;
                mColor = Color.argb(255, 235, 195, 90);
            } else if (ping >= 50) {
                mArcsLit = 3;
                mColor = Color.argb(255, 165, 220, 130);
            } else {
                mArcsLit = 4;
                mColor = Color.argb(255, 130, 220, 160);
            }
        } else if (state == STATE_INITIALIZING || state == STATE_CONNECTING
                || state == STATE_RESETTING) {
            mArcsLit = 2;
            mColor = Color.argb(255, 90, 170, 235); // blue: busy connecting
        } else if (state == STATE_CLOSING) {
            mArcsLit = 1;
            mColor = Color.argb(255, 235, 195, 90);
        } else {
            mArcsLit = 0;
            mColor = Color.argb(255, 170, 170, 180);
        }
    }

    private String stateLabel() { return stateLabel(mState); }

    private String stateLabel(int state) {
        switch (state) {
            case STATE_INITIALIZING:
                return "در حال آماده‌سازی…";
            case STATE_CONNECTING:
                return "در حال اتصال…";
            case STATE_RESETTING:
                return "در حال همگام‌سازی…";
            case STATE_RUNNING:
                return mPlayers < 2 ? "منتظر بازیکن دوم" : "در حال بازی";
            case STATE_CLOSING:
                return "در حال بستن…";
            default:
                return "غیرفعال";
        }
    }

    private String pingLabel() {
        if (mPing <= 0)
            return "—";
        return mPing + "ms";
    }

    private String roleLabel() {
        final String role = NetplayAutoStart.roleLabel();
        return role == null || role.isEmpty() ? "—" : role;
    }

    //////////////////////////////////////////////////////////////////////////
    // Drawing
    //////////////////////////////////////////////////////////////////////////

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int w, h;
        if (!mActive) {
            w = 0;
            h = 0;
        } else if (mExpanded) {
            w = (int) (dp(260));
            h = (int) dp(online()==null ? 114 : 170);
        } else {
            w = (int) (dp(online()==null?88:162));
            h = (int) (dp(34));
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!mActive)
            return;

        final float w = getWidth();
        final float h = getHeight();

        // Pill background
        mRect.set(0, 0, w, h);
        mBgPaint.setColor(Color.argb(140, 0, 0, 0));
        float radius = mExpanded ? dp(16) : h / 2f;
        canvas.drawRoundRect(mRect, radius, radius, mBgPaint);

        if (!mExpanded) {
            // Style A "signal pill": 4 rising bars, colored by ping quality.
            final float barW = dp(3.5f);
            final float gap = dp(2.5f);
            final float baseY = h - dp(8);
            drawSignalBars(canvas, dp(11), baseY, barW, gap, dp(15), mArcsLit, mColor);

            // Ping text
            mTextPaint.setTextSize(dp(13));
            mTextPaint.setColor(Color.WHITE);
            canvas.drawText(mState == STATE_RESETTING ? Math.max(0,progress) + "٪" : pingLabel(), dp(56), h / 2f + dp(4.5f), mTextPaint);
            if(online()!=null)drawMode(canvas,dp(86),dp(8));
        } else {
            mTextPaint.setTextSize(dp(26));
            mTextPaint.setColor(Color.WHITE);
            canvas.drawText("×", dp(19), dp(29), mTextPaint);
            // Expanded: bigger bars on the right (RTL), details on the left.
            drawSignalBars(canvas, w - dp(37), dp(34), dp(4.5f), dp(3), dp(20), mArcsLit, mColor);

            mSubTextPaint.setTextSize(dp(12));
            mSubTextPaint.setFakeBoldText(true);
            mSubTextPaint.setColor(Color.WHITE);
            canvas.drawText("وضعیت: " + stateLabel(), w - dp(44), dp(17), mSubTextPaint);
            mSubTextPaint.setFakeBoldText(false);
            canvas.drawText("پینگ: " + pingLabel() + "  —  بازیکن‌ها: " + mPlayers,
                    w - dp(44), dp(34), mSubTextPaint);
            mSubTextPaint.setColor(Color.argb(220, 190, 190, 200));
            if(online()!=null)drawMode(canvas,dp(9),dp(38));
            canvas.drawText(roleLabel() + (online()==null ? "" : direct ? " • مستقیم" : " • سرور واسط"), w - dp(44), dp(51), mSubTextPaint);
            mSubTextPaint.setColor(Color.argb(160, 190, 190, 200));
            if (mState == STATE_RESETTING) {
                mSubTextPaint.setColor(Color.WHITE);
                canvas.drawText("همگام‌سازی بازی " + Math.max(0,progress) + "٪",
                        w - dp(16),dp(77),mSubTextPaint);
            } else if (mQuality >= 0) {
                int jitter = mQuality & 1023;
                int loss = (mQuality >> 10) & 1023;
                int delay = mQuality >> 20;
                mSubTextPaint.setColor(Color.WHITE);
                canvas.drawText("نوسان " + jitter + " ms   •   افت " + (loss / 10) + "." + (loss % 10) + "٪",
                        w - dp(16), dp(72), mSubTextPaint);
                canvas.drawText("تأخیر دسته " + delay + " فریم", w - dp(16), dp(94), mSubTextPaint);
            } else {
                canvas.drawText("در انتظار آمار اتصال…", w - dp(16), dp(80), mSubTextPaint);
            }
            NetplayOnlineClient c = online();
            if (c != null) {
                boolean incoming = !c.pauseBy.isEmpty() && !c.pauseBy.equals(c.savedUsername());
                mSubTextPaint.setColor(0xFFFFCF78);
                canvas.drawText(c.gamePaused ? "ادامهٔ بازی" : incoming ? "قبول توقف حریف       رد درخواست" :
                        c.pauseBy.isEmpty() ? "درخواست توقف توافقی" : "لغو درخواست توقف",
                        w-dp(16),dp(122),mSubTextPaint);
                mSubTextPaint.setColor(0xFF74EDCE);
                canvas.drawText(c.directAllowed ? "غیرفعال کردن مسیر مستقیم" : "اجازهٔ اتصال مستقیم",
                        w-dp(16),dp(151),mSubTextPaint);
            }
        }
    }

    /** Style A: four rising signal bars, `lit` of 4 glowing in the ping color. */
    private void drawSignalBars(Canvas canvas, float leftX, float baseY,
                                float barW, float gap, float maxH, int lit, int color) {
        final float[] frac = {0.35f, 0.57f, 0.79f, 1.0f};
        for (int i = 1; i <= 4; i++) {
            final float bh = maxH * frac[i - 1];
            final float x = leftX + (i - 1) * (barW + gap);
            final boolean on = i <= lit;
            mBarPaint.setColor(on ? color : Color.argb(60, 255, 255, 255));
            mBarPaint.setShadowLayer(on ? dp(4) : 0f, 0, 0, color);
            canvas.drawRect(x, baseY - bh, x + barW, baseY, mBarPaint);
        }
        mBarPaint.setShadowLayer(0f, 0, 0, 0);
    }

    //////////////////////////////////////////////////////////////////////////
    // Interaction
    //////////////////////////////////////////////////////////////////////////

    private final int[] location = new int[2];
    private int pointer = -1;
    private float downX, downY;
    private boolean wasExpanded;

    private void setExpanded(boolean value) {
        if (mExpanded == value) return;
        mExpanded = value;
        setContentDescription(value ? "بستن جزئیات پینگ" : "نمایش جزئیات پینگ");
        requestLayout();
        invalidate();
    }

    boolean collapse() {
        if (!mExpanded) return false;
        setExpanded(false);
        return true;
    }

    void outsideDown(MotionEvent e) {
        if (!mExpanded) return;
        getLocationOnScreen(location);
        float x = e.getRawX() - location[0], y = e.getRawY() - location[1];
        if (x < 0 || y < 0 || x >= getWidth() || y >= getHeight()) collapse();
    }

    @Override public boolean performClick() {
        super.performClick();
        if (mActive) setExpanded(!mExpanded);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pointer = event.getPointerId(0);
            downX = event.getX();
            downY = event.getY();
            wasExpanded = mExpanded;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            pointer = -1;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            int index = event.getActionIndex();
            if (pointer != event.getPointerId(index)) return true;
            pointer = -1;
            float x = event.getX(index), y = event.getY(index);
            if (wasExpanded != mExpanded || !mActive || x < 0 || x >= getWidth() || y < 0 || y >= getHeight()
                    || Math.abs(downX-x) > dp(18) || Math.abs(downY-y) > dp(18)) return true;
            NetplayOnlineClient c = online();
            if (mExpanded && c != null && y >= dp(102)) {
                if (downY < dp(102) || (downY >= dp(135)) != (y >= dp(135))) return true;
                if (y >= dp(135)) {
                    if (c.directAllowed) c.setDirect(false);
                    else new android.app.AlertDialog.Builder(getContext()).setTitle("اتصال مستقیم")
                        .setMessage("در صورت موافقت هر دو بازیکن، نشانی اینترنتی شما برای حریف قابل مشاهده است. مسیر سریع‌تر به‌طور خودکار انتخاب می‌شود.")
                        .setNegativeButton("انصراف",null).setPositiveButton("موافقم",(dlg,which)->c.setDirect(true)).show();
                } else if (c.gamePaused || c.pauseBy.equals(c.savedUsername())) c.pause("cancel");
                else if (c.pauseBy.isEmpty()) c.pause("request");
                else c.pause(x>getWidth()/2f ? "accept" : "cancel");
                return true;
            }
            return performClick();
        }
        return true;
    }

    // Lifecycle
    //////////////////////////////////////////////////////////////////////////

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mHandler.removeCallbacks(mPoller);
        mPoller.run();
    }

    @Override
    protected void onDetachedFromWindow() {
        mHandler.removeCallbacks(mPoller);
        pointer = -1;
        collapse();
        super.onDetachedFromWindow();
    }

    private float dp(float v) {
        return v * mDensity;
    }
}
