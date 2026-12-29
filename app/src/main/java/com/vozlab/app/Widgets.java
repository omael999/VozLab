package com.vozlab.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;

/** Piezas visuales propias: botones con ícono, fader y medidor de nivel. */
final class Widgets {
    private Widgets() { }

    private static final String GLYPHS = "●▶■✕★↺▼▲⇩⇧⊞⌫➜☰✂⚙+−♪▤";
    private static final int[] ICONS = {R.drawable.ic_rec, R.drawable.ic_play, R.drawable.ic_stop, R.drawable.ic_trash_2,
            R.drawable.ic_star, R.drawable.ic_rotate_ccw, R.drawable.ic_chevron_down, R.drawable.ic_chevron_up,
            R.drawable.ic_download, R.drawable.ic_upload, R.drawable.ic_folder_open, R.drawable.ic_eraser,
            R.drawable.ic_wand_sparkles, R.drawable.ic_list, R.drawable.ic_scissors, R.drawable.ic_settings,
            R.drawable.ic_plus, R.drawable.ic_minus, R.drawable.ic_music, R.drawable.ic_file_text};

    /** Botón que dibuja como ícono el símbolo con el que empieza su texto. */
    static final class IconButton extends Button {
        IconButton(Context c) { super(c); }

        @Override
        public void setText(CharSequence s, BufferType type) {
            int k = s == null || s.length() < 2 || s.charAt(1) != ' ' ? -1 : GLYPHS.indexOf(s.charAt(0));
            if (k >= 0) {
                SpannableString sp = new SpannableString(s);
                sp.setSpan(new IconSpan(getContext().getDrawable(ICONS[k]).mutate(), getResources().getDisplayMetrics().density),
                        0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                setContentDescription(s.subSequence(2, s.length()));
                super.setText(sp, type);
            } else {
                setContentDescription(null);
                super.setText(s, type);
            }
        }
    }

    static final class IconSpan extends ReplacementSpan {
        final Drawable d;
        final int size, gap;

        IconSpan(Drawable d, float dens) { this.d = d; size = (int) (18 * dens); gap = (int) (7 * dens); }

        @Override public int getSize(Paint p, CharSequence t, int a, int b, Paint.FontMetricsInt fm) { return size + gap; }

        @Override
        public void draw(Canvas c, CharSequence t, int a, int b, float x, int top, int y, int bottom, Paint p) {
            Paint.FontMetricsInt fm = p.getFontMetricsInt();
            int cy = y + (fm.ascent + fm.descent) / 2;
            d.setColorFilter(p.getColor(), PorterDuff.Mode.SRC_IN);
            d.setBounds((int) x, cy - size / 2, (int) x + size, cy - size / 2 + size);
            d.draw(c);
        }
    }

    /** Fader: el relleno parte del valor de fábrica cuando este no es el mínimo. */
    static final class Fader extends SeekBar {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d, origin;
        private final int accent, under;

        Fader(Context c, float origin, int accent, int under) {
            super(c);
            this.origin = origin;
            this.accent = accent;
            this.under = under;
            d = getResources().getDisplayMetrics().density;
            p.setStrokeCap(Paint.Cap.ROUND);
            setBackground(null);
            setThumb(null);
            setProgressDrawable(null);
            setMinimumHeight((int) (40 * d));
            setPadding((int) (10 * d), 0, (int) (10 * d), 0);
        }

        @Override
        protected synchronized void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), (int) (40 * d));
        }

        @Override
        protected synchronized void onDraw(Canvas c) {
            float a = getPaddingLeft(), b = getWidth() - getPaddingRight(), y = getHeight() / 2f, w = b - a;
            float x = a + w * getProgress() / getMax(), o = a + w * origin;
            p.setStrokeWidth(4 * d);
            p.setColor(0xFF31353F);
            c.drawLine(a, y, b, y, p);
            if (origin > 0.001f && origin < 0.999f) {
                p.setStrokeWidth(2 * d);
                p.setColor(0xFF5A606E);
                c.drawLine(o, y - 6 * d, o, y + 6 * d, p);
            }
            p.setStrokeWidth(4 * d);
            p.setColor(accent);
            if (Math.abs(x - o) > 1) c.drawLine(o, y, x, y, p);
            p.setColor(under);
            c.drawCircle(x, y, (isPressed() ? 13 : 11) * d, p);
            p.setColor(0xFFF1F2F5);
            c.drawCircle(x, y, (isPressed() ? 10 : 8) * d, p);
        }
    }

    /** Medidor de nivel delgado, con caída suave. */
    static final class LevelView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float lv;

        LevelView(Context c) { super(c); }

        void set(float rms) {
            float t = (float) Math.max(0, Math.min(1, (20 * Math.log10(rms + 1e-6) + 54) / 54));
            lv = t > lv ? t : lv * 0.85f + t * 0.15f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int n = 40;
            float w = getWidth() / (float) n, g = getHeight() * 0.6f;
            for (int i = 0; i < n; i++) {
                float f = (i + 0.5f) / n;
                p.setColor(f > lv ? 0xFF2A2E37 : f > 0.92f ? 0xFFFF4D5E : f > 0.78f ? 0xFFFFC145 : 0xFF3CCB9B);
                c.drawRoundRect(i * w, 0, (i + 1) * w - g, getHeight(), g / 2, g / 2, p);
            }
        }
    }
}
