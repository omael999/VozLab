package com.vozlab.app;

import java.util.ArrayList;
import java.util.Random;

/**
 * Voz sintética de respaldo (síntesis por formantes): pulso glótico + 3 resonadores.
 * Sirve para que la app hable desde el primer momento y para rellenar sílabas que
 * todavía no están grabadas en el banco.
 */
public final class FormantSynth {
    private FormantSynth() { }

    static final int SR = Dsp.SR;
    private static final Random RND = new Random(3);

    static double[] vowel(char v) {
        switch (v) {
            case 'a': return new double[]{800, 1200, 2500};
            case 'e': return new double[]{450, 1900, 2550};
            case 'i': return new double[]{300, 2250, 2950};
            case 'o': return new double[]{500, 900, 2450};
            default: return new double[]{330, 750, 2350};
        }
    }

    /** Pronuncia una clave fonética ("pla", "ch", "s"...) con voz sintética. */
    public static float[] say(String key, double f0) {
        ArrayList<float[]> parts = new ArrayList<>();
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if ("aeiou".indexOf(c) >= 0) { parts.add(voiced(vowel(c), 0.13, f0, 1.0, false)); continue; }
            if (c == 'c' && i + 1 < key.length() && key.charAt(i + 1) == 'h') {
                parts.add(silence(0.015)); parts.add(noise(0.07, 2500, 0.35)); i++; continue;
            }
            switch (c) {
                case 's': parts.add(noise(0.08, 4500, 0.3)); break;
                case 'f': parts.add(noise(0.07, 2000, 0.18)); break;
                case 'j': parts.add(noise(0.07, 1200, 0.3)); break;
                case 'p': case 't': case 'k': case 'b': case 'd': case 'g':
                    parts.add(silence(0.025)); parts.add(noise(0.012, c == 'p' || c == 'b' ? 800 : 2500, 0.4)); break;
                case 'm': case 'n': case 'ñ':
                    parts.add(voiced(new double[]{250, 1100, 2500}, 0.055, f0, 0.5, false)); break;
                case 'r':
                    parts.add(voiced(new double[]{400, 1300, 2600}, 0.05, f0, 0.6, true)); break;
                case 'l': case 'y':
                    parts.add(voiced(new double[]{350, 1700, 2700}, 0.05, f0, 0.6, false)); break;
                default: break;
            }
        }
        float[] out = new float[0];
        for (float[] p : parts) out = Loquendo.joinXfade(out, p, (int) (0.006 * SR));
        if (out.length > 0) AudioIO.normalizeLoudness(out, 0.1f);
        return out;
    }

    static float[] silence(double sec) { return new float[(int) (sec * SR)]; }

    static float[] noise(double sec, double hp, double amp) {
        float[] x = new float[(int) (sec * SR)];
        for (int i = 0; i < x.length; i++) x[i] = (float) ((RND.nextFloat() * 2 - 1) * amp);
        Dsp.biquad(x, true, hp);
        envelope(x, 0.008);
        return x;
    }

    static float[] voiced(double[] F, double sec, double f0, double amp, boolean trill) {
        int n = (int) (sec * SR);
        float[] src = new float[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            double f = f0 * (1 - 0.06 * i / n) * (1 + 0.01 * Math.sin(2 * Math.PI * 5 * i / SR));
            ph += f / SR;
            if (ph >= 1) ph -= 1;
            double g = ph < 0.6 ? Math.sin(Math.PI * ph / 0.6) : 0;
            src[i] = (float) (g * g - 0.25);
            if (trill) src[i] *= (float) (0.55 + 0.45 * Math.sin(2 * Math.PI * 25 * i / SR));
        }
        double[] bw = {80, 100, 130};
        float[] y = src;
        for (int k = 0; k < 3; k++) y = resonate(y, F[k], bw[k]);
        Dsp.normalize(y, (float) (0.8 * amp));
        envelope(y, 0.012);
        return y;
    }

    static float[] resonate(float[] x, double f, double bw) {
        double r = Math.exp(-Math.PI * bw / SR);
        double a1 = 2 * r * Math.cos(2 * Math.PI * f / SR), a2 = -r * r, g = 1 - r;
        float[] y = new float[x.length];
        double y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double v = g * x[i] + a1 * y1 + a2 * y2;
            y2 = y1; y1 = v;
            y[i] = (float) v;
        }
        return y;
    }

    static void envelope(float[] x, double fadeSec) {
        int f = Math.min(x.length / 2, (int) (fadeSec * SR));
        for (int i = 0; i < f; i++) {
            float g = (float) i / f;
            x[i] *= g;
            x[x.length - 1 - i] *= g;
        }
    }
}
