package com.github.stenzek.duckstation;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Three pulsing dots loading animation.
 * Similar to "typing indicator" in chat apps.
 */
public class LoadingDotsView extends View {
    private static final int DOT_COUNT = 3;
    private static final long ANIM_DURATION = 600L;
    private static final long STAGGER_DELAY = 150L;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator mAnimator = ValueAnimator.ofFloat(0f, 1f);
    private float mProgress = 0f;
    private int mDotColor;
    private int mDotRadius;
    private int mDotSpacing;
    private boolean mRunning = false;

    public LoadingDotsView(@NonNull Context context) {
        this(context, null);
    }

    public LoadingDotsView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LoadingDotsView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setAntiAlias(true);
        // Default values, can be customized via setters
        mDotRadius = 4; // dp
        mDotSpacing = 12; // dp
        mDotColor = 0xFF4FC3F7; // teal
    }

    public void setColor(int color) {
        mDotColor = color;
        mPaint.setColor(mDotColor);
        invalidate();
    }

    public void setDotRadiusDp(int radiusDp) {
        mDotRadius = radiusDp;
        invalidate();
    }

    public void setDotSpacingDp(int spacingDp) {
        mDotSpacing = spacingDp;
        invalidate();
    }

    public void start() {
        if (mRunning) return;
        mRunning = true;
        mAnimator.setDuration(ANIM_DURATION);
        mAnimator.setRepeatCount(ValueAnimator.INFINITE);
        mAnimator.setRepeatMode(ValueAnimator.REVERSE);
        mAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        mAnimator.addUpdateListener(animation -> {
            mProgress = (float) animation.getAnimatedValue();
            invalidate();
        });
        mAnimator.start();
        setVisibility(View.VISIBLE);
    }

    public void stop() {
        if (!mRunning) return;
        mRunning = false;
        mAnimator.cancel();
        mProgress = 0f;
        setVisibility(View.GONE);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mAnimator.cancel();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);

        if (!mRunning) return;

        int width = getWidth();
        int height = getHeight();

        float radiusPx = NetplayUiKit.dpToPx(getContext(), mDotRadius);
        float spacingPx = NetplayUiKit.dpToPx(getContext(), mDotSpacing);

        // Total width of all dots + spacing
        float totalWidth = DOT_COUNT * (radiusPx * 2) + (DOT_COUNT - 1) * spacingPx;
        float startX = (width - totalWidth) / 2f + radiusPx;
        float centerY = height / 2f;

        mPaint.setColor(mDotColor);

        for (int i = 0; i < DOT_COUNT; i++) {
            // Each dot has a phase offset
            float phase = (mProgress + i * 0.33f) % 1f;
            // Scale from 0.5 to 1.0
            float scale = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI);
            float radius = radiusPx * scale;
            float alpha = 0.4f + 0.6f * scale;

            mPaint.setAlpha((int) (alpha * 255));
            float x = startX + i * (radiusPx * 2 + spacingPx);
            canvas.drawCircle(x, centerY, radius, mPaint);
        }
    }
}