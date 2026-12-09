package com.vozlab.app;

import java.util.Random;

/**
 * Procesamiento de audio. Todo trabaja con float mono a 44 100 Hz.
 *
 * Cambio de tono: TD-PSOLA (Pitch-Synchronous Overlap-Add). Se detecta el periodo
 * de la voz, se cortan "granos" de dos periodos centrados en cada pulso glotal y se
 * vuelven a sumar con otro espaciado. Así cambia el tono sin cambiar la duración ni
 * los formantes. El timbre (formantes) se cambia aparte remuestreando antes de PSOLA.
 */
public final class Dsp {
    public static final int SR = 44100;
    public static final int HOP = 220; // 5 ms

    private Dsp() { }

    public interface Curve { double at(double frac); }

    // ------------------------------------------------------------------ utilidades

    /** ratio > 1 acorta (sube el tono), ratio < 1 alarga. Interpolación lineal. */
    public static float[] resample(float[] x, double ratio) {
        if (x.length == 0) return x;
        if (Math.abs(ratio - 1) < 1e-6) return x.clone();
        int n = Math.max(1, (int) Math.floor((x.length - 1) / ratio) + 1);
        float[] y = new float[n];
        int last = x.length - 1;
        for (int i = 0; i < n; i++) {
            double p = i * ratio;
            int k = (int) p;
            double f = p - k;
            float a = x[Math.min(k, last)], b = x[Math.min(k + 1, last)];
            y[i] = (float) (a + (b - a) * f);
        }
        return y;
    }

    public static void reverse(float[] x) {
        for (int i = 0, j = x.length - 1; i < j; i++, j--) { float t = x[i]; x[i] = x[j]; x[j] = t; }
    }

    public static float peak(float[] x) {
        float p = 0;
        for (float s : x) { float a = Math.abs(s); if (a > p) p = a; }
        return p;
    }

    public static double rms(float[] x) {
        if (x.length == 0) return 0;
        double s = 0;
        for (float v : x) s += v * v;
        return Math.sqrt(s / x.length);
    }

    public static void normalize(float[] x, float target) {
        float p = peak(x);
        if (p < 1e-6f) return;
        float g = target / p;
        for (int i = 0; i < x.length; i++) x[i] *= g;
    }

    private static float median(float a, float b, float c) {
        return Math.max(Math.min(a, b), Math.min(Math.max(a, b), c));
    }

    // ------------------------------------------------------------------ detección de tono

    /** Periodo (en muestras a SR) cada HOP muestras; 0 = sordo o silencio. */
    public static float[] pitchTrack(float[] x) {
        final int dec = 4;
        int n = x.length / dec;
        int frames = x.length / HOP + 1;
        float[] per = new float[frames];
        if (n < 400) return per;
        float[] d = new float[n];
        for (int i = 0; i < n; i++) {
            float s = 0;
            for (int j = 0; j < dec; j++) s += x[i * dec + j];
            d[i] = s / dec;
        }
        final int dsr = SR / dec;
        final int minLag = dsr / 500, maxLag = dsr / 60;
        final int win = maxLag * 2;

        float[] rms = new float[frames];
        float maxRms = 0;
        for (int f = 0; f < frames; f++) {
            int c = f * HOP / dec, s0 = Math.max(0, c - win / 2), s1 = Math.min(n, s0 + win);
            double e = 0;
            for (int i = s0; i < s1; i++) e += d[i] * d[i];
            rms[f] = (float) Math.sqrt(e / Math.max(1, s1 - s0));
            if (rms[f] > maxRms) maxRms = rms[f];
        }
        float thr = Math.max(maxRms * 0.06f, 0.004f);
        double[] r = new double[maxLag + 2];

        for (int f = 0; f < frames; f++) {
            if (rms[f] < thr) continue;
            int s = Math.max(0, f * HOP / dec - win / 2);
            if (s + win + maxLag + 1 >= n) continue;
            double e0 = 0, e1 = 0;
            for (int i = 0; i < win; i++) e0 += d[s + i] * d[s + i];
            for (int i = 0; i < win; i++) { double q = d[s + minLag + i]; e1 += q * q; }
            double best = 0;
            for (int lag = minLag; lag <= maxLag; lag++) {
                if (lag > minLag) {
                    double a = d[s + lag - 1], b = d[s + lag - 1 + win];
                    e1 += b * b - a * a;
                }
                double num = 0;
                for (int i = 0; i < win; i++) num += d[s + i] * d[s + i + lag];
                double v = num / Math.sqrt(e0 * Math.max(e1, 1e-12) + 1e-12);
                r[lag] = v;
                if (v > best) best = v;
            }
            if (best < 0.5) continue;
            int pick = -1;
            for (int lag = minLag + 1; lag < maxLag; lag++) {
                if (r[lag] >= 0.9 * best && r[lag] >= r[lag - 1] && r[lag] >= r[lag + 1]) { pick = lag; break; }
            }
            if (pick < 0) continue;
            double a = r[pick - 1], b = r[pick], c = r[pick + 1];
            double den = a - 2 * b + c;
            double off = Math.abs(den) > 1e-9 ? 0.5 * (a - c) / den : 0;
            off = Math.max(-0.5, Math.min(0.5, off));
            per[f] = (float) ((pick + off) * dec);
        }
        float[] out = per.clone();
        for (int f = 1; f < frames - 1; f++) {
            float a = per[f - 1], b = per[f], c = per[f + 1];
            if (b > 0 && a == 0 && c == 0) { out[f] = 0; continue; }
            if (a > 0 && b > 0 && c > 0) out[f] = median(a, b, c);
        }
        return out;
    }

