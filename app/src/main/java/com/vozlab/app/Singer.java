package com.vozlab.app;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

/**
 * Modo canto.
 *
 * Vocaloid: cada nota del piano roll se canta con una sílaba. La consonante se coloca
 * justo antes del tiempo (como hacen los cantantes) y la vocal se estira con PSOLA hasta
 * la duración de la nota, a la altura exacta de la nota, con vibrato y portamento.
 *
 * Vocoder: banco de filtros. La envolvente de cada banda de la voz (moduladora) controla
 * la misma banda de un sintetizador que toca las notas del piano roll (portadora).
 */
public final class Singer {
    private Singer() { }

    static final int SR = Dsp.SR;

    public static final class Settings {
        public int bpm = 110, bands = 20, wave = 0, order = 28;
        public double transpose = 0, vibrato = 0.35, portaMs = 60, formant = 1.0, noise = 0.25, dry = 0;
    }

    public static double hz(double midi) { return 440 * Math.pow(2, (midi - 69) / 12.0); }

    public static double stepSec(int bpm) { return 60.0 / bpm / 4; }

    // ------------------------------------------------------------------ Vocaloid

    /** lyrics: una sílaba por nota, en el mismo orden que song.sorted(). */
    public static float[] sing(Song song, List<String> lyrics, VoiceBank bank, Settings s) throws IOException {
        List<Song.Note> ns = song.sorted();
        double st = stepSec(s.bpm);
        int total = (int) (song.steps() * st * SR) + SR;
        float[] out = new float[total];
        HashMap<String, float[]> cache = new HashMap<>();
        double prevHz = 0;
        int prevEnd = Integer.MIN_VALUE / 2;
        for (int i = 0; i < ns.size(); i++) {
            Song.Note n = ns.get(i);
            int start = (int) (n.start * st * SR);
            int end = (int) (n.end() * st * SR);
            if (i + 1 < ns.size()) end = Math.min(end, (int) (ns.get(i + 1).start * st * SR));
            int len = Math.max((int) (0.06 * SR), end - start);
            double h = hz(n.pitch + s.transpose);

            String lyr = i < lyrics.size() ? lyrics.get(i) : "";
            String key = Syllabifier.key(lyr);
            if (key.isEmpty()) key = "a";
            float[] raw = cache.get(key);
            if (raw == null) {
                raw = Loquendo.unitAudio(key, bank, true);
                if (raw.length == 0) raw = FormantSynth.say(key, 150);
                if (Math.abs(s.formant - 1) > 1e-3) raw = Dsp.resample(raw, s.formant);
                cache.put(key, raw);
            }
            if (raw.length < 200) continue;

            // separar consonante inicial (sorda/no periódica) y vocal
            float[] per = Dsp.pitchTrack(raw);
            int v0 = 0;
            while (v0 < per.length && per[v0] == 0) v0++;
            int consLen = v0 >= per.length ? 0 : Math.min(v0 * Dsp.HOP, raw.length);
            consLen = Math.min(consLen, (int) Math.min(0.25 * SR, len * 0.6));
            float[] cons = Arrays.copyOfRange(raw, 0, consLen);
            float[] vow = Arrays.copyOfRange(raw, consLen, raw.length);
            if (vow.length < 600) { vow = raw; cons = new float[0]; }

            double stretch = len / (double) vow.length;
            boolean legato = prevHz > 0 && start - prevEnd < st * SR * 0.6;
            final double glide = legato ? 12 * Math.log(prevHz / h) / Math.log(2) : 0;
            final double porta = s.portaMs / 1000.0, vdepth = s.vibrato, dur = len / (double) SR;
            Dsp.Curve curve = f -> {
                double t = f * dur, semi = 0;
                if (porta > 0 && t < porta) semi += glide * (1 - t / porta);
                if (t > 0.2) semi += vdepth * Math.min(1, (t - 0.2) / 0.25) * Math.sin(2 * Math.PI * 5.5 * t);
                return Math.pow(2, semi / 12);
            };
            float[] sung = Dsp.psola(vow, stretch, curve, h);
            fade(sung, (int) (0.006 * SR), (int) (0.03 * SR));

            mix(out, cons, start - cons.length);
            mix(out, sung, start);
            prevHz = h;
            prevEnd = end;
        }
        return finish(out);
    }

    // ------------------------------------------------------------------ Vocoder

