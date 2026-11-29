package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.client.MediaMountRenderer;
import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * Geometria obrazu w „układzie bazowym” mocowania: początek w punkcie odniesienia bloku
 * (środek dolnej ściany, pod sufitem – górnej), osie obrócone o orientację bazową. Tak samo liczy renderer.
 */
public final class EditorMath {
    private EditorMath() {}

    /** Obrót obrazu wokół punktu zakotwiczenia: pochylenie bazowe, potem Y, X i Z (lokalne osie). */
    public static Matrix3f rotation(MediaConfig c) {
        return new Matrix3f()
                .rotateX(c.basePitch * Mth.DEG_TO_RAD)
                .rotateY(c.rotY * Mth.DEG_TO_RAD)
                .rotateX(c.rotX * Mth.DEG_TO_RAD)
                .rotateZ(c.rotZ * Mth.DEG_TO_RAD);
    }

    /** Położenie punktu zakotwiczenia w układzie bazowym. */
    public static Vector3f anchorPoint(MediaConfig c) {
        return MediaMountRenderer.attachInset(c).add(c.offsetX, c.offsetY, c.offsetZ);
    }

    /** Punkt obrazu: (s, t) od 0 do 1, od lewego-dolnego rogu. */
    public static Vector3f imagePoint(MediaConfig c, float s, float t) {
        Vector3f local = new Vector3f((s - c.anchorU()) * c.scaleX, (t - c.anchorV()) * c.scaleY, 0f);
        return rotation(c).transform(local).add(anchorPoint(c));
    }

    /**
     * Zmiana punktu zakotwiczenia: wybrany punkt obrazu trafia w miejsce punktu odniesienia bloku
     * (z bieżącym przesunięciem), więc obraz przeskakuje. Zmienia się też kierunek dalszego skalowania i środek obrotu.
     */
    public static void changeAnchor(MediaConfig c, int newAnchor) {
        c.anchor = newAnchor;
    }

    /** Edytowana oś (do wyróżnienia w podglądzie i w świecie). */
    public enum AxisKind {
        OFFSET_X(0xFFFF5A5A), OFFSET_Y(0xFF5AD25A), OFFSET_Z(0xFF5A9BFF),
        ROT_X(0xFFFF5A5A), ROT_Y(0xFF5AD25A), ROT_Z(0xFF5A9BFF),
        SCALE_X(0xFFFF5A5A), SCALE_Y(0xFF5AD25A);

        public final int color;

        AxisKind(int color) {
            this.color = color;
        }

        /** Kierunek osi w układzie bazowym (jednostkowy). */
        public Vector3f direction(MediaConfig c) {
            return switch (this) {
                case OFFSET_X -> new Vector3f(1, 0, 0);
                case OFFSET_Y -> new Vector3f(0, 1, 0);
                case OFFSET_Z -> new Vector3f(0, 0, 1);
                case ROT_Y -> tilt(c).transform(new Vector3f(0, 1, 0));
                case ROT_X -> tilt(c).rotateY(c.rotY * Mth.DEG_TO_RAD).transform(new Vector3f(1, 0, 0));
                case ROT_Z -> tilt(c).rotateY(c.rotY * Mth.DEG_TO_RAD).rotateX(c.rotX * Mth.DEG_TO_RAD)
                        .transform(new Vector3f(0, 0, 1));
                case SCALE_X -> rotation(c).transform(new Vector3f(1, 0, 0));
                case SCALE_Y -> rotation(c).transform(new Vector3f(0, 1, 0));
            };
        }

        private static Matrix3f tilt(MediaConfig c) {
            return new Matrix3f().rotateX(c.basePitch * Mth.DEG_TO_RAD);
        }

        /** Połowa długości rysowanej osi (wyróżnionej – po najechaniu na pole). */
        public float halfLength(MediaConfig c) {
            return Math.max(c.scaleX, c.scaleY) * 0.5f + 1.5f;
        }

        /** 0 – X (czerwona), 1 – Y (zielona), 2 – Z (niebieska). */
        public int slot() {
            return switch (this) {
                case OFFSET_X, ROT_X, SCALE_X -> 0;
                case OFFSET_Y, ROT_Y, SCALE_Y -> 1;
                case OFFSET_Z, ROT_Z -> 2;
            };
        }

        /** Osie widoczne cały czas (krótkie, przygaszone): X, Y, Z położenia. */
        public static final AxisKind[] IDLE = {OFFSET_X, OFFSET_Y, OFFSET_Z};

        /** Połowa długości osi widocznej cały czas. */
        public static float idleHalfLength(MediaConfig c) {
            return OFFSET_X.halfLength(c) * 0.4f;
        }

        /** Kolor wyróżnionej osi: jaśniejszy (bliżej bieli). */
        public int highlight() {
            int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
            r += (255 - r) * 2 / 5;
            g += (255 - g) * 2 / 5;
            b += (255 - b) * 2 / 5;
            return 0xFF000000 | r << 16 | g << 8 | b;
        }
    }
}
