package com.vozlab.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Dibuja la forma de onda de un audio. */
public final class WaveView extends View {
    private float[] data;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mid = new Paint();
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String empty = "Sin audio";

    public WaveView(Context c, int color) {
        super(c);
        line.setColor(color);
        line.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
        mid.setColor(0x33FFFFFF);
        txt.setColor(0xFF7D8194);
        txt.setTextSize(13 * getResources().getDisplayMetrics().scaledDensity);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(float[] d) { data = d; invalidate(); }

    public void setEmptyText(String s) { empty = s; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float cy = h / 2f;
        c.drawLine(0, cy, w, cy, mid);
        if (data == null || data.length == 0) {
            c.drawText(empty, w / 2f, cy - 8, txt);
            return;
        }
        float pk = Math.max(Dsp.peak(data), 1e-4f);
        float per = data.length / (float) Math.max(1, w);
        for (int x = 0; x < w; x++) {
            int a = (int) (x * per), b = Math.min(data.length, (int) ((x + 1) * per) + 1);
            float mn = 0, mx = 0;
            for (int i = a; i < b; i++) { float v = data[i]; if (v < mn) mn = v; if (v > mx) mx = v; }
            c.drawLine(x, cy - mx / pk * cy * 0.92f, x, cy - mn / pk * cy * 0.92f + 1, line);
        }
    }
}