    public static float[] vocode(float[] mod, Song song, Settings s) {
        if (mod == null || mod.length == 0) return new float[0];
        int n = mod.length;
        float[] m = mod.clone();
        Dsp.normalize(m, 0.9f);
        float[] car = carrier(song, s, n);
        float[] out = new float[n];
        int B = Math.max(4, s.bands);
        double lo = 110, hi = 7500, r = Math.pow(hi / lo, 1.0 / B), q = Math.sqrt(r) / (r - 1);
        double att = Math.exp(-1 / (0.002 * SR)), rel = Math.exp(-1 / (0.025 * SR));
        for (int b = 0; b < B; b++) {
            double fc = lo * Math.pow(r, b + 0.5);
            float[] mb = m.clone();
            Dsp.bandpass(mb, fc, q);
            Dsp.bandpass(mb, fc, q);
            float[] cb = car.clone();
            Dsp.bandpass(cb, fc, q);
            Dsp.bandpass(cb, fc, q);
            double cr = Dsp.rms(cb);
            if (cr < 1e-7) continue;
            float g = (float) (1 / cr);
            double env = 0;
            for (int i = 0; i < n; i++) {
                double a = Math.abs(mb[i]);
                env = a > env ? att * env + (1 - att) * a : rel * env + (1 - rel) * a;
                out[i] += (float) (cb[i] * g * env);
            }
        }
        Dsp.normalize(out, 0.9f);
        if (s.noise > 0.001) {
            float[] hf = m.clone();
            Dsp.biquad(hf, true, 4500);
            Dsp.biquad(hf, true, 4500);
            float[] ns = new float[n];
            Random rnd = new Random(5);
            double env = 0;
            for (int i = 0; i < n; i++) {
                double a = Math.abs(hf[i]);
                env = a > env ? att * env + (1 - att) * a : rel * env + (1 - rel) * a;
                ns[i] = (float) ((rnd.nextFloat() * 2 - 1) * env);
            }
            Dsp.biquad(ns, true, 3500);
            Dsp.normalize(ns, 0.9f);
            for (int i = 0; i < n; i++) out[i] += (float) (ns[i] * s.noise);
        }
        if (s.dry > 0.001) for (int i = 0; i < n; i++) out[i] += (float) (m[i] * s.dry);
        Dsp.normalize(out, 0.9f);
        return out;
    }

    /** Sintetizador polifónico que toca la canción en bucle hasta cubrir n muestras. */
    static float[] carrier(Song song, Settings s, int n) {
        float[] c = new float[n];
        double st = stepSec(s.bpm);
        List<Song.Note> ns = song.sorted();
        if (ns.isEmpty()) {
            osc(c, 0, n, hz(48 + s.transpose), s.wave);
            return c;
        }
        int songLen = Math.max(1, (int) (song.steps() * st * SR));
        for (int base = 0; base < n; base += songLen) {
            for (Song.Note nt : ns) {
                int a = base + (int) (nt.start * st * SR);
                int len = (int) (nt.len * st * SR);
                if (a >= n) continue;
                osc(c, a, Math.min(len, n - a), hz(nt.pitch + s.transpose), s.wave);
            }
        }
        return c;
    }

    static void osc(float[] c, int start, int len, double f, int wave) {
        double[] det = wave == 2 ? new double[]{-0.006, 0, 0.006} : new double[]{0};
        int atk = (int) (0.005 * SR), relS = (int) (0.03 * SR);
        for (double d : det) {
            double ff = f * Math.pow(2, d), dt = ff / SR, ph = (d + 1) * 0.37 % 1;
            float amp = (float) (0.25 / det.length);
            for (int i = 0; i < len && start + i < c.length; i++) {
                double v;
                if (wave == 1) {
                    v = ph < 0.5 ? 1 : -1;
                    v += blep(ph, dt);
                    v -= blep((ph + 0.5) % 1, dt);
                } else {
                    v = 2 * ph - 1 - blep(ph, dt);
                }
                double e = 1;
                if (i < atk) e = i / (double) atk;
                if (len - i < relS) e = Math.min(e, (len - i) / (double) relS);
                c[start + i] += (float) (v * amp * e);
                ph += dt;
                if (ph >= 1) ph -= 1;
            }
        }
    }

    static double blep(double t, double dt) {
        if (t < dt) { t /= dt; return t + t - t * t - 1; }
        if (t > 1 - dt) { t = (t - 1) / dt; return t * t + t + t + 1; }
        return 0;
    }

    /** Nota corta para oír una tecla del piano. */
    public static float[] tone(int midi) {
        int n = (int) (0.35 * SR);
        float[] x = new float[n];
        osc(x, 0, n, hz(midi), 0);
        Dsp.biquad(x, false, 2500);
        for (int i = 0; i < n; i++) x[i] *= (float) Math.exp(-3.0 * i / n);
        Dsp.normalize(x, 0.6f);
        return x;
    }

    // ------------------------------------------------------------------ utilidades

    static void fade(float[] x, int in, int out) {
        in = Math.min(in, x.length / 2);
        out = Math.min(out, x.length / 2);
        for (int i = 0; i < in; i++) x[i] *= i / (float) in;
        for (int i = 0; i < out; i++) x[x.length - 1 - i] *= i / (float) out;
    }

    static void mix(float[] dst, float[] src, int at) {
        for (int i = 0; i < src.length; i++) {
            int d = at + i;
            if (d >= 0 && d < dst.length) dst[d] += src[i];
        }
    }

    static float[] finish(float[] out) {
        int end = out.length;
        while (end > 0 && Math.abs(out[end - 1]) < 0.0005f) end--;
        float[] y = Arrays.copyOf(out, Math.min(out.length, end + SR / 5));
        Dsp.normalize(y, 0.9f);
        return y;
    }
}