    // ------------------------------------------------------------------ PSOLA

    /**
     * @param stretch duración de salida = duración de entrada × stretch
     * @param ratio   factor de tono a lo largo de la salida (0..1)
     * @param fixedHz si > 0, todas las partes sonoras salen a esta frecuencia × ratio (voz robótica plana)
     */
    public static float[] psola(float[] x, double stretch, Curve ratio, double fixedHz) {
        if (x.length < 64) return x.clone();
        float[] per = pitchTrack(x);
        final int UNV = 220;
        int cap = x.length / 30 + 16;
        int[] m = new int[cap], T = new int[cap];
        boolean[] vo = new boolean[cap];
        int M = 0;
        int t = 0;
        boolean prevV = false;
        while (t < x.length) {
            if (M >= cap) {
                cap *= 2;
                m = java.util.Arrays.copyOf(m, cap);
                T = java.util.Arrays.copyOf(T, cap);
                vo = java.util.Arrays.copyOf(vo, cap);
            }
            float p = per[Math.min(t / HOP, per.length - 1)];
            if (p > 0) {
                int P = Math.max(20, Math.round(p));
                int lo = prevV ? t - P / 5 : t, hi = prevV ? t + P / 5 : t + P;
                lo = Math.max(0, lo);
                hi = Math.min(x.length - 1, hi);
                int best = lo;
                float bv = -1e9f;
                for (int i = lo; i <= hi; i++) if (x[i] > bv) { bv = x[i]; best = i; }
                if (M > 0 && best <= m[M - 1]) best = m[M - 1] + P;
                m[M] = best; T[M] = P; vo[M] = true; M++;
                t = best + P;
                prevV = true;
            } else {
                m[M] = t; T[M] = UNV; vo[M] = false; M++;
                t += UNV;
                prevV = false;
            }
        }

        int outLen = Math.max(1, (int) Math.round(x.length * stretch));
        float[] y = new float[outLen], w = new float[outLen];
        double to = 0;
        int k = 0;
        while (to < outLen) {
            double ti = to / stretch;
            while (k + 1 < M && Math.abs(m[k + 1] - ti) <= Math.abs(m[k] - ti)) k++;
            boolean voiced = vo[k];
            int half = T[k];
            int c = voiced ? m[k] : (int) Math.round(ti);
            double step;
            if (voiced) {
                double rr = Math.max(0.2, ratio.at(to / outLen));
                step = fixedHz > 0 ? SR / (fixedHz * rr) : T[k] / rr;
            } else {
                step = half;
            }
            int pos = (int) Math.round(to);
            double inv = Math.PI / half;
            for (int i = -half; i < half; i++) {
                int si = c + i, di = pos + i;
                if (si < 0 || si >= x.length || di < 0 || di >= outLen) continue;
                float wv = (float) (0.5 + 0.5 * Math.cos(i * inv));
                y[di] += x[si] * wv;
                w[di] += wv;
            }
            to += Math.max(step, 8);
        }
        for (int i = 0; i < outLen; i++) if (w[i] > 1f) y[i] /= w[i];
        return y;
    }

