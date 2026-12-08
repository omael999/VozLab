package com.vozlab.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Separación en sílabas del español, acento prosódico y clave fonética para buscar en el banco. */
public final class Syllabifier {
    private Syllabifier() { }

    static final Locale ES = new Locale("es");

    static boolean isVowelChar(char c) { return "aeiouáéíóúü".indexOf(c) >= 0; }

    /** Vocales fuertes; í y ú con tilde rompen el diptongo (hiato). */
    static boolean strong(char c) { return "aeoáéóíú".indexOf(c) >= 0; }

    static boolean inseparable(String a, String b) {
        if (b.equals("r")) return a.length() == 1 && "pbfcgktd".contains(a);
        if (b.equals("l")) return a.length() == 1 && "pbfcgkt".contains(a);
        return false;
    }

    public static List<String> syllabify(String word) {
        String w = word.toLowerCase(ES);
        List<String> u = new ArrayList<>();
        List<Boolean> v = new ArrayList<>();
        for (int i = 0; i < w.length(); ) {
            char c = w.charAt(i);
            String two = i + 1 < w.length() ? w.substring(i, i + 2) : "";
            if (two.equals("ch") || two.equals("ll") || two.equals("rr")) {
                u.add(two); v.add(false); i += 2; continue;
            }
            if ((two.equals("qu") || two.equals("gu")) && i + 2 < w.length() && "eiéí".indexOf(w.charAt(i + 2)) >= 0) {
                u.add(two); v.add(false); i += 2; continue;
            }
            if (c == 'y') {
                boolean vow = w.length() == 1
                        || (i == w.length() - 1 && i > 0)
                        || (i > 0 && i + 1 < w.length() && !isVowelChar(w.charAt(i + 1)) && !isVowelChar(w.charAt(i - 1)));
                u.add("y"); v.add(vow); i++; continue;
            }
            u.add(String.valueOf(c)); v.add(isVowelChar(c)); i++;
        }

        List<int[]> nuc = new ArrayList<>();
        int i = 0;
        while (i < u.size()) {
            if (!v.get(i)) { i++; continue; }
            int s = i;
            i++;
            while (i < u.size() && v.get(i)) {
                char a = u.get(i - 1).charAt(0), b = u.get(i).charAt(0);
                if (strong(a) && strong(b)) break;
                i++;
            }
            nuc.add(new int[]{s, i - 1});
        }
        List<String> out = new ArrayList<>();
        if (nuc.isEmpty()) { out.add(w); return out; }

        List<Integer> cuts = new ArrayList<>();
        for (int j = 0; j + 1 < nuc.size(); j++) {
            int a = nuc.get(j)[1] + 1, b = nuc.get(j + 1)[0] - 1;
            int c = b - a + 1;
            int cut;
            if (c <= 1) cut = a;
            else if (c == 2) cut = inseparable(u.get(a), u.get(a + 1)) ? a : a + 1;
            else if (c == 3) cut = inseparable(u.get(a + 1), u.get(a + 2)) ? a + 1 : a + 2;
            else cut = inseparable(u.get(b - 1), u.get(b)) ? b - 1 : b;
            cuts.add(cut);
        }
        int start = 0;
        for (int cut : cuts) {
            StringBuilder sb = new StringBuilder();
            for (int k = start; k < cut; k++) sb.append(u.get(k));
            out.add(sb.toString());
            start = cut;
        }
        StringBuilder sb = new StringBuilder();
        for (int k = start; k < u.size(); k++) sb.append(u.get(k));
        out.add(sb.toString());
        return out;
    }

    /** Índice de la sílaba tónica. */
    public static int stressIndex(List<String> syl) {
        for (int i = 0; i < syl.size(); i++) {
            for (char c : syl.get(i).toCharArray()) if ("áéíóú".indexOf(c) >= 0) return i;
        }
        if (syl.size() < 2) return 0;
        String last = syl.get(syl.size() - 1);
        char e = last.charAt(last.length() - 1);
        if (isVowelChar(e) || e == 'n' || e == 's') return syl.size() - 2;
        return syl.size() - 1;
    }

    public static String stripAccents(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toLowerCase(ES).toCharArray()) {
            switch (c) {
                case 'á': b.append('a'); break;
                case 'é': b.append('e'); break;
                case 'í': b.append('i'); break;
                case 'ó': b.append('o'); break;
                case 'ú': b.append('u'); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }

    /**
     * Clave fonética: "ce" y "se", "que" y "ke", "va" y "ba", "ha" y "a"... comparten clave,
     * así una sola grabación sirve para todas las formas escritas del mismo sonido.
     */
    public static String key(String syl) {
        String s = stripAccents(syl).replace('ü', 'W');
        s = s.replace("ch", "C").replace("ll", "Y").replace("rr", "r");
        s = s.replace("qu", "k");
        s = s.replace("gue", "Ge").replace("gui", "Gi");
        s = s.replace("ge", "je").replace("gi", "ji");
        s = s.replace("G", "g").replace("W", "u");
        s = s.replace("ce", "se").replace("ci", "si").replace("c", "k");
        s = s.replace("z", "s").replace("v", "b").replace("w", "u").replace("x", "ks").replace("h", "");
        s = s.replace("C", "ch").replace("Y", "y");
        if (s.equals("y")) s = "i";
        else if (s.length() > 1 && s.endsWith("y") && "aeiou".indexOf(s.charAt(s.length() - 2)) >= 0)
            s = s.substring(0, s.length() - 1) + "i";
        return s;
    }

    // ------------------------------------------------------------------ números

    static final String[] U = {"cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez",
            "once", "doce", "trece", "catorce", "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte",
            "veintiuno", "veintidós", "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete",
            "veintiocho", "veintinueve"};
    static final String[] T = {"", "", "", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa"};
    static final String[] H = {"", "ciento", "doscientos", "trescientos", "cuatrocientos", "quinientos", "seiscientos",
            "setecientos", "ochocientos", "novecientos"};

    public static String number(long n) {
        if (n < 30) return U[(int) n];
        if (n < 100) return T[(int) (n / 10)] + (n % 10 > 0 ? " y " + U[(int) (n % 10)] : "");
        if (n == 100) return "cien";
        if (n < 1000) return H[(int) (n / 100)] + (n % 100 > 0 ? " " + number(n % 100) : "");
        if (n < 1_000_000) {
            long k = n / 1000, r = n % 1000;
            String a = k == 1 ? "mil" : number(k).replaceAll("uno$", "un") + " mil";
            return a + (r > 0 ? " " + number(r) : "");
        }
        StringBuilder b = new StringBuilder();
        for (char c : Long.toString(n).toCharArray()) b.append(U[c - '0']).append(' ');
        return b.toString().trim();
    }
}
