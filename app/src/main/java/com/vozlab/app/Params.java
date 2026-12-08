package com.vozlab.app;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Todos los parámetros del procesador de efectos, más los presets incluidos. */
public final class Params {

    public static final class Def {
        public final String key, label, unit, group;
        public final double min, max, def;
        public final int decimals;

        Def(String key, String label, String unit, double min, double max, double def, int decimals, String group) {
            this.key = key; this.label = label; this.unit = unit;
            this.min = min; this.max = max; this.def = def;
            this.decimals = decimals; this.group = group;
        }
    }

    public static final Def[] DEFS = {
            new Def("pitch", "Tono", "semitonos", -12, 12, 0, 1, "Voz"),
            new Def("formant", "Timbre (formantes)", "×", 0.6, 1.6, 1, 2, "Voz"),
            new Def("speed", "Velocidad", "×", 0.5, 2, 1, 2, "Voz"),
            new Def("monoHz", "Tono fijo robótico (0 = apagado)", "Hz", 0, 300, 0, 0, "Voz"),
            new Def("ringHz", "Modulación robot: frecuencia", "Hz", 0, 800, 0, 0, "Robot y distorsión"),
            new Def("ringMix", "Modulación robot: mezcla", "", 0, 1, 0, 2, "Robot y distorsión"),
            new Def("drive", "Distorsión", "", 0, 1, 0, 2, "Robot y distorsión"),
            new Def("bits", "Resolución digital", "bits", 2, 16, 16, 0, "Robot y distorsión"),
            new Def("hold", "Reducir muestreo", "×", 1, 20, 1, 0, "Robot y distorsión"),
            new Def("noise", "Estática de radio", "", 0, 0.3, 0, 2, "Robot y distorsión"),
            new Def("vibRate", "Vibrato: velocidad", "Hz", 0, 12, 0, 1, "Movimiento"),
            new Def("vibDepth", "Vibrato: profundidad", "ms", 0, 8, 0, 1, "Movimiento"),
            new Def("chorus", "Coro (voz doblada)", "", 0, 1, 0, 2, "Movimiento"),
            new Def("tremRate", "Trémolo: velocidad", "Hz", 0, 15, 0, 1, "Movimiento"),
            new Def("tremDepth", "Trémolo: profundidad", "", 0, 1, 0, 2, "Movimiento"),
            new Def("hp", "Quitar graves por debajo de", "Hz", 0, 2000, 0, 0, "Filtros"),
            new Def("lp", "Quitar agudos por encima de", "Hz", 300, 20000, 20000, 0, "Filtros"),
            new Def("echoMs", "Eco: retardo", "ms", 0, 800, 0, 0, "Espacio"),
            new Def("echoFb", "Eco: repeticiones", "", 0, 0.9, 0.35, 2, "Espacio"),
            new Def("echoMix", "Eco: volumen", "", 0, 1, 0, 2, "Espacio"),
            new Def("revMix", "Reverberación", "", 0, 1, 0, 2, "Espacio"),
            new Def("revSize", "Tamaño de la sala", "", 0, 1, 0.5, 2, "Espacio"),
    };

    public final double[] v = new double[DEFS.length];
    public boolean reverse;

    public Params() { reset(); }

    public void reset() {
        for (int i = 0; i < DEFS.length; i++) v[i] = DEFS[i].def;
        reverse = false;
    }

    public static int idx(String key) {
        for (int i = 0; i < DEFS.length; i++) if (DEFS[i].key.equals(key)) return i;
        throw new IllegalArgumentException(key);
    }

    public double get(String key) { return v[idx(key)]; }

    public Params set(String key, double value) {
        int i = idx(key);
        v[i] = Math.max(DEFS[i].min, Math.min(DEFS[i].max, value));
        return this;
    }

    public Params rev(boolean r) { reverse = r; return this; }

    public Params copy() {
        Params p = new Params();
        System.arraycopy(v, 0, p.v, 0, v.length);
        p.reverse = reverse;
        return p;
    }

