package com.vozlab.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Texto a voz por concatenación de sílabas grabadas (la idea de Loquendo y otros
 * sintetizadores concatenativos): separar el texto en sílabas, buscar cada una en el
 * banco, ajustarle tono y duración con PSOLA según la entonación de la frase y unirlas
 * con fundidos cortos.
 */
public final class Loquendo {
    private Loquendo() { }

    public static final class Settings {
        public double pitch = 0, speed = 1, expr = 1, natural = 0.3, wordGapMs = 40, xfadeMs = 20, monoHz = 0;
        public boolean synthFallback = true;
    }

    public static final class Item {
        public String text = "", key = "";
        public boolean pause, stressed, wordStart, wordEnd;
        public double pauseMs;
        public char sentType = '.';
        public int pos, sentLen = 1;
    }

    static final Pattern NUM = Pattern.compile("\\d+");

    public static String expandNumbers(String t) {
        Matcher m = NUM.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String g = m.group();
            String w;
            try { w = g.length() > 12 ? g : Syllabifier.number(Long.parseLong(g)); } catch (Exception e) { w = g; }
            m.appendReplacement(sb, " " + Matcher.quoteReplacement(w) + " ");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public static List<Item> analyze(String text) {
        text = expandNumbers(text);
        ArrayList<Item> items = new ArrayList<>();
        ArrayList<Item> sentence = new ArrayList<>();
        StringBuilder w = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : '.';
            if (Character.isLetter(c)) { w.append(c); continue; }
            flushWord(w, items, sentence);
            if (c == ',' || c == ';' || c == ':') {
                pause(items, 220);
            } else if (c == '.' || c == '?' || c == '!' || c == '\n' || c == '…') {
                endSentence(sentence, c == '?' ? '?' : c == '!' ? '!' : '.');
                if (i < text.length() && !items.isEmpty() && !items.get(items.size() - 1).pause) pause(items, 450);
            }
        }
        return items;
    }

    private static void pause(List<Item> items, double ms) {
        if (items.isEmpty()) return;
        Item last = items.get(items.size() - 1);
        if (last.pause) { last.pauseMs = Math.max(last.pauseMs, ms); return; }
        Item p = new Item();
        p.pause = true;
        p.pauseMs = ms;
        items.add(p);
    }

    private static void flushWord(StringBuilder w, List<Item> items, List<Item> sentence) {
        if (w.length() == 0) return;
        List<String> syl = Syllabifier.syllabify(w.toString());
        int st = Syllabifier.stressIndex(syl);
        for (int j = 0; j < syl.size(); j++) {
            Item it = new Item();
            it.text = syl.get(j);
            it.key = Syllabifier.key(it.text);
            it.stressed = j == st && syl.size() > 1;
            it.wordStart = j == 0;
            it.wordEnd = j == syl.size() - 1;
            if (it.key.isEmpty()) continue;
            items.add(it);
            sentence.add(it);
        }
        w.setLength(0);
    }

    private static void endSentence(List<Item> s, char type) {
        for (int i = 0; i < s.size(); i++) {
            Item it = s.get(i);
            it.sentType = type;
            it.pos = i;
            it.sentLen = s.size();
        }
        s.clear();
    }

    /** Sílabas del texto que no están en el banco (clave → forma escrita). */
    public static Map<String, String> missing(List<Item> items, VoiceBank bank) {
        Map<String, String> m = new LinkedHashMap<>();
        for (Item it : items) {
            if (it.pause || bank.has(it.key)) continue;
            if (!m.containsKey(it.key)) m.put(it.key, Syllabifier.stripAccents(it.text));
        }
        return m;
    }

    public interface Progress { void onProgress(int done, int total); }

