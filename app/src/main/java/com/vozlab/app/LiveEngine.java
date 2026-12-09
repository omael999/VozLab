package com.vozlab.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Process;

import java.util.Random;

/**
 * Efectos en vivo: micrófono → efectos → altavoz/audífonos, en bloques de 256 muestras
 * (unos 6 ms). Tres modos: efectos, talkbox y vocoder.
 */
public final class LiveEngine {
    public static final int SR = Dsp.SR, BLOCK = 256;
    public static final int MODE_FX = 0, MODE_TALKBOX = 1, MODE_VOCODER = 2;

    public interface Level { void on(float in, float out, boolean howl); }

    public volatile Params params = new Params();
    public volatile int mode = MODE_FX, wave = 0, bands = 20, order = 28, bpm = 110;
    public volatile boolean[] chord = new boolean[128];
    public volatile Song loop;
    public volatile double volume = 1, noise = 0.15, transpose = 0;
    /** Modo bocina: cancelación de eco del sistema, solo efectos básicos y antipitido. */
    public volatile boolean speaker;
    private AudioManager am;
    private int oldMode;
    private AcousticEchoCanceler aec;
    private NoiseSuppressor ns;

    private volatile boolean running, recording;
    private Thread th;
    private AudioIO.FloatList rec;

    public boolean isRunning() { return running; }

