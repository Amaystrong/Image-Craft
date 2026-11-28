package com.amaystrong.mediadisplay.data;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

/**
 * Konfiguracja jednego wystąpienia multimediów (blok mocujący) lub Media Item.
 * <p>
 * Układ lokalny obrazu: +X w prawo, +Y w górę, +Z = kierunek przedniej strony.
 * Punkt odniesienia mocowania to środek dolnej ściany bloku mocującego.
 */
public final class MediaConfig {
    /** Selektor 3×3 czytany wierszami od góry: 0 lewy-górny … 7 dół-środek … 8 prawy-dolny. */
    public static final int ANCHOR_DEFAULT = 7;
    private static final int VERSION = 2;

    /** Sposób postawienia (wyznaczany przy stawianiu, nie przez edycję). */
    public static final int ATTACH_AIR = 0, ATTACH_FLOOR = 1, ATTACH_WALL = 2, ATTACH_CEILING = 3;
    /** Kotwica „góra-środek” – domyślna dla obrazów zawieszonych pod sufitem. */
    public static final int ANCHOR_TOP_CENTER = 1;

    /** Rodzaj źródła – na przyszłość (filmy). */
    public String sourceType = "image";
    /** Pełny skrót SHA-256 materiału z biblioteki albo pusty, gdy brak multimediów. */
    public String mediaId = "";

    public float scaleX = 1f;
    public float scaleY = 1f;
    public boolean lockAspect = true;

    public float offsetX;
    public float offsetY;
    public float offsetZ;

    public float rotX;
    public float rotY;
    public float rotZ;

    /** Orientacja bazowa wyznaczana przy stawianiu (stopnie wokół osi Y świata). */
    public float baseYaw;
    /** Na czym postawiono: powietrze, podłoga, ściana (obraz przylega do ściany), sufit (obraz wisi). */
    public int attach = ATTACH_AIR;

    public int anchor = ANCHOR_DEFAULT;
    /** 0..1 */
    public float opacity = 1f;
    public boolean doubleSided = true;
    /** 1..256 bloków */
    public int renderRange = 64;

    public boolean hasMedia() {
        return !mediaId.isEmpty();
    }

    /** Pozioma pozycja kotwicy na obrazie: 0 = lewa krawędź, 1 = prawa. */
    public float anchorU() {
        return (anchor % 3) * 0.5f;
    }

    /** Pionowa pozycja kotwicy na obrazie: 0 = dolna krawędź, 1 = górna. */
    public float anchorV() {
        return 1f - (anchor / 3) * 0.5f;
    }

    /** Domyślny rozmiar dla materiału: proporcje obrazu, dłuższy bok 2 bloki. */
    public void applyDefaultSize(int width, int height) {
        float aspect = (float) Math.max(1, width) / Math.max(1, height);
        if (aspect >= 1f) {
            scaleX = 2f;
            scaleY = 2f / aspect;
        } else {
            scaleY = 2f;
            scaleX = 2f * aspect;
        }
    }

    public MediaConfig copy() {
        MediaConfig c = new MediaConfig();
        c.load(save(new CompoundTag()));
        return c;
    }

    /** Konfiguracja do ponownego postawienia: ręczne obroty X/Y/Z wracają do 0°, orientacja od nowa. */
    public MediaConfig copyForPlacement(float newBaseYaw, int newAttach) {
        MediaConfig c = copy();
        c.rotX = 0f;
        c.rotY = 0f;
        c.rotZ = 0f;
        c.baseYaw = newBaseYaw;
        c.attach = newAttach;
        if (newAttach == ATTACH_CEILING && c.anchor == ANCHOR_DEFAULT) {
            c.anchor = ANCHOR_TOP_CENTER; // pod sufitem obraz wisi i rośnie w dół
        }
        return c;
    }