    // ------------------------------------------------------------------ cadena de efectos

    public static float[] process(float[] in, Params p) {
        if (in == null || in.length == 0) return new float[0];
        float[] x = in.clone();
        if (p.reverse) reverse(x);
        double P = Math.pow(2, p.get("pitch") / 12.0), F = p.get("formant"), S = p.get("speed"), mono = p.get("monoHz");
        if (Math.abs(P - 1) > 1e-3 || Math.abs(F - 1) > 1e-3 || Math.abs(S - 1) > 1e-3 || mono > 0) {
            if (Math.abs(F - 1) > 1e-3) x = resample(x, F);
            final double r = mono > 0 ? 1.0 : P / F;
            x = psola(x, F / S, f -> r, mono > 0 ? mono * P : 0);
        }
        return effects(x, p);
    }

    public static float[] effects(float[] x, Params p) {
        double echoMs = p.get("echoMs"), echoFb = p.get("echoFb"), echoMix = p.get("echoMix");
        double rev = p.get("revMix"), size = p.get("revSize");
        int tail = 0;
        if (echoMs > 1 && echoMix > 0.001) {
            int D = (int) (echoMs * SR / 1000);
            double reps = echoFb > 0.01 ? Math.log(0.003) / Math.log(echoFb) : 1;
            tail = Math.max(tail, (int) Math.min(SR * 5.0, D * (reps + 1)));
        }
        if (rev > 0.001) tail = Math.max(tail, (int) (SR * (0.8 + 2.5 * size)));
        float[] y = new float[x.length + tail];
        System.arraycopy(x, 0, y, 0, x.length);
        normalize(y, 0.9f);

        double ringHz = p.get("ringHz"), ringMix = p.get("ringMix");
        if (ringHz > 0.5 && ringMix > 0.001) {
            double w = 2 * Math.PI * ringHz / SR;
            for (int i = 0; i < y.length; i++) y[i] *= (float) ((1 - ringMix) + ringMix * Math.sin(w * i));
        }
        double drive = p.get("drive");
        if (drive > 0.001) {
            double k = 1 + drive * 25, norm = Math.tanh(k);
            for (int i = 0; i < y.length; i++) y[i] = (float) (Math.tanh(k * y[i]) / norm);
        }
        double noise = p.get("noise");
        if (noise > 0.0005) {
            Random r = new Random(7);
            for (int i = 0; i < y.length; i++) y[i] += (float) ((r.nextFloat() * 2 - 1) * noise);
        }
        double hp = p.get("hp"), lp = p.get("lp");
        if (hp >= 20) { biquad(y, true, hp); biquad(y, true, hp); }
        if (lp < 19000) { biquad(y, false, lp); biquad(y, false, lp); }

        double bits = p.get("bits");
        int hold = (int) Math.round(p.get("hold"));
        if (bits < 15.5 || hold > 1) {
            double q = Math.pow(2, Math.round(bits) - 1);
            float hv = 0;
            for (int i = 0; i < y.length; i++) {
                if (hold <= 1 || i % hold == 0) hv = (float) (Math.round(y[i] * q) / q);
                y[i] = hv;
            }
        }
        double vibRate = p.get("vibRate"), vibDepth = p.get("vibDepth");
        if (vibRate > 0.01 && vibDepth > 0.01) {
            double d = vibDepth * SR / 1000;
            y = modDelay(y, d, d, vibRate, 0);
        }
        double chorus = p.get("chorus");
        if (chorus > 0.001) {
            float[] v1 = modDelay(y, 0.020 * SR, 0.003 * SR, 0.8, 0);
            float[] v2 = modDelay(y, 0.027 * SR, 0.004 * SR, 1.13, 1.7);
            float g = (float) (1 / (1 + chorus * 0.6));
            for (int i = 0; i < y.length; i++) y[i] = (float) ((y[i] + chorus * 0.6 * 0.5 * (v1[i] + v2[i])) * g);
        }
        double tremRate = p.get("tremRate"), tremDepth = p.get("tremDepth");
        if (tremRate > 0.01 && tremDepth > 0.001) {
            double w = 2 * Math.PI * tremRate / SR;
            for (int i = 0; i < y.length; i++) y[i] *= (float) (1 - tremDepth * (0.5 + 0.5 * Math.sin(w * i)));
        }
        if (echoMs > 1 && echoMix > 0.001) {
            int D = Math.max(1, (int) (echoMs * SR / 1000));
            float[] e = new float[y.length];
            for (int i = D; i < y.length; i++) e[i] = (float) (y[i - D] + echoFb * e[i - D]);
            for (int i = 0; i < y.length; i++) y[i] += (float) (echoMix * e[i]);
        }
        if (rev > 0.001) reverb(y, rev, size);
        normalize(y, 0.9f);
        int end = y.length;
        while (end > x.length && Math.abs(y[end - 1]) < 0.003f) end--;
        end = Math.min(y.length, end + SR / 10);
        return end < y.length ? java.util.Arrays.copyOf(y, end) : y;
    }

