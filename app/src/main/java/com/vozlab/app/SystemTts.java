package com.vozlab.app;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Voces del motor de texto a voz del teléfono (Google, Samsung, etc.): son voces
 * naturales tipo narrador de audiolibro. Se sintetizan a archivo para poder
 * aplicarles efectos, guardarlas y usarlas como moduladora del vocoder.
 */
public final class SystemTts {
    public interface Ready { void on(boolean ok); }

    private final Context ctx;
    private final File cache;
    private TextToSpeech tts;
    private volatile boolean ready;
    private final ConcurrentHashMap<String, CountDownLatch> waits = new ConcurrentHashMap<>();
    private final Set<String> errors = ConcurrentHashMap.newKeySet();

    public SystemTts(Context c, Ready r) {
        ctx = c.getApplicationContext();
        cache = ctx.getCacheDir();
        tts = new TextToSpeech(ctx, status -> {
            ready = status == TextToSpeech.SUCCESS;
            if (ready) tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { release(id); }
                @Override public void onError(String id) { errors.add(id); release(id); }
                @Override public void onError(String id, int code) { errors.add(id); release(id); }
            });
            r.on(ready);
        });
    }

    private void release(String id) {
        CountDownLatch l = waits.remove(id);
        if (l != null) l.countDown();
    }

    public boolean isReady() { return ready; }

    /** Voces instaladas: primero español, luego las de mejor calidad y sin internet. */
    public List<Voice> voices() {
        ArrayList<Voice> l = new ArrayList<>();
        if (!ready) return l;
        try {
            Set<Voice> vs = tts.getVoices();
            if (vs != null) for (Voice v : vs) if (v != null && v.getLocale() != null) l.add(v);
        } catch (Exception ignored) { }
        Collections.sort(l, (a, b) -> {
            boolean ea = "es".equals(a.getLocale().getLanguage()), eb = "es".equals(b.getLocale().getLanguage());
            if (ea != eb) return ea ? -1 : 1;
            int c = a.getLocale().toString().compareTo(b.getLocale().toString());
            if (c != 0) return c;
            if (a.isNetworkConnectionRequired() != b.isNetworkConnectionRequired()) return a.isNetworkConnectionRequired() ? 1 : -1;
            c = Integer.compare(b.getQuality(), a.getQuality());
            return c != 0 ? c : a.getName().compareTo(b.getName());
        });
        return l;
    }

    public static String describe(Voice v, int n) {
        String q = v.getQuality() >= Voice.QUALITY_HIGH ? "alta calidad" : "calidad normal";
        String net = v.isNetworkConnectionRequired() ? "necesita internet" : "sin internet";
        return v.getLocale().getDisplayName(Syllabifier.ES) + " · voz " + n + " · " + q + " · " + net;
    }

    /**
     * Sintetiza el texto (troceado en párrafos) y devuelve audio mono a 44,1 kHz.
     * Bloquea: llamar desde un hilo de fondo.
     */
    public synchronized float[] synth(String text, String voiceName, float pitch, float rate, double pauseMs)
            throws Exception {
        if (!ready) throw new IOException("El motor de voz del teléfono todavía no está listo");
        boolean set = false;
        if (voiceName != null) {
            for (Voice v : voices()) if (v.getName().equals(voiceName)) { tts.setVoice(v); set = true; break; }
        }
        if (!set) {
            Locale l = Locale.getDefault();
            if (!"es".equals(l.getLanguage())) l = new Locale("es");
            tts.setLanguage(l);
        }
        tts.setPitch(pitch);
        tts.setSpeechRate(rate);
        int max = Math.max(200, Math.min(3000, TextToSpeech.getMaxSpeechInputLength() - 100));
        float[] out = new float[0];
        int pause = (int) (pauseMs * Dsp.SR / 1000);
        for (String chunk : chunks(text, max)) {
            File f = File.createTempFile("tts", ".wav", cache);
            String id = UUID.randomUUID().toString();
            CountDownLatch latch = new CountDownLatch(1);
            waits.put(id, latch);
            int r = tts.synthesizeToFile(chunk, new Bundle(), f, id);
            if (r != TextToSpeech.SUCCESS) { waits.remove(id); f.delete(); throw new IOException("El motor de voz rechazó el texto"); }
            if (!latch.await(180, TimeUnit.SECONDS)) { f.delete(); throw new IOException("El motor de voz tardó demasiado"); }
            if (errors.remove(id)) {
                f.delete();
                throw new IOException("El motor de voz falló. Si la voz necesita internet, revisa tu conexión o elige otra.");
            }
            float[] a = read(f);
            f.delete();
            out = Loquendo.append(out, a);
            if (pause > 0) out = Loquendo.append(out, new float[pause]);
        }
        return out;
    }

    private float[] read(File f) throws IOException {
        byte[] data;
        try (FileInputStream in = new FileInputStream(f)) { data = AudioIO.readAll(in); }
        try {
            return AudioIO.readWav(data);
        } catch (IOException e) {
            return AudioIO.decode(ctx, Uri.fromFile(f));
        }
    }

    /** Parte por párrafos y, si hace falta, por frases, sin pasar de max caracteres. */
    static List<String> chunks(String text, int max) {
        ArrayList<String> out = new ArrayList<>();
        for (String para : text.split("\\n\\s*\\n|\\n")) {
            String p = para.trim();
            if (p.isEmpty()) continue;
            if (p.length() <= max) { out.add(p); continue; }
            StringBuilder cur = new StringBuilder();
            for (String sent : p.split("(?<=[.!?…;:])\\s+")) {
                while (sent.length() > max) {
                    if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
                    int cut = sent.lastIndexOf(' ', max);
                    if (cut < max / 2) cut = max;
                    out.add(sent.substring(0, cut).trim());
                    sent = sent.substring(cut).trim();
                }
                if (cur.length() + sent.length() + 1 > max) { out.add(cur.toString()); cur.setLength(0); }
                if (cur.length() > 0) cur.append(' ');
                cur.append(sent);
            }
            if (cur.length() > 0) out.add(cur.toString());
        }
        return out;
    }

    public void shutdown() {
        try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
    }
}
