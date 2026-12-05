package com.github.stenzek.duckstation;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.ImageView;

/**
 * Cover image that always fits its frame.
 *
 * <p>The bitmap is centre-cropped to fill the view (never stretched) and the
 * drawable is clipped to a rounded rectangle, so the square corners of an
 * uploaded cover can never spill over a rounded gold frame. The background
 * (for example the cover frame border) is drawn untouched by the parent
 * {@link ImageView}, and the padding area is respected, which lets this view be
 * used both inside a frame container and on its own.
 */
public class CoverImageView extends ImageView {

    private static final float DEFAULT_CORNER_DP = 15f;

    private final Path clipPath = new Path();
    private final RectF clipRect = new RectF();
    private final float density;
    private float cornerRadius;

    public CoverImageView(Context context) {
        this(context, null);
    }

    public CoverImageView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public CoverImageView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        cornerRadius = DEFAULT_CORNER_DP * density;
        if (!hasExplicitScaleType(context, attrs))
            setScaleType(ScaleType.CENTER_CROP);
    }

    private static boolean hasExplicitScaleType(Context context, AttributeSet attrs) {
        if (attrs == null)
            return false;
        TypedArray values = context.obtainStyledAttributes(
                attrs, new int[]{android.R.attr.scaleType});
        try {
            return values.hasValue(0);
        } finally {
            values.recycle();
        }
    }

    /** Sets the corner radius in dp. Use 0 for square corners. */
    public void setCornerRadiusDp(float radiusDp) {
        cornerRadius = Math.max(0f, radiusDp) * density;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable drawable = getDrawable();
        int left = getPaddingLeft();
        int top = getPaddingTop();
        int right = getWidth() - getPaddingRight();
        int bottom = getHeight() - getPaddingBottom();
        if (drawable == null || right <= left || bottom <= top || cornerRadius <= 0f) {
            super.onDraw(canvas);
            return;
        }

        int saveCount = canvas.save();
        clipRect.set(left, top, right, bottom);
        clipPath.reset();
        clipPath.addRoundRect(clipRect, cornerRadius, cornerRadius, Path.Direction.CW);
        canvas.clipPath(clipPath);
        super.onDraw(canvas);
        canvas.restoreToCount(saveCount);
    }
}
