package com.vozlab.app;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Voces listas: motor + tono + velocidad + entonación + efecto, para crear personajes al instante. */
public final class Voices {
    private Voices() { }

    public static final int SYLLABLES = 0, SYSTEM = 1;

    public static final class Voice {
        public int engine = SYSTEM;
        public double pitch = 0, speed = 1, expr = 1, natural = 0.3, monoHz = 0;
        public String fxName = "Normal";
        public String fxJson;     // efecto propio (si no es uno de la lista)
        public String sysVoice;   // nombre de la voz del sistema; null = predeterminada

        Voice(int engine, double pitch, double speed, String fxName) {
            this.engine = engine; this.pitch = pitch; this.speed = speed; this.fxName = fxName;
        }

        Voice() { }

        Voice fx(Params p) { fxJson = p.toJson(); fxName = null; return this; }

        Voice prosody(double expr, double natural) { this.expr = expr; this.natural = natural; return this; }

        public String toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("engine", engine); o.put("pitch", pitch); o.put("speed", speed);
                o.put("expr", expr); o.put("natural", natural); o.put("monoHz", monoHz);
                if (fxName != null) o.put("fxName", fxName);
                if (fxJson != null) o.put("fxJson", fxJson);
                if (sysVoice != null) o.put("sysVoice", sysVoice);
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        public static Voice fromJson(String s) {
            Voice v = new Voice();
            try {
                JSONObject o = new JSONObject(s);
                v.engine = o.optInt("engine", SYSTEM);
                v.pitch = o.optDouble("pitch", 0); v.speed = o.optDouble("speed", 1);
                v.expr = o.optDouble("expr", 1); v.natural = o.optDouble("natural", 0.3);
                v.monoHz = o.optDouble("monoHz", 0);
                v.fxName = o.has("fxName") ? o.getString("fxName") : null;
                v.fxJson = o.has("fxJson") ? o.getString("fxJson") : null;
                v.sysVoice = o.has("sysVoice") ? o.getString("sysVoice") : null;
            } catch (Exception ignored) { }
            return v;
        }
    }

    public static Map<String, Voice> builtIns() {
        Map<String, Voice> m = new LinkedHashMap<>();
        m.put("Narrador de audiolibro", new Voice(SYSTEM, 0, 0.9, "Locutor"));
        m.put("Narradora cálida", new Voice(SYSTEM, 1.5, 0.88, null)
                .fx(new Params().set("hp", 60).set("revMix", 0.06).set("revSize", 0.3)));
        m.put("Cuentacuentos", new Voice(SYSTEM, 1, 0.8, null)
                .fx(new Params().set("revMix", 0.12).set("revSize", 0.45)));
        m.put("Locutor de radio", new Voice(SYSTEM, -1.5, 1.05, null)
                .fx(new Params().set("pitch", -1).set("formant", 0.93).set("hp", 90).set("drive", 0.1)));
        m.put("Niño", new Voice(SYSTEM, 4, 1.05, null).fx(new Params().set("pitch", 2).set("formant", 1.18)));
        m.put("Anciano", new Voice(SYSTEM, -3, 0.78, null)
                .fx(new Params().set("vibRate", 6).set("vibDepth", 0.7).set("tremRate", 6).set("tremDepth", 0.12)));
        m.put("Gigante", new Voice(SYSTEM, -2, 0.85, "Gigante"));
        m.put("Villano", new Voice(SYSTEM, -3, 0.9, "Demonio"));
        m.put("Robot", new Voice(SYSTEM, 0, 0.95, "Robot"));
        m.put("Ardilla", new Voice(SYSTEM, 2, 1.15, "Ardilla"));
        m.put("Fantasma", new Voice(SYSTEM, 0, 0.85, "Fantasma"));
        m.put("Alien", new Voice(SYSTEM, 0, 1, "Alien"));
        m.put("Por teléfono", new Voice(SYSTEM, 0, 1.05, "Teléfono"));
        m.put("Loquendo clásico", new Voice(SYLLABLES, 0, 1, "Normal").prosody(1.2, 0.15));
        m.put("Mis sílabas robot", new Voice(SYLLABLES, 0, 1, "Robot").prosody(0.6, 0.1));
        return m;
    }
}