    /** Przycina wartości do limitów serwera; wywoływane przy każdej zmianie od klienta. */
    public MediaConfig sanitize() {
        float minS = (float) MediaDisplayConfig.minScale();
        float maxS = (float) MediaDisplayConfig.maxScale();
        float maxO = (float) MediaDisplayConfig.maxOffset();
        scaleX = clampFinite(scaleX, minS, maxS, 1f);
        scaleY = clampFinite(scaleY, minS, maxS, 1f);
        offsetX = clampFinite(offsetX, -maxO, maxO, 0f);
        offsetY = clampFinite(offsetY, -maxO, maxO, 0f);
        offsetZ = clampFinite(offsetZ, -maxO, maxO, 0f);
        rotX = wrap(rotX);
        rotY = wrap(rotY);
        rotZ = wrap(rotZ);
        baseYaw = wrap(baseYaw);
        anchor = Mth.clamp(anchor, 0, 8);
        attach = Mth.clamp(attach, ATTACH_AIR, ATTACH_CEILING);
        opacity = clampFinite(opacity, 0f, 1f, 1f);
        renderRange = Mth.clamp(renderRange, 1, MediaDisplayConfig.maxRenderRange());
        if (mediaId.length() > 64 || !mediaId.matches("[0-9a-f]*")) {
            mediaId = "";
        }
        if (sourceType.isEmpty() || sourceType.length() > 32) {
            sourceType = "image";
        }
        return this;
    }

    private static float clampFinite(float v, float min, float max, float fallback) {
        if (!Float.isFinite(v)) return fallback;
        return Mth.clamp(v, min, max);
    }

    private static float wrap(float deg) {
        return Float.isFinite(deg) ? Mth.wrapDegrees(deg) : 0f;
    }

    public CompoundTag save(CompoundTag t) {
        t.putInt("v", VERSION);
        t.putString("type", sourceType);
        t.putString("media", mediaId);
        t.putFloat("sx", scaleX);
        t.putFloat("sy", scaleY);
        t.putBoolean("lock", lockAspect);
        t.putFloat("ox", offsetX);
        t.putFloat("oy", offsetY);
        t.putFloat("oz", offsetZ);
        t.putFloat("rx", rotX);
        t.putFloat("ry", rotY);
        t.putFloat("rz", rotZ);
        t.putFloat("yaw", baseYaw);
        t.putInt("attach", attach);
        t.putInt("anchor", anchor);
        t.putFloat("opacity", opacity);
        t.putBoolean("double", doubleSided);
        t.putInt("range", renderRange);
        return t;
    }

    public void load(CompoundTag t) {
        sourceType = t.contains("type") ? t.getString("type") : "image";
        mediaId = t.getString("media");
        scaleX = t.contains("sx") ? t.getFloat("sx") : 1f;
        scaleY = t.contains("sy") ? t.getFloat("sy") : 1f;
        lockAspect = !t.contains("lock") || t.getBoolean("lock");
        offsetX = t.getFloat("ox");
        offsetY = t.getFloat("oy");
        offsetZ = t.getFloat("oz");
        rotX = t.getFloat("rx");
        rotY = t.getFloat("ry");
        rotZ = t.getFloat("rz");
        baseYaw = t.getFloat("yaw");
        attach = t.getInt("attach");
        anchor = t.contains("anchor") ? t.getInt("anchor") : ANCHOR_DEFAULT;
        opacity = t.contains("opacity") ? t.getFloat("opacity") : 1f;
        // Wersja 1 miała domyślnie jedną stronę i nie dało się tego zmienić – przechodzimy na dwie.
        doubleSided = !t.contains("double") || t.getInt("v") < 2 || t.getBoolean("double");
        renderRange = t.contains("range") ? t.getInt("range") : 64;
    }

    public static MediaConfig fromTag(CompoundTag t) {
        MediaConfig c = new MediaConfig();
        c.load(t);
        return c;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeNbt(save(new CompoundTag()));
    }

    public static MediaConfig read(FriendlyByteBuf buf) {
        CompoundTag t = buf.readNbt();
        return t == null ? new MediaConfig() : fromTag(t);
    }
}
