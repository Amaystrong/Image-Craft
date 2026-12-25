package com.amaystrong.mediadisplay.data;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.util.MediaFiles;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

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
    /** Domyślny zasięg rysowania nowych obrazów (bloki). */
    public static final int DEFAULT_RENDER_RANGE = 100;
    public static final int ATTACH_AIR = 0, ATTACH_FLOOR = 1, ATTACH_WALL = 2, ATTACH_CEILING = 3;
    /** Kotwica „góra-środek” – domyślna dla starszych obrazów zawieszonych pionowo pod sufitem. */
    public static final int ANCHOR_TOP_CENTER = 1;
    /** Kotwica „środek obrazu” – domyślna dla obrazów leżących płasko na podłodze lub suficie. */
    public static final int ANCHOR_CENTER = 4;

    /** Rodzaj źródła – na przyszłość (filmy). */
    public String sourceType = "image";
    /** Pełny skrót SHA-256 materiału z biblioteki albo pusty, gdy brak multimediów. */
    public String mediaId = "";

    public float scaleX = 1f;
    public float scaleY = 1f;
    /** Wytłoczenie (grubość obrazu w blokach, niezależna od X i Y); 0 – płaski obraz. Rośnie od tyłu w stronę przodu. */
    public float scaleZ;
    public static final float MAX_EXTRUDE = 16f;
    public boolean lockAspect = true;

    public float offsetX;
    public float offsetY;
    public float offsetZ;

    public float rotX;
    public float rotY;
    public float rotZ;

    /** Orientacja bazowa wyznaczana przy stawianiu (stopnie wokół osi Y świata). */
    public float baseYaw;
    /** Na czym postawiono: powietrze, podłoga, ściana (obraz przylega do ściany), sufit. */
    public int attach = ATTACH_AIR;
    /**
     * Pochylenie bazowe (stopnie wokół osi X po orientacji bazowej), wyznaczane przy stawianiu:
     * −90 – obraz leży płasko na podłodze (góra obrazu od stawiającego), +90 – płasko na suficie, 0 – pionowo.
     */
    public float basePitch;

    public int anchor = ANCHOR_DEFAULT;
    /** 0..1 */
    public float opacity = 1f;
    public boolean doubleSided = true;
    /**
     * Tył obrazu dwustronnego jak w lustrze (prawdziwe odbicie przodu). Domyślnie wyłączone – tył jest czytelny,
     * więc tekst czyta się normalnie z obu stron.
     */
    public boolean mirrorBack;
    /** 1..256 bloków */
    public int renderRange = DEFAULT_RENDER_RANGE;

    // --- Animacja GIF: wszyscy liczą fazę z tego samego czasu gry serwera ---
    public static final float MIN_ANIM_SPEED = 0.1f, MAX_ANIM_SPEED = 4f;
    /** Prędkość odtwarzania (1 = oryginalna). */
    public float animSpeed = 1f;
    public boolean animLoop = true;
    public boolean animPaused;
    /** Czas gry w ms (tick × 50), w którym animacja była na początku (0 = wspólny zegar dla wszystkich kopii). */
    public long animStart;
    /** Czas animacji w ms (przed zapętleniem) zatrzymany pauzą. */
    public long animPausedAt;

    // --- Pokaz slajdów: mediaId to pierwszy slajd, slides – kolejne; bieżący slajd z czasu gry serwera ---
    /** Najwięcej slajdów razem z pierwszym. */
    public static final int MAX_SLIDES = 32;
    public static final float MIN_SLIDE_SECONDS = 1f, MAX_SLIDE_SECONDS = 3600f, MAX_SLIDE_FADE = 10f;
    public static final float DEFAULT_SLIDE_SECONDS = 5f, DEFAULT_SLIDE_FADE = 1f;
    /** Kolejne slajdy (pełne SHA-256); lista niezmienna – zmiany przez {@link #setMediaIds}. */
    private List<String> slides = List.of();
    /** Czas jednego slajdu i przenikania na jego końcu (0 – zmiana od razu), w sekundach. */
    public float slideSeconds = DEFAULT_SLIDE_SECONDS;
    public float slideFade = DEFAULT_SLIDE_FADE;
    /** Rozciągaj slajdy na cały obszar obrazu; domyślnie zachowują proporcje i mieszczą się w nim. */
    public boolean slideStretch;

    // --- Efekty ruchu (0 = wyłączony); faza z czasu gry serwera – u wszystkich graczy taka sama ---
    public static final float MAX_SPIN = 720f, MAX_BOB = 4f, MAX_SHAKE = 0.5f, MAX_SWING = 90f;
    public static final float MIN_PERIOD = 0.2f, MAX_PERIOD = 30f;
    public static final int AXIS_X = 0, AXIS_Y = 1, AXIS_Z = 2;
    /** Obrót ciągły w °/s wokół lokalnej osi obrazu przez jego środek. */
    public float spinSpeed;
    public int spinAxis = AXIS_Y;
    /** Unoszenie w górę i w dół: wysokość w blokach i okres w sekundach. */
    public float bobHeight;
    public float bobPeriod = 2f;
    /** Drżenie: największe odchylenie w blokach. */
    public float shakeStrength;
    /** Kołysanie wokół punktu zakotwiczenia (jak wahadło): kąt w stopniach i okres. */
    public float swingAngle;
    public float swingPeriod = 2f;
    /** Pulsowanie rozmiaru: ułamek rozmiaru (0–1) i okres. */
    public float pulseAmount;
    public float pulsePeriod = 1.5f;
    /** Miganie: ułamek krycia, o jaki obraz przygasa (0–1), i okres. */
    public float fadeAmount;
    public float fadePeriod = 2f;

    // --- Wygląd: ramka i zaokrąglone rogi ---
    public static final int FRAME_STYLES = 8;
    public static final int FRAME_SOLID = 0, FRAME_DOUBLE = 1, FRAME_GRADIENT = 2, FRAME_NEON = 3,
            FRAME_DASHED = 4, FRAME_CORNERS = 5, FRAME_METALLIC = 6, FRAME_PIXEL = 7;
    public static final float MIN_FRAME = 0.005f, MAX_FRAME = 1f, MAX_FRAME_GAP = 1f;
    public static final int DEFAULT_FRAME_COLOR1 = 0xE8E8E8, DEFAULT_FRAME_COLOR2 = 0x3D7BD9;
    public static final float DEFAULT_FRAME_THICKNESS = 0.06f;
    public boolean frameOn;
    public int frameStyle = FRAME_SOLID;
    /** Kolory ramki (RGB). */
    public int frameColor1 = DEFAULT_FRAME_COLOR1;
    public int frameColor2 = DEFAULT_FRAME_COLOR2;
    /** Grubość ramki i odstęp od obrazu w blokach. */
    public float frameThickness = DEFAULT_FRAME_THICKNESS;
    public float frameGap;
    /** Krycie ramki (0–1), niezależne od krycia obrazu. */
    public float frameOpacity = 1f;
    /** Poświata wokół ramki (0–1); nie oświetla bloków. */
    public float frameGlow;
    // Animacja ramki – liczona lokalnie u każdego gracza (bez synchronizacji).
    public static final int ANIMS = 9;
    public static final int ANIM_NONE = 0, ANIM_PULSE = 1, ANIM_LIGHTS = 2, ANIM_ALARM = 3, ANIM_RAINBOW_FLOW = 4,
            ANIM_RAINBOW_CYCLE = 5, ANIM_RAINBOW_CHASE = 6, ANIM_RAINBOW_WAVE = 7, ANIM_SHIMMER = 8;
    public static final float MIN_FRAME_SPEED = 0.1f, MAX_FRAME_SPEED = 5f;
    public static final int MAX_SEGMENTS = 48, MAX_WAVES = 8, MAX_PALETTE = 8;
    public static final int DEFAULT_SEGMENTS = 12;
    public int frameAnim = ANIM_NONE;
    public float frameAnimSpeed = 1f;
    /** Ruch przeciwnie do ruchu wskazówek zegara (domyślnie zgodnie). */
    public boolean frameAnimReverse;
    /** Tęcza: liczba segmentów (pościg, światła) i liczba fal na obwodzie. */
    public int rainbowSegments = DEFAULT_SEGMENTS;
    public int rainbowWaves = 1;
    /** Własna paleta tęczy (RGB); pusta – pełne spektrum. */
    public int[] rainbowPalette = new int[0];
    /** Promień zaokrąglenia rogów jako ułamek krótszego boku obrazu (0–0,5). */
    public float cornerRadius;

    /** Obraz leży płasko (na podłodze albo na suficie). */
    public boolean flat() {
        return Math.abs(basePitch) > 45f;
    }

    /**
     * Dozwolone pochylenie bazowe dla sposobu postawienia: na podłodze −90° (płasko) albo 0° (stoi),
     * na suficie +90° (płasko) albo 0° (wisi), w pozostałych przypadkach 0°.
     */
    public static float validBasePitch(int attach, float requested) {
        if (attach == ATTACH_FLOOR) return requested < -45f ? -90f : 0f;
        if (attach == ATTACH_CEILING) return requested > 45f ? 90f : 0f;
        return 0f;
    }

    /** Domyślny punkt zakotwiczenia dla sposobu postawienia. */
    public static int defaultAnchorFor(int attach, float basePitch) {
        if (Math.abs(basePitch) > 45f) return ANCHOR_CENTER;
        return attach == ATTACH_CEILING ? ANCHOR_TOP_CENTER : ANCHOR_DEFAULT;
    }

    public int defaultAnchor() {
        return defaultAnchorFor(attach, basePitch);
    }

    public boolean hasMedia() {
        return !mediaId.isEmpty();
    }

    public boolean isSlideshow() {
        return !slides.isEmpty() && hasMedia();
    }

    public int slideCount() {
        return hasMedia() ? 1 + slides.size() : 0;
    }

    /** Materiał slajdu o numerze od 0 do {@link #slideCount()} − 1. */
    public String slideAt(int index) {
        return index == 0 ? mediaId : slides.get(index - 1);
    }

    /** Wszystkie materiały w kolejności wyświetlania; pusta lista, gdy brak multimediów. */
    public List<String> mediaIds() {
        if (!hasMedia()) return List.of();
        List<String> ids = new ArrayList<>(1 + slides.size());
        ids.add(mediaId);
        ids.addAll(slides);
        return ids;
    }

    /**
     * Nowa lista slajdów. Gdy z pokazu zostaje jeden obraz, a slajdy zachowywały proporcje, obszar zmniejsza się
     * do proporcji tego obrazu – inaczej zostałby rozciągnięty.
     *
     * @param aspect szerokość do wysokości materiału, 0 – nieznane
     */
    public void setMediaIds(List<String> ids, ToDoubleFunction<String> aspect) {
        boolean wasShow = isSlideshow();
        mediaId = ids.isEmpty() ? "" : ids.get(0);
        slides = ids.size() < 2 ? List.of() : List.copyOf(ids.subList(1, Math.min(ids.size(), MAX_SLIDES)));
        if (!wasShow || slideStretch || !hasMedia() || isSlideshow()) return;
        double a = aspect.applyAsDouble(mediaId);
        if (a <= 0.0) return;
        float[] size = contain(scaleX, scaleY, a);
        float min = (float) MediaDisplayConfig.minScale();
        scaleX = Math.max(min, size[0]);
        scaleY = Math.max(min, size[1]);
    }

    /** Usuwa wskazane materiały; false, gdy żadnego z nich tu nie było. */
    public boolean removeMedia(Predicate<String> gone, ToDoubleFunction<String> aspect) {
        List<String> ids = mediaIds();
        List<String> left = ids.stream().filter(gone.negate()).toList();
        if (left.size() == ids.size()) return false;
        setMediaIds(left, aspect);
        return true;
    }

    /** Największy prostokąt {szerokość, wysokość} o podanych proporcjach mieszczący się w obszarze w × h. */
    public static float[] contain(float w, float h, double aspect) {
        return w > h * aspect ? new float[]{(float) (h * aspect), h} : new float[]{w, (float) (w / aspect)};
    }

    /** Pozioma pozycja kotwicy na obrazie: 0 = lewa krawędź, 1 = prawa. */
    public float anchorU() {
        return (anchor % 3) * 0.5f;
    }

    /** Pionowa pozycja kotwicy na obrazie: 0 = dolna krawędź, 1 = górna. */
    public float anchorV() {
        return 1f - (anchor / 3) * 0.5f;
    }

    /** Domyślna konfiguracja dla materiału: proporcje obrazu, dłuższy bok 2 bloki. */
    public static MediaConfig defaultFor(MediaEntry e) {
        MediaConfig c = new MediaConfig();
        c.mediaId = e.id();
        c.applyDefaultSize(e.width(), e.height());
        return c.sanitize();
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

    /**
     * Zmiana materiału z zachowaniem reszty konfiguracji. Bez wcześniejszego materiału – rozmiar domyślny;
     * przy blokadzie proporcji wysokość dopasowuje się do nowego obrazu (szerokość bez zmian).
     */
    public void switchMedia(String newMediaId, int width, int height) {
        boolean hadMedia = hasMedia();
        mediaId = newMediaId;
        sourceType = "image";
        if (!hadMedia) {
            applyDefaultSize(width, height);
            return;
        }
        if (!lockAspect) return;
        float min = (float) MediaDisplayConfig.minScale();
        float max = (float) MediaDisplayConfig.maxScale();
        float r = (float) Math.max(1, height) / Math.max(1, width);
        float sx = scaleX;
        float sy = sx * r;
        if (sy > max) {
            sy = max;
            sx = sy / r;
        }
        if (sy < min) {
            sy = min;
            sx = sy / r;
        }
        scaleX = Mth.clamp(sx, min, max);
        scaleY = Mth.clamp(sy, min, max);
    }

    /** Ustawienia presetu (bez orientacji bazowej i sposobu postawienia – te wynikają z miejsca). */
    public void applyPreset(MediaConfig p) {
        float yaw = baseYaw, pitch = basePitch;
        int att = attach;
        boolean defaultAnchor = p.anchor == p.defaultAnchor();
        load(p.save(new CompoundTag()));
        baseYaw = yaw;
        basePitch = pitch;
        attach = att;
        if (defaultAnchor) anchor = defaultAnchor(); // „domyślny” punkt – domyślny dla tego miejsca
    }

    /** Konfiguracja do zapisania w presecie: bez orientacji bazowej i sposobu postawienia. */
    public MediaConfig forPreset() {
        MediaConfig c = copy();
        c.baseYaw = 0f;
        c.basePitch = 0f;
        c.attach = ATTACH_AIR;
        if (anchor == defaultAnchor()) c.anchor = ANCHOR_DEFAULT; // domyślny punkt zostaje „domyślny” w nowym miejscu
        return c;
    }

    public MediaConfig copy() {
        MediaConfig c = new MediaConfig();
        c.load(save(new CompoundTag()));
        return c;
    }

    /**
     * Konfiguracja do ponownego postawienia: orientacja od nowa, ręczne obroty X/Y/Z wracają do 0°
     * (poza presetem, który zapamiętuje obroty).
     */
    public MediaConfig copyForPlacement(float newBaseYaw, int newAttach, float newBasePitch, boolean keepRotations) {
        MediaConfig c = copy();
        boolean defaultAnchor = anchor == defaultAnchor();
        if (!keepRotations) {
            c.rotX = 0f;
            c.rotY = 0f;
            c.rotZ = 0f;
        }
        c.baseYaw = newBaseYaw;
        c.attach = newAttach;
        c.basePitch = validBasePitch(newAttach, newBasePitch);
        if (defaultAnchor) {
            c.anchor = c.defaultAnchor(); // np. płasko na podłodze obraz leży środkiem na klikniętym bloku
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
        scaleZ = clampFinite(scaleZ, 0f, MAX_EXTRUDE, 0f);
        offsetX = clampFinite(offsetX, -maxO, maxO, 0f);
        offsetY = clampFinite(offsetY, -maxO, maxO, 0f);
        offsetZ = clampFinite(offsetZ, -maxO, maxO, 0f);
        rotX = wrap(rotX);
        rotY = wrap(rotY);
        rotZ = wrap(rotZ);
        baseYaw = wrap(baseYaw);
        basePitch = Mth.clamp(wrap(basePitch), -90f, 90f);
        anchor = Mth.clamp(anchor, 0, 8);
        attach = Mth.clamp(attach, ATTACH_AIR, ATTACH_CEILING);
        opacity = clampFinite(opacity, 0f, 1f, 1f);
        renderRange = Mth.clamp(renderRange, 1, MediaDisplayConfig.maxRenderRange());
        animSpeed = clampFinite(animSpeed, MIN_ANIM_SPEED, MAX_ANIM_SPEED, 1f);
        animPausedAt = Math.max(0L, animPausedAt);
        spinSpeed = clampFinite(spinSpeed, -MAX_SPIN, MAX_SPIN, 0f);
        spinAxis = Mth.clamp(spinAxis, AXIS_X, AXIS_Z);
        bobHeight = clampFinite(bobHeight, 0f, MAX_BOB, 0f);
        bobPeriod = clampFinite(bobPeriod, MIN_PERIOD, MAX_PERIOD, 2f);
        shakeStrength = clampFinite(shakeStrength, 0f, MAX_SHAKE, 0f);
        swingAngle = clampFinite(swingAngle, 0f, MAX_SWING, 0f);
        swingPeriod = clampFinite(swingPeriod, MIN_PERIOD, MAX_PERIOD, 2f);
        pulseAmount = clampFinite(pulseAmount, 0f, 1f, 0f);
        pulsePeriod = clampFinite(pulsePeriod, MIN_PERIOD, MAX_PERIOD, 1.5f);
        fadeAmount = clampFinite(fadeAmount, 0f, 1f, 0f);
        fadePeriod = clampFinite(fadePeriod, MIN_PERIOD, MAX_PERIOD, 2f);
        frameStyle = Mth.clamp(frameStyle, 0, FRAME_STYLES - 1);
        frameColor1 &= 0xFFFFFF;
        frameColor2 &= 0xFFFFFF;
        frameThickness = clampFinite(frameThickness, MIN_FRAME, MAX_FRAME, DEFAULT_FRAME_THICKNESS);
        frameGap = clampFinite(frameGap, 0f, MAX_FRAME_GAP, 0f);
        frameOpacity = clampFinite(frameOpacity, 0f, 1f, 1f);
        frameGlow = clampFinite(frameGlow, 0f, 1f, 0f);
        cornerRadius = clampFinite(cornerRadius, 0f, 0.5f, 0f);
        frameAnim = Mth.clamp(frameAnim, 0, ANIMS - 1);
        frameAnimSpeed = clampFinite(frameAnimSpeed, MIN_FRAME_SPEED, MAX_FRAME_SPEED, 1f);
        rainbowSegments = Mth.clamp(rainbowSegments, 2, MAX_SEGMENTS);
        rainbowWaves = Mth.clamp(rainbowWaves, 1, MAX_WAVES);
        if (rainbowPalette == null) rainbowPalette = new int[0];
        if (rainbowPalette.length > MAX_PALETTE) rainbowPalette = java.util.Arrays.copyOf(rainbowPalette, MAX_PALETTE);
        for (int i = 0; i < rainbowPalette.length; i++) rainbowPalette[i] &= 0xFFFFFF;
        if (!mediaId.isEmpty() && !MediaFiles.isValidId(mediaId)) {
            mediaId = "";
        }
        slides = slides.stream().filter(MediaFiles::isValidId).limit(MAX_SLIDES - 1).toList();
        if (mediaId.isEmpty() && !slides.isEmpty()) {
            mediaId = slides.get(0);
            slides = List.copyOf(slides.subList(1, slides.size()));
        }
        slideSeconds = clampFinite(slideSeconds, MIN_SLIDE_SECONDS, MAX_SLIDE_SECONDS, DEFAULT_SLIDE_SECONDS);
        slideFade = clampFinite(slideFade, 0f, MAX_SLIDE_FADE, DEFAULT_SLIDE_FADE);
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
        if (scaleZ > 0f) t.putFloat("sz", scaleZ);
        t.putBoolean("lock", lockAspect);
        t.putFloat("ox", offsetX);
        t.putFloat("oy", offsetY);
        t.putFloat("oz", offsetZ);
        t.putFloat("rx", rotX);
        t.putFloat("ry", rotY);
        t.putFloat("rz", rotZ);
        t.putFloat("yaw", baseYaw);
        t.putFloat("pitch", basePitch);
        t.putInt("attach", attach);
        t.putInt("anchor", anchor);
        t.putFloat("opacity", opacity);
        t.putBoolean("double", doubleSided);
        t.putBoolean("mirror", mirrorBack);
        t.putInt("range", renderRange);
        t.putFloat("aspeed", animSpeed);
        t.putBoolean("aloop", animLoop);
        t.putBoolean("apause", animPaused);
        t.putLong("astart", animStart);
        t.putLong("apos", animPausedAt);
        t.putFloat("fxspin", spinSpeed);
        t.putInt("fxaxis", spinAxis);
        t.putFloat("fxbob", bobHeight);
        t.putFloat("fxbobp", bobPeriod);
        t.putFloat("fxshake", shakeStrength);
        t.putFloat("fxswing", swingAngle);
        t.putFloat("fxswingp", swingPeriod);
        t.putFloat("fxpulse", pulseAmount);
        t.putFloat("fxpulsep", pulsePeriod);
        t.putFloat("fxfade", fadeAmount);
        t.putFloat("fxfadep", fadePeriod);
        if (frameOn) t.putBoolean("fon", true);
        if (frameStyle != FRAME_SOLID) t.putInt("fst", frameStyle);
        if (frameColor1 != DEFAULT_FRAME_COLOR1) t.putInt("fc1", frameColor1);
        if (frameColor2 != DEFAULT_FRAME_COLOR2) t.putInt("fc2", frameColor2);
        if (frameThickness != DEFAULT_FRAME_THICKNESS) t.putFloat("fth", frameThickness);
        if (frameGap > 0f) t.putFloat("fgap", frameGap);
        if (frameOpacity != 1f) t.putFloat("fop", frameOpacity);
        if (frameGlow > 0f) t.putFloat("fgl", frameGlow);
        if (cornerRadius > 0f) t.putFloat("crad", cornerRadius);
        if (frameAnim != ANIM_NONE) t.putInt("fan", frameAnim);
        if (frameAnimSpeed != 1f) t.putFloat("fas", frameAnimSpeed);
        if (frameAnimReverse) t.putBoolean("far", true);
        if (rainbowSegments != DEFAULT_SEGMENTS) t.putInt("rseg", rainbowSegments);
        if (rainbowWaves != 1) t.putInt("rwav", rainbowWaves);
        if (rainbowPalette.length > 0) t.putIntArray("rpal", rainbowPalette.clone());
        if (!slides.isEmpty()) t.putByteArray("slides", packIds(slides));
        if (slideSeconds != DEFAULT_SLIDE_SECONDS) t.putFloat("slsec", slideSeconds);
        if (slideFade != DEFAULT_SLIDE_FADE) t.putFloat("slfade", slideFade);
        if (slideStretch) t.putBoolean("slfill", true);
        return t;
    }

    public void load(CompoundTag t) {
        sourceType = t.contains("type") ? t.getString("type") : "image";
        mediaId = t.getString("media");
        scaleX = t.contains("sx") ? t.getFloat("sx") : 1f;
        scaleY = t.contains("sy") ? t.getFloat("sy") : 1f;
        scaleZ = t.getFloat("sz");
        lockAspect = !t.contains("lock") || t.getBoolean("lock");
        offsetX = t.getFloat("ox");
        offsetY = t.getFloat("oy");
        offsetZ = t.getFloat("oz");
        rotX = t.getFloat("rx");
        rotY = t.getFloat("ry");
        rotZ = t.getFloat("rz");
        baseYaw = t.getFloat("yaw");
        basePitch = t.getFloat("pitch"); // brak klucza (starsze obrazy) = pionowo
        attach = t.getInt("attach");
        anchor = t.contains("anchor") ? t.getInt("anchor") : ANCHOR_DEFAULT;
        opacity = t.contains("opacity") ? t.getFloat("opacity") : 1f;
        // Wersja 1 miała domyślnie jedną stronę i nie dało się tego zmienić – przechodzimy na dwie.
        doubleSided = !t.contains("double") || t.getInt("v") < 2 || t.getBoolean("double");
        mirrorBack = t.getBoolean("mirror");
        renderRange = t.contains("range") ? t.getInt("range") : DEFAULT_RENDER_RANGE;
        animSpeed = t.contains("aspeed") ? t.getFloat("aspeed") : 1f;
        animLoop = !t.contains("aloop") || t.getBoolean("aloop");
        animPaused = t.getBoolean("apause");
        animStart = t.getLong("astart");
        animPausedAt = t.getLong("apos");
        spinSpeed = t.getFloat("fxspin");
        spinAxis = t.contains("fxaxis") ? t.getInt("fxaxis") : AXIS_Y;
        bobHeight = t.getFloat("fxbob");
        bobPeriod = t.contains("fxbobp") ? t.getFloat("fxbobp") : 2f;
        shakeStrength = t.getFloat("fxshake");
        swingAngle = t.getFloat("fxswing");
        swingPeriod = t.contains("fxswingp") ? t.getFloat("fxswingp") : 2f;
        pulseAmount = t.getFloat("fxpulse");
        pulsePeriod = t.contains("fxpulsep") ? t.getFloat("fxpulsep") : 1.5f;
        fadeAmount = t.getFloat("fxfade");
        fadePeriod = t.contains("fxfadep") ? t.getFloat("fxfadep") : 2f;
        frameOn = t.getBoolean("fon");
        frameStyle = t.getInt("fst");
        frameColor1 = t.contains("fc1") ? t.getInt("fc1") : DEFAULT_FRAME_COLOR1;
        frameColor2 = t.contains("fc2") ? t.getInt("fc2") : DEFAULT_FRAME_COLOR2;
        frameThickness = t.contains("fth") ? t.getFloat("fth") : DEFAULT_FRAME_THICKNESS;
        frameGap = t.getFloat("fgap");
        frameOpacity = t.contains("fop") ? t.getFloat("fop") : 1f;
        frameGlow = t.getFloat("fgl");
        cornerRadius = t.getFloat("crad");
        frameAnim = t.getInt("fan");
        frameAnimSpeed = t.contains("fas") ? t.getFloat("fas") : 1f;
        frameAnimReverse = t.getBoolean("far");
        rainbowSegments = t.contains("rseg") ? t.getInt("rseg") : DEFAULT_SEGMENTS;
        rainbowWaves = t.contains("rwav") ? t.getInt("rwav") : 1;
        int[] pal = t.getIntArray("rpal");
        rainbowPalette = pal.length > MAX_PALETTE ? java.util.Arrays.copyOf(pal, MAX_PALETTE) : pal.clone();
        slides = unpackIds(t.getByteArray("slides"));
        slideSeconds = t.contains("slsec") ? t.getFloat("slsec") : DEFAULT_SLIDE_SECONDS;
        slideFade = t.contains("slfade") ? t.getFloat("slfade") : DEFAULT_SLIDE_FADE;
        slideStretch = t.getBoolean("slfill");
    }

    private static final int ID_BYTES = 32;

    /** Skróty SHA-256 zapisane bajtami – dwa razy krócej niż tekstem (dane idą do graczy z każdym blokiem). */
    private static byte[] packIds(List<String> ids) {
        byte[] out = new byte[ids.size() * ID_BYTES];
        int n = 0;
        for (String id : ids) {
            if (!MediaFiles.isValidId(id)) continue;
            System.arraycopy(HexFormat.of().parseHex(id), 0, out, ID_BYTES * n++, ID_BYTES);
        }
        return n == ids.size() ? out : Arrays.copyOf(out, n * ID_BYTES);
    }

    private static List<String> unpackIds(byte[] packed) {
        int n = Math.min(packed.length / ID_BYTES, MAX_SLIDES - 1);
        if (n == 0) return List.of();
        List<String> ids = new ArrayList<>(n);
        for (int i = 0; i < n; i++) ids.add(HexFormat.of().formatHex(packed, i * ID_BYTES, (i + 1) * ID_BYTES));
        return List.copyOf(ids);
    }

    /** Czy włączony jest jakikolwiek efekt ruchu. */
    public boolean hasEffects() {
        return spinSpeed != 0f || bobHeight > 0f || shakeStrength > 0f || swingAngle > 0f || pulseAmount > 0f || fadeAmount > 0f;
    }

    /** Czas animacji w ms (bez zapętlenia) dla podanego czasu gry w tickach. */
    public long animElapsedMs(double gameTicks) {
        if (animPaused) return animPausedAt;
        return Math.max(0L, (long) ((gameTicks * 50.0 - animStart) * animSpeed));
    }

    /** Pauza / wznowienie bez przeskoku klatki. */
    public void setAnimPaused(boolean paused, double gameTicks) {
        if (paused == animPaused) return;
        if (paused) {
            animPausedAt = animElapsedMs(gameTicks);
            animPaused = true;
        } else {
            animPaused = false;
            animStart = startFor(animPausedAt, animSpeed, gameTicks);
        }
    }

    /** Zmiana prędkości bez przeskoku klatki. */
    public void setAnimSpeed(float speed, double gameTicks) {
        float s = Mth.clamp(speed, MIN_ANIM_SPEED, MAX_ANIM_SPEED);
        if (!animPaused) {
            long elapsed = animElapsedMs(gameTicks);
            animSpeed = s;
            animStart = startFor(elapsed, s, gameTicks);
        } else {
            animSpeed = s;
        }
    }

    /** Od pierwszej klatki (także po zatrzymaniu na ostatniej bez zapętlenia). */
    public void restartAnim(double gameTicks) {
        animPaused = false;
        animPausedAt = 0L;
        animStart = (long) Math.floor(gameTicks * 50.0);
    }

    private static long startFor(long elapsedMs, float speed, double gameTicks) {
        return Math.round(gameTicks * 50.0 - elapsedMs / (double) speed);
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
