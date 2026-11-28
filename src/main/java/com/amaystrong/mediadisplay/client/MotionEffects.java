package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.texture.AnimClock;
import com.amaystrong.mediadisplay.data.MediaConfig;
import org.joml.Vector3f;

/**
 * Efekty ruchu obrazu (obrót, unoszenie, drżenie, kołysanie, pulsowanie, miganie). Wszystko liczone z czasu gry
 * synchronizowanego z serwerem, bez losowości – każdy gracz widzi ten sam ruch w tej samej chwili.
 */
public final class MotionEffects {
    private static final double TAU = Math.PI * 2.0;

    private MotionEffects() {}

    /** Wspólny czas efektów w sekundach. */
    public static double seconds() {
        return AnimClock.gameTicks() / 20.0;
    }

    /** 0 → 1 → 0 w ciągu okresu (start w położeniu bazowym). */
    private static double rise(double t, float period) {
        return 0.5 - 0.5 * Math.cos(TAU * t / period);
    }

    /** Unoszenie w górę od położenia bazowego (bloki). */
    public static float bob(MediaConfig c, double t) {
        return c.bobHeight <= 0f ? 0f : (float) (c.bobHeight * rise(t, c.bobPeriod));
    }

    /** Drżenie: szybkie, nieregularne przesunięcie w trzech osiach (bloki). */
    public static Vector3f shake(MediaConfig c, double t) {
        if (c.shakeStrength <= 0f) return new Vector3f();
        float s = c.shakeStrength;
        return new Vector3f(s * noise(t, 0.0), s * noise(t, 1.7), s * 0.5f * noise(t, 3.9));
    }

    /** Pseudo-szum z kilku sinusów o niewspółmiernych częstotliwościach; wynik w [-1, 1]. */
    private static float noise(double t, double seed) {
        return (float) (Math.sin(t * 23.1 + seed) * 0.5 + Math.sin(t * 37.7 + seed * 2.3) * 0.3 + Math.sin(t * 61.3 + seed * 4.1) * 0.2);
    }

    /** Kołysanie wokół punktu zakotwiczenia (stopnie). */
    public static float swing(MediaConfig c, double t) {
        return c.swingAngle <= 0f ? 0f : (float) (c.swingAngle * Math.sin(TAU * t / c.swingPeriod));
    }

    /** Mnożnik rozmiaru przy pulsowaniu (1 … 1 + amount). */
    public static float pulse(MediaConfig c, double t) {
        return c.pulseAmount <= 0f ? 1f : (float) (1.0 + c.pulseAmount * rise(t, c.pulsePeriod));
    }

    /** Kąt obrotu ciągłego (stopnie, 0–360). */
    public static float spin(MediaConfig c, double t) {
        if (c.spinSpeed == 0f) return 0f;
        double a = c.spinSpeed * t;
        return (float) (a - Math.floor(a / 360.0) * 360.0);
    }

    /** Mnożnik krycia przy miganiu (1 … 1 − amount). */
    public static float fade(MediaConfig c, double t) {
        return c.fadeAmount <= 0f ? 1f : (float) (1.0 - c.fadeAmount * rise(t, c.fadePeriod));
    }
}
