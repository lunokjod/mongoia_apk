package com.mongoia.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/**
 * The waveform of the file being cast: one bar per peak, the part already played in blue and
 * the rest dimmed, with a playhead that follows the Chromecast's position.
 */
final class WaveformView extends View {

    private float[] peaks;
    private float progress;
    private final Paint bar = new Paint();
    private final Paint head = new Paint();
    private final Paint glow = new Paint();

    WaveformView(Context ctx) {
        super(ctx);
        bar.setAntiAlias(true);
        head.setAntiAlias(true);
        head.setColor(Color.parseColor("#7FB3FF"));
        glow.setAntiAlias(true);
        glow.setColor(Color.parseColor("#3380C8FF"));
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setVisibility(GONE);
    }

    void setPeaks(float[] peaks) {
        this.peaks = peaks;
        invalidate();
    }

    void setProgress(float progress) {
        this.progress = Math.max(0f, Math.min(1f, progress));
        invalidate();
    }

    float progress() {
        return progress;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (peaks == null || peaks.length == 0) return;
        float w = getWidth();
        float h = getHeight();
        float mid = h / 2f;
        float step = w / peaks.length;
        float barWidth = Math.max(1.5f, step * 0.62f);
        float played = progress * peaks.length;
        for (int i = 0; i < peaks.length; i++) {
            float amp = Math.max(h * 0.03f, peaks[i] * h * 0.44f);
            float x = i * step;
            if (i <= played) {
                bar.setColor(Color.parseColor("#7FB3FF"));
            } else {
                bar.setColor(Color.parseColor("#55FFFFFF"));
            }
            canvas.drawRect(x, mid - amp, x + barWidth, mid + amp, bar);
        }
        float px = progress * w;
        canvas.drawCircle(px, mid, Math.max(4f, h * 0.16f), glow);
        canvas.drawRect(px - 1.5f, h * 0.06f, px + 1.5f, h * 0.94f, head);
    }
}
