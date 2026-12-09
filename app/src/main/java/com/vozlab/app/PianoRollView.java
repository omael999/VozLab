package com.vozlab.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.util.Iterator;

/**
 * Cuadrícula del piano roll. Toca una celda vacía para poner una nota, toca una nota
 * para quitarla, mantén pulsada una nota para cambiar su sílaba.
 */
public final class PianoRollView extends View {

    public interface Listener {
        void onChanged();
        void onNoteAdded(Song.Note n);
        void onEditNote(Song.Note n);
    }

    static final String[] NAMES = {"Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"};

    public static boolean isBlack(int p) {
        int k = ((p % 12) + 12) % 12;
        return k == 1 || k == 3 || k == 6 || k == 8 || k == 10;
    }

    public static String name(int p) { return NAMES[((p % 12) + 12) % 12] + (p / 12 - 1); }

    public Song song;
    public int low = 48, rows = 25, noteLen = 4;
    public boolean mono = true;
    public float playhead = -1;
    final float rowH, stepW;
    Listener listener;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final GestureDetector gd;

    public PianoRollView(Context c, Song song, Listener l) {
        super(c);
        this.song = song;
        this.listener = l;
        float d = getResources().getDisplayMetrics().density;
        rowH = 22 * d;
        stepW = 26 * d;
        txt.setColor(0xFFFFFFFF);
        txt.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
        txt.setFakeBoldText(true);
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) { tap(e.getX(), e.getY()); return true; }
            @Override public void onLongPress(MotionEvent e) {
                Song.Note n = at(e.getX(), e.getY());
                if (n != null && listener != null) listener.onEditNote(n);
            }
        });
    }

    int pitchAt(float y) { return low + rows - 1 - (int) (y / rowH); }

    int stepAt(float x) { return (int) (x / stepW); }

    Song.Note at(float x, float y) {
        int p = pitchAt(y), s = stepAt(x);
        for (Song.Note n : song.notes) if (n.pitch == p && n.start <= s && s < n.end()) return n;
        return null;
    }

    void tap(float x, float y) {
        int s = stepAt(x), p = pitchAt(y);
        if (s < 0 || s >= song.steps() || p < low || p >= low + rows) return;
        Song.Note hit = at(x, y);
        if (hit != null) {
            song.notes.remove(hit);
        } else {
            Song.Note n = new Song.Note(s, Math.max(1, Math.min(noteLen, song.steps() - s)), p);
            if (mono) {
                for (Iterator<Song.Note> it = song.notes.iterator(); it.hasNext(); ) {
                    Song.Note o = it.next();
                    if (o.start < n.end() && n.start < o.end()) {
                        if (o.start < n.start) o.len = n.start - o.start; else it.remove();
                    }
                }
            }
            song.notes.add(n);
            if (listener != null) listener.onNoteAdded(n);
        }
        if (listener != null) listener.onChanged();
        invalidate();
    }

    public void refresh() { requestLayout(); invalidate(); }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension((int) (song.steps() * stepW) + 1, (int) (rows * rowH) + 1);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) { return gd.onTouchEvent(e) || super.onTouchEvent(e); }

    @Override
    protected void onDraw(Canvas c) {
        int steps = song.steps();
        float W = steps * stepW;
        for (int r = 0; r < rows; r++) {
            int p = low + rows - 1 - r;
            fill.setColor(isBlack(p) ? 0xFF1B1D25 : 0xFF262935);
            c.drawRect(0, r * rowH, W, (r + 1) * rowH, fill);
            if (((p % 12) + 12) % 12 == 0) {
                line.setColor(0xFF3C4050);
                c.drawLine(0, (r + 1) * rowH, W, (r + 1) * rowH, line);
            }
        }
        for (int s = 0; s <= steps; s++) {
            line.setColor(s % 16 == 0 ? 0xFF6A7088 : s % 4 == 0 ? 0xFF3E4252 : 0xFF2E313C);
            line.setStrokeWidth(s % 16 == 0 ? 2 : 1);
            c.drawLine(s * stepW, 0, s * stepW, rows * rowH, line);
        }
        float rad = rowH * 0.25f;
        for (Song.Note n : song.notes) {
            if (n.pitch < low) { fill.setColor(0x88FF5A36); c.drawRect(n.start * stepW, rows * rowH - 4, n.end() * stepW, rows * rowH, fill); continue; }
            if (n.pitch >= low + rows) { fill.setColor(0x88FF5A36); c.drawRect(n.start * stepW, 0, n.end() * stepW, 4, fill); continue; }
            int r = low + rows - 1 - n.pitch;
            rf.set(n.start * stepW + 1.5f, r * rowH + 1.5f, n.end() * stepW - 1.5f, (r + 1) * rowH - 1.5f);
            fill.setColor(0xFFFF5A36);
            c.drawRoundRect(rf, rad, rad, fill);
            if (n.shown != null && !n.shown.isEmpty()) {
                c.save();
                c.clipRect(rf);
                c.drawText(n.shown, rf.left + 5, rf.bottom - rowH * 0.28f, txt);
                c.restore();
            }
        }
        if (playhead >= 0) {
            line.setColor(0xFF2FD3A0);
            line.setStrokeWidth(3);
            c.drawLine(playhead * stepW, 0, playhead * stepW, rows * rowH, line);
        }
    }

    /** Teclado a la izquierda del piano roll. */
    public static final class Keys extends View {
        final PianoRollView roll;
        final Paint fill = new Paint(), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        public interface Press { void on(int pitch); }
        Press press;

        public Keys(Context c, PianoRollView roll, Press p) {
            super(c);
            this.roll = roll;
            this.press = p;
            txt.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
            txt.setColor(0xFF22242C);
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension((int) (46 * getResources().getDisplayMetrics().density), (int) (roll.rows * roll.rowH) + 1);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                int p = roll.pitchAt(e.getY());
                if (press != null && p >= roll.low && p < roll.low + roll.rows) press.on(p);
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            for (int r = 0; r < roll.rows; r++) {
                int p = roll.low + roll.rows - 1 - r;
                boolean b = isBlack(p);
                fill.setColor(b ? 0xFF14151B : 0xFFE6E7EE);
                c.drawRect(0, r * roll.rowH + 0.5f, b ? w * 0.7f : w, (r + 1) * roll.rowH - 0.5f, fill);
                if (b) { fill.setColor(0xFFE6E7EE); c.drawRect(w * 0.7f, r * roll.rowH, w, (r + 1) * roll.rowH, fill); }
                if (!b) {
                    txt.setFakeBoldText(p % 12 == 0);
                    c.drawText(name(p), 4, (r + 1) * roll.rowH - roll.rowH * 0.28f, txt);
                }
            }
        }
    }
}
