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
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Switch;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.DoublePredicate;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {

    static final int BG = 0xFF0D0E11, CARD = 0xFF16181D, FIELD = 0xFF22252C, LINE = 0xFF2A2E37, INK = 0xFFF1F2F5,
            MUTED = 0xFF9AA0AC, ACCENT = 0xFFFF6B47, ON_ACCENT = 0xFF250B04, SOFT = 0x29FF6B47,
            TEAL = 0xFF3CCB9B, AMBER = 0xFFFFC145, RED = 0xFFFF5C69;
    static final int REQ_PERM = 10, REQ_FX_FILE = 11, REQ_CUT_FILE = 12, REQ_ZIP = 13, REQ_TXT = 14;
    /** Pestañas principales (0-3) y herramientas aparte (4-7). */
    static final int T_FX = 0, T_TALK = 1, T_BANK = 2, T_MORE = 3, T_BOOK = 4, T_SING = 5, T_LIVE = 6, T_MOUTH = 7, NP = 8;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final String[] PLAY_LABEL = {"Escuchar efecto", "Hablar", "Probar mis sílabas", "",
            "Leer en voz alta", "Cantar", "Iniciar en vivo", ""};
    static final String[] IDLE = {"Graba o importa un audio para empezar", "Lee tu texto con tus sílabas",
            "Dice el texto de «Texto a voz»", "", "Lee el texto con la voz elegida", "Canta las notas del piano roll",
            "Detenido", ""};
    static final String[] TAB_NAMES = {"Efectos", "Texto a voz", "Sílabas", "Más"};
    static final int[] TAB_ICONS = {R.drawable.ic_audio_lines, R.drawable.ic_message_square_text,
            R.drawable.ic_mic_vocal, R.drawable.ic_layout_grid};
    static final String[] TOOL_TITLE = {"", "", "", "", "Voces de audiolibro", "Cantar", "Voz en vivo",
            "Talkbox en la boca"};
    static final String[] LIVE_KEYS = {"pitch", "ringHz", "ringMix", "drive", "bits", "hold", "noise", "vibRate", "vibDepth",
            "chorus", "tremRate", "tremDepth", "hp", "lp", "echoMs", "echoFb", "echoMix", "revMix", "revSize"};

    final Handler ui = new Handler(Looper.getMainLooper());
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final AudioIO.Player player = new AudioIO.Player();
    final AudioIO.Player preview = new AudioIO.Player();
    final Random rnd = new Random();
    AudioIO.Recorder recorder;
    int recTarget, pendingTarget, tab;
    VoiceBank bank;
    SharedPreferences prefs;
    boolean suppress;
    int fxGen, talkGen, bookGen, singGen, playToken;

    // encabezado, pestañas y barra fija
    TextView headTitle;
    ImageView backBtn, helpBtn, headLogo;
    LinearLayout tabRow, dock;
    View bar;
    final ImageView[] tabIcons = new ImageView[4];
    final View[] helps = new View[NP];
    View lastHelp;
    final ArrayList<WaveView> waves = new ArrayList<>();
    Typeface fontRegular, fontBold;
    ScrollView scroller;
    ImageView barPlay;
    ProgressBar barBusy;
    TextView barTitle;
    Widgets.LevelView barLevel;
    Switch autoBox;
    TextView barStatus;
    final TextView[] statusOf = new TextView[NP];
    final View[] pages = new View[NP];
    final TextView[] tabs = new TextView[4];

    // efectos
    final Params params = new Params();
    float[] fxIn, fxOut, loqOut, bookOut, singOut;
    Params fxOutParams;
    String currentPreset = "Normal";
    WaveView fxInWave, fxOutWave;
    Button fxRecBtn;
    LinearLayout fxAudioRow;
    LinearLayout presetRow;
    Switch reverseBox;
    final ArrayList<Slider> fxSliders = new ArrayList<>();

    // texto a voz (sílabas)
    final Loquendo.Settings ls = new Loquendo.Settings();
    TextView loqSyl, loqSummary;
    EditText loqText;
    WaveView loqWave;
    Slider tPitch, tSpeed, tExpr, tNatural, tGap, tXfade, tMono;
    Switch fallbackBox, loqFx;
    final Runnable sylUpdater = this::updateSyllables;

    // voces de audiolibro
    String sysVoice, currentVoice, talkFxName = "Normal";
    Params talkFx = new Params();
    double bookPitch = 0, bookSpeed = 1;
    SystemTts sys;
    final List<android.speech.tts.Voice> sysVoices = new ArrayList<>();
    Spinner voiceSpin;
    boolean spinInit;
    TextView sysInfo;
    LinearLayout voiceRow, talkFxRow;
    EditText bookText;
    WaveView bookWave;
    Slider bPitch, bSpeed;
    final ArrayList<Slider> bookFxSliders = new ArrayList<>();
    Switch bookReverse;
    float[] bookRaw;
    String bookRawKey;

    // cantar
    Song song;
    final Singer.Settings ss = new Singer.Settings();
    int singMode, vocSource, lenIdx = 2;
    static final int[] LENS = {1, 2, 4, 8, 16};
    PianoRollView roll;
    PianoRollView.Keys keys;
    HorizontalScrollView rollScroll;
    EditText lyricsText;
    LinearLayout modeRow, lenRow, waveRow, srcRow, vocaloidPanel, vocoderPanel;
    TextView singHint;
    WaveView singWave;
    Switch singFx;
    final ArrayList<Slider> singSliders = new ArrayList<>();
    boolean playingSong;
    long songStartMs;
    final Runnable lyricUpdater = this::computeLyrics;
    Slider bandsSlider, orderSlider;
    TextView vocTitle;

    // en vivo
    LiveEngine live;
    final Params liveParams = new Params();
    String liveFxName = "Normal";
    final ArrayList<Slider> liveSliders = new ArrayList<>();
    final int[] liveIdx = new int[LIVE_KEYS.length];
    int liveMode, chordIdx, liveWave, liveOrder = 28, liveBands = 20;
    double liveVol = 1, liveNoise = 0.15, liveTranspose = 0;
    Button liveBtn, liveRecBtn;
    LinearLayout liveModeRow, liveFxRow, chordRow, liveWaveRow, liveSynthPanel, liveModeCard, outRow;
    TextView speakerNote;
    boolean liveSpeaker;
    WaveView liveWaveV;
    float[] liveOut;

    // talkbox en la boca
    final MouthSynth mouth = new MouthSynth();
    int mouthOct, mouthKey, mouthTone;
    boolean mouthLatch;
    final ArrayList<TextView> pads = new ArrayList<>();
    final ArrayList<int[]> padNotes = new ArrayList<>();
    LinearLayout mouthToneRow;
    TextView mouthKeyLabel;
    Button mouthRecBtn;
    AudioIO.Recorder mouthRec;
    WaveView mouthWave;
    float[] mouthOut;

    // sílabas
    EditText bankTokens;
    TextView bankHeader;
    Button bankRecBtn;
    LinearLayout bankList;

    // ================================================================== ciclo de vida

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("vozlab", MODE_PRIVATE);
        bank = new VoiceBank(this);
        song = Song.fromJson(prefs.getString("song", Song.exampleMelody().toJson()));
        sysVoice = prefs.getString("sysVoice", null);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(CARD);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        fontRegular = getResources().getFont(R.font.hanken_regular);
        fontBold = getResources().getFont(R.font.hanken_semibold);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8), dp(6), dp(8), dp(6));
        head.setMinimumHeight(dp(60));
        backBtn = iconButton(R.drawable.ic_arrow_left, INK, "Volver", v -> showTab(T_MORE));
        head.addView(backBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        headLogo = icon(R.drawable.ic_audio_lines, ACCENT);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(26), dp(26));
        hl.setMargins(dp(12), 0, dp(10), 0);
        head.addView(headLogo, hl);
        headTitle = text("VozLab", 22, INK, true);
        headTitle.setSingleLine(true);
        headTitle.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(headTitle, new LinearLayout.LayoutParams(0, WRAP, 1f));
        helpBtn = iconButton(R.drawable.ic_circle_question_mark, MUTED, "Cómo se usa", v -> toggleHelp());
        head.addView(helpBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(head);

        tabRow = new LinearLayout(this);
        tabRow.setPadding(dp(6), dp(6), dp(6), dp(8));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout t = vertical();
            t.setGravity(Gravity.CENTER);
            tabIcons[i] = icon(TAB_ICONS[i], MUTED);
            tabIcons[i].setPadding(dp(18), dp(4), dp(18), dp(4));
            t.addView(tabIcons[i], new LinearLayout.LayoutParams(dp(60), dp(32)));
            tabs[i] = text(TAB_NAMES[i], 12, MUTED, true);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setPadding(0, dp(3), 0, 0);
            t.addView(tabs[i]);
            t.setContentDescription(TAB_NAMES[i]);
            t.setOnClickListener(v -> showTab(idx));
            tabRow.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
        }

        scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        FrameLayout frame = new FrameLayout(this);
        suppress = true;
        pages[T_FX] = buildFx();
        helps[T_FX] = takeHelp(T_FX);
        pages[T_TALK] = buildTalk();
        helps[T_TALK] = takeHelp(T_TALK);
        pages[T_BANK] = buildBank();
        helps[T_BANK] = takeHelp(T_BANK);
        pages[T_MORE] = buildMore();
        helps[T_MORE] = takeHelp(T_MORE);
        pages[T_BOOK] = buildBook();
        helps[T_BOOK] = takeHelp(T_BOOK);
        pages[T_SING] = buildSing();
        helps[T_SING] = takeHelp(T_SING);
        pages[T_LIVE] = buildLive();
        helps[T_LIVE] = takeHelp(T_LIVE);
        pages[T_MOUTH] = buildMouth();
        helps[T_MOUTH] = takeHelp(T_MOUTH);
        suppress = false;
        for (int i = 0; i < NP; i++) if (statusOf[i] == null) statusOf[i] = new TextView(this);
        for (View p : pages) frame.addView(p);
        scroller.addView(frame);
        root.addView(scroller, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        dock = vertical();
        dock.setBackgroundColor(CARD);
        View edge = new View(this);
        edge.setBackgroundColor(LINE);
        dock.addView(edge, new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(0.7f))));
        bar = buildBar();
        dock.addView(bar);
        dock.addView(tabRow);
        root.addView(dock);

        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int ime = ins.getInsets(WindowInsets.Type.ime()).bottom;
                v.setPadding(s.left, s.top, s.right, ime);
                dock.setPadding(0, 0, 0, ime > 0 ? 0 : s.bottom);
                keyboard = ime > 0;
                tabRow.setVisibility(tab >= T_BOOK || keyboard ? View.GONE : View.VISIBLE);
                return ins;
            });
        }
        setContentView(root);

        applyParamsToSliders();
        refreshPresets();
        refreshVoices();
        refreshTalkFx();
        refreshBank();
        updateSyllables();
        computeLyrics();
        showTab(getIntent().getIntExtra("tab", prefs.getInt("tab", 0)));

        sysInfo.setText("Cargando las voces del teléfono…");
        sys = new SystemTts(this, ok -> ui.post(() -> onSysReady(ok)));
    }

    boolean keyboard;

    /** Mantiene al día la onda que suena y el botón de reproducir. */
    final Runnable ticker = new Runnable() {
        @Override public void run() {
            float[] cur = player.current();
            float pos = cur == null ? -1 : player.progress();
            for (WaveView w : waves) w.setProgress(cur != null && w.data() == cur ? pos : -1);
            paintBar();
            ui.postDelayed(this, 40);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(ticker);
        if (live != null) stopLive(); // el micrófono no puede seguir en segundo plano
        stopMouth();
        if (mouthRec != null) stopMouthRec();
    }

    @Override
    protected void onDestroy() {
        if (live != null) live.stop();
        mouth.stop();
        player.stop();
        preview.stop();
        if (recorder != null) recorder.stop();
        if (sys != null) sys.shutdown();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (tab >= T_BOOK) showTab(T_MORE);
        else super.onBackPressed();
    }

    void showTab(int i) {
        if (i < 0 || i >= NP) i = 0;
        if (tab == T_LIVE && i != T_LIVE && live != null) stopLive();
        if (tab == T_MOUTH && i != T_MOUTH) stopMouth();
        tab = i;
        boolean tool = i >= T_BOOK;
        for (int k = 0; k < NP; k++) pages[k].setVisibility(k == i ? View.VISIBLE : View.GONE);
        for (int k = 0; k < 4; k++) {
            boolean sel = k == i || (tool && k == T_MORE);
            tabs[k].setTextColor(sel ? INK : MUTED);
            tabIcons[k].setColorFilter(sel ? ACCENT : MUTED);
            tabIcons[k].setBackground(sel ? rounded(SOFT, dp(16)) : null);
        }
        tabRow.setVisibility(tool || keyboard ? View.GONE : View.VISIBLE);
        backBtn.setVisibility(tool ? View.VISIBLE : View.GONE);
        headLogo.setVisibility(tool ? View.GONE : View.VISIBLE);
        helpBtn.setVisibility(helps[i] != null ? View.VISIBLE : View.INVISIBLE);
        headTitle.setText(tool ? TOOL_TITLE[i] : "VozLab");
        bar.setVisibility(i == T_MORE || i == T_MOUTH ? View.GONE : View.VISIBLE);
        autoBox.setVisibility(i == T_LIVE ? View.GONE : View.VISIBLE);
        barLevel.setVisibility(View.GONE);
        showStatus(statusOf[i].getText());
        paintBar();
        if (i == T_TALK) updateSyllables();
        setFullScreen(i == T_LIVE || i == T_MOUTH);
        scroller.scrollTo(0, 0);
        prefs.edit().putInt("tab", i).apply();
    }

    boolean immersive;

    /**
     * Pantalla completa en «Voz en vivo» y «Talkbox en la boca», como en un video: se ocultan
     * los botones de Android y aparecen un momento al deslizar hacia arriba desde el borde.
     */
    void setFullScreen(boolean on) {
        immersive = on;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            if (on) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            } else {
                c.show(WindowInsets.Type.systemBars());
            }
        } else {
            View d = getWindow().getDecorView();
            d.setSystemUiVisibility(on ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN : 0);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && immersive) setFullScreen(true);
    }

    void setStatus(int t, CharSequence s) {
        statusOf[t].setText(s);
        if (t == T_BANK) statusOf[t].setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
        if (t == tab) showStatus(s);
    }

    void showStatus(CharSequence s) {
        // En Sílabas las instrucciones largas ya se leen en la página
        boolean idle = s.length() == 0 || (tab == T_BANK && s.length() > 40);
        CharSequence n = idle ? IDLE[tab] : s;
        if (!TextUtils.equals(n, barStatus.getText())) barStatus.setText(n);
    }

    int barIcon;
    boolean barHot;

    void paintBar() {
        boolean playing = player.current() != null, isLive = tab == T_LIVE;
        String st = barStatus.getText().toString();
        boolean busy = !playing && !isLive && recorder == null && st.contains("…")
                && (st.startsWith("Proc") || st.startsWith("Gener") || st.startsWith("Aplic") || st.startsWith("Import")
                || st.startsWith("Export") || st.startsWith("Cort") || st.startsWith("Cantando"));
        boolean rec = recorder != null;
        int ic = rec ? R.drawable.ic_stop : isLive ? (live != null ? R.drawable.ic_stop : R.drawable.ic_mic) : playing ? R.drawable.ic_stop : R.drawable.ic_play;
        if (ic != barIcon) { barIcon = ic; barPlay.setImageResource(ic); }
        boolean hot = rec || live != null;
        if (hot != barHot) { barHot = hot; barPlay.setBackground(ripple(hot ? RED : ACCENT, dp(26))); }
        String title = rec ? "Detener grabación" : isLive ? liveLabel() : playing ? "Detener" : PLAY_LABEL[tab];
        if (!title.contentEquals(barTitle.getText())) { barTitle.setText(title); barPlay.setContentDescription(title); }
        int v = busy ? View.VISIBLE : View.INVISIBLE;
        if (barBusy.getVisibility() != v) barBusy.setVisibility(v);
    }

    void barTap() {
        if (recorder != null) { stopRecord(); return; }
        if (tab != T_LIVE && player.current() != null) stopAll();
        else previewCurrent(true);
    }

    // ================================================================== ayuda «Cómo se usa»

    View takeHelp(int t) {
        View h = lastHelp;
        lastHelp = null;
        if (h != null && prefs.getBoolean("help" + t, false)) h.setVisibility(View.GONE);
        return h;
    }

    void toggleHelp() {
        View h = helps[tab];
        if (h == null) return;
        boolean show = h.getVisibility() != View.VISIBLE;
        h.setVisibility(show ? View.VISIBLE : View.GONE);
        prefs.edit().putBoolean("help" + tab, !show).apply();
        if (show) scroller.smoothScrollTo(0, 0);
    }

    // ================================================================== barra fija de abajo

    View buildBar() {
        LinearLayout box = vertical();
        box.setPadding(dp(14), dp(10), dp(14), dp(8));
        barLevel = new Widgets.LevelView(this);
        barLevel.setVisibility(View.GONE);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(MATCH, dp(5));
        ll.setMargins(0, 0, 0, dp(10));
        box.addView(barLevel, ll);

        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout f = new FrameLayout(this);
        barPlay = iconButton(R.drawable.ic_play, ON_ACCENT, "Escuchar", v -> barTap());
        barPlay.setBackground(ripple(ACCENT, dp(26)));
        barPlay.setPadding(dp(14), dp(14), dp(14), dp(14));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER);
        f.addView(barPlay, bl);
        barBusy = new ProgressBar(this);
        barBusy.setIndeterminateTintList(ColorStateList.valueOf(INK));
        barBusy.setVisibility(View.INVISIBLE);
        f.addView(barBusy, new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER));
        r.addView(f, new LinearLayout.LayoutParams(dp(60), dp(60)));

        LinearLayout t = vertical();
        t.setPadding(dp(10), 0, dp(10), 0);
        barTitle = text("", 16, INK, true);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(TextUtils.TruncateAt.END);
        barStatus = text("", 13, MUTED, false);
        barStatus.setMaxLines(3);
        barStatus.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(barTitle);
        t.addView(barStatus);
        t.setOnClickListener(v -> barTap());
        r.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));

        autoBox = check("Auto", prefs.getBoolean("auto", true),
                (b, on) -> prefs.edit().putBoolean("auto", on).apply());
        autoBox.setTextSize(13);
        autoBox.setTextColor(MUTED);
        autoBox.setSwitchPadding(dp(8));
        autoBox.setContentDescription("Escuchar solo al soltar cada control");
        r.addView(autoBox, new LinearLayout.LayoutParams(WRAP, WRAP));
        box.addView(r);
        return box;
    }

    void stopAll() {
        if (tab == T_LIVE && live != null) stopLive();
        if (tab == T_MOUTH) { mouth.releaseAll(); paintPads(); }
        player.stop();
        preview.stop();
        stopPlayhead();
    }

    /** Escucha al momento lo que estás configurando en la pantalla actual. */
    void previewCurrent(boolean explicit) {
        switch (tab) {
            case T_FX:
                if (fxIn == null) {
                    if (explicit) toast("Primero graba o importa un audio en «Tu voz»");
                    else setStatus(T_FX, "Graba o importa un audio para oír los cambios.");
                    return;
                }
                renderFx(() -> player.play(fxOut, null));
                break;
            case T_TALK: speakSyl(T_TALK); break;
            case T_BANK: speakSyl(T_BANK); break;
            case T_BOOK: speakBook(); break;
            case T_SING: sing(); break;
            case T_LIVE: toggleLive(); break;
            default: break;
        }
    }

    void onSliderReleased() {
        if (!suppress && tab != T_LIVE && tab != T_MOUTH && autoBox.isChecked()) previewCurrent(false);
    }

    // ================================================================== pestaña Efectos

    View buildFx() {
        LinearLayout p = page();

        LinearLayout c1 = card(p, "Tu voz");
        c1.addView(hint("Graba una frase o importa un audio."));
        fxInWave = wave(MUTED);
        fxInWave.setEmptyText("Aún no hay audio");
        c1.addView(fxInWave, waveLp());
        statusOf[T_FX] = text("", 13, MUTED, false);
        fxRecBtn = button("● Grabar", ACCENT, ON_ACCENT, v -> toggleRecord(1));
        c1.addView(row(fxRecBtn, button("⊞ Importar", FIELD, INK, v -> pick(REQ_FX_FILE))));
        fxAudioRow = row(button("▶ Original", FIELD, INK, v -> { if (fxIn != null) player.play(fxIn, null); }),
                discardButton("el audio", () -> fxIn != null, () -> {
            fxAudioRow.setVisibility(View.GONE);
            fxIn = null;
            fxOut = null;
            fxOutParams = null;
            fxInWave.setData(null);
            fxOutWave.setData(null);
            setStatus(T_FX, "");
        }));
        fxAudioRow.setVisibility(View.GONE);
        c1.addView(fxAudioRow);

        LinearLayout c2 = card(p, "Efectos");
        presetRow = vertical();
        c2.addView(presetRow);
        fxOutWave = wave(ACCENT);
        fxOutWave.setEmptyText("Elige un efecto para oír el resultado");
        c2.addView(fxOutWave, waveLp());
        c2.addView(row(
                button("★ Guardar efecto", FIELD, INK, v -> savePresetDialog()),
                button("⇩ Guardar WAV", FIELD, INK, v -> {
                    if (fxIn == null) toast("Primero graba o importa un audio");
                    else renderFx(() -> saveWav(fxOut, "VozLab_efecto"));
                })));

        LinearLayout c3 = card(p, "Ajustes");
        c3.addView(hint("Con «Auto» activado abajo, oyes cada cambio al soltar el control. Toca un valor para regresarlo al original."));
        LinearLayout gb = null;
        String group = "";
        for (int i = 0; i < Params.DEFS.length; i++) {
            Params.Def d = Params.DEFS[i];
            if (!d.group.equals(group)) { gb = group(c3, d.group, group.isEmpty()); group = d.group; }
            final int k = i;
            fxSliders.add(new Slider(gb, d.label, d.unit, d.min, d.max, d.def, d.decimals, offFor(d.key), v -> {
                params.v[k] = v;
                markCustom();
            }));
        }
        reverseBox = check("Reproducir al revés", false, (b, on) -> {
            params.reverse = on;
            markCustom();
            onSliderReleased();
        });
        c3.addView(reverseBox);
        c3.addView(wide(button("↺ Restablecer todo", FIELD, INK,
                v -> applyPreset("Normal", new Params(), autoBox.isChecked()))));
        return p;
    }

    static DoublePredicate offFor(String key) {
        switch (key) {
            case "monoHz": case "ringHz": case "echoMs": return v -> v < 1;
            case "hp": return v -> v < 20;
            case "lp": return v -> v >= 19000;
            case "bits": return v -> v >= 15.5;
            case "hold": return v -> v < 1.5;
            default: return null;
        }
    }

    Map<String, Params> allEffects() {
        Map<String, Params> m = new LinkedHashMap<>(Params.builtIns());
        JSONObject c = customs("custom");
        for (Iterator<String> it = c.keys(); it.hasNext(); ) {
            String n = it.next();
            m.put("★ " + n, Params.fromJson(c.optString(n)));
        }
        return m;
    }

    void refreshPresets() {
        presetRow.removeAllViews();
        ArrayList<View> tiles = new ArrayList<>();
        for (Map.Entry<String, Params> e : allEffects().entrySet()) {
            String name = e.getKey();
            boolean custom = name.startsWith("★ ");
            tiles.add(tile(name, name.equals(currentPreset), v -> applyPreset(name, e.getValue(), true),
                    custom ? v -> {
                        confirm("¿Borrar el preset «" + name.substring(2) + "»?", () -> {
                            removeCustom("custom", name.substring(2));
                            refreshPresets();
                            refreshTalkFx();
                        });
                        return true;
                    } : null));
        }
        int cols = getResources().getConfiguration().screenWidthDp >= 600 ? 6 : 4;
        for (int a = 0; a < tiles.size(); a += cols) {
            LinearLayout r = new LinearLayout(this);
            for (int b = 0; b < cols; b++) {
                View v = a + b < tiles.size() ? tiles.get(a + b) : new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(82), 1f);
                lp.setMargins(b == 0 ? 0 : dp(3), dp(3), b == cols - 1 ? 0 : dp(3), dp(3));
                r.addView(v, lp);
            }
            presetRow.addView(r);
        }
    }

    void applyPreset(String name, Params pp, boolean play) {
        System.arraycopy(pp.v, 0, params.v, 0, params.v.length);
        params.reverse = pp.reverse;
        applyParamsToSliders();
        currentPreset = name;
        refreshPresets();
        if (play) {
            if (fxIn != null) renderFx(() -> player.play(fxOut, null));
            else setStatus(T_FX, "Elegiste «" + name + "». Graba o importa un audio para oírlo.");
        }
    }

    void applyParamsToSliders() {
        boolean old = suppress;
        suppress = true;
        for (int i = 0; i < fxSliders.size(); i++) fxSliders.get(i).setValue(params.v[i]);
        reverseBox.setChecked(params.reverse);
        suppress = old;
    }

    void markCustom() {
        if (suppress) return;
        if (currentPreset != null) { currentPreset = null; refreshPresets(); }
    }

    void savePresetDialog() {
        askName("Guardar ajustes como efecto", "Por ejemplo: Mi robot", n -> {
            putCustom("custom", n, params.toJson());
            currentPreset = "★ " + n;
            refreshPresets();
            refreshTalkFx();
            toast("Efecto «" + n + "» guardado");
        });
    }

    void renderFx(Runnable then) {
        if (fxIn == null) { toast("Primero graba o importa un audio"); return; }
        if (fxOut != null && params.sameAs(fxOutParams)) { then.run(); return; }
        final Params p = params.copy();
        final float[] in = fxIn;
        final int gen = ++fxGen;
        setStatus(T_FX, "Procesando…");
        worker.execute(() -> {
            if (gen != fxGen) return;
            float[] y = Dsp.process(in, p);
            ui.post(() -> {
                if (gen != fxGen || in != fxIn) return;
                fxOut = y;
                fxOutParams = p;
                fxOutWave.setData(y);
                setStatus(T_FX, "Original " + secs(in) + " · con efecto " + secs(y));
                then.run();
            });
        });
    }

    void setFxInput(float[] x) {
        fxIn = x;
        fxOut = null;
        fxOutParams = null;
        fxInWave.setData(x);
        fxAudioRow.setVisibility(View.VISIBLE);
        fxOutWave.setData(null);
        setStatus(T_FX, "Audio listo: " + secs(x) + ". Toca un efecto.");
    }

    // ================================================================== pestaña Texto a voz (como la original)

    View buildTalk() {
        LinearLayout p = page();

        LinearLayout c1 = card(p, "Escribe lo que va a decir");
        loqText = field(prefs.getString("text", "Hola, soy tu nueva voz. ¿Me escuchas bien?"), true);
        loqText.addTextChangedListener(watcher(() -> { ui.removeCallbacks(sylUpdater); ui.postDelayed(sylUpdater, 350); }));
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
        c1.addView(row(button("● Grabar las que faltan", FIELD, INK, v -> recordMissing())));

        LinearLayout c2 = card(p, "Resultado");
        loqWave = wave(ACCENT);
        loqWave.setEmptyText("Toca «Hablar» abajo");
        c2.addView(loqWave, waveLp());
        statusOf[T_TALK] = text("", 13, MUTED, false);
        c2.addView(row(button("⇩ Guardar WAV", FIELD, INK, v -> {
            if (loqOut == null) toast("Primero toca «Hablar»"); else saveWav(loqOut, "VozLab_texto");
        }), button("➜ Usar en Efectos", FIELD, INK, v -> {
            if (loqOut == null) { toast("Primero toca «Hablar»"); return; }
            setFxInput(loqOut);
            showTab(T_FX);
        })));
        c2.addView(row(discardButton("la voz", () -> loqOut != null, () -> {
            loqOut = null;
            loqWave.setData(null);
            setStatus(T_TALK, "Voz descartada.");
        })));

        LinearLayout c3 = card(p, "Voz y entonación");
        tPitch = new Slider(c3, "Tono base", "semitonos", -12, 12, 0, 1, null, v -> ls.pitch = v);
        tSpeed = new Slider(c3, "Velocidad", "×", 0.5, 2, 1, 2, null, v -> ls.speed = v);
        tExpr = new Slider(c3, "Expresividad (sube y baja el tono)", "", 0, 2, 1, 2, null, v -> ls.expr = v);
        tNatural = new Slider(c3, "Naturalidad (variación)", "", 0, 1, 0.3, 2, null, v -> ls.natural = v);
        tGap = new Slider(c3, "Pausa entre palabras", "ms", 0, 300, 40, 0, null, v -> ls.wordGapMs = v);
        tXfade = new Slider(c3, "Fundido entre sílabas", "ms", 0, 60, 20, 0, null, v -> ls.xfadeMs = v);
        tMono = new Slider(c3, "Tono fijo robótico", "Hz", 0, 300, 0, 0, v -> v < 1, v -> ls.monoHz = v);
        fallbackBox = check("Rellenar con voz sintética las sílabas que falten", true, (b, on) -> ls.synthFallback = on);
        c3.addView(fallbackBox);
        loqFx = check("Aplicar también el efecto elegido en «Efectos»", false, (b, on) -> onSliderReleased());
        c3.addView(loqFx);
        c3.addView(wide(button("↺ Restablecer voz", FIELD, INK, v -> {
            boolean old = suppress;
            suppress = true;
            for (Slider s : new Slider[]{tPitch, tSpeed, tExpr, tNatural, tGap, tXfade, tMono}) s.reset();
            fallbackBox.setChecked(true);
            loqFx.setChecked(false);
            suppress = old;
            onSliderReleased();
        })));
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
        if (t.length() > 3000) t = t.substring(0, 3000);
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
        setStatus(T_BANK, "Faltan " + m.size() + " sílabas. Empieza por estas " + n
                + ": toca «Grabar tanda» y dilas en orden, con una pausa entre cada una.");
        showTab(T_BANK);
    }

    /** Texto a voz con tus sílabas (estilo Loquendo). */
    void speakSyl(int statusTab) {
        String text = loqText.getText().toString().trim();
        if (text.isEmpty()) { toast("Escribe algo en «Texto a voz»"); return; }
        if (text.length() > 8000) text = text.substring(0, 8000);
        final String t = text;
        final Params fx = loqFx.isChecked() ? params.copy() : null;
        final Loquendo.Settings s = new Loquendo.Settings();
        s.pitch = ls.pitch; s.speed = ls.speed; s.expr = ls.expr; s.natural = ls.natural;
        s.wordGapMs = ls.wordGapMs; s.xfadeMs = ls.xfadeMs; s.monoHz = ls.monoHz; s.synthFallback = ls.synthFallback;
        final int gen = ++talkGen;
        player.stop();
        setStatus(statusTab, "Generando voz…");
        worker.execute(() -> {
            if (gen != talkGen) return;
            try {
                float[] y = Loquendo.render(Loquendo.analyze(t), bank, s, rnd, (d, tot) -> {
                    if (gen == talkGen) ui.post(() -> setStatus(statusTab, "Generando voz… " + (d * 100 / tot) + " %"));
                });
                if (gen != talkGen) return;
                if (fx != null && y.length > 0) y = Dsp.process(y, fx);
                final float[] out = y;
                ui.post(() -> {
                    if (gen != talkGen) return;
                    if (out.length == 0) {
                        setStatus(statusTab, "No hay sílabas grabadas para este texto. Graba algunas o activa la voz sintética.");
                        return;
                    }
                    loqOut = out;
                    loqWave.setData(out);
                    setStatus(statusTab, "Listo: " + secs(out));
                    player.play(out, null);
                });
            } catch (Exception e) {
                ui.post(() -> setStatus(statusTab, "Error: " + e.getMessage()));
            }
        });
    }

    // ================================================================== pestaña Más (herramientas aparte)

    View buildMore() {
        LinearLayout p = page();
        TextView h = text("Herramientas", 24, INK, true);
        h.setPadding(dp(4), dp(4), dp(4), dp(14));
        p.addView(h);
        p.addView(toolButton(R.drawable.ic_headphones, "Voces de audiolibro",
                "Lee textos y libros con voces naturales: narrador, niño, villano o la tuya.", T_BOOK));
        p.addView(toolButton(R.drawable.ic_piano, "Cantar",
                "Dibuja una melodía en el piano roll y cántala con tus sílabas, vocoder o talkbox.", T_SING));
        p.addView(toolButton(R.drawable.ic_mic, "Voz en vivo",
                "Habla y escúchate con efectos al momento.", T_LIVE));
        p.addView(toolButton(R.drawable.ic_speech, "Talkbox en la boca",
                "Pon la bocina en tu boca y dale forma al sonido con los labios.", T_MOUTH));
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        TextView vt = text("VozLab " + ver, 13, MUTED, false);
        vt.setGravity(Gravity.CENTER);
        vt.setPadding(0, dp(14), 0, 0);
        p.addView(vt);
        return p;
    }

    View toolButton(int ic, String title, String desc, int target) {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(16), dp(18), dp(12), dp(18));
        c.setBackground(ripple(CARD, dp(20)));
        ImageView im = icon(ic, ACCENT);
        im.setPadding(dp(13), dp(13), dp(13), dp(13));
        im.setBackground(rounded(SOFT, dp(16)));
        c.addView(im, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout t = vertical();
        t.setPadding(dp(16), 0, dp(8), 0);
        t.addView(text(title, 17, INK, true));
        TextView d = text(desc, 14, MUTED, false);
        d.setLineSpacing(dp(1), 1f);
        d.setPadding(0, dp(3), 0, 0);
        t.addView(d);
        c.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
        c.addView(icon(R.drawable.ic_chevron_right, MUTED), new LinearLayout.LayoutParams(dp(22), dp(22)));
        c.setOnClickListener(v -> showTab(target));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(0, 0, 0, dp(12));
        c.setLayoutParams(lp);
        return c;
    }

    // ================================================================== herramienta: Voces de audiolibro

    View buildBook() {
        LinearLayout p = page();
        p.addView(steps("Escribe un texto o abre un archivo .txt.",
                "Toca una voz lista para oírla al instante, o elige una voz del teléfono.",
                "Toca «Leer en voz alta» abajo. Puedes guardar el audio."));

        LinearLayout c0 = card(p, "Voces listas");
        c0.addView(hint("Las que guardes llevan ★ (mantén pulsada para borrarla)."));
        voiceRow = scrollRow(c0);
        c0.addView(row(button("★ Guardar esta voz", FIELD, INK, v -> saveVoiceDialog())));

        LinearLayout c1 = card(p, "Texto");
        bookText = field(prefs.getString("bookText", "Había una vez, en un pueblo junto al mar, una niña que coleccionaba "
                + "voces. Cada noche, antes de dormir, escuchaba el viento contar historias."), true);
        bookText.addTextChangedListener(watcher(() -> prefs.edit().putString("bookText", bookText.getText().toString()).apply()));
        c1.addView(bookText);
        c1.addView(row(
                button("▤ Abrir .txt", FIELD, INK, v -> pick(REQ_TXT)),
                button("⌫ Borrar", FIELD, INK, v -> bookText.setText(""))));

        LinearLayout c2 = card(p, "Voz del teléfono");
        voiceSpin = new Spinner(this);
        voiceSpin.setBackground(rounded(FIELD, dp(12)));
        voiceSpin.setPadding(dp(8), dp(10), dp(8), dp(10));
        voiceSpin.setPadding(dp(8), dp(12), dp(44), dp(12));
        FrameLayout vf = new FrameLayout(this);
        vf.addView(voiceSpin, new FrameLayout.LayoutParams(MATCH, WRAP));
        FrameLayout.LayoutParams vl = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL | Gravity.END);
        vl.setMargins(0, 0, dp(14), 0);
        vf.addView(icon(R.drawable.ic_chevron_down, MUTED), vl);
        c2.addView(vf, new LinearLayout.LayoutParams(MATCH, WRAP));
        sysInfo = text("", 13, MUTED, false);
        sysInfo.setPadding(0, dp(8), 0, 0);
        c2.addView(sysInfo);
        c2.addView(row(button("⚙ Instalar más voces", FIELD, INK, v -> openTtsSettings())));
        LinearLayout adv = expander(c2, "Ajustes de la voz");
        bPitch = new Slider(adv, "Tono", "semitonos", -12, 12, 0, 1, null, v -> bookPitch = v);
        bSpeed = new Slider(adv, "Velocidad", "×", 0.5, 2, 1, 2, null, v -> bookSpeed = v);
        adv.addView(wide(button("↺ Restablecer voz y efecto", FIELD, INK, v -> resetBook())));

        LinearLayout cf = card(p, "Efecto de la voz");
        cf.addView(hint("Toca un efecto para oírlo con esta voz. Ábrelo abajo para ajustarlo igual que en «Efectos»."));
        talkFxRow = scrollRow(cf);
        LinearLayout fa = expander(cf, "Ajustar el efecto");
        fa.addView(hint("Con «Auto» activado, oyes cada cambio en cuanto sueltas el control (la voz no se vuelve a "
                + "generar, solo se le aplica el efecto)."));
        LinearLayout gb = null;
        String group = "";
        for (int i = 0; i < Params.DEFS.length; i++) {
            Params.Def d = Params.DEFS[i];
            if (!d.group.equals(group)) { gb = group(fa, d.group, group.isEmpty()); group = d.group; }
            final int k = i;
            bookFxSliders.add(new Slider(gb, d.label, d.unit, d.min, d.max, d.def, d.decimals, offFor(d.key), v -> {
                talkFx.v[k] = v;
                markBookCustom();
            }));
        }
        bookReverse = check("Reproducir al revés", false, (b, on) -> {
            talkFx.reverse = on;
            markBookCustom();
            onSliderReleased();
        });
        fa.addView(bookReverse);
        fa.addView(row(
                button("★ Guardar como efecto", FIELD, INK, v -> askName("Guardar este efecto", "Por ejemplo: Narrador en cueva", n -> {
                    putCustom("custom", n, talkFx.toJson());
                    talkFxName = "★ " + n;
                    refreshPresets();
                    refreshTalkFx();
                    toast("Efecto «" + n + "» guardado (también aparece en «Efectos»)");
                })),
                button("↺ Sin efecto", FIELD, INK, v -> setTalkFx("Normal", new Params(), autoBox.isChecked()))));

        LinearLayout c3 = card(p, "Resultado");
        bookWave = wave(ACCENT);
        bookWave.setEmptyText("Toca «Leer en voz alta» abajo");
        c3.addView(bookWave, waveLp());
        statusOf[T_BOOK] = text("", 13, MUTED, false);
        c3.addView(row(
                button("⇩ Guardar WAV", FIELD, INK, v -> {
                    if (bookOut == null) toast("Primero toca «Leer en voz alta»"); else saveWav(bookOut, "VozLab_audiolibro");
                }),
                button("➜ Usar en Efectos", FIELD, INK, v -> {
                    if (bookOut == null) { toast("Primero toca «Leer en voz alta»"); return; }
                    setFxInput(bookOut);
                    showTab(T_FX);
                })));
        c3.addView(discardRow("la voz", () -> bookOut != null, () -> {
            bookOut = null;
            bookWave.setData(null);
            setStatus(T_BOOK, "Voz descartada.");
        }));
        return p;
    }

    void onSysReady(boolean ok) {
        if (!ok) {
            sysInfo.setText("No hay un motor de voz disponible. Instala «Servicios de voz de Google» desde Play Store.");
            return;
        }
        sysVoices.clear();
        sysVoices.addAll(sys.voices());
        ArrayList<String> labels = new ArrayList<>();
        labels.add("Voz predeterminada del teléfono (español)");
        int sel = 0, n = 0;
        String lastLoc = "";
        for (android.speech.tts.Voice v : sysVoices) {
            String loc = v.getLocale().toString();
            n = loc.equals(lastLoc) ? n + 1 : 1;
            lastLoc = loc;
            labels.add(SystemTts.describe(v, n));
            if (v.getName().equals(sysVoice)) sel = labels.size() - 1;
        }
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinInit = true;
        voiceSpin.setAdapter(ad);
        voiceSpin.setSelection(sel);
        voiceSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                if (spinInit) { spinInit = false; return; }
                sysVoice = pos == 0 ? null : sysVoices.get(pos - 1).getName();
                prefs.edit().putString("sysVoice", sysVoice).apply();
                if (autoBox.isChecked() && tab == T_BOOK) speakBook();
            }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        int es = 0;
        for (android.speech.tts.Voice v : sysVoices) if ("es".equals(v.getLocale().getLanguage())) es++;
        sysInfo.setText(sysVoices.size() + " voces instaladas, " + es + " en español. Las de «alta calidad» suenan "
                + "como narradores.");
    }

    void openTtsSettings() {
        try {
            startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
        } catch (Exception e) {
            try {
                startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
            } catch (Exception e2) {
                toast("Busca «Servicios de voz de Google» en Play Store");
            }
        }
    }

    Map<String, Voices.Voice> allVoices() {
        Map<String, Voices.Voice> m = new LinkedHashMap<>();
        for (Map.Entry<String, Voices.Voice> e : Voices.builtIns().entrySet())
            if (e.getValue().engine == Voices.SYSTEM) m.put(e.getKey(), e.getValue());
        JSONObject c = customs("voices");
        for (Iterator<String> it = c.keys(); it.hasNext(); ) {
            String n = it.next();
            m.put("★ " + n, Voices.Voice.fromJson(c.optString(n)));
        }
        return m;
    }

    void refreshVoices() {
        voiceRow.removeAllViews();
        for (Map.Entry<String, Voices.Voice> e : allVoices().entrySet()) {
            String name = e.getKey();
            boolean custom = name.startsWith("★ ");
            voiceRow.addView(tile(name, name.equals(currentVoice), v -> {
                applyVoice(name, e.getValue());
                speakBook();
            }, custom ? v -> {
                confirm("¿Borrar la voz «" + name.substring(2) + "»?", () -> {
                    removeCustom("voices", name.substring(2));
                    refreshVoices();
                });
                return true;
            } : null));
        }
    }

    void applyVoice(String name, Voices.Voice v) {
        boolean old = suppress;
        suppress = true;
        bPitch.set(v.pitch);
        bSpeed.set(v.speed);
        if (v.fxJson != null) {
            talkFx = Params.fromJson(v.fxJson);
            talkFxName = null;
        } else {
            String fn = v.fxName == null ? "Normal" : v.fxName;
            Params p = allEffects().get(fn);
            talkFx = p == null ? new Params() : p.copy();
            talkFxName = p == null ? "Normal" : fn;
        }
        if (v.sysVoice != null) {
            for (int i = 0; i < sysVoices.size(); i++) {
                if (sysVoices.get(i).getName().equals(v.sysVoice)) {
                    sysVoice = v.sysVoice;
                    if (voiceSpin.getSelectedItemPosition() != i + 1) {
                        spinInit = true;
                        voiceSpin.setSelection(i + 1);
                    }
                    break;
                }
            }
        }
        currentVoice = name;
        suppress = old;
        applyTalkFxToSliders();
        refreshVoices();
        refreshTalkFx();
    }

    void refreshTalkFx() {
        talkFxRow.removeAllViews();
        for (Map.Entry<String, Params> e : allEffects().entrySet()) {
            String name = e.getKey();
            talkFxRow.addView(tile(name, name.equals(talkFxName), v -> setTalkFx(name, e.getValue(), autoBox.isChecked()), null));
        }
    }

    void setTalkFx(String name, Params p, boolean play) {
        talkFx = p.copy();
        talkFxName = name;
        currentVoice = null;
        applyTalkFxToSliders();
        refreshVoices();
        refreshTalkFx();
        if (play) speakBook();
    }

    void applyTalkFxToSliders() {
        boolean old = suppress;
        suppress = true;
        for (int i = 0; i < bookFxSliders.size(); i++) bookFxSliders.get(i).setValue(talkFx.v[i]);
        bookReverse.setChecked(talkFx.reverse);
        suppress = old;
    }

    /** Al mover un control, el efecto deja de ser uno de la lista. */
    void markBookCustom() {
        if (suppress) return;
        if (talkFxName != null || currentVoice != null) {
            talkFxName = null;
            currentVoice = null;
            refreshTalkFx();
            refreshVoices();
        }
    }

    void resetBook() {
        boolean old = suppress;
        suppress = true;
        bPitch.reset();
        bSpeed.reset();
        suppress = old;
        setTalkFx("Normal", new Params(), autoBox.isChecked());
    }

    void saveVoiceDialog() {
        askName("Guardar esta voz", "Por ejemplo: Mi narrador", n -> {
            Voices.Voice v = new Voices.Voice();
            v.engine = Voices.SYSTEM;
            v.pitch = bookPitch;
            v.speed = bookSpeed;
            v.fxName = null;
            v.fxJson = talkFx.toJson();
            v.sysVoice = sysVoice;
            putCustom("voices", n, v.toJson());
            currentVoice = "★ " + n;
            refreshVoices();
            toast("Voz «" + n + "» guardada");
        });
    }

    void speakBook() {
        String text = bookText.getText().toString().trim();
        if (text.isEmpty()) { toast("Escribe algo en «Texto»"); return; }
        final boolean cut = text.length() > 8000;
        if (cut) text = text.substring(0, 8000);
        final String t = text;
        final Params fx = talkFx.copy();
        final float pitch = (float) Math.pow(2, bookPitch / 12), rate = (float) bookSpeed;
        final String voice = sysVoice;
        final String key = t + "\u0000" + voice + "\u0000" + pitch + "\u0000" + rate;
        final float[] cached = key.equals(bookRawKey) ? bookRaw : null;
        final int gen = ++bookGen;
        player.stop();
        setStatus(T_BOOK, cached != null ? "Aplicando efecto…" : "Generando voz…");
        worker.execute(() -> {
            if (gen != bookGen) return;
            try {
                float[] y = cached;
                if (y == null) {
                    if (sys == null || !sys.isReady()) throw new IOException("El motor de voz del teléfono no está listo. "
                            + "Instala «Servicios de voz de Google» desde Play Store.");
                    y = sys.synth(t, voice, pitch, rate, 300);
                    final float[] raw = y;
                    ui.post(() -> { bookRaw = raw; bookRawKey = key; });
                }
                if (gen != bookGen) return;
                if (y.length > 0 && !fx.sameAs(new Params())) y = Dsp.process(y, fx);
                final float[] out = y;
                ui.post(() -> {
                    if (gen != bookGen) return;
                    bookOut = out;
                    bookWave.setData(out);
                    setStatus(T_BOOK, "Listo: " + secs(out) + (cut ? " (se leyeron las primeras 8000 letras)" : ""));
                    player.play(out, null);
                });
            } catch (Exception e) {
                ui.post(() -> setStatus(T_BOOK, "Error: " + e.getMessage()));
            }
        });
    }

    // ================================================================== pestaña Cantar

    View buildSing() {
        LinearLayout p = page();
        p.addView(steps("Elige el modo: Vocaloid canta una letra; Vocoder y Talkbox convierten una voz en instrumento.",
                "Toca «Ejemplo» para empezar, o pon notas tocando la cuadrícula (otra vez para quitarlas).",
                "Toca «Cantar» abajo."));

        LinearLayout c0 = card(p, "Modo");
        modeRow = scrollRow(c0);
        singHint = hint("");
        c0.addView(singHint);

        LinearLayout c1 = card(p, "Piano roll");
        LinearLayout area = new LinearLayout(this);
        area.setBackground(rounded(FIELD, dp(14)));
        area.setClipToOutline(true);
        roll = new PianoRollView(this, song, new PianoRollView.Listener() {
            @Override public void onChanged() { computeLyrics(); }
            @Override public void onNoteAdded(Song.Note n) { preview.play(Singer.tone(n.pitch), null); }
            @Override public void onEditNote(Song.Note n) { editNote(n); }
        });
        keys = new PianoRollView.Keys(this, roll, pitch -> preview.play(Singer.tone(pitch), null));
        rollScroll = new HorizontalScrollView(this);
        rollScroll.addView(roll);
        area.addView(keys);
        area.addView(rollScroll, new LinearLayout.LayoutParams(0, WRAP, 1f));
        c1.addView(area, new LinearLayout.LayoutParams(MATCH, WRAP));
        c1.addView(row(
                button("♪ Ejemplo", FIELD, INK, v -> loadExample()),
                button("⌫ Borrar notas", FIELD, INK, v -> confirm("¿Borrar todas las notas?", () -> {
                    song.notes.clear();
                    roll.refresh();
                    computeLyrics();
                }))));
        LinearLayout more = expander(c1, "Más opciones del piano roll");
        more.addView(hint("Mantén pulsada una nota para cambiar su sílaba. Toca las teclas de la izquierda para oírlas."));
        more.addView(subhead("Duración de cada nota nueva"));
        lenRow = scrollRow(more);
        more.addView(row(
                button("▼ Octava", FIELD, INK, v -> shiftOctave(-12)),
                button("▲ Octava", FIELD, INK, v -> shiftOctave(12))));
        more.addView(row(
                button("+ Compás", FIELD, INK, v -> setBars(song.bars + 1)),
                button("− Compás", FIELD, INK, v -> setBars(song.bars - 1))));

        vocaloidPanel = card(p, "Letra");
        vocaloidPanel.addView(hint("Cada sílaba va a una nota, en orden. Usa tu banco de sílabas; las que falten se cantan "
                + "con voz sintética."));
        lyricsText = field(prefs.getString("lyrics", "do re mi fa sol fa mi re do"), true);
        lyricsText.setMinLines(2);
        lyricsText.addTextChangedListener(watcher(() -> { ui.removeCallbacks(lyricUpdater); ui.postDelayed(lyricUpdater, 300); }));
        vocaloidPanel.addView(lyricsText);
        LinearLayout va = expander(vocaloidPanel, "Ajustes de la voz que canta");
        singSliders.add(new Slider(va, "Vibrato", "semitonos", 0, 1, 0.35, 2, v -> v < 0.01, v -> ss.vibrato = v));
        singSliders.add(new Slider(va, "Portamento (deslizar entre notas)", "ms", 0, 200, 60, 0, v -> v < 1, v -> ss.portaMs = v));
        singSliders.add(new Slider(va, "Timbre (formantes)", "×", 0.7, 1.4, 1, 2, null, v -> ss.formant = v));

        vocoderPanel = card(p, "Vocoder");
        vocTitle = (TextView) vocoderPanel.getChildAt(0);
        vocoderPanel.addView(subhead("¿Qué voz usar?"));
        srcRow = scrollRow(vocoderPanel);
        vocoderPanel.addView(hint("Graba tu voz en «Efectos» o genera una en «Texto a voz» o «Voces de audiolibro». "
                + "Pon acordes en el piano roll para el sonido clásico."));
        LinearLayout vo = expander(vocoderPanel, "Ajustes del sintetizador");
        vo.addView(subhead("Sonido"));
        waveRow = scrollRow(vo);
        bandsSlider = new Slider(vo, "Bandas (más = más claro)", "", 8, 32, 20, 0, null, v -> ss.bands = (int) Math.round(v)) {
            @Override void updateLabel() { val.setText(String.valueOf(Math.round(value))); }
        };
        singSliders.add(bandsSlider);
        orderSlider = new Slider(vo, "Detalle de la boca (talkbox)", "", 8, 48, 28, 0, null, v -> ss.order = (int) Math.round(v)) {
            @Override void updateLabel() { val.setText(String.valueOf(Math.round(value))); }
        };
        singSliders.add(orderSlider);
        singSliders.add(new Slider(vo, "Ruido para las consonantes", "", 0, 1, 0.25, 2, null, v -> ss.noise = v));
        singSliders.add(new Slider(vo, "Mezclar voz original", "", 0, 0.6, 0, 2, null, v -> ss.dry = v));

        LinearLayout c3 = card(p, "Resultado");
        singWave = wave(ACCENT);
        singWave.setEmptyText("Toca «Cantar» abajo");
        c3.addView(singWave, waveLp());
        statusOf[T_SING] = text("", 13, MUTED, false);
        c3.addView(row(
                button("⇩ Guardar WAV", FIELD, INK, v -> {
                    if (singOut == null) toast("Primero toca «Cantar»"); else saveWav(singOut, "VozLab_canto");
                }),
                button("➜ Usar en Efectos", FIELD, INK, v -> {
                    if (singOut == null) { toast("Primero toca «Cantar»"); return; }
                    setFxInput(singOut);
                    showTab(T_FX);
                })));
        c3.addView(discardRow("el canto", () -> singOut != null, () -> {
            singOut = null;
            singWave.setData(null);
            setStatus(T_SING, "Canto descartado.");
        }));
        LinearLayout ca = expander(c3, "Ajustes de la canción");
        singSliders.add(new Slider(ca, "Tempo", "BPM", 60, 200, 110, 0, null, v -> ss.bpm = (int) Math.round(v)));
        singSliders.add(new Slider(ca, "Transponer", "semitonos", -12, 12, 0, 0, null, v -> ss.transpose = v));
        singFx = check("Aplicar también el efecto elegido en «Efectos»", false, (b, on) -> onSliderReleased());
        ca.addView(singFx);
        ca.addView(wide(button("↺ Restablecer ajustes de canto", FIELD, INK, v -> {
            boolean old = suppress;
            suppress = true;
            for (Slider s : singSliders) s.reset();
            suppress = old;
            onSliderReleased();
        })));

        singMode = prefs.getInt("singMode", 0);
        updateSingUi();
        return p;
    }

    void updateSingUi() {
        choice(modeRow, new String[]{"Vocaloid", "Vocoder", "Talkbox"}, singMode, i -> {
            singMode = i;
            prefs.edit().putInt("singMode", i).apply();
            updateSingUi();
        });
        choice(lenRow, new String[]{"1/16", "1/8", "1/4", "1/2", "Compás"}, lenIdx, i -> { lenIdx = i; roll.noteLen = LENS[i]; });
        choice(srcRow, new String[]{"Audio de «Efectos»", "Texto a voz", "Voces de audiolibro"}, vocSource, i -> {
            vocSource = i;
            onSliderReleased();
        });
        choice(waveRow, new String[]{"Sierra", "Cuadrada", "Coro"}, ss.wave, i -> { ss.wave = i; onSliderReleased(); });
        roll.noteLen = LENS[lenIdx];
        roll.mono = singMode == 0;
        vocaloidPanel.setVisibility(singMode == 0 ? View.VISIBLE : View.GONE);
        vocoderPanel.setVisibility(singMode >= 1 ? View.VISIBLE : View.GONE);
        bandsSlider.visible(singMode == 1);
        orderSlider.visible(singMode == 2);
        vocTitle.setText(singMode == 2 ? "Talkbox" : "Vocoder");
        singHint.setText(singMode == 0
                ? "Escribe la letra, dibuja la melodía y la app la canta con tus sílabas (una nota a la vez)."
                : singMode == 1
                ? "Convierte una voz grabada o generada en un sintetizador "
                + "que canta las notas. Puedes poner acordes."
                : "Como el tubo que usaban Roger Troutman o Daft Punk: la forma de tu boca, sacada de la voz, moldea "
                + "un sintetizador que toca las notas. Suena a guitarra o sinte que habla.");
        computeLyrics();
    }

    void loadExample() {
        Song ex = singMode == 0 ? Song.exampleMelody() : Song.exampleChords();
        song.notes.clear();
        song.notes.addAll(ex.notes);
        song.bars = ex.bars;
        if (singMode == 0) lyricsText.setText("do re mi fa sol fa mi re do");
        roll.low = 48;
        roll.refresh();
        keys.invalidate();
        computeLyrics();
    }

    void shiftOctave(int d) {
        roll.low = Math.max(24, Math.min(84, roll.low + d));
        roll.invalidate();
        keys.invalidate();
    }

    void setBars(int b) {
        if (b < 1 || b > 64) return;
        song.bars = b;
        for (Iterator<Song.Note> it = song.notes.iterator(); it.hasNext(); ) {
            Song.Note n = it.next();
            if (n.start >= song.steps()) it.remove();
            else if (n.end() > song.steps()) n.len = song.steps() - n.start;
        }
        roll.refresh();
        computeLyrics();
    }

    List<String> lyricSyllables() {
        ArrayList<String> l = new ArrayList<>();
        for (Loquendo.Item it : Loquendo.analyze(lyricsText.getText().toString())) if (!it.pause) l.add(it.text);
        return l;
    }

    /** Asigna la letra a las notas (en orden) y guarda la canción. */
    void computeLyrics() {
        if (roll == null || lyricsText == null) return;
        List<String> syl = lyricSyllables();
        List<Song.Note> ns = song.sorted();
        int k = 0;
        for (Song.Note n : ns) {
            if (singMode >= 1) n.shown = PianoRollView.name(n.pitch);
            else if (!n.lyric.isEmpty()) n.shown = n.lyric;
            else n.shown = k < syl.size() ? syl.get(k) : "a";
            if (n.lyric.isEmpty()) k++;
        }
        roll.invalidate();
        prefs.edit().putString("song", song.toJson()).putString("lyrics", lyricsText.getText().toString()).apply();
    }

    void editNote(Song.Note n) {
        EditText e = field(n.lyric, false);
        e.setHint("Sílaba (vacía = sigue la letra)");
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(e);
        new AlertDialog.Builder(this, R.style.VozDialog)
                .setTitle("Nota " + PianoRollView.name(n.pitch))
                .setView(wrap)
                .setPositiveButton("Guardar", (d, w) -> {
                    n.lyric = VoiceBank.clean(e.getText().toString());
                    computeLyrics();
                })
                .setNeutralButton("Borrar nota", (d, w) -> {
                    song.notes.remove(n);
                    roll.refresh();
                    computeLyrics();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void sing() {
        if (song.notes.isEmpty() && singMode == 0) { toast("Pon algunas notas en el piano roll o toca «Ejemplo»"); return; }
        computeLyrics();
        final ArrayList<String> lyr = new ArrayList<>();
        for (Song.Note n : song.sorted()) lyr.add(n.shown);
        final Song copy = Song.fromJson(song.toJson());
        final Singer.Settings s = new Singer.Settings();
        s.bpm = ss.bpm; s.bands = ss.bands; s.wave = ss.wave; s.transpose = ss.transpose; s.vibrato = ss.vibrato;
        s.portaMs = ss.portaMs; s.formant = ss.formant; s.noise = ss.noise; s.dry = ss.dry; s.order = ss.order;
        final Params fx = singFx.isChecked() ? params.copy() : null;
        final int mode = singMode;
        final float[] mod = vocSource == 0 ? fxIn : vocSource == 1 ? loqOut : bookOut;
        if (mode >= 1 && mod == null) {
            setStatus(T_SING, vocSource == 0 ? "Primero graba o importa una voz en la pestaña Efectos."
                    : vocSource == 1 ? "Primero genera una voz en la pestaña Texto a voz."
                    : "Primero genera una voz en Más › Voces de audiolibro.");
            return;
        }
        final int gen = ++singGen;
        stopAll();
        setStatus(T_SING, mode == 0 ? "Cantando…" : mode == 1 ? "Aplicando vocoder…" : "Aplicando talkbox…");
        worker.execute(() -> {
            if (gen != singGen) return;
            try {
                float[] y = mode == 0 ? Singer.sing(copy, lyr, bank, s)
                        : mode == 1 ? Singer.vocode(mod, copy, s) : LiveEngine.talkboxOffline(mod, copy, s, s.order);
                if (gen != singGen) return;
                if (fx != null && y.length > 0) y = Dsp.process(y, fx);
                final float[] out = y;
                ui.post(() -> {
                    if (gen != singGen) return;
                    singOut = out;
                    singWave.setData(out);
                    setStatus(T_SING, "Listo: " + secs(out));
                    playSong(out, s.bpm);
                });
            } catch (Exception e) {
                ui.post(() -> setStatus(T_SING, "Error: " + e.getMessage()));
            }
        });
    }

    void playSong(float[] y, int bpm) {
        final int token = ++playToken;
        player.play(y, () -> ui.post(() -> { if (token == playToken) stopPlayhead(); }));
        playingSong = true;
        songStartMs = SystemClock.uptimeMillis();
        final double step = Singer.stepSec(bpm);
        ui.post(new Runnable() {
            @Override public void run() {
                if (!playingSong || token != playToken) return;
                double t = (SystemClock.uptimeMillis() - songStartMs) / 1000.0;
                float pos = (float) ((t / step) % song.steps());
                roll.playhead = pos;
                roll.invalidate();
                int x = (int) (pos * roll.stepW);
                int w = rollScroll.getWidth();
                if (x < rollScroll.getScrollX() || x > rollScroll.getScrollX() + w - dp(30)) rollScroll.scrollTo(Math.max(0, x - w / 4), 0);
                ui.postDelayed(this, 40);
            }
        });
    }

    void stopPlayhead() {
        playingSong = false;
        if (roll != null) { roll.playhead = -1; roll.invalidate(); }
    }

    // ================================================================== pestaña En vivo

    View buildLive() {
        LinearLayout p = page();
        p.addView(steps("Ponte audífonos (o elige «Bocina» para cosas básicas).",
                "Toca «Iniciar en vivo» y habla.",
                "Toca un efecto: cambia al instante mientras hablas.",
                "Aquí se ocultan los botones de Android; desliza hacia arriba desde el borde para verlos."));
        LinearLayout c0 = card(p, "¿Por dónde se oye?");
        outRow = scrollRow(c0);
        speakerNote = text("Con la bocina solo es para cosas básicas al momento: cambiar el tono, robot, teléfono o radio. "
                + "El eco, la reverberación, el coro, el talkbox y el vocoder se apagan para evitar el pitido. "
                + "Habla cerca del micrófono y con el volumen a la mitad; si se oye un pitido, la app baja el volumen sola.",
                14, AMBER, false);
        speakerNote.setLineSpacing(dp(2), 1f);
        speakerNote.setPadding(dp(12), dp(10), dp(12), dp(10));
        speakerNote.setBackground(rounded(0x22FFC145, dp(12)));
        LinearLayout.LayoutParams snl = new LinearLayout.LayoutParams(MATCH, WRAP);
        snl.setMargins(0, dp(8), 0, 0);
        c0.addView(speakerNote, snl);
        liveBtn = button("● Iniciar en vivo", ACCENT, ON_ACCENT, v -> toggleLive());
        statusOf[T_LIVE] = text("", 14, MUTED, false);
        statusOf[T_LIVE].setPadding(0, dp(10), 0, 0);

        LinearLayout c2 = card(p, "Efecto");
        liveFxRow = scrollRow(c2);
        LinearLayout adv = expander(c2, "Ajustar el efecto");
        adv.addView(hint("Los cambios se oyen al instante."));
        LinearLayout gb = null;
        String group = "";
        for (int i = 0; i < LIVE_KEYS.length; i++) {
            final int k = Params.idx(LIVE_KEYS[i]);
            liveIdx[i] = k;
            Params.Def d = Params.DEFS[k];
            if (!d.group.equals(group)) { gb = group(adv, d.group, group.isEmpty()); group = d.group; }
            liveSliders.add(new Slider(gb, d.label, d.unit, d.min, d.max, d.def, d.decimals, offFor(d.key), v -> {
                liveParams.v[k] = v;
                if (!suppress && liveFxName != null) { liveFxName = null; refreshLiveFx(); }
            }));
        }
        new Slider(adv, "Volumen", "", 0.3, 2, 1, 2, null, v -> { liveVol = v; pushLive(); });
        adv.addView(wide(button("↺ Restablecer efecto en vivo", FIELD, INK, v -> applyLiveFx("Normal", new Params()))));

        liveModeCard = card(p, "Talkbox y vocoder en vivo (con audífonos)");
        liveModeCard.addView(hint("Habla mientras suena un acorde: tu boca le da forma al sintetizador. Cambia de acorde "
                + "mientras hablas para «cantar»."));
        liveModeRow = scrollRow(liveModeCard);
        liveSynthPanel = vertical();
        liveModeCard.addView(liveSynthPanel);
        liveSynthPanel.addView(subhead("Acorde"));
        chordRow = scrollRow(liveSynthPanel);
        LinearLayout sa = expander(liveSynthPanel, "Ajustes del sintetizador");
        sa.addView(subhead("Sonido"));
        liveWaveRow = scrollRow(sa);
        new Slider(sa, "Transponer", "semitonos", -12, 12, 0, 0, null, v -> { liveTranspose = v; pushLive(); });
        new Slider(sa, "Ruido para las consonantes", "", 0, 1, 0.15, 2, null, v -> { liveNoise = v; pushLive(); });
        new Slider(sa, "Detalle de la boca (talkbox)", "", 8, 48, 28, 0, null, v -> { liveOrder = (int) Math.round(v); pushLive(); }) {
            @Override void updateLabel() { val.setText(String.valueOf(Math.round(value))); }
        };
        new Slider(sa, "Bandas (vocoder)", "", 8, 32, 20, 0, null, v -> { liveBands = (int) Math.round(v); pushLive(); }) {
            @Override void updateLabel() { val.setText(String.valueOf(Math.round(value))); }
        };

        LinearLayout c4 = card(p, "Grabar lo que suena");
        liveRecBtn = button("● Grabar", FIELD, INK, v -> toggleLiveRec());
        c4.addView(row(liveRecBtn, discardButton("la grabación", () -> liveOut != null && liveOut.length > 0, () -> {
            liveOut = null;
            liveWaveV.setData(null);
            toast("Grabación descartada");
        })));
        liveWaveV = wave(ACCENT);
        liveWaveV.setEmptyText("Aquí aparece lo que grabes en vivo");
        c4.addView(liveWaveV, waveLp());
        c4.addView(row(
                button("⇩ Guardar WAV", FIELD, INK, v -> {
                    if (liveOut == null || liveOut.length == 0) toast("Primero graba algo en vivo"); else saveWav(liveOut, "VozLab_envivo");
                }),
                button("➜ Usar en Efectos", FIELD, INK, v -> {
                    if (liveOut == null || liveOut.length == 0) { toast("Primero graba algo en vivo"); return; }
                    setFxInput(liveOut);
                    showTab(T_FX);
                })));

        updateLiveUi();
        return p;
    }

    void updateLiveUi() {
        choice(outRow, new String[]{"Audífonos (todo)", "Bocina (básico)"}, liveSpeaker ? 1 : 0, i -> {
            boolean spk = i == 1;
            if (spk == liveSpeaker) return;
            liveSpeaker = spk;
            updateLiveUi();
            if (live != null) { stopLive(); startLive(); } // la salida cambia: hay que reabrir el audio
        });
        speakerNote.setVisibility(liveSpeaker ? View.VISIBLE : View.GONE);
        liveModeCard.setVisibility(liveSpeaker ? View.GONE : View.VISIBLE);
        choice(liveModeRow, new String[]{"Solo efectos", "Talkbox", "Vocoder"}, liveMode, i -> { liveMode = i; pushLive(); updateLiveUi(); });
        String[] ch = new String[LiveEngine.CHORD_NAMES.length + 1];
        System.arraycopy(LiveEngine.CHORD_NAMES, 0, ch, 0, LiveEngine.CHORD_NAMES.length);
        ch[ch.length - 1] = "Canción del piano roll";
        choice(chordRow, ch, chordIdx, i -> { chordIdx = i; pushLive(); });
        choice(liveWaveRow, new String[]{"Sierra", "Cuadrada", "Coro"}, liveWave, i -> { liveWave = i; pushLive(); });
        liveSynthPanel.setVisibility(liveMode == 0 ? View.GONE : View.VISIBLE);
        refreshLiveFx();
    }

    void refreshLiveFx() {
        liveFxRow.removeAllViews();
        for (Map.Entry<String, Params> e : allEffects().entrySet()) {
            String name = e.getKey();
            liveFxRow.addView(tile(name, name.equals(liveFxName), v -> applyLiveFx(name, e.getValue()), null));
        }
    }

    void applyLiveFx(String name, Params pp) {
        boolean old = suppress;
        suppress = true;
        for (int i = 0; i < LIVE_KEYS.length; i++) liveSliders.get(i).set(pp.v[liveIdx[i]]);
        suppress = old;
        liveFxName = name;
        refreshLiveFx();
    }

    void pushLive() {
        LiveEngine e = live;
        if (e == null) return;
        e.params = liveParams;
        e.speaker = liveSpeaker;
        e.mode = liveSpeaker ? LiveEngine.MODE_FX : liveMode;
        e.wave = liveWave;
        e.order = liveOrder;
        e.bands = liveBands;
        e.volume = liveVol;
        e.noise = liveNoise;
        e.transpose = liveTranspose;
        e.bpm = ss.bpm;
        if (chordIdx >= LiveEngine.CHORD_NAMES.length) {
            e.loop = Song.fromJson(song.toJson());
        } else {
            e.loop = null;
            e.chord = LiveEngine.chordMask(chordIdx);
        }
    }

    String liveLabel() { return live != null ? "Detener" : "Iniciar en vivo"; }

    void toggleLive() {
        if (live != null) { stopLive(); return; }
        if (recorder != null) { toast("Primero detén la grabación"); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingTarget = 3;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            return;
        }
        startLive();
    }

    void startLive() {
        stopMouth();
        player.stop();
        preview.stop();
        stopPlayhead();
        LiveEngine e = new LiveEngine();
        live = e;
        pushLive();
        if (!e.start(this, (in, out, howl) -> ui.post(() -> showLiveLevel(in, out, howl)))) {
            live = null;
            toast("No se pudo abrir el micrófono o el altavoz");
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        liveBtn.setText("■ Detener en vivo");
        liveBtn.setBackground(ripple(RED, dp(14)));
        paintBar();
        setStatus(T_LIVE, !liveSpeaker ? "En vivo: habla…"
                : e.hasEchoCanceller() ? "En vivo con bocina (cancelación de eco activa): habla cerca del micrófono…"
                : "En vivo con bocina. Tu teléfono no tiene cancelación de eco: mantén el volumen bajo.");
    }

    void stopLive() {
        LiveEngine e = live;
        if (e == null) return;
        if (e.isRecording()) finishLiveRec(e);
        live = null;
        e.stop();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        liveBtn.setText("● Iniciar en vivo");
        liveBtn.setBackground(ripple(ACCENT, dp(14)));
        paintBar();
        barLevel.setVisibility(View.GONE);
        setStatus(T_LIVE, "");
    }

    void toggleLiveRec() {
        LiveEngine e = live;
        if (e == null) { toast("Primero toca «Iniciar en vivo»"); return; }
        if (e.isRecording()) { finishLiveRec(e); return; }
        e.startRec();
        liveRecBtn.setText("■ Parar grabación");
    }

    void finishLiveRec(LiveEngine e) {
        liveOut = e.stopRec();
        liveWaveV.setData(liveOut);
        liveRecBtn.setText("● Grabar");
        toast("Grabado: " + secs(liveOut));
    }

    long howlUntil;

    void showLiveLevel(float in, float out, boolean howl) {
        if (live == null) return;
        if (howl) howlUntil = SystemClock.uptimeMillis() + 2500;
        if (tab == T_LIVE) { barLevel.setVisibility(View.VISIBLE); barLevel.set(out); }
        String m = SystemClock.uptimeMillis() < howlUntil ? "Se oyó un pitido: bajé el volumen"
                : live.isRecording() ? "Grabando lo que suena" : "Te estás escuchando en vivo";
        setStatus(T_LIVE, m);
    }

    // ================================================================== talkbox en la boca

    static final String[] SCALE_NAMES = {"Do", "Re", "Mi", "Fa", "Sol", "La", "Si", "Do"};
    static final int[] SCALE = {0, 2, 4, 5, 7, 9, 11, 12};
    static final String[] CHORD_PADS = {"Do", "Fa", "Sol", "La m"};
    static final int[][] CHORD_OFFS = {{0, 4, 7}, {5, 9, 12}, {7, 11, 14}, {9, 12, 16}};
    static final String[] KEYS_ES = {"Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"};

    View buildMouth() {
        LinearLayout p = page();
        p.addView(steps("Quita los audífonos y sube el volumen a más de la mitad.",
                "Pega la bocina del teléfono (la de abajo) a tus labios, apuntando hacia dentro de la boca.",
                "Mantén pulsada una nota y mueve la boca como si hablaras, pero sin usar la voz. Empieza con «gua-gua-gua».",
                "Aquí se ocultan los botones de Android; desliza hacia arriba desde el borde para verlos."));
        TextView warn = text("No uses un volumen muy alto: el sonido llega directo a tus oídos.", 14, AMBER, false);
        warn.setPadding(dp(14), dp(10), dp(14), dp(10));
        warn.setBackground(rounded(0x1FFFC145, dp(14)));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(MATCH, WRAP);
        wl.setMargins(0, 0, 0, dp(12));
        p.addView(warn, wl);

        LinearLayout c = card(p, "Toca y mueve la boca");
        c.addView(subhead("Notas (mantén pulsado)"));
        LinearLayout r1 = new LinearLayout(this), r2 = new LinearLayout(this), r3 = new LinearLayout(this);
        for (int i = 0; i < 8; i++) addPad(i < 4 ? r1 : r2, SCALE_NAMES[i], new int[]{SCALE[i]});
        c.addView(r1);
        c.addView(r2);
        c.addView(subhead("Acordes"));
        for (int i = 0; i < 4; i++) addPad(r3, CHORD_PADS[i], CHORD_OFFS[i]);
        c.addView(r3);
        c.addView(check("Mantener: un toque enciende la nota y otro la apaga", false, (b, on) -> {
            mouthLatch = on;
            if (!on) { mouth.releaseAll(); paintPads(); }
        }));
        c.addView(row(button("■ Silencio", FIELD, INK, v -> { mouth.releaseAll(); paintPads(); })));
        LinearLayout adv = expander(c, "Sonido y tonalidad");
        mouthToneRow = scrollRow(adv);
        choice(mouthToneRow, MouthSynth.TONES, mouthTone, i -> { mouthTone = i; mouth.tone = i; });
        mouthKeyLabel = text("", 14, INK, false);
        mouthKeyLabel.setPadding(0, dp(10), 0, 0);
        adv.addView(mouthKeyLabel);
        adv.addView(row(
                button("▼ Octava", FIELD, INK, v -> { mouthOct = Math.max(-2, mouthOct - 1); mouthRetune(); }),
                button("▲ Octava", FIELD, INK, v -> { mouthOct = Math.min(2, mouthOct + 1); mouthRetune(); })));
        adv.addView(row(
                button("− Tono", FIELD, INK, v -> { mouthKey = (mouthKey + 11) % 12; mouthRetune(); }),
                button("+ Tono", FIELD, INK, v -> { mouthKey = (mouthKey + 1) % 12; mouthRetune(); })));
        new Slider(adv, "Vibrato", "semitonos", 0, 1, 0.25, 2, v -> v < 0.01, v -> mouth.vibrato = v);
        new Slider(adv, "Volumen", "", 0.2, 1.5, 0.9, 2, null, v -> mouth.volume = v);

        LinearLayout g = card(p, "Grabar el resultado (opcional)");
        g.addView(hint("Graba con el micrófono mientras tocas. Se oye mejor si grabas con otro teléfono cerca de tu boca."));
        mouthRecBtn = button("● Grabar", FIELD, INK, v -> toggleMouthRec());
        g.addView(row(mouthRecBtn, discardButton("la grabación", () -> mouthOut != null && mouthOut.length > 0, () -> {
            mouthOut = null;
            mouthWave.setData(null);
            toast("Grabación descartada");
        })));
        mouthWave = wave(ACCENT);
        mouthWave.setEmptyText("Aquí aparece tu grabación");
        g.addView(mouthWave, waveLp());
        g.addView(row(
                button("⇩ Guardar WAV", FIELD, INK, v -> {
                    if (mouthOut == null || mouthOut.length == 0) toast("Primero graba algo"); else saveWav(mouthOut, "VozLab_talkbox");
                }),
                button("➜ Usar en Efectos", FIELD, INK, v -> {
                    if (mouthOut == null || mouthOut.length == 0) { toast("Primero graba algo"); return; }
                    setFxInput(mouthOut);
                    showTab(T_FX);
                })));
        mouthRetune();
        return p;
    }

    int mouthBase() { return 60 + mouthOct * 12 + mouthKey; }

    void addPad(LinearLayout row, String label, int[] offs) {
        TextView t = text(label, 18, INK, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(FIELD, dp(14)));
        final int idx = pads.size();
        pads.add(t);
        padNotes.add(offs);
        t.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    padDown(idx);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (!mouthLatch) padUp(idx);
                    return true;
                default:
                    return true;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(64), 1f);
        int k = row.getChildCount();
        lp.setMargins(k == 0 ? 0 : dp(3), dp(3), k == 3 ? 0 : dp(3), dp(3));
        row.addView(t, lp);
    }

    void padDown(int idx) {
        if (live != null) stopLive();
        if (!mouth.isRunning() && !mouth.start()) { toast("No se pudo usar la bocina"); return; }
        mouth.tone = mouthTone;
        int base = mouthBase();
        boolean wasOn = mouth.isOn(base + padNotes.get(idx)[0]);
        if (mouthLatch && wasOn) { for (int o : padNotes.get(idx)) mouth.release(base + o); }
        else for (int o : padNotes.get(idx)) mouth.press(base + o);
        paintPads();
    }

    void padUp(int idx) {
        int base = mouthBase();
        for (int o : padNotes.get(idx)) mouth.release(base + o);
        paintPads();
    }

    void paintPads() {
        int base = mouthBase();
        for (int i = 0; i < pads.size(); i++) {
            boolean on = true;
            for (int o : padNotes.get(i)) on &= mouth.isOn(base + o);
            pads.get(i).setBackground(rounded(on ? ACCENT : FIELD, dp(14)));
            pads.get(i).setTextColor(on ? ON_ACCENT : INK);
        }
    }

    void mouthRetune() {
        mouth.releaseAll();
        paintPads();
        mouthKeyLabel.setText("Tonalidad: " + KEYS_ES[mouthKey] + " · octava " + (mouthBase() / 12 - 1));
        for (int i = 0; i < 8; i++) pads.get(i).setText(KEYS_ES[(mouthKey + SCALE[i]) % 12]);
    }

    void stopMouth() {
        if (mouth.isRunning()) mouth.stop();
        if (!pads.isEmpty()) paintPads();
    }

    void toggleMouthRec() {
        if (mouthRec != null) { stopMouthRec(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingTarget = 4;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            return;
        }
        startMouthRec();
    }

    void startMouthRec() {
        if (live != null) stopLive();
        AudioIO.Recorder r = new AudioIO.Recorder(MediaRecorder.AudioSource.CAMCORDER);
        if (!r.start(null)) { toast("No se pudo abrir el micrófono"); return; }
        mouthRec = r;
        mouthRecBtn.setText("■ Parar grabación");
        mouthRecBtn.setBackground(ripple(RED, dp(14)));
    }

    void stopMouthRec() {
        AudioIO.Recorder r = mouthRec;
        mouthRec = null;
        mouthRecBtn.setText("● Grabar");
        mouthRecBtn.setBackground(ripple(FIELD, dp(14)));
        worker.execute(() -> {
            float[] x = AudioIO.trim(r.stop());
            ui.post(() -> {
                mouthOut = x;
                mouthWave.setData(x);
                toast("Grabado: " + secs(x));
            });
        });
    }

    // ================================================================== pestaña Sílabas

    View buildBank() {
        LinearLayout p = page();

        p.addView(steps("Escribe varias sílabas separadas por espacios, por ejemplo: ma me mi mo mu.",
                "Toca «Grabar tanda» y dilas en orden, con una pausa corta entre cada una.",
                "Toca «Detener»: la app corta el audio y guarda cada sílaba con su nombre."));

        LinearLayout c1 = card(p, "Grabar sílabas");
        bankTokens = field("", false);
        bankTokens.setHint("ma me mi mo mu");
        c1.addView(bankTokens);
        c1.addView(row(
                button("☰ Lista básica", FIELD, INK, v -> fillBasic()),
                button("⌫ Borrar texto", FIELD, INK, v -> bankTokens.setText(""))));
        bankRecBtn = button("● Grabar tanda", ACCENT, ON_ACCENT, v -> toggleRecord(2));
        c1.addView(row(bankRecBtn, button("✂ Importar", FIELD, INK, v -> {
            if (tokens().isEmpty()) setStatus(T_BANK, "Escribe primero las sílabas que dice el audio, en orden.");
            else pick(REQ_CUT_FILE);
        })));
        statusOf[T_BANK] = text("", 14, MUTED, false);
        statusOf[T_BANK].setPadding(0, dp(10), 0, 0);
        statusOf[T_BANK].setVisibility(View.GONE);
        c1.addView(statusOf[T_BANK]);

        LinearLayout c2 = card(p, "Tu banco");
        LinearLayout ways = expander(c1, "Otras formas de agregar sílabas");
        ways.addView(hint("«Importar» corta un audio ya grabado que diga esas sílabas en el mismo orden.\n\n"
                + "«Importar .zip» acepta archivos WAV llamados como la sílaba (ma.wav, que.wav…).\n\n"
                + "Graba también sonidos sueltos como s, n, l y r: sirven para armar sílabas como «tras» o «con»."));

        bankHeader = text("", 14, MUTED, false);
        c2.addView(bankHeader);
        c2.addView(row(
                button("⇧ Exportar .zip", FIELD, INK, v -> exportZip()),
                button("⊞ Importar .zip", FIELD, INK, v -> pick(REQ_ZIP))));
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
        if (n == 0) { setStatus(T_BANK, "Ya tienes grabada toda la lista básica."); return; }
        bankTokens.setText(sb.toString().trim());
        setStatus(T_BANK, "Di estas " + n + " sílabas en orden, con una pausa entre cada una.");
    }

    void cutIntoBank(float[] x) {
        final List<String> tk = tokens();
        if (tk.isEmpty()) { setStatus(T_BANK, "Escribe primero las sílabas que vas a decir."); return; }
        setStatus(T_BANK, "Cortando en sílabas…");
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
                setStatus(T_BANK, m);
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
        c.setBackground(ripple(FIELD, dp(12)));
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
        setStatus(T_BANK, "Exportando…");
        worker.execute(() -> {
            try {
                byte[] z = bank.exportZip();
                AudioIO.Saved s = AudioIO.saveFile(this, "VozLab_banco_" + stamp() + ".zip", "application/zip", z, true);
                ui.post(() -> { setStatus(T_BANK, ""); savedDialog(s, "application/zip"); });
            } catch (Exception e) {
                ui.post(() -> setStatus(T_BANK, "No se pudo exportar: " + e.getMessage()));
            }
        });
    }

    // ================================================================== grabar / importar / guardar

    void toggleRecord(int target) {
        if (recorder != null) { stopRecord(); return; }
        if (target == 2 && tokens().isEmpty()) {
            setStatus(T_BANK, "Escribe primero las sílabas que vas a decir, separadas por espacios (o toca «Lista básica»).");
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
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
            if (pendingTarget == 3) startLive();
            else if (pendingTarget == 4) startMouthRec();
            else startRecord(pendingTarget);
        }
        else toast("Sin permiso de micrófono no se puede grabar");
    }

    void startRecord(int target) {
        if (live != null) stopLive();
        stopAll();
        AudioIO.Recorder r = new AudioIO.Recorder();
        if (!r.start(rms -> ui.post(() -> showLevel(rms)))) { toast("No se pudo abrir el micrófono"); return; }
        recorder = r;
        recTarget = target;
        recStart = SystemClock.uptimeMillis();
        Button b = target == 1 ? fxRecBtn : bankRecBtn;
        b.setText("■ Detener");
        b.setBackground(ripple(RED, dp(14)));
    }

    long recStart;

    int secsRec() { return (int) ((SystemClock.uptimeMillis() - recStart) / 1000); }

    void showLevel(float rms) {
        if (recorder == null) return;
        if (tab == (recTarget == 1 ? T_FX : T_BANK)) { barLevel.setVisibility(View.VISIBLE); barLevel.set(rms); }
        setStatus(recTarget == 1 ? T_FX : T_BANK,
                String.format(Locale.US, "Grabando · %d:%02d", secsRec() / 60, secsRec() % 60));
    }

    void stopRecord() {
        final AudioIO.Recorder r = recorder;
        final int target = recTarget;
        recorder = null;
        barLevel.setVisibility(View.GONE);
        Button b = target == 1 ? fxRecBtn : bankRecBtn;
        b.setText(target == 1 ? "● Grabar" : "● Grabar tanda");
        b.setBackground(ripple(ACCENT, dp(14)));
        setStatus(target == 1 ? T_FX : T_BANK, "Procesando grabación…");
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
        } else if (req == REQ_TXT) {
            i.setType("text/*");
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
            setStatus(T_FX, "Importando…");
            worker.execute(() -> {
                try {
                    float[] x = AudioIO.decode(this, u);
                    ui.post(() -> setFxInput(x));
                } catch (Exception e) {
                    ui.post(() -> setStatus(T_FX, "No se pudo abrir el audio: " + e.getMessage()));
                }
            });
        } else if (req == REQ_CUT_FILE) {
            setStatus(T_BANK, "Importando…");
            worker.execute(() -> {
                try {
                    float[] x = AudioIO.decode(this, u);
                    ui.post(() -> cutIntoBank(x));
                } catch (Exception e) {
                    ui.post(() -> setStatus(T_BANK, "No se pudo abrir el audio: " + e.getMessage()));
                }
            });
        } else if (req == REQ_ZIP) {
            setStatus(T_BANK, "Importando banco…");
            worker.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in == null) throw new IOException("archivo vacío");
                    int n = bank.importZip(in);
                    ui.post(() -> {
                        setStatus(T_BANK, n == 0 ? "El .zip no tenía archivos WAV válidos." : "Importadas " + n + " grabaciones.");
                        refreshBank();
                        updateSyllables();
                    });
                } catch (Exception e) {
                    ui.post(() -> setStatus(T_BANK, "No se pudo importar: " + e.getMessage()));
                }
            });
        } else if (req == REQ_TXT) {
            worker.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in == null) throw new IOException("archivo vacío");
                    byte[] b = AudioIO.readAll(in);
                    String s = new String(b, 0, Math.min(b.length, 400_000), StandardCharsets.UTF_8);
                    ui.post(() -> {
                        bookText.setText(s);
                        setStatus(T_BOOK, "Texto cargado: " + s.length() + " letras"
                                + (s.length() > 8000 ? ". Se leen las primeras 8000 cada vez." : "."));
                    });
                } catch (Exception e) {
                    ui.post(() -> setStatus(T_BOOK, "No se pudo abrir el texto: " + e.getMessage()));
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
        AlertDialog.Builder b = new AlertDialog.Builder(this, R.style.VozDialog)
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

    // ================================================================== presets guardados

    JSONObject customs(String key) {
        try { return new JSONObject(prefs.getString(key, "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    void putCustom(String key, String name, String json) {
        try {
            JSONObject c = customs(key);
            c.put(name, json);
            prefs.edit().putString(key, c.toString()).apply();
        } catch (Exception e) {
            toast("No se pudo guardar");
        }
    }

    void removeCustom(String key, String name) {
        JSONObject c = customs(key);
        c.remove(name);
        prefs.edit().putString(key, c.toString()).apply();
    }

    interface NameCb { void on(String name); }

    void askName(String title, String hint, NameCb cb) {
        EditText e = field("", false);
        e.setHint(hint);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(e);
        new AlertDialog.Builder(this, R.style.VozDialog)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("Guardar", (d, w) -> {
                    String n = e.getText().toString().trim().replace("★", "").trim();
                    if (!n.isEmpty()) cb.on(n);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ================================================================== piezas de interfaz

    interface Setter { void set(double v); }

    class Slider {
        final TextView label, val;
        final LinearLayout head;
        final Widgets.Fader bar;
        Group group;
        final String name, unit;
        final double min, max, def;
        final int dec;
        final DoublePredicate off;
        final Setter setter;
        double value;

        Slider(LinearLayout parent, String name, String unit, double min, double max, double def, int dec,
               DoublePredicate off, Setter setter) {
            this.name = name; this.unit = unit; this.min = min; this.max = max; this.def = def;
            this.dec = dec; this.off = off; this.setter = setter;
            label = text(name, 15, INK, false);
            val = text("", 14, MUTED, true);
            val.setFontFeatureSettings("tnum");
            val.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            val.setPadding(dp(12), dp(8), 0, 0);
            val.setOnClickListener(v -> { reset(); onSliderReleased(); });
            head = new LinearLayout(MainActivity.this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            label.setPadding(0, dp(8), 0, 0);
            head.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1f));
            head.addView(val);
            bar = new Widgets.Fader(MainActivity.this, (float) ((def - min) / (max - min)), ACCENT, CARD);
            bar.setMax(1000);
            bar.setContentDescription(name);
            if (parent.getTag() instanceof Group) { group = (Group) parent.getTag(); group.sliders.add(this); }
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (!user) return;
                    double v = Slider.this.min + (Slider.this.max - Slider.this.min) * p / 1000.0;
                    double q = Math.pow(10, Slider.this.dec);
                    value = Math.round(v * q) / q;
                    updateLabel();
                    Slider.this.setter.set(value);
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { onSliderReleased(); }
            });
            parent.addView(head);
            parent.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
            setValue(def);
            setter.set(def);
        }

        void setValue(double v) {
            value = v;
            bar.setProgress((int) Math.round((v - min) / (max - min) * 1000));
            updateLabel();
        }

        void set(double v) {
            setValue(Math.max(min, Math.min(max, v)));
            setter.set(value);
        }

        void reset() { set(def); }

        void visible(boolean v) {
            head.setVisibility(v ? View.VISIBLE : View.GONE);
            bar.setVisibility(v ? View.VISIBLE : View.GONE);
        }

        void updateLabel() {
            String s;
            if (off != null && off.test(value)) s = "Apagado";
            else if (unit.isEmpty()) s = Math.round(value * 100) + " %";
            else {
                String n = dec == 0 ? String.valueOf(Math.round(value)) : String.format(Locale.US, "%." + dec + "f", value);
                if (unit.equals("semitonos") && value > 0.0001) n = "+" + n;
                s = unit.equals("×") ? "×" + n : n + " " + unit;
            }
            val.setText(s);
            val.setTextColor(Math.abs(value - def) > 1e-6 ? ACCENT : MUTED);
            if (group != null) group.update();
        }
    }

    TextWatcher watcher(Runnable r) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { r.run(); }
        };
    }

    LinearLayout scrollRow(LinearLayout parent) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(4), 0, dp(4));
        hs.addView(r);
        parent.addView(hs);
        return r;
    }

    /** Opción de texto. */
    View chip(String shown, boolean sel, View.OnClickListener click) {
        TextView t = text(shown, 14, sel ? ON_ACCENT : INK, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(42));
        t.setPadding(dp(16), dp(9), dp(16), dp(9));
        t.setBackground(ripple(sel ? ACCENT : FIELD, dp(21)));
        t.setSelected(sel);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** Ficha con ícono y nombre para efectos y voces. Las tuyas llevan una estrella. */
    View tile(String name, boolean sel, View.OnClickListener click, View.OnLongClickListener longClick) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(4), dp(8), dp(4), dp(6));
        GradientDrawable g = rounded(sel ? 0xFF3A2019 : FIELD, dp(16));
        if (sel) g.setStroke(dp(1.5f), ACCENT);
        c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null));
        c.addView(icon(iconFor(name), sel ? ACCENT : 0xFFC9CDD6), new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView t = text(name.startsWith("★ ") ? name.substring(2) : name.replace("8 bits", "8\u00A0bits"), 12, sel ? INK : 0xFFC9CDD6, true);
        t.setGravity(Gravity.CENTER);
        // En fichas pequeñas la letra crece con el ajuste del teléfono solo hasta donde cabe
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                Math.min(12 * getResources().getDisplayMetrics().scaledDensity, dp(12.5f)));
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, dp(5), 0, 0);
        c.addView(t);
        c.setSelected(sel);
        c.setOnClickListener(click);
        if (longClick != null) c.setOnLongClickListener(longClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(92), dp(86));
        lp.setMargins(0, 0, dp(8), 0);
        c.setLayoutParams(lp);
        return c;
    }

    static int iconFor(String n) {
        switch (n) {
            case "Normal": return R.drawable.ic_user_round;
            case "Ardilla": return R.drawable.ic_squirrel;
            case "Helio": return R.drawable.ic_balloon;
            case "Duende": return R.drawable.ic_sparkles;
            case "Gigante": return R.drawable.ic_footprints;
            case "Monstruo": return R.drawable.ic_skull;
            case "Demonio": return R.drawable.ic_flame;
            case "Robot": return R.drawable.ic_bot;
            case "Dalek": return R.drawable.ic_cog;
            case "Alien": return R.drawable.ic_orbit;
            case "Teléfono": case "Por teléfono": return R.drawable.ic_phone;
            case "Radio vieja": case "Locutor de radio": return R.drawable.ic_radio;
            case "Megáfono": return R.drawable.ic_megaphone;
            case "Cueva": return R.drawable.ic_mountain;
            case "Bajo el agua": return R.drawable.ic_waves;
            case "Fantasma": return R.drawable.ic_ghost;
            case "Locutor": return R.drawable.ic_mic_vocal;
            case "Videojuego 8 bits": return R.drawable.ic_gamepad_2;
            case "Reverso": return R.drawable.ic_rewind;
            case "Narrador de audiolibro": return R.drawable.ic_book_open;
            case "Narradora cálida": return R.drawable.ic_book_heart;
            case "Cuentacuentos": return R.drawable.ic_moon_star;
            case "Niño": return R.drawable.ic_baby;
            case "Anciano": return R.drawable.ic_glasses;
            case "Villano": return R.drawable.ic_venetian_mask;
            default: return R.drawable.ic_star;
        }
    }

    ImageView icon(int res, int color) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setColorFilter(color);
        return i;
    }

    ImageView iconButton(int res, int color, String desc, View.OnClickListener l) {
        ImageView i = icon(res, color);
        i.setPadding(dp(12), dp(12), dp(12), dp(12));
        i.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, rounded(Color.WHITE, dp(24))));
        i.setContentDescription(desc);
        i.setOnClickListener(l);
        return i;
    }

    RippleDrawable ripple(int color, float r) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(color, r), null);
    }

    /** Fila de opciones exclusivas. */
    void choice(LinearLayout row, String[] labels, int sel, IntConsumer pick) {
        row.removeAllViews();
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            row.addView(chip(labels[i], i == sel, v -> {
                choice(row, labels, k, pick);
                pick.accept(k);
            }));
        }
    }

    interface Has { boolean has(); }

    /** Botón «Descartar» (pide confirmación para no borrar sin querer). */
    Button discardButton(String what, Has has, Runnable drop) {
        Button b = button("✕ Descartar", FIELD, RED, v -> {
            if (!has.has()) { toast("No hay nada que descartar"); return; }
            confirm("¿Descartar " + what + "? No se podrá recuperar.", () -> {
                player.stop();
                drop.run();
            });
        });
        return b;
    }

    View discardRow(String what, Has has, Runnable drop) { return row(discardButton(what, has, drop)); }

    /** Sección plegable: los ajustes avanzados quedan escondidos hasta que los abres. */
    LinearLayout expander(LinearLayout parent, String title) { return fold(parent, title, false, null); }

    /** Grupo de controles que avisa cuántos cambiaste. */
    static final class Group {
        final ArrayList<Slider> sliders = new ArrayList<>();
        TextView badge;

        void update() {
            int n = 0;
            for (Slider s : sliders) if (Math.abs(s.value - s.def) > 1e-6) n++;
            badge.setText(n == 0 ? "" : n == 1 ? "1 cambio" : n + " cambios");
        }
    }

    LinearLayout group(LinearLayout parent, String title, boolean open) { return fold(parent, title, open, new Group()); }

    LinearLayout fold(LinearLayout parent, String title, boolean open, Group g) {
        View sep = new View(this);
        sep.setBackgroundColor(LINE);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(0.7f)));
        sl.setMargins(0, dp(12), 0, 0);
        parent.addView(sep, sl);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(dp(50));
        head.addView(text(title, 15, INK, true), new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView badge = text("", 13, ACCENT, true);
        badge.setPadding(dp(8), 0, dp(10), 0);
        head.addView(badge);
        ImageView arrow = icon(R.drawable.ic_chevron_down, MUTED);
        arrow.setRotation(open ? 180 : 0);
        head.addView(arrow, new LinearLayout.LayoutParams(dp(20), dp(20)));
        LinearLayout body = vertical();
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        if (g != null) { g.badge = badge; body.setTag(g); }
        head.setOnClickListener(v -> {
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            arrow.animate().rotation(show ? 180 : 0).setDuration(160).start();
        });
        parent.addView(head);
        parent.addView(body);
        return body;
    }

    /** Tarjeta «Cómo se usa»; se cierra con «Entendido» y vuelve con el botón de ayuda. */
    View steps(String... s) {
        LinearLayout c = vertical();
        c.setPadding(dp(18), dp(16), dp(18), dp(10));
        GradientDrawable g = rounded(CARD, dp(20));
        g.setStroke(dp(1), 0x66FF6B47);
        c.setBackground(g);
        c.addView(text("Cómo se usa", 17, INK, true));
        for (int i = 0; i < s.length; i++) {
            LinearLayout r = new LinearLayout(this);
            r.setPadding(0, dp(10), 0, 0);
            TextView n = text(String.valueOf(i + 1), 13, ACCENT, true);
            n.setGravity(Gravity.CENTER);
            n.setBackground(rounded(SOFT, dp(12)));
            r.addView(n, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView t = text(s[i], 15, 0xFFD5D8DF, false);
            t.setLineSpacing(dp(2), 1f);
            t.setPadding(dp(12), dp(1), 0, 0);
            r.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
            c.addView(r);
        }
        TextView ok = text("Entendido", 15, ACCENT, true);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(dp(14), dp(12), dp(14), dp(12));
        ok.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, rounded(Color.WHITE, dp(14))));
        ok.setOnClickListener(v -> toggleHelp());
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(WRAP, WRAP);
        ol.gravity = Gravity.END;
        c.addView(ok, ol);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(0, 0, 0, dp(12));
        c.setLayoutParams(lp);
        lastHelp = c;
        return c;
    }

    LinearLayout page() {
        LinearLayout p = vertical();
        p.setPadding(dp(14), dp(4), dp(14), dp(24));
        return p;
    }

    LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout card(LinearLayout page, String title) {
        LinearLayout c = vertical();
        c.setPadding(dp(16), dp(16), dp(16), dp(18));
        c.setBackground(rounded(CARD, dp(20)));
        TextView t = text(title, 18, INK, true);
        t.setPadding(0, 0, 0, dp(8));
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
        t.setTypeface(bold ? fontBold : fontRegular);
        return t;
    }

    TextView hint(String s) {
        TextView t = text(s, 14, MUTED, false);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    TextView subhead(String s) {
        TextView t = text(s, 14, MUTED, true);
        t.setPadding(0, dp(14), 0, dp(6));
        return t;
    }

    EditText field(String initial, boolean multi) {
        EditText e = new EditText(this);
        e.setText(initial);
        e.setTextColor(INK);
        e.setHintTextColor(0xFF6B7084);
        e.setTextSize(17);
        e.setTypeface(fontRegular);
        e.setBackground(rounded(FIELD, dp(14)));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setMaxLines(10);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setSingleLine(true);
        }
        return e;
    }

    Switch check(String s, boolean on, CompoundButton.OnCheckedChangeListener l) {
        Switch c = new Switch(this);
        c.setText(s);
        c.setTextColor(INK);
        c.setTextSize(15);
        c.setTypeface(fontRegular);
        int[][] st = {{android.R.attr.state_checked}, {}};
        c.setThumbTintList(new ColorStateList(st, new int[]{ACCENT, 0xFFB4B9C4}));
        c.setTrackTintList(new ColorStateList(st, new int[]{ACCENT, 0xFF7A808C}));
        c.setPadding(0, dp(12), 0, dp(12));
        c.setChecked(on);
        if (l != null) c.setOnCheckedChangeListener(l);
        return c;
    }

    Button button(String label, int bg, int fg, View.OnClickListener l) {
        Button b = new Widgets.IconButton(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setMaxLines(1);
        b.setTypeface(fontBold);
        b.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setBackground(ripple(bg, dp(14)));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(50));
        b.setMinimumHeight(dp(50));
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setOnClickListener(l);
        return b;
    }

    LinearLayout row(View... vs) {
        LinearLayout r = new LinearLayout(this);
        r.setBaselineAligned(false);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, v instanceof Button ? dp(50) : WRAP, 1f);
            lp.setMargins(v == vs[0] ? 0 : dp(4), dp(8), v == vs[vs.length - 1] ? 0 : dp(4), 0);
            r.addView(v, lp);
        }
        return r;
    }

    View wide(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, v instanceof Button ? dp(50) : WRAP);
        lp.setMargins(0, dp(16), 0, 0);
        v.setLayoutParams(lp);
        return v;
    }

    WaveView wave(int color) {
        WaveView w = new WaveView(this, color, fontRegular);
        w.setBackground(rounded(0xFF101216, dp(16)));
        waves.add(w);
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
        new AlertDialog.Builder(this, R.style.VozDialog)
                .setMessage(msg)
                .setPositiveButton("Sí", (d, w) -> yes.run())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    static String secs(float[] x) { return String.format(Locale.US, "%.1f s", x.length / (float) Dsp.SR); }

    static String stamp() { return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()); }
}
