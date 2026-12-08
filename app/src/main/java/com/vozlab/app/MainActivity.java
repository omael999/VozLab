package com.vozlab.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.DoublePredicate;

public class MainActivity extends Activity {

    static final int BG = 0xFF101117, CARD = 0xFF1A1C25, FIELD = 0xFF262935, INK = 0xFFEDEEF3, MUTED = 0xFF9A9FB2,
            ACCENT = 0xFFFF5A36, TEAL = 0xFF2FD3A0, AMBER = 0xFFFFC145, RED = 0xFFFF4D5E, DARK_TEXT = 0xFF06241A;
    static final int REQ_PERM = 10, REQ_FX_FILE = 11, REQ_CUT_FILE = 12, REQ_ZIP = 13;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final AudioIO.Player player = new AudioIO.Player();
    final Random rnd = new Random();
    AudioIO.Recorder recorder;
    int recTarget, pendingTarget;
    VoiceBank bank;
    SharedPreferences prefs;

    final Params params = new Params();
    float[] fxIn, fxOut, loqOut;
    Params fxOutParams;
    final Loquendo.Settings ls = new Loquendo.Settings();
    boolean suppress;
    String currentPreset = "Normal";

    final View[] pages = new View[3];
    final TextView[] tabs = new TextView[3];
    WaveView fxInWave, fxOutWave, loqWave;
    TextView fxStatus, loqSyl, loqSummary, loqStatus, bankStatus, bankHeader;
    Button fxRecBtn, bankRecBtn;
    LinearLayout presetRow, bankList;
    CheckBox reverseBox, loqFx;
    EditText loqText, bankTokens;
    final ArrayList<Slider> fxSliders = new ArrayList<>();
    final Runnable sylUpdater = this::updateSyllables;

    // ================================================================== ciclo de vida

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("vozlab", MODE_PRIVATE);
        bank = new VoiceBank(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout head = vertical();
        head.setPadding(dp(20), dp(14), dp(20), dp(4));
        head.addView(text("VozLab", 26, INK, true));
        head.addView(text("Cambia tu voz y haz que hable con tus propias sílabas", 14, MUTED, false));
        root.addView(head);

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setPadding(dp(14), dp(8), dp(14), dp(10));
        String[] names = {"Efectos", "Texto a voz", "Sílabas"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tb = text(names[i], 15, INK, true);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(dp(6), dp(11), dp(6), dp(11));
            tb.setOnClickListener(v -> showTab(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            tabRow.addView(tb, lp);
            tabs[i] = tb;
        }
        root.addView(tabRow);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        FrameLayout frame = new FrameLayout(this);
        suppress = true;
        pages[0] = buildFx();
        pages[1] = buildLoq();
        pages[2] = buildBank();
        suppress = false;
        for (View p : pages) frame.addView(p);
        sv.addView(frame);
        root.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(s.left, s.top, s.right, s.bottom);
                return ins;
            });
        }
        setContentView(root);

