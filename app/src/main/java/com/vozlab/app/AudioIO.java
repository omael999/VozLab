package com.vozlab.app;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Grabar, reproducir, importar, cortar y guardar audio. */
public final class AudioIO {
    public static final int SR = Dsp.SR;

    private AudioIO() { }

    /** Arreglo de floats que crece. */
    public static final class FloatList {
        float[] a = new float[SR];
        int n;

        void add(float v) {
            if (n == a.length) a = Arrays.copyOf(a, a.length * 2);
            a[n++] = v;
        }

        float[] toArray() { return Arrays.copyOf(a, n); }
    }

    // ------------------------------------------------------------------ grabación

    public interface Level { void onLevel(float rms); }

    public static final class Recorder {
        private final int source;
        private AudioRecord rec;

        public Recorder() { this(MediaRecorder.AudioSource.MIC); }

        /** CAMCORDER suele usar el micrófono de arriba/atrás (lejos de la bocina de abajo). */
        public Recorder(int source) { this.source = source; }
        private volatile boolean running;
        private Thread th;
        private final List<short[]> chunks = new ArrayList<>();

        @SuppressLint("MissingPermission")
        public boolean start(Level cb) {
            int min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) return false;
            for (int src : new int[]{source, MediaRecorder.AudioSource.MIC}) {
                try {
                    rec = new AudioRecord(src, SR, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, SR));
                } catch (Exception e) {
                    rec = null;
                    continue;
                }
                if (rec.getState() == AudioRecord.STATE_INITIALIZED) break;
                rec.release();
                rec = null;
            }
            if (rec == null) return false;
            synchronized (chunks) { chunks.clear(); }
            running = true;
            rec.startRecording();
            th = new Thread(() -> {
                short[] buf = new short[2048];
                while (running) {
                    int r = rec.read(buf, 0, buf.length);
                    if (r <= 0) continue;
                    synchronized (chunks) { chunks.add(Arrays.copyOf(buf, r)); }
                    double s = 0;
                    for (int i = 0; i < r; i++) s += (double) buf[i] * buf[i];
                    if (cb != null) cb.onLevel((float) (Math.sqrt(s / r) / 32768.0));
                }
            }, "grabadora");
            th.start();
            return true;
        }

        public boolean isRunning() { return running; }

        public float[] stop() {
            running = false;
            try { if (th != null) th.join(1500); } catch (InterruptedException ignored) { }
            try { rec.stop(); } catch (Exception ignored) { }
            if (rec != null) rec.release();
            rec = null;
            FloatList out = new FloatList();
            synchronized (chunks) {
                for (short[] c : chunks) for (short s : c) out.add(s / 32768f);
                chunks.clear();
            }
            return out.toArray();
        }
    }

    // ------------------------------------------------------------------ reproducción

    public static final class Player {
        private volatile AudioTrack track;
        private volatile boolean stopFlag;
        private volatile float[] cur;
        private Thread th;

        /** Audio que está sonando ahora, o null. */
        public float[] current() { return track == null || stopFlag ? null : cur; }

        /** Avance de 0 a 1 del audio que suena. */
        public float progress() {
            AudioTrack t = track;
            float[] c = cur;
            if (t == null || c == null) return 0;
            try { return Math.min(1f, t.getPlaybackHeadPosition() / (float) c.length); } catch (Exception e) { return 0; }
        }

        public synchronized void play(final float[] x, final Runnable onEnd) {
            stop();
            if (x == null || x.length == 0) return;
            stopFlag = false;
            cur = x;
            th = new Thread(() -> {
                int min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                AudioTrack t;
                try {
                    t = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                            .setAudioFormat(new AudioFormat.Builder().setSampleRate(SR)
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                            .setBufferSizeInBytes(Math.max(min, 8192) * 2)
                            .setTransferMode(AudioTrack.MODE_STREAM).build();
                } catch (Exception e) {
                    if (onEnd != null) onEnd.run();
                    return;
                }
                track = t;
                t.play();
                short[] buf = new short[4096];
                int i = 0;
                while (!stopFlag && i < x.length) {
                    int n = Math.min(buf.length, x.length - i);
                    for (int j = 0; j < n; j++) buf[j] = toShort(x[i + j]);
                    if (t.write(buf, 0, n) < 0) break;
                    i += n;
                }
                if (!stopFlag) {
                    short[] z = new short[Math.max(min, 4096)];
                    t.write(z, 0, z.length);
                    long guard = System.currentTimeMillis() + 3000;
                    while (!stopFlag && t.getPlaybackHeadPosition() < x.length && System.currentTimeMillis() < guard) {
                        try { Thread.sleep(20); } catch (InterruptedException e) { break; }
                    }
                }
                try { t.stop(); } catch (Exception ignored) { }
                t.release();
                track = null;
                if (onEnd != null) onEnd.run();
            }, "reproductor");
            th.start();
        }

        public synchronized void stop() {
            stopFlag = true;
            AudioTrack tr = track;
            if (tr != null) {
                try { tr.pause(); tr.flush(); } catch (Exception ignored) { }
            }
            Thread t = th;
            if (t != null) {
                try { t.join(600); } catch (InterruptedException ignored) { }
            }
            th = null;
        }
    }

    static short toShort(float v) {
        int s = Math.round(v * 32767f);
        return (short) Math.max(-32768, Math.min(32767, s));
    }

    // ------------------------------------------------------------------ importar

    /** Decodifica cualquier audio que Android entienda (mp3, m4a, ogg, wav, opus...) a mono 44,1 kHz. */
    public static float[] decode(Context ctx, Uri uri) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; fmt = f; break; }
            }
            if (track < 0) throw new IOException("El archivo no contiene audio");
            ex.selectTrack(track);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            int sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int enc = AudioFormat.ENCODING_PCM_16BIT;
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(fmt, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            FloatList out = new FloatList();
            boolean inEos = false, outEos = false;
            int idle = 0;
            long max = SR * 600L;
            while (!outEos && out.n < max) {
                if (!inEos) {
                    int ii = codec.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = codec.getInputBuffer(ii);
                        int sz = b == null ? -1 : ex.readSampleData(b, 0);
                        if (sz < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inEos = true;
                        } else {
                            codec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = codec.dequeueOutputBuffer(info, 10000);
                if (oi >= 0) {
                    idle = 0;
                    ByteBuffer ob = codec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ByteBuffer o = ob.slice().order(ByteOrder.LITTLE_ENDIAN);
                        if (enc == AudioFormat.ENCODING_PCM_FLOAT) {
                            FloatBuffer fb = o.asFloatBuffer();
                            int n = fb.remaining();
                            for (int i = 0; i + ch - 1 < n; i += ch) {
                                float s = 0;
                                for (int c = 0; c < ch; c++) s += fb.get(i + c);
                                out.add(s / ch);
                            }
                        } else {
                            ShortBuffer sb = o.asShortBuffer();
                            int n = sb.remaining();
                            for (int i = 0; i + ch - 1 < n; i += ch) {
                                float s = 0;
                                for (int c = 0; c < ch; c++) s += sb.get(i + c);
                                out.add(s / ch / 32768f);
                            }
                        }
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outEos = true;
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                } else if (inEos && ++idle > 300) {
                    break;
                }
            }
            float[] mono = out.toArray();
            if (sr != SR && sr > 0) mono = Dsp.resample(mono, (double) sr / SR);
            return mono;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
            }
            ex.release();
        }
    }

    // ------------------------------------------------------------------ WAV

    public static byte[] wavBytes(float[] x) {
        ByteBuffer b = ByteBuffer.allocate(44 + x.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + x.length * 2);
        b.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        b.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(SR).putInt(SR * 2).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(x.length * 2);
        for (float v : x) b.putShort(toShort(v));
        return b.array();
    }

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    /** Lee WAV PCM de 8/16/24/32 bits o float, cualquier frecuencia y canales. */
    public static float[] readWav(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < 12 || b.getInt(0) != 0x46464952 || b.getInt(8) != 0x45564157)
            throw new IOException("No es un WAV válido");
        int pos = 12, fmtCode = 1, ch = 1, sr = SR, bits = 16, dataPos = -1, dataLen = 0;
        while (pos + 8 <= data.length) {
            int id = b.getInt(pos), len = b.getInt(pos + 4);
            if (id == 0x20746d66) { // "fmt "
                fmtCode = b.getShort(pos + 8) & 0xffff;
                ch = b.getShort(pos + 10);
                sr = b.getInt(pos + 12);
                bits = b.getShort(pos + 22);
                if (fmtCode == 0xFFFE && len >= 26) fmtCode = b.getShort(pos + 32) & 0xffff;
            } else if (id == 0x61746164) { // "data"
                dataPos = pos + 8;
                dataLen = Math.min(len < 0 ? Integer.MAX_VALUE : len, data.length - dataPos);
                break;
            }
            if (len < 0) break;
            pos += 8 + len + (len & 1);
        }
        if (dataPos < 0 || ch <= 0) throw new IOException("WAV sin datos de audio");
        int bps = bits / 8;
        int frames = dataLen / (bps * ch);
        float[] x = new float[frames];
        for (int f = 0; f < frames; f++) {
            float s = 0;
            for (int c = 0; c < ch; c++) {
                int p = dataPos + (f * ch + c) * bps;
                float v;
                if (fmtCode == 3 && bits == 32) v = b.getFloat(p);
                else if (bits == 16) v = b.getShort(p) / 32768f;
                else if (bits == 8) v = ((data[p] & 0xff) - 128) / 128f;
                else if (bits == 24) v = ((data[p] & 0xff) | ((data[p + 1] & 0xff) << 8) | (data[p + 2] << 16)) / 8388608f;
                else if (bits == 32) v = b.getInt(p) / 2147483648f;
                else throw new IOException("Formato WAV no compatible");
                s += v;
            }
            x[f] = s / ch;
        }
        if (sr != SR && sr > 0) x = Dsp.resample(x, (double) sr / SR);
        return x;
    }

    // ------------------------------------------------------------------ cortar por silencios

    /**
     * Encuentra los tramos con voz separados por silencios. Si se indica cuántos se esperan,
     * une los tramos más cercanos hasta llegar a ese número.
     */
    public static List<int[]> segment(float[] x, int expected) {
        List<int[]> res = new ArrayList<>();
        int fr = SR / 100;
        int nf = x.length / fr;
        if (nf == 0) return res;
        float[] e = new float[nf];
        for (int f = 0; f < nf; f++) {
            double s = 0;
            for (int i = 0; i < fr; i++) { float v = x[f * fr + i]; s += v * v; }
            e[f] = (float) Math.sqrt(s / fr);
        }
        float[] sorted = e.clone();
        Arrays.sort(sorted);
        float noise = sorted[nf / 10], peak = sorted[nf - 1];
        float thr = Math.max(Math.max(noise * 3f, peak * 0.1f), 0.004f);

        List<int[]> reg = new ArrayList<>();
        for (int minSil : new int[]{12, 8, 5}) {
            reg = new ArrayList<>();
            int start = -1, last = -1;
            for (int f = 0; f < nf; f++) {
                if (e[f] > thr) {
                    if (start < 0) start = f;
                    else if (f - last - 1 >= minSil) { reg.add(new int[]{start, last}); start = f; }
                    last = f;
                }
            }
            if (start >= 0) reg.add(new int[]{start, last});
            if (reg.size() > 1) {
                List<int[]> keep = new ArrayList<>();
                for (int[] r : reg) if (r[1] - r[0] + 1 >= 5) keep.add(r);
                if (!keep.isEmpty()) reg = keep;
            }
            if (expected <= 0 || reg.size() >= expected) break;
        }
        if (expected > 0) {
            while (reg.size() > expected) {
                int bi = 0, bg = Integer.MAX_VALUE;
                for (int i = 0; i + 1 < reg.size(); i++) {
                    int g = reg.get(i + 1)[0] - reg.get(i)[1];
                    if (g < bg) { bg = g; bi = i; }
                }
                int[] m = {reg.get(bi)[0], reg.get(bi + 1)[1]};
                reg.remove(bi + 1);
                reg.set(bi, m);
            }
        }
        int pre = (int) (0.03 * SR), post = (int) (0.05 * SR);
        for (int[] r : reg) res.add(new int[]{Math.max(0, r[0] * fr - pre), Math.min(x.length, (r[1] + 1) * fr + post)});
        return res;
    }

    public static float[] cut(float[] x, int[] r) {
        float[] y = Arrays.copyOfRange(x, r[0], r[1]);
        FormantSynth.envelope(y, 0.005);
        return y;
    }

    /** Quita el silencio del principio y del final. */
    public static float[] trim(float[] x) {
        List<int[]> s = segment(x, 1);
        return s.isEmpty() ? x : cut(x, s.get(0));
    }

    /** Iguala el volumen (RMS de las partes con voz) para que todas las sílabas suenen parejas. */
    public static void normalizeLoudness(float[] x, float target) {
        int fr = SR / 100;
        int nf = x.length / fr;
        double tot = 0;
        int cnt = 0;
        float pk = Dsp.peak(x);
        for (int f = 0; f < nf; f++) {
            double s = 0;
            for (int i = 0; i < fr; i++) { float v = x[f * fr + i]; s += v * v; }
            double r = Math.sqrt(s / fr);
            if (r > pk * 0.05) { tot += s; cnt += fr; }
        }
        double rms = cnt > 0 ? Math.sqrt(tot / cnt) : Dsp.rms(x);
        if (rms < 1e-6) return;
        double g = target / rms;
        if (pk * g > 0.95) g = 0.95 / pk;
        for (int i = 0; i < x.length; i++) x[i] *= (float) g;
    }

    // ------------------------------------------------------------------ guardar

    public static final class Saved {
        public final Uri uri;
        public final String where;
        public final boolean shareable;

        Saved(Uri uri, String where, boolean shareable) { this.uri = uri; this.where = where; this.shareable = shareable; }
    }

    /** Guarda en Música/VozLab (o Descargas/VozLab) sin pedir permisos en Android 10+. */
    public static Saved saveFile(Context ctx, String name, String mime, byte[] data, boolean download) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            String dir = (download ? Environment.DIRECTORY_DOWNLOADS : Environment.DIRECTORY_MUSIC) + "/VozLab";
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri col = download ? MediaStore.Downloads.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            Uri uri = cr.insert(col, v);
            if (uri == null) throw new IOException("No se pudo crear el archivo");
            try (OutputStream os = cr.openOutputStream(uri)) {
                if (os == null) throw new IOException("No se pudo escribir");
                os.write(data);
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, v, null, null);
            return new Saved(uri, dir + "/" + name, true);
        }
        File d = ctx.getExternalFilesDir(download ? Environment.DIRECTORY_DOWNLOADS : Environment.DIRECTORY_MUSIC);
        if (d == null) d = ctx.getFilesDir();
        if (!d.exists() && !d.mkdirs()) throw new IOException("No se pudo crear la carpeta");
        File f = new File(d, name);
        try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(data); }
        return new Saved(Uri.fromFile(f), f.getAbsolutePath(), false);
    }
}
