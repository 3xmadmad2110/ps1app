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
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
                mHandler.postDelayed(this, POLL_MS);
        }
    };

    // Latest snapshot (UI thread)
    private boolean mActive = false;
    private int mState = 0;
    private int mPlayers = 0;
    private int mPing = -1;
    private boolean mExpanded = false;

    // Derived metrics, updated in pollOnce()
    private int mArcsLit = 0;
    private int mColor = Color.argb(255, 130, 220, 160);

    private float mDensity = 1f;

    public NetplayHudView(Context context) {
        super(context);
        mDensity = getResources().getDisplayMetrics().density;
        mBgPaint.setStyle(Paint.Style.FILL);
        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeCap(Paint.Cap.ROUND);
        mTextPaint.setColor(Color.WHITE);
        mTextPaint.setFakeBoldText(true);
        mTextPaint.setTextAlign(Paint.Align.CENTER);
        mSubTextPaint.setColor(Color.WHITE);
        mSubTextPaint.setTextAlign(Paint.Align.RIGHT);
        setFocusable(false);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    //////////////////////////////////////////////////////////////////////////
    // Polling
    //////////////////////////////////////////////////////////////////////////

    private void pollOnce() {
        int state = 0;
        boolean active = false;
        int players = 0;
        int ping = -1;
        try {
            final AndroidHostInterface hi = AndroidHostInterface.getInstance();
            if (hi != null) {
                active = hi.netplayIsActive();
                if (active) {
                    state = hi.netplayGetSessionState();
                    players = hi.netplayGetConnectedPlayerCount();
                    ping = hi.netplayGetPing();
                }
            }
        } catch (Throwable ignored) {
            active = false;
        }

        mActive = active;
        mState = state;
        mPlayers = players;
        mPing = ping;

        if (active) {
            computeIndicator(state, ping);
            setVisibility(VISIBLE);
        } else {
            setVisibility(GONE);
            if (mExpanded) {
                mExpanded = false;
            }
        }
        requestLayout();
        invalidate();
    }

    /** Signal strength + color from the live ping, like a Wi-Fi icon. */
    private void computeIndicator(int state, int ping) {
        mColor = Color.argb(255, 130, 220, 160);
        if (state == STATE_RUNNING) {
            if (ping < 0 || ping >= 400) {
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

    private String stateLabel() {
        switch (mState) {
            case STATE_INITIALIZING:
                return "در حال آماده‌سازی…";
            case STATE_CONNECTING:
                return "در حال اتصال…";
            case STATE_RESETTING:
                return "در حال همگام‌سازی…";
            case STATE_RUNNING:
                return "در حال بازی";
            case STATE_CLOSING:
                return "در حال بستن…";
            default:
                return "غیرفعال";
        }
    }

    private String pingLabel() {
        if (mPing < 0)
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
            w = (int) (dp(196));
            h = (int) (dp(96));
        } else {
            w = (int) (dp(74));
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
        canvas.drawRoundRect(mRect, h / 2f, h / 2f, mBgPaint);

        if (!mExpanded) {
            // Wi-Fi icon: base dot + up to 4 arcs, bottom-center of icon zone.
            final float iconCx = dp(20);
            final float iconBaseY = h - dp(9);
            drawWifiIcon(canvas, iconCx, iconBaseY, dp(4), dp(4.5f), mArcsLit, mColor);

            // Ping text
            mTextPaint.setTextSize(dp(13));
            mTextPaint.setColor(mColor);
            canvas.drawText(pingLabel(), iconCx + dp(28), h / 2f + dp(4.5f), mTextPaint);
        } else {
            // Expanded: big icon on the right (RTL), details on the left.
            final float iconCx = w - dp(22);
            final float iconBaseY = dp(26);
            drawWifiIcon(canvas, iconCx, iconBaseY, dp(5), dp(5.5f), mArcsLit, mColor);

            mSubTextPaint.setTextSize(dp(12));
            mSubTextPaint.setFakeBoldText(true);
            mSubTextPaint.setColor(Color.WHITE);
            canvas.drawText("وضعیت: " + stateLabel(), w - dp(44), dp(17), mSubTextPaint);
            mSubTextPaint.setFakeBoldText(false);
            canvas.drawText("پینگ: " + pingLabel() + "  —  بازیکن‌ها: " + mPlayers,
                    w - dp(44), dp(34), mSubTextPaint);
            mSubTextPaint.setColor(Color.argb(220, 190, 190, 200));
            canvas.drawText("نقش: " + roleLabel(), w - dp(44), dp(51), mSubTextPaint);
            mSubTextPaint.setColor(Color.argb(160, 190, 190, 200));
            canvas.drawText("(برای بستن لمس کن)", w - dp(44), dp(78), mSubTextPaint);
        }
    }

    /** Draws a Wi-Fi-like icon: a dot plus `lit` of `total` arcs, on a base point. */
    private void drawWifiIcon(Canvas canvas, float cx, float baseY, float dotR,
                              float step, int lit, int color) {
        mDotPaint.setColor(color);
        canvas.drawCircle(cx, baseY, dotR, mDotPaint);

        mArcPaint.setStrokeWidth(dp(2.2f));
        final RectF arcRect = new RectF();
        for (int i = 1; i <= 4; i++) {
            final float r = dotR + step * i;
            arcRect.set(cx - r, baseY - r, cx + r, baseY + r);
            mArcPaint.setColor(i <= lit ? color : Color.argb(70, 255, 255, 255));
            // Arc sweeping above the base point (from 215° to 325° in canvas angles).
            canvas.drawArc(arcRect, 215f, 90f, false, mArcPaint);
        }
    }

    //////////////////////////////////////////////////////////////////////////
    // Interaction
    //////////////////////////////////////////////////////////////////////////

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            // second tap while expanded: hand over to the in-game chat overlay
            if (mExpanded && mSecondTap != null) {
                mExpanded = false;
                requestLayout();
                invalidate();
                mSecondTap.run();
                return true;
            }
            mExpanded = !mExpanded;
            requestLayout();
            invalidate();
            return true;
        }
        return super.onTouchEvent(event);
    }

    /** Runnable fired when the (already expanded) pill is tapped again. */
    public void setSecondTap(Runnable r) {
        mSecondTap = r;
    }

    private Runnable mSecondTap;

    //////////////////////////////////////////////////////////////////////////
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
        super.onDetachedFromWindow();
    }

    private float dp(float v) {
        return v * mDensity;
    }
}