        applyParamsToSliders();
        refreshPresets();
        refreshBank();
        updateSyllables();
        showTab(prefs.getInt("tab", 0));
    }

    @Override
    protected void onDestroy() {
        player.stop();
        if (recorder != null) recorder.stop();
        worker.shutdownNow();
        super.onDestroy();
    }

    void showTab(int i) {
        if (i < 0 || i > 2) i = 0;
        for (int k = 0; k < 3; k++) {
            pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
            tabs[k].setBackground(rounded(k == i ? ACCENT : FIELD, dp(14)));
            tabs[k].setTextColor(k == i ? Color.WHITE : MUTED);
        }
        if (i == 1) updateSyllables();
        prefs.edit().putInt("tab", i).apply();
    }

    // ================================================================== pestaña Efectos

    View buildFx() {
        LinearLayout p = page();

        LinearLayout c1 = card(p, "1 · Tu voz");
        c1.addView(hint("Graba una frase o importa un audio (mp3, m4a, wav, ogg…)."));
        fxInWave = wave(MUTED);
        fxInWave.setEmptyText("Todavía no hay audio");
        c1.addView(fxInWave, waveLp());
        fxStatus = text("", 13, MUTED, false);
        c1.addView(fxStatus);
        fxRecBtn = button("● Grabar", ACCENT, Color.WHITE, v -> toggleRecord(1));
        c1.addView(row(fxRecBtn,
                button("Importar", FIELD, INK, v -> pick(REQ_FX_FILE)),
                button("▶ Original", FIELD, INK, v -> {
                    if (fxIn == null) toast("Primero graba o importa un audio");
                    else player.play(fxIn, null);
                })));

        LinearLayout c2 = card(p, "2 · Elige un efecto");
        c2.addView(hint("Toca un efecto para oírlo al instante. Luego ajústalo abajo."));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        presetRow = new LinearLayout(this);
        presetRow.setPadding(0, dp(4), 0, dp(4));
        hs.addView(presetRow);
        c2.addView(hs);
        c2.addView(row(
                button("▶ Escuchar", TEAL, DARK_TEXT, v -> renderFx(() -> player.play(fxOut, null))),
                button("■ Parar", FIELD, INK, v -> player.stop()),
                button("Guardar", FIELD, INK, v -> renderFx(() -> saveWav(fxOut, "VozLab_efecto")))));
        fxOutWave = wave(TEAL);
        fxOutWave.setEmptyText("Aquí aparece tu voz con el efecto");
        c2.addView(fxOutWave, waveLp());
        c2.addView(row(
                button("★ Guardar mis ajustes", FIELD, INK, v -> savePresetDialog()),
                button("Restablecer", FIELD, INK, v -> applyPreset("Normal", new Params(), false))));

        LinearLayout c3 = card(p, "3 · Ajusta a tu gusto");
        String group = "";
        for (int i = 0; i < Params.DEFS.length; i++) {
            Params.Def d = Params.DEFS[i];
            if (!d.group.equals(group)) { group = d.group; c3.addView(subhead(group)); }
            final int k = i;
            DoublePredicate off = null;
            switch (d.key) {
                case "monoHz": case "ringHz": off = v -> v < 1; break;
                case "hp": off = v -> v < 20; break;
                case "lp": off = v -> v >= 19000; break;
                case "bits": off = v -> v >= 15.5; break;
                case "hold": off = v -> v < 1.5; break;
                case "echoMs": off = v -> v < 1; break;
                default: break;
            }
            fxSliders.add(new Slider(c3, d.label, d.unit, d.min, d.max, d.def, d.decimals, off, v -> {
                params.v[k] = v;
                markCustom();
            }));
        }
        reverseBox = check("Reproducir al revés", false, (b, on) -> { params.reverse = on; markCustom(); });
        c3.addView(reverseBox);
        return p;
    }

    void refreshPresets() {
        presetRow.removeAllViews();
        for (Map.Entry<String, Params> e : Params.builtIns().entrySet())
            presetRow.addView(chip(e.getKey(), e.getKey(), e.getValue(), false));
        JSONObject c = customs();
        Iterator<String> it = c.keys();
        while (it.hasNext()) {
            String n = it.next();
            presetRow.addView(chip("★ " + n, n, Params.fromJson(c.optString(n)), true));
        }
    }

    View chip(String shown, String name, Params pp, boolean custom) {
        boolean sel = name.equals(currentPreset);
        TextView t = text(shown, 15, sel ? Color.WHITE : INK, true);
        t.setPadding(dp(16), dp(11), dp(16), dp(11));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(sel ? ACCENT : FIELD, dp(22)), null));
        t.setOnClickListener(v -> applyPreset(name, pp, true));
        if (custom) t.setOnLongClickListener(v -> {
            confirm("¿Borrar el preset «" + name + "»?", () -> {
                JSONObject c = customs();
                c.remove(name);
                prefs.edit().putString("custom", c.toString()).apply();
                refreshPresets();
            });
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        return t;
    }

    void applyPreset(String name, Params pp, boolean play) {
        System.arraycopy(pp.v, 0, params.v, 0, params.v.length);
        params.reverse = pp.reverse;
        applyParamsToSliders();
        currentPreset = name;
        refreshPresets();
        if (play) {
            if (fxIn != null) renderFx(() -> player.play(fxOut, null));
            else fxStatus.setText("Elegiste «" + name + "». Graba o importa un audio para oírlo.");
        }
    }

    void applyParamsToSliders() {
        suppress = true;
        for (int i = 0; i < fxSliders.size(); i++) fxSliders.get(i).setValue(params.v[i]);
        reverseBox.setChecked(params.reverse);
        suppress = false;
    }

    void markCustom() {
        if (suppress) return;
        if (currentPreset != null) { currentPreset = null; refreshPresets(); }
    }

    JSONObject customs() {
        try { return new JSONObject(prefs.getString("custom", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    void savePresetDialog() {
        EditText e = field("", false);
        e.setHint("Por ejemplo: Mi robot");
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(e);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Guardar ajustes como preset")
                .setView(wrap)
                .setPositiveButton("Guardar", (d, w) -> {
                    String n = e.getText().toString().trim();
                    if (n.isEmpty()) return;
                    try {
                        JSONObject c = customs();
                        c.put(n, params.toJson());
                        prefs.edit().putString("custom", c.toString()).apply();
                        currentPreset = n;
                        refreshPresets();
                        toast("Preset «" + n + "» guardado");
                    } catch (Exception ex) {
                        toast("No se pudo guardar el preset");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void renderFx(Runnable then) {
        if (fxIn == null) { toast("Primero graba o importa un audio"); return; }
        if (fxOut != null && params.sameAs(fxOutParams)) { then.run(); return; }
        final Params p = params.copy();
        final float[] in = fxIn;
        fxStatus.setText("Procesando…");
        worker.execute(() -> {
            float[] y = Dsp.process(in, p);
            ui.post(() -> {
                if (in != fxIn) return;
                fxOut = y;
                fxOutParams = p;
                fxOutWave.setData(y);
                fxStatus.setText("Original " + secs(in) + " · con efecto " + secs(y));
                then.run();
            });
        });
    }

    void setFxInput(float[] x) {
        fxIn = x;
        fxOut = null;
        fxOutParams = null;
        fxInWave.setData(x);
        fxOutWave.setData(null);
        fxStatus.setText("Audio listo: " + secs(x) + ". Toca un efecto.");
    }

    // ================================================================== pestaña Texto a voz

    View buildLoq() {
        LinearLayout p = page();

        LinearLayout c1 = card(p, "Escribe lo que va a decir");
        loqText = field(prefs.getString("text", "Hola, soy tu nueva voz. ¿Me escuchas bien?"), true);
        loqText.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                ui.removeCallbacks(sylUpdater);
                ui.postDelayed(sylUpdater, 350);
            }
        });
        c1.addView(loqText);
        TextView legend = hint("");
        SpannableStringBuilder lg = new SpannableStringBuilder();
        legendPart(lg, "■ grabada  ", TEAL);
        legendPart(lg, "■ armada con trozos  ", AMBER);
        legendPart(lg, "■ falta (voz sintética)", RED);
        legend.setText(lg);
        legend.setPadding(0, dp(12), 0, dp(4));
        c1.addView(legend);
        loqSyl = text("", 18, INK, false);
        loqSyl.setLineSpacing(dp(4), 1f);
        c1.addView(loqSyl);
        loqSummary = text("", 13, MUTED, false);
        loqSummary.setPadding(0, dp(6), 0, 0);
        c1.addView(loqSummary);
        c1.addView(row(button("Grabar las que faltan", FIELD, INK, v -> recordMissing())));

        LinearLayout c2 = card(p, "Hablar");
        c2.addView(row(
                button("▶ Hablar", TEAL, DARK_TEXT, v -> speak()),
                button("■ Parar", FIELD, INK, v -> player.stop()),
                button("Guardar", FIELD, INK, v -> {
                    if (loqOut == null) toast("Primero toca «Hablar»");
                    else saveWav(loqOut, "VozLab_texto");
                })));
        loqWave = wave(TEAL);
        loqWave.setEmptyText("Toca «Hablar»");
        c2.addView(loqWave, waveLp());
        loqStatus = text("", 13, MUTED, false);
        c2.addView(loqStatus);
        c2.addView(row(button("Mandar a Efectos", FIELD, INK, v -> {
            if (loqOut == null) { toast("Primero toca «Hablar»"); return; }
            setFxInput(loqOut);
            showTab(0);
        })));

        LinearLayout c3 = card(p, "Voz y entonación");
        new Slider(c3, "Tono base", "semitonos", -12, 12, 0, 1, null, v -> ls.pitch = v);
        new Slider(c3, "Velocidad", "×", 0.5, 2, 1, 2, null, v -> ls.speed = v);
        new Slider(c3, "Expresividad (sube y baja el tono)", "", 0, 2, 1, 2, null, v -> ls.expr = v);
        new Slider(c3, "Naturalidad (variación)", "", 0, 1, 0.3, 2, null, v -> ls.natural = v);
        new Slider(c3, "Pausa entre palabras", "ms", 0, 300, 40, 0, null, v -> ls.wordGapMs = v);
        new Slider(c3, "Fundido entre sílabas", "ms", 0, 60, 20, 0, null, v -> ls.xfadeMs = v);
        new Slider(c3, "Tono fijo robótico", "Hz", 0, 300, 0, 0, v -> v < 1, v -> ls.monoHz = v);
        c3.addView(check("Rellenar con voz sintética las sílabas que falten", true, (b, on) -> ls.synthFallback = on));
        loqFx = check("Aplicar también el efecto elegido en «Efectos»", false, null);
        c3.addView(loqFx);
        return p;
    }

    void legendPart(SpannableStringBuilder sb, String s, int color) {
        int a = sb.length();
        sb.append(s);
        sb.setSpan(new ForegroundColorSpan(color), a, a + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    void updateSyllables() {
        if (loqText == null) return;
        String t = loqText.getText().toString();
        prefs.edit().putString("text", t).apply();
        List<Loquendo.Item> items = Loquendo.analyze(t);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int ok = 0, part = 0, miss = 0;
        for (Loquendo.Item it : items) {
            if (it.pause) { sb.append(" / "); continue; }
            if (it.wordStart) { if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' '); }
            else sb.append('·');
            int col;
            if (bank.has(it.key)) { col = TEAL; ok++; }
            else if (partial(it.key)) { col = AMBER; part++; }
            else { col = RED; miss++; }
            int a = sb.length();
            sb.append(it.text);
            sb.setSpan(new ForegroundColorSpan(col), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        loqSyl.setText(sb.length() == 0 ? "Escribe algo arriba" : sb);
        loqSummary.setText(ok + " grabadas · " + part + " armadas con trozos · " + miss + " faltan");
    }

    boolean partial(String key) {
        for (String s : bank.decompose(key)) if (!s.startsWith("#")) return true;
        return false;
    }

    void recordMissing() {
        Map<String, String> m = Loquendo.missing(Loquendo.analyze(loqText.getText().toString()), bank);
        if (m.isEmpty()) { toast("No falta ninguna sílaba para este texto"); return; }
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String s : m.values()) { sb.append(s).append(' '); if (++n >= 10) break; }
        bankTokens.setText(sb.toString().trim());
        bankStatus.setText("Faltan " + m.size() + " sílabas. Empieza por estas " + n
                + ": toca «Grabar tanda» y dilas en orden, con una pausa entre cada una.");
        showTab(2);
    }

    void speak() {
        String text = loqText.getText().toString().trim();
        if (text.isEmpty()) { toast("Escribe algo primero"); return; }
        final Params p = loqFx.isChecked() ? params.copy() : null;
        final Loquendo.Settings s = new Loquendo.Settings();
        s.pitch = ls.pitch; s.speed = ls.speed; s.expr = ls.expr; s.natural = ls.natural;
        s.wordGapMs = ls.wordGapMs; s.xfadeMs = ls.xfadeMs; s.monoHz = ls.monoHz; s.synthFallback = ls.synthFallback;
        player.stop();
        loqStatus.setText("Generando voz…");
        worker.execute(() -> {
            try {
                List<Loquendo.Item> items = Loquendo.analyze(text);
                float[] y = Loquendo.render(items, bank, s, rnd,
                        (d, t) -> ui.post(() -> loqStatus.setText("Generando voz… " + (d * 100 / t) + " %")));
                if (p != null && y.length > 0) y = Dsp.process(y, p);
                final float[] out = y;
                ui.post(() -> {
                    if (out.length == 0) {
                        loqStatus.setText("No hay sílabas grabadas para este texto. Graba algunas o activa la voz sintética.");
                        return;
                    }
                    loqOut = out;
                    loqWave.setData(out);
                    loqStatus.setText("Listo: " + secs(out));
                    player.play(out, null);
                });
            } catch (Exception e) {
                ui.post(() -> loqStatus.setText("Error: " + e.getMessage()));
            }
        });
    }

    // ================================================================== pestaña Sílabas

    View buildBank() {
        LinearLayout p = page();

        LinearLayout c0 = card(p, "Cómo crear tu voz");
        c0.addView(hint("1. Escribe varias sílabas separadas por espacios (por ejemplo: ma me mi mo mu).\n"
                + "2. Toca «Grabar tanda» y dilas en orden, con una pausa corta entre cada una.\n"
                + "3. Toca «Detener»: la app corta el audio en los silencios y guarda cada sílaba con su nombre.\n\n"
                + "También puedes importar un audio ya grabado con esas sílabas en el mismo orden, o un .zip con "
                + "archivos WAV llamados como la sílaba (ma.wav, que.wav…). Graba también sonidos sueltos "
                + "como s, n, l y r: la app los usa para armar sílabas como «tras» o «con»."));

        LinearLayout c1 = card(p, "Grabar sílabas");
        bankTokens = field("", false);
        bankTokens.setHint("ma me mi mo mu");
        c1.addView(bankTokens);
        c1.addView(row(
                button("Lista básica", FIELD, INK, v -> fillBasic()),
                button("Borrar texto", FIELD, INK, v -> bankTokens.setText(""))));
        bankRecBtn = button("● Grabar tanda", ACCENT, Color.WHITE, v -> toggleRecord(2));
        c1.addView(row(bankRecBtn, button("Importar y cortar", FIELD, INK, v -> {
            if (tokens().isEmpty()) bankStatus.setText("Escribe primero las sílabas que dice el audio, en orden.");
            else pick(REQ_CUT_FILE);
        })));
        bankStatus = text("", 14, MUTED, false);
        bankStatus.setPadding(0, dp(10), 0, 0);
        c1.addView(bankStatus);

        LinearLayout c2 = card(p, "Tu banco");
        bankHeader = text("", 14, MUTED, false);
        c2.addView(bankHeader);
        c2.addView(row(
                button("Exportar .zip", FIELD, INK, v -> exportZip()),
                button("Importar .zip", FIELD, INK, v -> pick(REQ_ZIP))));
        TextView h = hint("Toca una sílaba para oírla. Mantenla pulsada para borrarla.");
        h.setPadding(0, dp(10), 0, dp(6));
        c2.addView(h);
        bankList = vertical();
        c2.addView(bankList);
        return p;
    }

    List<String> tokens() {
        ArrayList<String> l = new ArrayList<>();
        for (String s : bankTokens.getText().toString().split("[\\s,;]+")) {
            String c = VoiceBank.clean(s);
            if (!c.isEmpty()) l.add(c);
        }
        return l;
    }

    void fillBasic() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String s : Loquendo.BASIC.split(" ")) {
            if (bank.has(Syllabifier.key(s))) continue;
            sb.append(s).append(' ');
            if (++n >= 10) break;
        }
        if (n == 0) { bankStatus.setText("Ya tienes grabada toda la lista básica."); return; }
        bankTokens.setText(sb.toString().trim());
        bankStatus.setText("Di estas " + n + " sílabas en orden, con una pausa entre cada una.");
    }

    void cutIntoBank(float[] x) {
        final List<String> tk = tokens();
        if (tk.isEmpty()) { bankStatus.setText("Escribe primero las sílabas que vas a decir."); return; }
        bankStatus.setText("Cortando en sílabas…");
        worker.execute(() -> {
            String msg;
            boolean done = false;
            try {
                List<int[]> seg = AudioIO.segment(x, tk.size());
                if (seg.size() < tk.size()) {
                    msg = "Detecté " + seg.size() + " de " + tk.size() + " sílabas. Haz una pausa clara "
                            + "(medio segundo) entre cada una y vuelve a intentarlo.";
                } else {
                    for (int i = 0; i < tk.size(); i++) bank.add(tk.get(i), AudioIO.cut(x, seg.get(i)));
                    msg = "Guardadas " + tk.size() + ": " + String.join(" ", tk);
                    done = true;
                }
            } catch (Exception e) {
                msg = "Error al guardar: " + e.getMessage();
            }
            final String m = msg;
            final boolean ok = done;
            ui.post(() -> {
                bankStatus.setText(m);
                if (ok) bankTokens.setText("");
                refreshBank();
                updateSyllables();
            });
        });
    }

    void refreshBank() {
        List<VoiceBank.Unit> all = bank.all();
        bankHeader.setText(all.isEmpty() ? "Aún no tienes sílabas grabadas."
                : all.size() + " grabaciones de " + bank.keyCount() + " sílabas distintas");
        bankList.removeAllViews();
        int shown = Math.min(all.size(), 600), cols = 4;
        for (int i = 0; i < shown; i += cols) {
            LinearLayout r = new LinearLayout(this);
            for (int j = 0; j < cols; j++) {
                View c = i + j < shown ? cell(all.get(i + j)) : new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                r.addView(c, lp);
            }
            bankList.addView(r);
        }
        if (all.size() > shown) bankList.addView(hint("…y " + (all.size() - shown) + " más"));
    }

    View cell(VoiceBank.Unit u) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(4), dp(10), dp(4), dp(10));
        c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(FIELD, dp(12)), null));
        TextView l = text(u.label, 17, INK, true);
        l.setGravity(Gravity.CENTER);
        c.addView(l);
        TextView s = text(String.format(Locale.US, "%.2f s", u.seconds()), 11, MUTED, false);
        s.setGravity(Gravity.CENTER);
        c.addView(s);
        c.setOnClickListener(v -> {
            try { player.play(u.data(), null); } catch (IOException e) { toast("No se pudo leer la grabación"); }
        });
        c.setOnLongClickListener(v -> {
            confirm("¿Borrar la grabación «" + u.label + "»?", () -> {
                bank.delete(u);
                refreshBank();
                updateSyllables();
            });
            return true;
        });
        return c;
    }

    void exportZip() {
        if (bank.size() == 0) { toast("El banco está vacío"); return; }
        bankStatus.setText("Exportando…");
        worker.execute(() -> {
            try {
                byte[] z = bank.exportZip();
                AudioIO.Saved s = AudioIO.saveFile(this, "VozLab_banco_" + stamp() + ".zip", "application/zip", z, true);
                ui.post(() -> { bankStatus.setText(""); savedDialog(s, "application/zip"); });
            } catch (Exception e) {
                ui.post(() -> bankStatus.setText("No se pudo exportar: " + e.getMessage()));
            }
        });
    }

    // ================================================================== grabar / importar / guardar

    void toggleRecord(int target) {
        if (recorder != null) { stopRecord(); return; }
        if (target == 2 && tokens().isEmpty()) {
            bankStatus.setText("Escribe primero las sílabas que vas a decir, separadas por espacios (o toca «Lista básica»).");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingTarget = target;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            return;
        }
        startRecord(target);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_PERM) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startRecord(pendingTarget);
        else toast("Sin permiso de micrófono no se puede grabar");
    }

    void startRecord(int target) {
        player.stop();
        AudioIO.Recorder r = new AudioIO.Recorder();
        if (!r.start(rms -> ui.post(() -> showLevel(rms)))) { toast("No se pudo abrir el micrófono"); return; }
        recorder = r;
        recTarget = target;
        Button b = target == 1 ? fxRecBtn : bankRecBtn;
        b.setText("■ Detener");
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(RED, dp(14)), null));
    }

    void showLevel(float rms) {
        if (recorder == null) return;
        double db = 20 * Math.log10(rms + 1e-6);
        int bars = (int) Math.max(0, Math.min(12, (db + 60) / 60 * 12));
        StringBuilder m = new StringBuilder("Grabando…  ");
        for (int i = 0; i < 12; i++) m.append(i < bars ? '▮' : '▯');
        (recTarget == 1 ? fxStatus : bankStatus).setText(m);
    }

    void stopRecord() {
        final AudioIO.Recorder r = recorder;
        final int target = recTarget;
        recorder = null;
        Button b = target == 1 ? fxRecBtn : bankRecBtn;
        b.setText(target == 1 ? "● Grabar" : "● Grabar tanda");
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(ACCENT, dp(14)), null));
        (target == 1 ? fxStatus : bankStatus).setText("Procesando grabación…");
        worker.execute(() -> {
            float[] x = r.stop();
            if (target == 1) {
                float[] t = AudioIO.trim(x);
                ui.post(() -> setFxInput(t));
            } else {
                ui.post(() -> cutIntoBank(x));
            }
        });
    }

    void pick(int req) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        if (req == REQ_ZIP) {
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed",
                    "application/octet-stream"});
        } else {
            i.setType("audio/*");
        }
        try { startActivityForResult(i, req); } catch (ActivityNotFoundException e) { toast("No hay un selector de archivos disponible"); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        if (req == REQ_FX_FILE) {
            fxStatus.setText("Importando…");
            worker.execute(() -> {
                try {
                    float[] x = AudioIO.decode(this, u);
                    ui.post(() -> setFxInput(x));
                } catch (Exception e) {
                    ui.post(() -> fxStatus.setText("No se pudo abrir el audio: " + e.getMessage()));
                }
            });
        } else if (req == REQ_CUT_FILE) {
            bankStatus.setText("Importando…");
            worker.execute(() -> {
                try {
                    float[] x = AudioIO.decode(this, u);
                    ui.post(() -> cutIntoBank(x));
                } catch (Exception e) {
                    ui.post(() -> bankStatus.setText("No se pudo abrir el audio: " + e.getMessage()));
                }
            });
        } else if (req == REQ_ZIP) {
            bankStatus.setText("Importando banco…");
            worker.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in == null) throw new IOException("archivo vacío");
                    int n = bank.importZip(in);
                    ui.post(() -> {
                        bankStatus.setText(n == 0 ? "El .zip no tenía archivos WAV válidos." : "Importadas " + n + " grabaciones.");
                        refreshBank();
                        updateSyllables();
                    });
                } catch (Exception e) {
                    ui.post(() -> bankStatus.setText("No se pudo importar: " + e.getMessage()));
                }
            });
        }
    }

    void saveWav(float[] data, String prefix) {
        if (data == null || data.length == 0) { toast("No hay audio para guardar"); return; }
        worker.execute(() -> {
            try {
                AudioIO.Saved s = AudioIO.saveFile(this, prefix + "_" + stamp() + ".wav", "audio/x-wav",
                        AudioIO.wavBytes(data), false);
                ui.post(() -> savedDialog(s, "audio/x-wav"));
            } catch (Exception e) {
                ui.post(() -> toast("No se pudo guardar: " + e.getMessage()));
            }
        });
    }

    void savedDialog(AudioIO.Saved s, String mime) {
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Guardado")
                .setMessage("Está en: " + s.where)
                .setNegativeButton("Cerrar", null);
        if (s.shareable) b.setPositiveButton("Compartir", (d, w) -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_STREAM, s.uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try { startActivity(Intent.createChooser(i, "Compartir")); } catch (Exception e) { toast("No se pudo compartir"); }
        });
        b.show();
    }

    // ================================================================== piezas de interfaz

    interface Setter { void set(double v); }

    final class Slider {
        final TextView label;
        final SeekBar bar;
        final String name, unit;
        final double min, max;
        final int dec;
        final DoublePredicate off;
        double value;

        Slider(LinearLayout parent, String name, String unit, double min, double max, double def, int dec,
               DoublePredicate off, Setter setter) {
            this.name = name; this.unit = unit; this.min = min; this.max = max; this.dec = dec; this.off = off;
            label = text("", 14, INK, false);
            label.setPadding(0, dp(10), 0, 0);
            bar = new SeekBar(MainActivity.this);
            bar.setMax(1000);
            bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
            bar.setThumbTintList(ColorStateList.valueOf(ACCENT));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x55FFFFFF));
            bar.setPadding(dp(10), dp(12), dp(10), dp(12));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (!user) return;
                    double v = Slider.this.min + (Slider.this.max - Slider.this.min) * p / 1000.0;
                    double q = Math.pow(10, Slider.this.dec);
                    value = Math.round(v * q) / q;
                    updateLabel();
                    setter.set(value);
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            });
            parent.addView(label);
            parent.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
            setValue(def);
            setter.set(def);
        }

        void setValue(double v) {
            value = v;
            bar.setProgress((int) Math.round((v - min) / (max - min) * 1000));
            updateLabel();
        }

        void updateLabel() {
            String s;
            if (off != null && off.test(value)) s = "apagado";
            else if (unit.isEmpty()) s = Math.round(value * 100) + " %";
            else {
                String n = dec == 0 ? String.valueOf(Math.round(value)) : String.format(Locale.US, "%." + dec + "f", value);
                if (unit.equals("semitonos") && value > 0.0001) n = "+" + n;
                s = unit.equals("×") ? "×" + n : n + " " + unit;
            }
            label.setText(name + ": " + s);
        }
    }

    LinearLayout page() {
        LinearLayout p = vertical();
        p.setPadding(dp(12), 0, dp(12), dp(40));
        return p;
    }

    LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout card(LinearLayout page, String title) {
        LinearLayout c = vertical();
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(rounded(CARD, dp(18)));
        TextView t = text(title, 18, INK, true);
        t.setPadding(0, 0, 0, dp(6));
        c.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(0, 0, 0, dp(12));
        page.addView(c, lp);
        return c;
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView hint(String s) {
        TextView t = text(s, 14, MUTED, false);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    TextView subhead(String s) {
        TextView t = text(s, 15, ACCENT, true);
        t.setPadding(0, dp(18), 0, 0);
        return t;
    }

    EditText field(String initial, boolean multi) {
        EditText e = new EditText(this);
        e.setText(initial);
        e.setTextColor(INK);
        e.setHintTextColor(0xFF6B7084);
        e.setTextSize(17);
        e.setBackground(rounded(FIELD, dp(12)));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setSingleLine(true);
        }
        return e;
    }

    CheckBox check(String s, boolean on, CompoundButton.OnCheckedChangeListener l) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextColor(INK);
        c.setTextSize(15);
        c.setButtonTintList(ColorStateList.valueOf(ACCENT));
        c.setPadding(dp(6), dp(12), 0, dp(12));
        c.setChecked(on);
        if (l != null) c.setOnCheckedChangeListener(l);
        return c;
    }

    Button button(String label, int bg, int fg, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(bg, dp(14)), null));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(50));
        b.setMinimumHeight(dp(50));
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setOnClickListener(l);
        return b;
    }

    LinearLayout row(View... vs) {
        LinearLayout r = new LinearLayout(this);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            lp.setMargins(dp(3), dp(8), dp(3), 0);
            r.addView(v, lp);
        }
        return r;
    }

    WaveView wave(int color) {
        WaveView w = new WaveView(this, color);
        w.setBackground(rounded(FIELD, dp(12)));
        return w;
    }

    LinearLayout.LayoutParams waveLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, dp(92));
        lp.setMargins(0, dp(10), 0, dp(6));
        return lp;
    }

    GradientDrawable rounded(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    void confirm(String msg, Runnable yes) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setMessage(msg)
                .setPositiveButton("Borrar", (d, w) -> yes.run())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    static String secs(float[] x) { return String.format(Locale.US, "%.1f s", x.length / (float) Dsp.SR); }

    static String stamp() { return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()); }
}
