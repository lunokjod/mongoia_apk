package com.mongoia.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Small on/off switch drawn by hand: the platform Switch widget does not render with the
 * app theme (Theme.Black.NoTitleBar), so the toggle is painted here.
 */
public class ToggleSwitch extends View {

    public interface OnChangeListener {
        void onChanged(ToggleSwitch view, boolean checked);
    }

    private boolean checked;
    private float progress;   /* 0 = off (thumb left), 1 = on (thumb right) */
    private OnChangeListener listener;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final float density;

    public ToggleSwitch(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        trackPaint.setColor(Color.parseColor("#555555"));
        thumbPaint.setColor(Color.parseColor("#EEEEEE"));
        setClickable(true);
        setFocusable(true);
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean on) {
        checked = on;
        progress = on ? 1f : 0f;
        invalidate();
    }

    public void setOnChangeListener(OnChangeListener l) {
        listener = l;
    }

    public void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Math.round(52 * density);
        int h = Math.round(30 * density);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h * 0.5f;

        /* track: grey when off, blue when on (interpolated by progress) */
        int offColor = Color.parseColor("#555555");
        int onColor = Color.parseColor("#7FB3FF");
        int colorR = (int) (Color.red(offColor) + (Color.red(onColor) - Color.red(offColor)) * progress);
        int colorG = (int) (Color.green(offColor) + (Color.green(onColor) - Color.green(offColor)) * progress);
        int colorB = (int) (Color.blue(offColor) + (Color.blue(onColor) - Color.blue(offColor)) * progress);
        trackPaint.setColor(Color.rgb(colorR, colorG, colorB));
        trackRect.set(0, 0, w, h);
        canvas.drawRoundRect(trackRect, r, r, trackPaint);

        /* thumb */
        float pad = 2 * density;
        float thumbR = r - pad;
        float cx = r + (w - 2 * r) * progress;
        canvas.drawCircle(cx, r, thumbR, thumbPaint);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.35f);
    }

    @Override
    public boolean performClick() {
        if (!isEnabled()) return false;
        toggle();
        return super.performClick();
    }

    private void toggle() {
        checked = !checked;
        float target = checked ? 1f : 0f;
        android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofFloat(progress, target);
        anim.setDuration(140);
        anim.addUpdateListener(a -> setProgress((float) a.getAnimatedValue()));
        anim.start();
        if (listener != null) listener.onChanged(this, checked);
    }
}
