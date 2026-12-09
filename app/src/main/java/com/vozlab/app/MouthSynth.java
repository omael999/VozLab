package com.vozlab.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Process;

/**
 * Talkbox «en la boca»: un sintetizador brillante que suena por la bocina del teléfono.
 * Pones la bocina pegada a la boca y mueves los labios y la lengua sin usar la voz;
 * tu boca hace de filtro, igual que el tubo de un talkbox de verdad.
 */
public final class MouthSynth {
    static final int SR = Dsp.SR, BLOCK = 256;
    public static final String[] TONES = {"Clásico", "Suave", "Cuadrada", "Coro", "Terceras"};

    private final boolean[] on = new boolean[128];
    public volatile int tone = 0;
    public volatile double vibrato = 0.25, volume = 0.9;
    private volatile boolean running;
    private Thread th;

    public boolean isRunning() { return running; }

    public synchronized void press(int p) { if (p >= 0 && p < 128) on[p] = true; }

    public synchronized void release(int p) { if (p >= 0 && p < 128) on[p] = false; }

    public synchronized void releaseAll() { java.util.Arrays.fill(on, false); }

    public synchronized boolean isOn(int p) { return p >= 0 && p < 128 && on[p]; }

    private synchronized void snapshot(boolean[] dst, boolean thirds) {
        java.util.Arrays.fill(dst, false);
        for (int p = 0; p < 128; p++) {
            if (!on[p]) continue;
            dst[p] = true;
            if (thirds && p + 4 < 128) dst[p + 4] = true;
        }
    }

    public boolean start() {
        if (running) return true;
        int min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return false;
        AudioTrack at;
        try {
            AudioTrack.Builder b = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(SR)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(min, BLOCK * 8))
                    .setTransferMode(AudioTrack.MODE_STREAM);
            if (Build.VERSION.SDK_INT >= 26) b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
            at = b.build();
        } catch (Exception e) {
            return false;
        }
        running = true;
        th = new Thread(() -> run(at), "talkbox-boca");
        th.start();
        return true;
    }

    public void stop() {
        running = false;
        try { if (th != null) th.join(800); } catch (InterruptedException ignored) { }
        th = null;
        releaseAll();
    }

    private void run(AudioTrack at) {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); } catch (Exception ignored) { }
        LiveEngine.Carrier car = new LiveEngine.Carrier();
        LiveEngine.Biquad lp = new LiveEngine.Biquad(), hp = new LiveEngine.Biquad();
        hp.set(1, 150, 0.7071); // la bocina del teléfono no da graves: se quitan para que no distorsione
        int curTone = -1;
        boolean[] tgt = new boolean[128];
        short[] out = new short[BLOCK];
        long t = 0;
        try {
            at.play();
            while (running) {
                int tn = tone;
                if (tn != curTone) {
                    lp.set(0, tn == 1 ? 1800 : 7000, 0.7071);
                    curTone = tn;
                }
                snapshot(tgt, tn == 4);
                double vib = vibrato * Math.sin(2 * Math.PI * 5.5 * t / SR);
                car.block(tgt, vib);
                int wave = tn == 2 ? 1 : tn == 3 ? 2 : 0;
                float vol = (float) (volume * 2.2);
                for (int i = 0; i < BLOCK; i++) {
                    double s = car.next(wave);
                    s = lp.f(hp.f(s));
                    out[i] = AudioIO.toShort((float) Math.tanh(s * vol));
                }
                at.write(out, 0, BLOCK);
                t += BLOCK;
            }
        } catch (Exception ignored) {
        } finally {
            try { at.stop(); } catch (Exception ignored) { }
            at.release();
            running = false;
        }
    }

    /** Para pruebas: genera n muestras con las notas dadas. */
    static float[] render(int[] notes, int tone, double sec) {
        LiveEngine.Carrier car = new LiveEngine.Carrier();
        LiveEngine.Biquad lp = new LiveEngine.Biquad(), hp = new LiveEngine.Biquad();
        hp.set(1, 150, 0.7071);
        lp.set(0, tone == 1 ? 1800 : 7000, 0.7071);
        boolean[] tgt = new boolean[128];
        for (int p : notes) { tgt[p] = true; if (tone == 4) tgt[p + 4] = true; }
        int n = (int) (sec * SR);
        float[] y = new float[n];
        for (int i = 0; i < n; i += BLOCK) {
            car.block(tgt, 0);
            for (int j = i; j < Math.min(n, i + BLOCK); j++)
                y[j] = (float) Math.tanh(lp.f(hp.f(car.next(tone == 2 ? 1 : tone == 3 ? 2 : 0))) * 2);
        }
        return y;
    }
}