    /** Biquad RBJ de 12 dB/octava. */
    static void biquad(float[] x, boolean highpass, double f0) {
        f0 = Math.min(f0, SR * 0.45);
        double w0 = 2 * Math.PI * f0 / SR, cs = Math.cos(w0), al = Math.sin(w0) / (2 * 0.7071);
        double b0, b1, b2, a0 = 1 + al, a1 = -2 * cs, a2 = 1 - al;
        if (highpass) { b0 = (1 + cs) / 2; b1 = -(1 + cs); b2 = (1 + cs) / 2; }
        else { b0 = (1 - cs) / 2; b1 = 1 - cs; b2 = (1 - cs) / 2; }
        b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0;
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double in = x[i];
            double out = b0 * in + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = in; y2 = y1; y1 = out;
            x[i] = (float) out;
        }
    }

    /** Pasabanda RBJ (ganancia 0 dB en el centro). */
    static void bandpass(float[] x, double f0, double q) {
        f0 = Math.min(f0, SR * 0.45);
        double w0 = 2 * Math.PI * f0 / SR, cs = Math.cos(w0), al = Math.sin(w0) / (2 * q);
        double a0 = 1 + al, b0 = al / a0, b2 = -al / a0, a1 = -2 * cs / a0, a2 = (1 - al) / a0;
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double in = x[i];
            double out = b0 * in + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = in; y2 = y1; y1 = out;
            x[i] = (float) out;
        }
    }

    /** Línea de retardo modulada (vibrato y coro). */
    static float[] modDelay(float[] x, double base, double depth, double rate, double phase) {
        float[] y = new float[x.length];
        double w = 2 * Math.PI * rate / SR;
        for (int i = 0; i < x.length; i++) {
            double p = i - (base + depth * Math.sin(w * i + phase));
            if (p < 0) continue;
            int k = (int) p;
            double f = p - k;
            float a = x[k], b = k + 1 < x.length ? x[k + 1] : 0;
            y[i] = (float) (a + (b - a) * f);
        }
        return y;
    }

    /** Reverberación tipo Freeverb (8 filtros peine + 4 pasatodo). */
    static void reverb(float[] y, double mix, double size) {
        int[] cd = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        int[] ad = {556, 441, 341, 225};
        double sc = 0.6 + 0.8 * size, fb = 0.70 + 0.27 * size, damp = 0.3;
        int n = y.length;
        float[] wet = new float[n];
        for (int c : cd) {
            int D = Math.max(1, (int) (c * sc));
            float[] buf = new float[D];
            int bi = 0;
            double lpv = 0;
            for (int i = 0; i < n; i++) {
                float out = buf[bi];
                lpv = out * (1 - damp) + lpv * damp;
                buf[bi] = (float) (y[i] * 0.1 + lpv * fb);
                if (++bi >= D) bi = 0;
                wet[i] += out;
            }
        }
        for (int a : ad) {
            int D = (int) (a * sc);
            float[] buf = new float[D];
            int bi = 0;
            for (int i = 0; i < n; i++) {
                float bo = buf[bi];
                float in = wet[i];
                wet[i] = -in + bo;
                buf[bi] = in + bo * 0.5f;
                if (++bi >= D) bi = 0;
            }
        }
        double rd = rms(y), rw = rms(wet);
        if (rw < 1e-9) return;
        double g = rd / rw * 0.9;
        for (int i = 0; i < n; i++) y[i] = (float) (y[i] * (1 - mix * 0.5) + wet[i] * g * mix);
    }
}
