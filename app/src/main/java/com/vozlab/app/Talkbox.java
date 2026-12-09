package com.vozlab.app;

/**
 * Talkbox digital por predicción lineal (LPC). Cada 256 muestras se calcula la
 * envolvente espectral de la voz (la forma de la boca) con Levinson-Durbin y se
 * aplica al sintetizador con un filtro en celosía, que sigue siendo estable aunque
 * los coeficientes cambien todo el tiempo. Funciona igual en vivo y sin conexión.
 */
public final class Talkbox {
    static final int WIN = 1024, HOP = 256, MAXO = 48;

    private final float[] hist = new float[WIN];
    private final double[] win = new double[WIN];
    private final double[] k = new double[MAXO + 1], b = new double[MAXO + 1];
    private final double[] r = new double[MAXO + 1], a = new double[MAXO + 1], tmp = new double[MAXO + 1];
    private final float[] frame = new float[WIN];
    private int hp, cnt, order = 28;
    private double pre, de, gain, gainTarget, cEnv = 0.05;

    public Talkbox() {
        for (int i = 0; i < WIN; i++) win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (WIN - 1));
    }

    public float process(float voice, float carrier, int ord) {
        double v = voice - 0.95 * pre;
        pre = voice;
        hist[hp] = (float) v;
        hp = (hp + 1) & (WIN - 1);
        cEnv = cEnv * 0.999 + 0.001 * carrier * carrier;
        if (++cnt >= HOP) {
            cnt = 0;
            analyze(Math.max(4, Math.min(MAXO, ord)));
        }
        gain += (gainTarget - gain) * 0.01;
        double f = carrier * gain;
        for (int m = order; m >= 1; m--) {
            f -= k[m] * b[m - 1];
            b[m] = b[m - 1] + k[m] * f;
        }
        b[0] = f;
        if (!(Math.abs(f) < 1e4)) { java.util.Arrays.fill(b, 0); f = 0; }
        double o = f + 0.95 * de;
        de = o;
        return (float) o;
    }

    private void analyze(int ord) {
        if (ord != order) { java.util.Arrays.fill(b, 0); order = ord; }
        for (int i = 0; i < WIN; i++) frame[i] = (float) (hist[(hp + i) & (WIN - 1)] * win[i]);
        for (int lag = 0; lag <= order; lag++) {
            double s = 0;
            for (int i = 0; i + lag < WIN; i++) s += frame[i] * frame[i + lag];
            r[lag] = s;
        }
        if (r[0] < 1e-9) { gainTarget = 0; return; }
        r[0] *= 1.0001;
        java.util.Arrays.fill(a, 0);
        double E = r[0];
        for (int m = 1; m <= order; m++) {
            double acc = r[m];
            for (int j = 1; j < m; j++) acc += a[j] * r[m - j];
            double km = -acc / E;
            if (km > 0.999) km = 0.999;
            if (km < -0.999) km = -0.999;
            System.arraycopy(a, 0, tmp, 0, m);
            a[m] = km;
            for (int j = 1; j < m; j++) a[j] = tmp[j] + km * tmp[m - j];
            E *= 1 - km * km;
            k[m] = km;
        }
        double resid = Math.sqrt(Math.max(E, 0) / (WIN * 0.375));
        gainTarget = resid / Math.sqrt(cEnv + 1e-9);
    }

    /** Solo para pruebas: coeficientes del filtro directo A(z) del último análisis. */
    double[] lastA() { return a.clone(); }

    double[] lastK() { return k.clone(); }
}
