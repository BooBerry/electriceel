package com.liskovsoft.smartyoutubetv2.tv.ui.modern.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * 2D Saturation (X) x Brightness/Value (Y) color gradient square for the Equibop-style custom theme picker.
 * Synchronizes with D-pad Hue/Saturation/Brightness sliders and supports pointer drag directly.
 */
public class ColorPickerBoxView extends View {
    public interface OnSatValChangedListener {
        void onSatValChanged(float saturation, float value);
    }

    private final Paint mHuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDarkOverlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();

    private float mHue = 235f;
    private float mSat = 0.64f;
    private float mVal = 0.95f;
    private float mRadius;
    private OnSatValChangedListener mListener;

    public ColorPickerBoxView(Context context) {
        this(context, null);
    }

    public ColorPickerBoxView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float dp = context.getResources().getDisplayMetrics().density;
        mRadius = 10f * dp;

        mBorderPaint.setStyle(Paint.Style.STROKE);
        mBorderPaint.setStrokeWidth(1.5f * dp);
        mBorderPaint.setColor(0x33FFFFFF);

        mThumbOuterPaint.setStyle(Paint.Style.STROKE);
        mThumbOuterPaint.setStrokeWidth(2.5f * dp);
        mThumbOuterPaint.setColor(Color.WHITE);

        mThumbInnerPaint.setStyle(Paint.Style.FILL);
    }

    public void setOnSatValChangedListener(@Nullable OnSatValChangedListener listener) {
        mListener = listener;
    }

    public void setBorderColor(int color) {
        mBorderPaint.setColor(color);
        invalidate();
    }

    public void setHsv(float hue, float sat, float val) {
        float clampedHue = ((hue % 360f) + 360f) % 360f;
        float clampedSat = Math.max(0f, Math.min(1f, sat));
        float clampedVal = Math.max(0f, Math.min(1f, val));

        boolean hueChanged = Math.abs(clampedHue - mHue) > 0.01f;
        mHue = clampedHue;
        mSat = clampedSat;
        mVal = clampedVal;

        if (hueChanged) {
            rebuildHorizontalShader();
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        mRect.set(0, 0, w, h);
        rebuildHorizontalShader();
        mDarkOverlayPaint.setShader(new LinearGradient(
                0, 0, 0, h,
                Color.TRANSPARENT, Color.BLACK,
                Shader.TileMode.CLAMP));
    }

    private void rebuildHorizontalShader() {
        if (getWidth() <= 0) {
            return;
        }
        int pureHue = Color.HSVToColor(new float[] {mHue, 1f, 1f});
        mHuePaint.setShader(new LinearGradient(
                0, 0, getWidth(), 0,
                Color.WHITE, pureHue,
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }

        canvas.drawRoundRect(mRect, mRadius, mRadius, mHuePaint);
        canvas.drawRoundRect(mRect, mRadius, mRadius, mDarkOverlayPaint);
        canvas.drawRoundRect(mRect, mRadius, mRadius, mBorderPaint);

        float dp = getResources().getDisplayMetrics().density;
        float cx = mSat * getWidth();
        float cy = (1f - mVal) * getHeight();
        float thumbRadius = 7f * dp;

        mThumbInnerPaint.setColor(Color.HSVToColor(new float[] {mHue, mSat, mVal}));
        canvas.drawCircle(cx, cy, thumbRadius, mThumbInnerPaint);
        canvas.drawCircle(cx, cy, thumbRadius, mThumbOuterPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
            case MotionEvent.ACTION_MOVE:
                float w = Math.max(1f, getWidth());
                float h = Math.max(1f, getHeight());
                float s = Math.max(0f, Math.min(1f, event.getX() / w));
                float v = Math.max(0f, Math.min(1f, 1f - (event.getY() / h)));
                mSat = s;
                mVal = v;
                invalidate();
                if (mListener != null) {
                    mListener.onSatValChanged(s, v);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}
