package com.vozlab.app;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Banco de sílabas grabadas: cada sílaba es un WAV guardado dentro de la app. */
public final class VoiceBank {

    public static final class Unit {
        public final String label, key;
        public final File file;
        private float[] data;

        Unit(String label, File file, float[] data) {
            this.label = label;
            this.key = Syllabifier.key(label);
            this.file = file;
            this.data = data;
        }

        public synchronized float[] data() throws IOException {
            if (data == null) {
                try (FileInputStream in = new FileInputStream(file)) { data = AudioIO.readWav(AudioIO.readAll(in)); }
            }
            return data;
        }

        public float seconds() { return file.length() / 2f / Dsp.SR; }
    }

    private final File dir;
    private final ArrayList<Unit> units = new ArrayList<>();
    private final HashMap<String, ArrayList<Unit>> byKey = new HashMap<>();
    private final Random rnd = new Random();
    private int seq;

    public VoiceBank(Context c) {
        this(new File(c.getFilesDir(), "banco"));
    }

    VoiceBank(File folder) {
        dir = folder;
        if (!dir.exists()) dir.mkdirs();
        reload();
    }

    public synchronized void reload() {
        units.clear();
        byKey.clear();
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) if (f.getName().endsWith(".wav")) index(new Unit(labelFromName(f.getName()), f, null));
    }

    private void index(Unit u) {
        units.add(u);
        ArrayList<Unit> l = byKey.get(u.key);
        if (l == null) { l = new ArrayList<>(); byKey.put(u.key, l); }
        l.add(u);
    }

    static String labelFromName(String n) {
        String b = n;
        int dot = b.lastIndexOf('.');
        if (dot > 0) b = b.substring(0, dot);
        int k = b.indexOf("__");
        if (k >= 0) b = b.substring(0, k);
        try { b = URLDecoder.decode(b, "UTF-8"); } catch (Exception ignored) { }
        return clean(b);
    }

    public static String clean(String label) {
        return label.trim().toLowerCase(Syllabifier.ES).replaceAll("[^\\p{L}]", "");
    }

    public synchronized Unit add(String label, float[] audio) throws IOException {
        label = clean(label);
        if (label.isEmpty()) throw new IOException("Etiqueta vacía");
        float[] a = audio.clone();
        AudioIO.normalizeLoudness(a, 0.1f);
        String fn = URLEncoder.encode(label, "UTF-8") + "__" + System.currentTimeMillis() + "_" + (seq++) + ".wav";
        File f = new File(dir, fn);
        try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(AudioIO.wavBytes(a)); }
        Unit u = new Unit(label, f, a);
        index(u);
        return u;
    }

    public synchronized void delete(Unit u) {
        //noinspection ResultOfMethodCallIgnored
        u.file.delete();
        units.remove(u);
        ArrayList<Unit> l = byKey.get(u.key);
        if (l != null) {
            l.remove(u);
            if (l.isEmpty()) byKey.remove(u.key);
        }
    }

    public synchronized boolean has(String key) { return byKey.containsKey(key); }

    public synchronized Unit pick(String key) {
        ArrayList<Unit> l = byKey.get(key);
        if (l == null || l.isEmpty()) return null;
        return l.get(rnd.nextInt(l.size()));
    }

    public synchronized List<Unit> all() {
        ArrayList<Unit> l = new ArrayList<>(units);
        l.sort((a, b) -> {
            int c = a.label.compareTo(b.label);
            return c != 0 ? c : a.file.getName().compareTo(b.file.getName());
        });
        return l;
    }

    public synchronized int size() { return units.size(); }

    public synchronized int keyCount() { return byKey.size(); }

    /**
     * Si una sílaba no está grabada, intenta armarla con trozos que sí existen
     * ("tras" = "tra" + "s"). Los trozos que faltan empiezan con '#' (se sintetizan).
     */
    public synchronized List<String> decompose(String k) {
        ArrayList<String> out = new ArrayList<>();
        dec(k, out);
        return out;
    }

    private void dec(String k, List<String> out) {
        if (k.isEmpty()) return;
        if (byKey.containsKey(k)) { out.add(k); return; }
        for (int len = k.length() - 1; len >= 1; len--) {
            String p = k.substring(0, len);
            if (byKey.containsKey(p)) { out.add(p); dec(k.substring(len), out); return; }
        }
        for (int st = 1; st < k.length(); st++) {
            String s = k.substring(st);
            if (byKey.containsKey(s)) { out.add("#" + k.substring(0, st)); out.add(s); return; }
        }
        out.add("#" + k.charAt(0));
        dec(k.substring(1), out);
    }

    // ------------------------------------------------------------------ zip

    public synchronized byte[] exportZip() throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (Unit u : units) {
                z.putNextEntry(new ZipEntry(u.file.getName()));
                try (FileInputStream in = new FileInputStream(u.file)) { z.write(AudioIO.readAll(in)); }
                z.closeEntry();
            }
        }
        return bo.toByteArray();
    }

    /**
     * Importa un .zip con archivos .wav. El nombre del archivo es la sílaba
     * ("ma.wav", "que.wav" o los exportados por la propia app).
     */
    public int importZip(InputStream in) throws IOException {
        int count = 0;
        try (ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null && count < 5000) {
                if (e.isDirectory()) continue;
                String name = e.getName();
                int sl = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
                if (sl >= 0) name = name.substring(sl + 1);
                if (!name.toLowerCase(Locale.ROOT).endsWith(".wav") || name.startsWith(".")) continue;
                String label = labelFromName(name);
                if (label.isEmpty()) continue;
                byte[] bytes = AudioIO.readAll(z);
                try {
                    float[] a = AudioIO.trim(AudioIO.readWav(bytes));
                    if (a.length > 200) { add(label, a); count++; }
                } catch (IOException ignored) { }
            }
        }
        return count;
    }
}
