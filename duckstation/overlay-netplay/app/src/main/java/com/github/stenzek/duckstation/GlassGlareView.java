package com.github.stenzek.duckstation;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Glass reflection overlay for the center cover card.
 *
 * <p>Matches the approved preview: a static reflection entering from the
 * top-right corner, a soft diagonal gloss, a narrow light band sweeping
 * every 5.4 seconds, a slowly breathing gold rim, and a tap ripple. The view
 * never consumes touch events, so the card underneath still handles clicks.
 */
public class GlassGlareView extends View {

    private static final long SWEEP_DURATION_MS = 5400L;
    private static final long BREATHE_DURATION_MS = 3600L;
    private static final long RIPPLE_DURATION_MS = 620L;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF bounds = new RectF();
    private final float density;

    private RadialGradient cornerGlow;
    private RadialGradient rippleGradient;
    private LinearGradient diagonalGloss;
    private LinearGradient bandGradient;
    private float bandWidth;
    private float cornerRadius;

    private ValueAnimator sweepAnimator;
    private float sweepPhase;

    private ValueAnimator breatheAnimator;
    private float breathePhase;

    private float rippleX;
    private float rippleY;
    private float rippleProgress = 1f;
    private ValueAnimator rippleAnimator;

    public GlassGlareView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        rippleGradient = new RadialGradient(
                0f, 0f, 1f,
                new int[]{
                        withAlpha(Color.WHITE, 0.95f),
                        withAlpha(Color.WHITE, 0.38f),
                        Color.TRANSPARENT},
                new float[]{0f, 0.38f, 0.7f},
                Shader.TileMode.CLAMP);
    }

    /** Starts the repeating light sweep and rim breathing. */
    public void startSweep() {
        if (sweepAnimator == null || !sweepAnimator.isRunning()) {
            sweepAnimator = ValueAnimator.ofFloat(0f, 1f);
            sweepAnimator.setDuration(SWEEP_DURATION_MS);
            sweepAnimator.setRepeatCount(ValueAnimator.INFINITE);
            sweepAnimator.setInterpolator(new LinearInterpolator());
            sweepAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    sweepPhase = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            sweepAnimator.start();
        }
        if (breatheAnimator == null || !breatheAnimator.isRunning()) {
            breatheAnimator = ValueAnimator.ofFloat(0f, 1f);
            breatheAnimator.setDuration(BREATHE_DURATION_MS);
            breatheAnimator.setRepeatCount(ValueAnimator.INFINITE);
            breatheAnimator.setRepeatMode(ValueAnimator.REVERSE);
            breatheAnimator.setInterpolator(new LinearInterpolator());
            breatheAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    breathePhase = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            breatheAnimator.start();
        }
    }

    /** Stops the animations, for example when the launcher is destroyed. */
    public void stopSweep() {
        if (sweepAnimator != null) {
            sweepAnimator.cancel();
            sweepAnimator = null;
        }
        if (breatheAnimator != null) {
            breatheAnimator.cancel();
            breatheAnimator = null;
        }
    }

    /** Plays a short light ripple centred on the given view-local point. */
    public void playRipple(float x, float y) {
        rippleX = x;
        rippleY = y;
        rippleProgress = 0f;
        if (rippleAnimator != null)
            rippleAnimator.cancel();
        rippleAnimator = ValueAnimator.ofFloat(0f, 1f);
        rippleAnimator.setDuration(RIPPLE_DURATION_MS);
        rippleAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                rippleProgress = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        rippleAnimator.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            cornerGlow = null;
            diagonalGloss = null;
            bandGradient = null;
            return;
        }

        cornerRadius = Math.min(w, h) * 0.072f;

        // Static reflection anchored exactly at the top-right corner.
        // The preview uses an elliptical 88% x 76% gradient; here the radius
        // is kept circular but tight enough (0.8 x width) to end on the same
        // diagonal before reaching the opposite corner.
        cornerGlow = new RadialGradient(
                w, 0f, w * 0.8f,
                new int[]{
                        withAlpha(Color.WHITE, 0.534f),
                        withAlpha(Color.WHITE, 0.267f),
                        withAlpha(Color.WHITE, 0.099f),
                        Color.TRANSPARENT},
                new float[]{0f, 0.13f, 0.32f, 0.58f},
                Shader.TileMode.CLAMP);

        diagonalGloss = new LinearGradient(
                w, 0f, w * 0.20f, h * 0.72f,
                new int[]{
                        withAlpha(Color.WHITE, 0.197f),
                        withAlpha(Color.WHITE, 0.05f),
                        Color.TRANSPARENT},
                new float[]{0f, 0.4f, 1f},
                Shader.TileMode.CLAMP);

        bandWidth = w * 0.62f;
        bandGradient = new LinearGradient(
                0f, 0f, bandWidth, 0f,
                new int[]{
                        Color.TRANSPARENT,
                        withAlpha(Color.WHITE, 0.29f),
                        withAlpha(Color.WHITE, 0.45f),
                        withAlpha(Color.WHITE, 0.29f),
                        Color.TRANSPARENT},
                new float[]{0f, 0.42f, 0.5f, 0.58f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startSweep();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSweep();
        if (rippleAnimator != null) {
            rippleAnimator.cancel();
            rippleAnimator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final int w = getWidth();
        final int h = getHeight();
        if (w <= 0 || h <= 0 || cornerGlow == null)
            return;

        bounds.set(0f, 0f, w, h);
        clipPath.reset();
        clipPath.addRoundRect(bounds, cornerRadius, cornerRadius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);

        // Wide diagonal gloss plus the static corner reflection.
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(diagonalGloss);
        canvas.drawRect(bounds, paint);

        paint.setShader(cornerGlow);
        canvas.drawRect(bounds, paint);

        // Crisp glass edge highlights on the lit edges (inset 1px white .30,
        // inset -1px white .16 in the preview).
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.1f));
        paint.setColor(withAlpha(Color.WHITE, 0.30f));
        canvas.drawLine(cornerRadius, dp(0.7f), w - dp(0.7f), dp(0.7f), paint);
        paint.setColor(withAlpha(Color.WHITE, 0.16f));
        canvas.drawLine(w - dp(0.7f), cornerRadius, w - dp(0.7f), h - cornerRadius, paint);

        // Breathing gold rim (preview: 3.6s ease-in-out, 1px .16 -> .52).
        float rimAlpha = 0.16f + (0.52f - 0.16f) * breathePhase;
        paint.setStrokeWidth(dp(2f));
        paint.setColor(withAlpha(0xFFFBBF24, rimAlpha));
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, paint);
        paint.setStyle(Paint.Style.FILL);

        // Moving light band: rest for 56% of the cycle, then sweep from the
        // top-right to the bottom-left.
        float bandAlpha = 0f;
        float bandX = w;
        if (sweepPhase >= 0.56f) {
            float t = (sweepPhase - 0.56f) / 0.44f;
            if (t > 1f)
                t = 1f;
            float eased = t * t * (3f - 2f * t);
            bandX = w + (-4.3f * bandWidth) * eased;
            if (t < 0.114f)
                bandAlpha = t / 0.114f;
            else if (t > 0.84f)
                bandAlpha = (1f - t) / 0.16f;
            else
                bandAlpha = 1f;
            if (bandAlpha < 0f)
                bandAlpha = 0f;
        }
        if (bandAlpha > 0f && bandGradient != null) {
            canvas.save();
            canvas.rotate(20f, w * 0.5f, h * 0.5f);
            canvas.translate(bandX, 0f);
            paint.setShader(bandGradient);
            paint.setAlpha((int) (255f * bandAlpha));
            canvas.drawRect(0f, -h * 0.5f, bandWidth, h * 1.5f, paint);
            paint.setAlpha(255);
            canvas.restore();
        }

        // Tap ripple: 12px growing to 288px, radial white -> transparent.
        if (rippleProgress < 1f) {
            float radius = dp(6f) + dp(86f) * rippleProgress;
            paint.setShader(rippleGradient);
            paint.setAlpha((int) (255f * (1f - rippleProgress)));
            canvas.save();
            canvas.translate(rippleX, rippleY);
            canvas.scale(radius, radius);
            canvas.drawCircle(0f, 0f, 1f, paint);
            canvas.restore();
            paint.setAlpha(255);
        }

        canvas.restore();
    }

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(255f * Math.max(0f, Math.min(1f, alpha)));
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }
}
