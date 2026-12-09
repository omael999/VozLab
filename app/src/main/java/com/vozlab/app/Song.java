package com.vozlab.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Canción del piano roll: notas en pasos de semicorchea (16 por compás). */
public final class Song {

    public static final class Note {
        public int start, len, pitch;
        public String lyric = "";
        public transient String shown = "";

        public Note(int start, int len, int pitch) { this.start = start; this.len = len; this.pitch = pitch; }

        public int end() { return start + len; }
    }

    public int bars = 4;
    public final ArrayList<Note> notes = new ArrayList<>();

    public int steps() { return bars * 16; }

    public List<Note> sorted() {
        ArrayList<Note> l = new ArrayList<>(notes);
        l.sort((a, b) -> a.start != b.start ? Integer.compare(a.start, b.start) : Integer.compare(b.pitch, a.pitch));
        return l;
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("bars", bars);
            JSONArray a = new JSONArray();
            for (Note n : notes) {
                JSONObject j = new JSONObject();
                j.put("s", n.start); j.put("l", n.len); j.put("p", n.pitch); j.put("t", n.lyric);
                a.put(j);
            }
            o.put("notes", a);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Song fromJson(String s) {
        Song g = new Song();
        try {
            JSONObject o = new JSONObject(s);
            g.bars = Math.max(1, Math.min(64, o.optInt("bars", 4)));
            JSONArray a = o.optJSONArray("notes");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                Note n = new Note(j.getInt("s"), j.getInt("l"), j.getInt("p"));
                n.lyric = j.optString("t", "");
                g.notes.add(n);
            }
        } catch (Exception ignored) { }
        return g;
    }

    /** Escala do-re-mi para el modo Vocaloid. */
    public static Song exampleMelody() {
        Song s = new Song();
        int[] p = {60, 62, 64, 65, 67, 65, 64, 62, 60};
        int t = 0;
        for (int i = 0; i < p.length; i++) {
            int len = i == p.length - 1 ? 12 : 4;
            s.notes.add(new Note(t, len, p[i]));
            t += len;
        }
        return s;
    }

    /** Acordes Do – La menor – Fa – Sol para el modo Vocoder. */
    public static Song exampleChords() {
        Song s = new Song();
        int[][] ch = {{48, 55, 60, 64}, {57, 60, 64, 69}, {53, 57, 60, 65}, {55, 59, 62, 67}};
        for (int b = 0; b < 4; b++) for (int p : ch[b]) s.notes.add(new Note(b * 16, 16, p));
        return s;
    }
}