    public boolean sameAs(Params o) {
        if (o == null || o.reverse != reverse) return false;
        for (int i = 0; i < v.length; i++) if (Math.abs(v[i] - o.v[i]) > 1e-9) return false;
        return true;
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            for (int i = 0; i < DEFS.length; i++) o.put(DEFS[i].key, v[i]);
            o.put("reverse", reverse);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Params fromJson(String s) {
        Params p = new Params();
        try {
            JSONObject o = new JSONObject(s);
            for (Def d : DEFS) if (o.has(d.key)) p.set(d.key, o.getDouble(d.key));
            p.reverse = o.optBoolean("reverse", false);
        } catch (Exception ignored) { }
        return p;
    }

    /** Presets incluidos: cada uno es una combinación de los mismos parámetros ajustables. */
    public static Map<String, Params> builtIns() {
        Map<String, Params> m = new LinkedHashMap<>();
        m.put("Normal", new Params());
        m.put("Ardilla", new Params().set("pitch", 8).set("formant", 1.35));
        m.put("Helio", new Params().set("pitch", 5).set("formant", 1.25).set("speed", 1.05));
        m.put("Duende", new Params().set("pitch", 6).set("formant", 1.2).set("speed", 1.12).set("vibRate", 5).set("vibDepth", 1));
        m.put("Gigante", new Params().set("pitch", -5).set("formant", 0.8).set("speed", 0.9).set("revMix", 0.25).set("revSize", 0.8));
        m.put("Monstruo", new Params().set("pitch", -8).set("formant", 0.75).set("drive", 0.35).set("lp", 3500).set("revMix", 0.2));
        m.put("Demonio", new Params().set("pitch", -10).set("formant", 0.7).set("drive", 0.5).set("chorus", 0.5)
                .set("revMix", 0.45).set("revSize", 0.9).set("hp", 60));
        m.put("Robot", new Params().set("monoHz", 110).set("ringHz", 70).set("ringMix", 0.6).set("bits", 10)
                .set("echoMs", 25).set("echoFb", 0.3).set("echoMix", 0.3));
        m.put("Dalek", new Params().set("ringHz", 30).set("ringMix", 1).set("drive", 0.3).set("lp", 6000));
        m.put("Alien", new Params().set("pitch", 3).set("formant", 1.15).set("vibRate", 7).set("vibDepth", 2.5)
                .set("ringHz", 420).set("ringMix", 0.3).set("chorus", 0.4));
        m.put("Teléfono", new Params().set("hp", 400).set("lp", 3200).set("drive", 0.25).set("bits", 12));
        m.put("Radio vieja", new Params().set("hp", 600).set("lp", 2600).set("drive", 0.45).set("noise", 0.06)
                .set("bits", 8).set("hold", 2));
        m.put("Megáfono", new Params().set("hp", 800).set("lp", 4000).set("drive", 0.6).set("echoMs", 120)
                .set("echoFb", 0.2).set("echoMix", 0.2));
        m.put("Cueva", new Params().set("echoMs", 280).set("echoFb", 0.45).set("echoMix", 0.4).set("revMix", 0.5).set("revSize", 0.9));
        m.put("Bajo el agua", new Params().set("lp", 600).set("vibRate", 1.2).set("vibDepth", 4).set("chorus", 0.6).set("revMix", 0.3));
        m.put("Fantasma", new Params().set("pitch", 2).set("tremRate", 5).set("tremDepth", 0.5).set("vibRate", 4)
                .set("vibDepth", 2).set("revMix", 0.7).set("revSize", 1).set("hp", 200));
        m.put("Locutor", new Params().set("pitch", -2).set("formant", 0.95).set("hp", 70).set("revMix", 0.08).set("revSize", 0.3));
        m.put("Videojuego 8 bits", new Params().set("pitch", 4).set("bits", 4).set("hold", 8).set("lp", 8000));
        m.put("Reverso", new Params().rev(true).set("revMix", 0.3));
        return m;
    }
}