    public static float[] render(List<Item> items, VoiceBank bank, Settings s, Random rnd, Progress pr) throws IOException {
        float[] out = new float[0];
        double base = Math.pow(2, s.pitch / 12.0);
        int xf = (int) (s.xfadeMs * Dsp.SR / 1000);
        int total = items.size(), done = 0;
        for (Item it : items) {
            done++;
            if (pr != null && done % 4 == 0) pr.onProgress(done, total);
            if (it.pause) {
                out = append(out, new float[(int) (it.pauseMs / s.speed * Dsp.SR / 1000)]);
                continue;
            }
            float[] raw = unitAudio(it.key, bank, s.synthFallback);
            if (raw.length == 0) continue;

            double e = s.expr;
            double frac = it.sentLen > 1 ? it.pos / (double) (it.sentLen - 1) : 0;
            double st = -1.5 * e * frac;
            if (it.stressed) st += 1.8 * e;
            double st0 = st, st1 = st, dur = it.stressed ? 1.12 : 1.0;
            boolean last = it.pos == it.sentLen - 1;
            if (it.sentType == '?' && it.pos >= it.sentLen - 2) {
                st0 = st + 2 * e * (it.pos - (it.sentLen - 2));
                st1 = st0 + 3 * e;
                dur *= 1.1;
            } else if (it.sentType == '.' && last) {
                st1 = st - 2 * e;
                dur *= 1.15;
            }
            if (it.sentType == '!') {
                double add = 1.5 * e + (it.stressed ? 1.5 * e : 0);
                st0 += add;
                st1 += add;
            }
            if (s.natural > 0) {
                double j = rnd.nextGaussian() * 0.6 * s.natural;
                st0 += j;
                st1 += j + rnd.nextGaussian() * 0.3 * s.natural;
                dur *= Math.max(0.7, 1 + rnd.nextGaussian() * 0.08 * s.natural);
            }
            final double a0 = st0, a1 = st1;
            float[] syl = Dsp.psola(raw, dur / s.speed, f -> base * Math.pow(2, (a0 + (a1 - a0) * f) / 12.0), s.monoHz);
            out = it.wordStart ? append(out, syl) : joinXfade(out, syl, xf);
            if (it.wordEnd && s.wordGapMs > 0) out = append(out, new float[(int) (s.wordGapMs * Dsp.SR / 1000)]);
        }
        Dsp.normalize(out, 0.9f);
        return out;
    }

    /** Audio crudo de una sílaba: grabación exacta, o armada con trozos, o sintética. */
    static float[] unitAudio(String key, VoiceBank bank, boolean synth) throws IOException {
        VoiceBank.Unit u = bank.pick(key);
        if (u != null) return u.data();
        List<String> parts = bank.decompose(key);
        float[] out = new float[0];
        StringBuilder pend = new StringBuilder();
        int xf = (int) (0.008 * Dsp.SR);
        for (String p : parts) {
            if (p.startsWith("#")) { pend.append(p.substring(1)); continue; }
            if (pend.length() > 0) {
                if (synth) out = joinXfade(out, FormantSynth.say(pend.toString(), 120), xf);
                pend.setLength(0);
            }
            VoiceBank.Unit pu = bank.pick(p);
            if (pu != null) out = joinXfade(out, pu.data(), xf);
        }
        if (pend.length() > 0 && synth) out = joinXfade(out, FormantSynth.say(pend.toString(), 120), xf);
        return out;
    }

    static float[] append(float[] a, float[] b) {
        float[] r = new float[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /** Une con fundido de igual potencia. */
    public static float[] joinXfade(float[] a, float[] b, int ov) {
        ov = Math.min(ov, Math.min(a.length, b.length / 2));
        if (ov <= 0) return append(a, b);
        float[] r = new float[a.length + b.length - ov];
        System.arraycopy(a, 0, r, 0, a.length);
        int s = a.length - ov;
        for (int i = 0; i < ov; i++) {
            double t = (i + 0.5) / ov * Math.PI / 2;
            r[s + i] = (float) (a[s + i] * Math.cos(t) + b[i] * Math.sin(t));
        }
        System.arraycopy(b, ov, r, a.length, b.length - ov);
        return r;
    }

    /** Lista de sílabas básicas para empezar un banco. */
    public static final String BASIC =
            "a e i o u " +
            "ma me mi mo mu na ne ni no nu pa pe pi po pu ta te ti to tu " +
            "ca que qui co cu la le li lo lu sa se si so su ra re ri ro ru " +
            "da de di do du ba be bi bo bu ga gue gui go gu fa fe fi fo fu " +
            "cha che chi cho chu ya ye yi yo yu ja je ji jo ju ña ñe ñi ño ñu " +
            "s n l r es en el al los las con por un";
}
