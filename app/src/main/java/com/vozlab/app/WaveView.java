package com.vozlab.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** Forma de onda en barras, con el avance de la reproducción. */
public final class WaveView extends View {
    private float[] data, peaks;
    private float progress = -1;
    private final int color;
    private final float d;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String empty = "Sin audio";

    public WaveView(Context c, int color, Typeface tf) {
        super(c);
        this.color = color;
        d = getResources().getDisplayMetrics().density;
        bar.setStrokeCap(Paint.Cap.ROUND);
        bar.setStrokeWidth(2.5f * d);
        txt.setColor(0xFF8A909C);
        txt.setTypeface(tf);
        txt.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(float[] x) { data = x; peaks = null; progress = -1; invalidate(); }

    public float[] data() { return data; }

    public void setEmptyText(String s) { empty = s; invalidate(); }

    /** -1 = no está sonando. */
    public void setProgress(float p) {
        if (Math.abs(p - progress) < 0.0005f) return;
        progress = p;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { peaks = null; }

    private void measurePeaks(int n) {
        peaks = new float[n];
        float pk = Math.max(Dsp.peak(data), 1e-4f), per = data.length / (float) n;
        for (int k = 0; k < n; k++) {
            int a = (int) (k * per), b = Math.min(data.length, (int) ((k + 1) * per) + 1);
            float m = 0;
            for (int i = a; i < b; i++) m = Math.max(m, Math.abs(data[i]));
            peaks[k] = m / pk;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cy = h / 2f, pad = 12 * d, step = 4.5f * d;
        int n = Math.max(1, (int) ((w - 2 * pad) / step));
        if (data == null || data.length == 0) {
            bar.setColor(0xFF31353F);
            for (int k = 0; k < n; k++) c.drawPoint(pad + (k + 0.5f) * step, cy + 16 * d, bar);
            c.drawText(empty, w / 2f, cy - 2 * d, txt);
            return;
        }
        if (peaks == null || peaks.length != n) measurePeaks(n);
        int dim = (color & 0xFFFFFF) | 0x59000000;
        for (int k = 0; k < n; k++) {
            float x = pad + (k + 0.5f) * step, r = Math.max(0.5f, peaks[k] * (cy - 10 * d));
            bar.setColor(progress < 0 || (k + 0.5f) / n <= progress ? color : dim);
            c.drawLine(x, cy - r, x, cy + r, bar);
        }
    }
}