    @SuppressLint("MissingPermission")
    public boolean start(Context ctx, Level cb) {
        final boolean spk = speaker;
        int minIn = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int minOut = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minIn <= 0 || minOut <= 0) return false;
        AudioRecord ar;
        try {
            ar = new AudioRecord(spk ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.MIC,
                    SR, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(minIn, BLOCK * 8));
        } catch (Exception e) {
            return false;
        }
        if (ar.getState() != AudioRecord.STATE_INITIALIZED) { ar.release(); return false; }
        if (spk) {
            // El cancelador de eco usa lo que suena por la bocina como referencia y lo resta del micrófono.
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(ar.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(ar.getAudioSessionId());
                    if (ns != null) ns.setEnabled(true);
                }
            } catch (Exception ignored) { }
            routeToSpeaker(ctx, true);
        }
        AudioTrack at;
        try {
            AudioTrack.Builder b = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(spk ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_MEDIA)
                            .setContentType(spk ? AudioAttributes.CONTENT_TYPE_SPEECH : AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(SR)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(minOut, BLOCK * 8))
                    .setTransferMode(AudioTrack.MODE_STREAM);
            if (Build.VERSION.SDK_INT >= 26) b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
            at = b.build();
        } catch (Exception e) {
            releaseFx();
            ar.release();
            if (spk) routeToSpeaker(ctx, false);
            return false;
        }
        running = true;
        th = new Thread(() -> run(ar, at, cb), "en-vivo");
        th.start();
        return true;
    }

    public void stop() {
        running = false;
        try { if (th != null) th.join(1000); } catch (InterruptedException ignored) { }
        th = null;
        releaseFx();
        if (am != null) routeToSpeaker(null, false);
    }

    private void releaseFx() {
        try { if (aec != null) aec.release(); } catch (Exception ignored) { }
        try { if (ns != null) ns.release(); } catch (Exception ignored) { }
        aec = null;
        ns = null;
    }

    public boolean hasEchoCanceller() { return aec != null; }

    /** Modo llamada con altavoz: así funciona la cancelación de eco y el sonido sale por la bocina. */
    private void routeToSpeaker(Context ctx, boolean on) {
        try {
            if (on) {
                am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                oldMode = am.getMode();
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                boolean done = false;
                if (Build.VERSION.SDK_INT >= 31) {
                    for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                        if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) { done = am.setCommunicationDevice(d); break; }
                    }
                }
                if (!done) am.setSpeakerphoneOn(true);
            } else if (am != null) {
                if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
                else am.setSpeakerphoneOn(false);
                am.setMode(oldMode);
                am = null;
            }
        } catch (Exception ignored) { }
    }

    public void startRec() { rec = new AudioIO.FloatList(); recording = true; }

    public float[] stopRec() {
        recording = false;
        AudioIO.FloatList r = rec;
        rec = null;
        return r == null ? new float[0] : r.toArray();
    }

    public boolean isRecording() { return recording; }

    private void run(AudioRecord ar, AudioTrack at, Level cb) {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); } catch (Exception ignored) { }
        Stream fx = new Stream();
        Carrier car = new Carrier();
        Talkbox tb = new Talkbox();
        StreamVocoder voc = null;
        Random rnd = new Random();
        short[] in = new short[BLOCK], out = new short[BLOCK];
        boolean[] on = new boolean[128];
        long t = 0;
        double agc = 0.03, gate = 0, fast = 0, duckSm = 1;
        int meter = 0;
        boolean howl = false;
        AntiHowl ah = new AntiHowl();
        final boolean spk = speaker;
        final double gateThr = spk ? 0.006 : 0.0025, maxGain = spk ? 3 : 8;
        try {
            ar.startRecording();
            at.play();
            at.write(new short[BLOCK * 2], 0, BLOCK * 2);
            while (running) {
                int n = ar.read(in, 0, BLOCK);
                if (n <= 0) continue;
                int m = spk ? MODE_FX : mode;
                fx.begin(params);
                if (spk) fx.basicOnly();
                if (m != MODE_FX) {
                    Song lp = loop;
                    if (lp != null && !lp.notes.isEmpty()) {
                        java.util.Arrays.fill(on, false);
                        double stepS = Singer.stepSec(bpm) * SR;
                        long songLen = Math.max(1, (long) (lp.steps() * stepS));
                        double step = (t % songLen) / stepS;
                        for (Song.Note nt : lp.notes) if (nt.start <= step && step < nt.end()) on[nt.pitch] = true;
                        car.block(on, transpose);
                    } else {
                        car.block(chord, transpose);
                    }
                    if (m == MODE_VOCODER && (voc == null || voc.bands != bands)) voc = new StreamVocoder(bands);
                }
                double si = 0, so = 0;
                float vol = (float) (spk ? Math.min(volume, 0.7) : volume);
                for (int i = 0; i < n; i++) {
                    float s = in[i] / 32768f;
                    si += s * s;
                    double a = Math.abs(s);
                    fast = fast * 0.995 + a * 0.005;
                    gate += ((fast > gateThr ? 1 : 0) - gate) * 0.003;
                    agc = agc * 0.9995 + a * 0.0005;
                    double g = Math.max(1, Math.min(maxGain, 0.08 / (agc + 1e-4)));
                    s = (float) (s * g * gate);
                    float y;
                    if (m == MODE_FX) {
                        y = fx.sample(s);
                    } else {
                        float c = car.next(wave) + (float) ((rnd.nextFloat() - 0.5) * noise * 0.4);
                        y = m == MODE_TALKBOX ? tb.process(s, c, order) * 0.5f : voc.process(s, c);
                        y = fx.sample(y);
                    }
                    y = (float) Math.tanh(y * vol);
                    so += y * y;
                    if (spk) { duckSm += (ah.duck - duckSm) * 0.002; y *= (float) duckSm; }
                    out[i] = AudioIO.toShort(y);
                    AudioIO.FloatList r = rec;
                    if (recording && r != null) r.add(y);
                }
                at.write(out, 0, n);
                t += n;
                if (spk) {
                    // Antipitido: la voz hace pausas; un acople suena fuerte sin parar. Si pasa, se baja el volumen.
                    if (ah.block(Math.sqrt(so / n) / Math.max(duckSm, 1e-3), n)) howl = true;
                }
                if (cb != null && ++meter % 6 == 0) {
                    cb.on((float) Math.sqrt(si / n), (float) (Math.sqrt(so / n) * duckSm), howl);
                    howl = false;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { ar.stop(); } catch (Exception ignored) { }
            try { at.stop(); } catch (Exception ignored) { }
            ar.release();
            at.release();
            running = false;
        }
    }

    // ================================================================== efectos en flujo

    /** Biquad con estado. */
    static final class Biquad {
        double b0, b1, b2, a1, a2, x1, x2, y1, y2;

        void set(int type, double f0, double q) {
            f0 = Math.max(10, Math.min(f0, SR * 0.45));
            double w0 = 2 * Math.PI * f0 / SR, cs = Math.cos(w0), al = Math.sin(w0) / (2 * q), a0 = 1 + al;
            if (type == 0) { b0 = (1 - cs) / 2; b1 = 1 - cs; b2 = (1 - cs) / 2; }        // pasabajos
            else if (type == 1) { b0 = (1 + cs) / 2; b1 = -(1 + cs); b2 = (1 + cs) / 2; } // pasaaltos
            else { b0 = al; b1 = 0; b2 = -al; }                                           // pasabanda
            b0 /= a0; b1 /= a0; b2 /= a0;
            a1 = -2 * cs / a0;
            a2 = (1 - al) / a0;
        }

        double f(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }
    }

    /** Cambio de tono en tiempo real: dos lecturas de una línea de retardo con fundido. */
    static final class PitchShift {
        final float[] buf = new float[8192];
        int w;
        double ph;
        static final int W = 1764;

        float process(float x, double ratio) {
            buf[w] = x;
            ph += (1 - ratio) / W;
            ph -= Math.floor(ph);
            double p2 = (ph + 0.5) % 1;
            float y = (float) (read(ph * W) * hann(ph) + read(p2 * W) * hann(p2));
            w = (w + 1) & 8191;
            return y;
        }

        static double hann(double p) { return 0.5 - 0.5 * Math.cos(2 * Math.PI * p); }

        double read(double d) {
            double pos = w - d;
            int i = (int) Math.floor(pos);
            double fr = pos - i;
            float a = buf[i & 8191], b = buf[(i + 1) & 8191];
            return a + (b - a) * fr;
        }
    }

    static final class Delay {
        final float[] buf;
        final int mask;
        int w;

        Delay(int pow2) { buf = new float[pow2]; mask = pow2 - 1; }

        void push(float x) { buf[w] = x; w = (w + 1) & mask; }

        float tap(double d) {
            double pos = w - 1 - d;
            int i = (int) Math.floor(pos);
            double fr = pos - i;
            float a = buf[i & mask], b = buf[(i + 1) & mask];
            return (float) (a + (b - a) * fr);
        }
    }

    static final class Reverb {
        static final int[] CD = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        static final int[] AD = {556, 441, 341, 225};
        final float[][] cb = new float[8][], ab = new float[4][];
        final int[] ci = new int[8], ai = new int[4];
        final double[] lp = new double[8];
        double size = -1, fb;

        void setSize(double s) {
            if (Math.abs(s - size) < 0.02) return;
            size = s;
            double sc = 0.6 + 0.8 * s;
            fb = 0.70 + 0.27 * s;
            for (int i = 0; i < 8; i++) { cb[i] = new float[Math.max(1, (int) (CD[i] * sc))]; ci[i] = 0; lp[i] = 0; }
            for (int i = 0; i < 4; i++) { ab[i] = new float[Math.max(1, (int) (AD[i] * sc))]; ai[i] = 0; }
        }

        float process(float x) {
            double in = x * 0.015, wet = 0;
            for (int c = 0; c < 8; c++) {
                float[] b = cb[c];
                float o = b[ci[c]];
                lp[c] = o * 0.7 + lp[c] * 0.3;
                b[ci[c]] = (float) (in + lp[c] * fb);
                if (++ci[c] >= b.length) ci[c] = 0;
                wet += o;
            }
            for (int a = 0; a < 4; a++) {
                float[] b = ab[a];
                float bo = b[ai[a]];
                double o = -wet + bo;
                b[ai[a]] = (float) (wet + bo * 0.5);
                if (++ai[a] >= b.length) ai[a] = 0;
                wet = o;
            }
            return (float) (wet * 3);
        }
    }

    /** La misma cadena de efectos de la pestaña Efectos, muestra a muestra. */
    static final class Stream {
        final PitchShift ps = new PitchShift();
        final Biquad hp1 = new Biquad(), hp2 = new Biquad(), lp1 = new Biquad(), lp2 = new Biquad();
        final Delay vib = new Delay(4096), cho = new Delay(4096), echo = new Delay(65536);
        final Reverb rev = new Reverb();
        final Random rnd = new Random(3);
        double ratio, ringHz, ringMix, drive, driveNorm, noise, hp, lp, q, vibRate, vibDepth, chorus, tremRate,
                tremDepth, echoD, echoFb, echoMix, revMix, curHp = -1, curLp = -1;
        int hold, hc;
        float hv;
        long t;

        void begin(Params p) {
            double[] v = p.v;
            ratio = Math.pow(2, v[I_PITCH] / 12);
            ringHz = v[I_RING]; ringMix = v[I_RINGMIX];
            drive = v[I_DRIVE]; driveNorm = Math.tanh(1 + drive * 25);
            noise = v[I_NOISE];
            hp = v[I_HP]; lp = v[I_LP];
            if (hp >= 20 && Math.abs(hp - curHp) > 1) { hp1.set(1, hp, 0.7071); hp2.set(1, hp, 0.7071); curHp = hp; }
            if (lp < 19000 && Math.abs(lp - curLp) > 1) { lp1.set(0, lp, 0.7071); lp2.set(0, lp, 0.7071); curLp = lp; }
            q = Math.pow(2, Math.round(v[I_BITS]) - 1);
            hold = (int) Math.round(v[I_HOLD]);
            vibRate = v[I_VIBR]; vibDepth = v[I_VIBD] * SR / 1000;
            chorus = v[I_CHORUS];
            tremRate = v[I_TREMR]; tremDepth = v[I_TREMD];
            echoD = v[I_ECHOMS] * SR / 1000; echoFb = v[I_ECHOFB]; echoMix = v[I_ECHOMIX];
            revMix = v[I_REVMIX];
            if (revMix > 0.001) rev.setSize(v[I_REVSIZE]);
        }

        /** Bocina: sin eco, reverberación ni coro (alargarían el sonido y el micrófono lo volvería a captar). */
        void basicOnly() { echoMix = 0; revMix = 0; chorus = 0; }

        float sample(float s) {
            double time = (double) t / SR;
            t++;
            if (Math.abs(ratio - 1) > 0.003) s = ps.process(s, ratio);
            if (ringHz > 0.5 && ringMix > 0.001) s *= (float) ((1 - ringMix) + ringMix * Math.sin(2 * Math.PI * ringHz * time));
            if (drive > 0.001) s = (float) (Math.tanh((1 + drive * 25) * s) / driveNorm);
            if (noise > 0.0005) s += (float) ((rnd.nextFloat() * 2 - 1) * noise);
            if (hp >= 20) s = (float) hp2.f(hp1.f(s));
            if (lp < 19000) s = (float) lp2.f(lp1.f(s));
            if (q < 32768 || hold > 1) {
                if (hold <= 1 || hc++ % hold == 0) hv = (float) (Math.round(s * q) / q);
                s = hv;
            }
            vib.push(s);
            if (vibRate > 0.01 && vibDepth > 0.5) s = vib.tap(vibDepth * (1 + Math.sin(2 * Math.PI * vibRate * time)));
            cho.push(s);
            if (chorus > 0.001) {
                float v1 = cho.tap(0.020 * SR + 0.003 * SR * Math.sin(2 * Math.PI * 0.8 * time));
                float v2 = cho.tap(0.027 * SR + 0.004 * SR * Math.sin(2 * Math.PI * 1.13 * time + 1.7));
                s = (float) ((s + chorus * 0.3 * (v1 + v2)) / (1 + chorus * 0.6));
            }
            if (tremRate > 0.01 && tremDepth > 0.001) s *= (float) (1 - tremDepth * (0.5 + 0.5 * Math.sin(2 * Math.PI * tremRate * time)));
            if (echoD > 1 && echoMix > 0.001) {
                float e = echo.tap(echoD - 1);
                echo.push((float) (s + echoFb * e));
                s += (float) (echoMix * e);
            } else {
                echo.push(0);
            }
            if (revMix > 0.001) s = (float) (s * (1 - revMix * 0.5) + rev.process(s) * revMix);
            return s;
        }

        static final int I_PITCH = Params.idx("pitch"), I_RING = Params.idx("ringHz"), I_RINGMIX = Params.idx("ringMix"),
                I_DRIVE = Params.idx("drive"), I_BITS = Params.idx("bits"), I_HOLD = Params.idx("hold"),
                I_NOISE = Params.idx("noise"), I_VIBR = Params.idx("vibRate"), I_VIBD = Params.idx("vibDepth"),
                I_CHORUS = Params.idx("chorus"), I_TREMR = Params.idx("tremRate"), I_TREMD = Params.idx("tremDepth"),
                I_HP = Params.idx("hp"), I_LP = Params.idx("lp"), I_ECHOMS = Params.idx("echoMs"),
                I_ECHOFB = Params.idx("echoFb"), I_ECHOMIX = Params.idx("echoMix"), I_REVMIX = Params.idx("revMix"),
                I_REVSIZE = Params.idx("revSize");
    }

    /** Sintetizador polifónico en flujo (acorde fijo o canción en bucle). */
    static final class Carrier {
        final double[] ph = new double[128], ph2 = new double[128], env = new double[128], dt = new double[128];
        final boolean[] tgt = new boolean[128];

        void block(boolean[] on, double transpose) {
            for (int p = 0; p < 128; p++) {
                tgt[p] = on[p];
                if (on[p] || env[p] > 1e-5) dt[p] = Singer.hz(p + transpose) / SR;
            }
        }

        float next(int wave) {
            double s = 0;
            for (int p = 0; p < 128; p++) {
                if (!tgt[p] && env[p] < 1e-5) { env[p] = 0; continue; }
                env[p] += ((tgt[p] ? 1 : 0) - env[p]) * 0.003;
                double d = dt[p], x = ph[p], v;
                if (wave == 1) {
                    v = x < 0.5 ? 1 : -1;
                    v += Singer.blep(x, d);
                    v -= Singer.blep((x + 0.5) % 1, d);
                } else {
                    v = 2 * x - 1 - Singer.blep(x, d);
                }
                ph[p] = x + d >= 1 ? x + d - 1 : x + d;
                if (wave == 2) {
                    double d2 = d * 1.006, x2 = ph2[p];
                    v = 0.5 * (v + 2 * x2 - 1 - Singer.blep(x2, d2));
                    ph2[p] = x2 + d2 >= 1 ? x2 + d2 - 1 : x2 + d2;
                }
                s += v * env[p] * 0.25;
            }
            return (float) s;
        }
    }

    /** Vocoder de canales en flujo. */
    static final class StreamVocoder {
        final int bands;
        final Biquad[][] f;
        final double[] env, crms;
        final double att = Math.exp(-1 / (0.002 * SR)), rel = Math.exp(-1 / (0.025 * SR));

        StreamVocoder(int bands) {
            this.bands = Math.max(4, bands);
            f = new Biquad[this.bands][4];
            env = new double[this.bands];
            crms = new double[this.bands];
            double lo = 110, hi = 7500, r = Math.pow(hi / lo, 1.0 / this.bands), q = Math.sqrt(r) / (r - 1);
            for (int b = 0; b < this.bands; b++) {
                double fc = lo * Math.pow(r, b + 0.5);
                for (int j = 0; j < 4; j++) { f[b][j] = new Biquad(); f[b][j].set(2, fc, q); }
                crms[b] = 1e-3;
            }
        }

        float process(float v, float c) {
            double out = 0;
            for (int b = 0; b < bands; b++) {
                Biquad[] g = f[b];
                double m = g[1].f(g[0].f(v)), cc = g[3].f(g[2].f(c)), a = Math.abs(m);
                env[b] = a > env[b] ? att * env[b] + (1 - att) * a : rel * env[b] + (1 - rel) * a;
                crms[b] = crms[b] * 0.9995 + 0.0005 * cc * cc;
                out += cc / Math.sqrt(crms[b] + 1e-9) * env[b];
            }
            return (float) (out * 0.8);
        }
    }

    /** Acordes para talkbox y vocoder en vivo. */
    public static final String[] CHORD_NAMES = {"Do", "Re m", "Mi m", "Fa", "Sol", "La m", "Do7", "Nota Do"};
    public static final int[][] CHORDS = {{48, 55, 60, 64}, {50, 57, 62, 65}, {52, 59, 64, 67}, {53, 60, 65, 69},
            {55, 62, 67, 71}, {57, 64, 69, 72}, {48, 55, 58, 64}, {48}};

    public static boolean[] chordMask(int idx) {
        boolean[] m = new boolean[128];
        for (int p : CHORDS[idx]) m[p] = true;
        return m;
    }

    /**
     * Antipitido: la voz hace pausas; un acople suena fuerte sin parar. Si el nivel (antes de bajar el
     * volumen) se mantiene alto 0,8 s sin ninguna pausa, se baja el volumen a la mitad; luego se recupera despacio.
     */
    static final class AntiHowl {
        double duck = 1, ceiling = 1;
        int loudRun, quiet;

        boolean block(double level, int n) {
            if (level > 0.3) { loudRun += n; quiet = 0; }
            else if ((quiet += n) > SR * 0.06) loudRun = 0; // una pausa de la voz reinicia la cuenta
            if (loudRun > SR * 0.8) {
                ceiling = Math.min(ceiling, duck * 0.7); // recuerda el volumen al que hubo acople
                duck = Math.max(0.08, duck * 0.5);
                loudRun = SR / 2; // si sigue el pitido, se vuelve a bajar en 0,3 s
                return true;
            }
            ceiling += (1 - ceiling) * 0.00008; // el límite se olvida en un par de minutos
            if (loudRun == 0) duck += (ceiling - duck) * 0.0015; // recupera despacio y solo tras una pausa
            return false;
        }
    }

    /** Para Cantar (sin conexión): talkbox sobre una voz ya grabada. */
    public static float[] talkboxOffline(float[] mod, Song song, Singer.Settings s, int order) {
        if (mod == null || mod.length == 0) return new float[0];
        float[] m = mod.clone();
        Dsp.normalize(m, 0.5f);
        float[] car = Singer.carrier(song, s, m.length);
        double cr = Math.max(Dsp.rms(car), 1e-4);
        Random rnd = new Random(9);
        Talkbox tb = new Talkbox();
        float[] out = new float[m.length];
        for (int i = 0; i < m.length; i++) {
            float c = car[i] + (float) ((rnd.nextFloat() - 0.5) * s.noise * cr * 1.5);
            out[i] = tb.process(m[i], c, order);
        }
        Dsp.biquad(out, true, 60);
        Dsp.normalize(out, 0.9f);
        if (s.dry > 0.001) {
            for (int i = 0; i < out.length; i++) out[i] += (float) (m[i] * s.dry * 1.8);
            Dsp.normalize(out, 0.9f);
        }
        return out;
    }
}
