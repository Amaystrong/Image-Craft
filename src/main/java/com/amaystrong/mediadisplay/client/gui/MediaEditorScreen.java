package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.client.ClientUpload;
import com.amaystrong.mediadisplay.client.EditorCamera;
import com.amaystrong.mediadisplay.client.SlideShow;
import com.amaystrong.mediadisplay.client.cache.ClientPrefs;
import com.amaystrong.mediadisplay.client.texture.AnimClock;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.ClientPresets;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.Preset;
import com.amaystrong.mediadisplay.network.CloseEditorPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.PresetSavePacket;
import com.amaystrong.mediadisplay.network.UpdateMountPacket;
import com.amaystrong.mediadisplay.server.PresetLibrary;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * Centralny edytor wystąpienia (PPM z Media Item na obrazie): podgląd 3D po lewej, konfiguracja w zakładkach po prawej.
 * Bez przycisków Zapisz/Anuluj – autozapis (do 20 aktualizacji/s w trakcie przeciągania, wartość końcowa po puszczeniu
 * LPM i przy zamknięciu). Historia CTRL+Z / CTRL+SHIFT+Z: 10 operacji, czyszczona po wyjściu z edytora.
 */
public class MediaEditorScreen extends Screen {
    private static final int HISTORY_LIMIT = 10;
    private static final long SEND_INTERVAL_MS = 50;
    private static final long HEARTBEAT_MS = 10_000;
    private static final int LOCK_GRACE_TICKS = 40;

    private static final int C_WINDOW = 0xF2161A21;
    private static final int C_BORDER = 0xFF2E3440;
    private static final int C_TEXT = 0xFFE6EAF0;
    private static final int C_MUTED = 0xFF8E98A6;
    private static final int C_HEADER = 0xFFB8C2CF;
    private static final int C_ACCENT = 0xFF4CAF50;
    private static final int C_ERROR = StatusLine.C_ERROR;
    private static final int C_OK_TEXT = 0xFF9BE39E;
    private static final int C_X = 0xFFFF5A5A, C_Y = 0xFF5AD25A, C_Z = 0xFF5A9BFF;
    /** Największy rozmiar okna edytora (piksele GUI); na małym ekranie okno się zmniejsza. */
    private static final int WIN_W = 620, WIN_H = 340;
    /** Szerokość panelu ustawień przy dużym oknie. */
    private static final int PANEL_W = 244;
    /** SHIFT przy obrotach przyciąga kąt do wielokrotności 15°. */
    private static final double ROT_SNAP = 15.0;
    private static final int ROW_H = 11;
    private static final int ROW_STEP = 13;
    private static final int HEADER_STEP = 12;

    private enum Tab {
        MEDIA("media"), SLIDES("slides"), TRANSFORM("transform"), APPEARANCE("appearance"), ANIMATION("animation"), LIBRARY("library");

        final Component title;

        Tab(String key) {
            this.title = Component.translatable("gui.mediadisplay.tab." + key);
        }
    }

    private record UiText(int x, int y, int w, Supplier<Component> text, int color) {}

    @Nullable
    private static MediaEditorScreen current;
    private static Tab lastTab = Tab.TRANSFORM;
    /** Podzakładka Wyglądu: 0 – Ramka, 1 – Obraz. */
    private static int appearanceSub;
    /** Który kolor ramki edytuje próbnik (1 albo 2). */
    private static int colorTarget = 1;
    /** Czy próbnik koloru jest rozwinięty (po kliknięciu Koloru 1 albo 2). */
    private static boolean colorOpen;
    @Nullable
    private ColorPicker picker;
    /** Ostatnie HSV edytowanego koloru – odcień nie ginie przy szarościach. */
    private int hsvRgb = -1;
    private final float[] hsv = new float[3];

    private final BlockPos pos;
    private final MediaConfig working;
    private final Deque<MediaConfig> undo = new ArrayDeque<>();
    private final Deque<MediaConfig> redo = new ArrayDeque<>();
    @Nullable
    private MediaConfig opSnapshot;
    private float opAspect = 1f;
    private CompoundTag lastSentTag;
    private boolean dirty;
    private long lastSendMs;
    private long lastHeartbeatMs;
    private boolean closed;
    /** Otwarte okno podrzędne (biblioteka) – edytor dalej trzyma blokadę i autozapis. */
    private boolean suspended;
    private int ticksOpen;
    /** Numer ostatniej wysłanej aktualizacji (korekta serwera dotyczy tylko najnowszej). */
    private int sendSeq;
    @Nullable
    private MediaConfig deferredCorrection;
    private int deferredSeq;

    private Tab tab;
    private final EditorPreview preview = new EditorPreview();
    private final List<DragNumberField> fields = new ArrayList<>();
    private final Map<DragNumberField, EditorMath.AxisKind> fieldAxes = new HashMap<>();
    private final List<UiText> texts = new ArrayList<>();
    private final List<int[]> tabRects = new ArrayList<>();
    @Nullable
    private EditBox urlBox;
    private String urlText = "";
    @Nullable
    private LibraryGrid grid;
    @Nullable
    private EditBox presetBox;
    private String presetName = "";
    /** Menu PPM na miniaturze w bibliotece (np. „Kopiuj ścieżkę”). */
    @Nullable
    private ContextMenu menu;
    /** Wybór tyłu obrazu (czytelny / lustrzany) – aktywny tylko przy dwóch stronach. */
    @Nullable
    private FlatButton backReadable, backMirrored;

    /** Wybrany slajd w zakładce Slajdy i przyciski, które go dotyczą. */
    private int selectedSlide;
    @Nullable
    private FlatButton slideEarlier, slideLater, slideRemove;

    private final PendingImport pending = new PendingImport();
    /** Czy zakładka Animacja została zbudowana dla GIF-a (zmiana materiału przebudowuje ją). */
    private boolean animTabGif;

    private int winX, winY, winW, winH;
    private int panelX, panelY, panelW, panelH;
    /** Przewijanie panelu ustawień (zakładki dłuższe niż panel). */
    private int panelScroll, panelContentH;
    private final List<AbstractWidget> scrollWidgets = new ArrayList<>();
    private final List<Integer> scrollBaseY = new ArrayList<>();

    private MediaEditorScreen(BlockPos pos, MediaConfig config) {
        super(Component.translatable("gui.mediadisplay.title"));
        this.pos = pos.immutable();
        this.working = config.copy();
        this.lastSentTag = working.save(new CompoundTag());
        this.tab = working.hasMedia() ? lastTab : Tab.MEDIA;
    }

    /** Serwer przyznał blokadę edycji – otwórz edytor. */
    public static void open(BlockPos pos, MediaConfig config) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            if (mc.getConnection() != null) ModNetwork.CHANNEL.sendToServer(new CloseEditorPacket(pos, false));
            return;
        }
        mc.setScreen(new MediaEditorScreen(pos, config));
    }

    @Nullable
    public static MediaEditorScreen current() {
        return current;
    }

    public BlockPos pos() {
        return pos;
    }

    public MediaConfig working() {
        return working;
    }

    public EditorPreview preview() {
        return preview;
    }

    private void setStatus(Component message, int color) {
        StatusLine.post(message, color);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================== układ

    @Override
    protected void init() {
        UiScale.apply(this);
        current = this;
        suspended = false;
        preview.setEdits(previewEdits);
        MountTracker.setEditing(pos);
        applyPreview();

        fields.clear();
        fieldAxes.clear();
        texts.clear();
        tabRects.clear();
        urlBox = null;
        grid = null;
        presetBox = null;
        backReadable = null;
        backMirrored = null;
        slideEarlier = null;
        slideLater = null;
        slideRemove = null;
        menu = null;
        if (picker != null) picker.finish();
        picker = null;

        winW = Math.min(width - 12, WIN_W);
        winH = Math.min(height - 10, WIN_H);
        winX = (width - winW) / 2;
        winY = (height - winH) / 2;

        // Zakładki – szerokość proporcjonalna do nazwy.
        int tabsY = winY + 17;
        int avail = winW - 12;
        int labels = 0;
        for (Tab t : Tab.values()) labels += font.width(t.title);
        int pad = Math.max(4, (avail - labels) / Tab.values().length);
        int tx = winX + 6;
        for (Tab t : Tab.values()) {
            int tw = font.width(t.title) + pad;
            tabRects.add(new int[]{tx, tabsY, tw, 13});
            tx += tw;
        }

        int bodyY = tabsY + 18;
        int footerY = winY + winH - 12;
        int bodyH = footerY - 4 - bodyY;
        // Panel ustawień ma stałą szerokość, cała reszta okna to podgląd.
        int previewW = Math.max(Math.max(110, (int) (winW * 0.42f)), winW - 20 - PANEL_W);
        preview.setBounds(winX + 6, bodyY, previewW, bodyH);
        panelX = winX + 6 + previewW + 8;
        panelY = bodyY;
        panelW = winX + winW - 6 - panelX;
        panelH = bodyH;

        int before = children().size();
        switch (tab) {
            case MEDIA -> initMedia();
            case SLIDES -> initSlides();
            case TRANSFORM -> initTransform();
            case APPEARANCE -> initAppearance();
            case ANIMATION -> initAnimation();
            case LIBRARY -> initLibrary();
        }
        setupScroll(before);
    }

    /** Zakładki Transformacja i Animacja przewijają się kółkiem myszy, gdy nie mieszczą się w panelu. */
    private void setupScroll(int firstChild) {
        scrollWidgets.clear();
        scrollBaseY.clear();
        panelContentH = 0;
        if (tab != Tab.TRANSFORM && tab != Tab.ANIMATION && tab != Tab.APPEARANCE) {
            panelScroll = 0;
            return;
        }
        int bottom = panelY;
        List<? extends GuiEventListener> kids = children();
        for (int i = firstChild; i < kids.size(); i++) {
            if (kids.get(i) instanceof AbstractWidget w) {
                scrollWidgets.add(w);
                scrollBaseY.add(w.getY());
                bottom = Math.max(bottom, w.getY() + w.getHeight());
            }
        }
        for (UiText t : texts) {
            int lines = t.w() <= 0 ? 1 : Math.max(1, font.split(t.text().get(), t.w()).size());
            bottom = Math.max(bottom, t.y() + lines * 10);
        }
        panelContentH = bottom - panelY + 2;
        applyScroll();
    }

    private int maxScroll() {
        return Math.max(0, panelContentH - panelH);
    }

    private void applyScroll() {
        panelScroll = Mth.clamp(panelScroll, 0, maxScroll());
        for (int i = 0; i < scrollWidgets.size(); i++) {
            AbstractWidget w = scrollWidgets.get(i);
            int y = scrollBaseY.get(i) - panelScroll;
            w.setY(y);
            w.visible = y >= panelY - 3 && y + w.getHeight() <= panelY + panelH;
        }
    }

    private void switchTab(Tab t) {
        if (t == tab) return;
        releaseFields();
        tab = t;
        lastTab = t;
        panelScroll = 0;
        rebuildWidgets();
    }

    private void header(int x, int y, String key) {
        texts.add(new UiText(x, y, 0, () -> Component.translatable(key), C_HEADER));
    }

    private int info(int x, int y, int w, Supplier<Component> text, int color) {
        texts.add(new UiText(x, y, w, text, color));
        int lines = font.split(text.get(), w).size();
        return y + Math.max(1, lines) * 10;
    }

    private DragNumberField field(int x, int y, int w, String label, int color, int labelWidth, @Nullable EditorMath.AxisKind axis,
                                  DoubleSupplier getter, DoubleConsumer setter, double sensitivity, double step,
                                  double min, double max, DoubleSupplier reset, boolean wrap, String format, String unit) {
        DragNumberField f = new DragNumberField(x, y, w, ROW_H, Component.literal(label), color, labelWidth, getter, setter,
                sensitivity, step, min, max, reset, wrap, format, unit, fieldListener);
        fields.add(f);
        if (axis != null) fieldAxes.put(f, axis);
        addRenderableWidget(f);
        return f;
    }

    private void initTransform() {
        double minS = MediaDisplayConfig.minScale(), maxS = MediaDisplayConfig.maxScale();
        double maxO = MediaDisplayConfig.maxOffset();
        int need = 5 * HEADER_STEP + 10 * ROW_STEP + 8 + AnchorSelector.SIZE;
        boolean twoCols = panelH < need;
        int colW = twoCols ? (panelW - 8) / 2 : panelW;
        int x = panelX, y = panelY;

        header(x, y, "gui.mediadisplay.scale");
        addRenderableWidget(new FlatButton(x + colW - 70, y - 2, 70, 11,
                () -> Component.translatable(working.lockAspect ? "gui.mediadisplay.aspect_on" : "gui.mediadisplay.aspect_off"),
                () -> change(() -> working.lockAspect = !working.lockAspect), () -> working.lockAspect));
        y += HEADER_STEP;
        field(x, y, colW, "X", C_X, 12, EditorMath.AxisKind.SCALE_X, () -> working.scaleX, v -> setScale(true, v),
                0.01, 1, minS, maxS, () -> defaultScale(true), false, "%.2f", "");
        y += ROW_STEP;
        field(x, y, colW, "Y", C_Y, 12, EditorMath.AxisKind.SCALE_Y, () -> working.scaleY, v -> setScale(false, v),
                0.01, 1, minS, maxS, () -> defaultScale(false), false, "%.2f", "");
        y += ROW_STEP;
        // Z – wytłoczenie (grubość), niezależne od X i Y i od blokady proporcji.
        field(x, y, colW, "Z", C_Z, 12, EditorMath.AxisKind.SCALE_Z, () -> working.scaleZ, v -> working.scaleZ = (float) v,
                0.005, 0.1, 0, MediaConfig.MAX_EXTRUDE, () -> 0, false, "%.2f", "");
        y += ROW_STEP + 2;

        header(x, y, "gui.mediadisplay.offset");
        y += HEADER_STEP;
        field(x, y, colW, "X", C_X, 12, EditorMath.AxisKind.OFFSET_X, () -> working.offsetX, v -> working.offsetX = (float) v,
                0.01, 1, -maxO, maxO, () -> 0, false, "%.2f", "");
        y += ROW_STEP;
        field(x, y, colW, "Y", C_Y, 12, EditorMath.AxisKind.OFFSET_Y, () -> working.offsetY, v -> working.offsetY = (float) v,
                0.01, 1, -maxO, maxO, () -> 0, false, "%.2f", "");
        y += ROW_STEP;
        field(x, y, colW, "Z", C_Z, 12, EditorMath.AxisKind.OFFSET_Z, () -> working.offsetZ, v -> working.offsetZ = (float) v,
                0.01, 1, -maxO, maxO, () -> 0, false, "%.2f", "");
        y += ROW_STEP + 2;

        int leftBottom = y;
        if (twoCols) {
            x = panelX + colW + 8;
            y = panelY;
        }
        header(x, y, "gui.mediadisplay.rotation");
        y += HEADER_STEP;
        field(x, y, colW, "X", C_X, 12, EditorMath.AxisKind.ROT_X, () -> working.rotX, v -> working.rotX = (float) v,
                0.5, 1, -180, 180, () -> 0, true, "%.1f", "°").shiftSnap(ROT_SNAP);
        y += ROW_STEP;
        field(x, y, colW, "Y", C_Y, 12, EditorMath.AxisKind.ROT_Y, () -> working.rotY, v -> working.rotY = (float) v,
                0.5, 1, -180, 180, () -> 0, true, "%.1f", "°").shiftSnap(ROT_SNAP);
        y += ROW_STEP;
        field(x, y, colW, "Z", C_Z, 12, EditorMath.AxisKind.ROT_Z, () -> working.rotZ, v -> working.rotZ = (float) v,
                0.5, 1, -180, 180, () -> 0, true, "%.1f", "°").shiftSnap(ROT_SNAP);
        y += ROW_STEP + 2;

        header(x, y, "gui.mediadisplay.opacity");
        y += HEADER_STEP;
        field(x, y, colW, "", C_TEXT, 0, null, () -> working.opacity * 100.0, v -> working.opacity = (float) (v / 100.0),
                0.5, 1, 0, 100, () -> 100, false, "%.0f", "%");
        y += ROW_STEP + 2;

        // Punkt zakotwiczenia na całą szerokość panelu, pod kolumnami.
        x = panelX;
        y = Math.max(y, leftBottom);
        header(x, y, "gui.mediadisplay.anchor");
        y += HEADER_STEP;
        addRenderableWidget(new AnchorSelector(x, y, () -> working.anchor, this::pickAnchor));
        // Obok punktu zakotwiczenia: strony obrazu (jeden przełącznik) i zasięg; opisy w podpowiedziach.
        int rx = x + AnchorSelector.SIZE + 10, rw = panelW - AnchorSelector.SIZE - 10;
        // Etykiety „Strony” i „Zasięg” w jednej kolumnie, obok nich trzy segmenty i pole zasięgu.
        Component sidesLabel = Component.translatable("gui.mediadisplay.sides");
        Component rangeLabel = Component.translatable("gui.mediadisplay.range_short");
        int lw = Math.max(font.width(sidesLabel), font.width(rangeLabel)) + 4;
        texts.add(new UiText(rx, y + 2, 0, () -> sidesLabel, C_TEXT));
        int sx = rx + lw, sw = rw - lw, gap = 2;
        int segW = (sw - 2 * gap) / 3;
        String[] keys = {"one", "two", "mirror"};
        for (int i = 0; i < 3; i++) {
            int mode = i;
            int bx = sx + i * (segW + gap);
            FlatButton seg = addRenderableWidget(new FlatButton(bx, y, i == 2 ? sx + sw - bx : segW, 12,
                    () -> Component.translatable("gui.mediadisplay.sides_seg." + keys[mode]),
                    () -> change(() -> {
                        working.doubleSided = mode > 0;
                        working.mirrorBack = mode == 2;
                    }), () -> sidesMode() == mode));
            seg.setTooltip(Tooltip.create(Component.translatable("gui.mediadisplay.sides_seg." + keys[mode] + ".tip")));
        }
        DragNumberField range = field(rx, y + 17, rw, rangeLabel.getString(), C_TEXT, lw, null,
                () -> working.renderRange, v -> working.renderRange = (int) Math.round(v),
                0.5, 1, 1, MediaDisplayConfig.maxRenderRange(), () -> MediaConfig.DEFAULT_RENDER_RANGE, false, "%.0f", " bl.");
        range.setTooltip(Tooltip.create(Component.translatable("gui.mediadisplay.range_tip", (int) MediaDisplay.EDIT_RANGE)));
    }

    /** 0 – jedna strona, 1 – dwie (tył czytelny), 2 – dwie (tył lustrzany). */
    private int sidesMode() {
        return !working.doubleSided ? 0 : working.mirrorBack ? 2 : 1;
    }

    private static final String[] FRAME_STYLE_KEYS = {"solid", "double", "gradient", "neon", "dashed", "corners", "metallic", "pixel"};

    /** Wygląd: podzakładki Ramka i Obraz. */
    private void initAppearance() {
        int x = panelX, y = panelY;
        int half = (panelW - 4) / 2;
        int third = (panelW - 8) / 3;
        addRenderableWidget(new FlatButton(x, y, third, 12, () -> Component.translatable("gui.mediadisplay.look.frame"),
                () -> switchSub(0), () -> appearanceSub == 0));
        addRenderableWidget(new FlatButton(x + third + 4, y, third, 12, () -> Component.translatable("gui.mediadisplay.look.anim"),
                () -> switchSub(2), () -> appearanceSub == 2));
        addRenderableWidget(new FlatButton(x + 2 * (third + 4), y, panelW - 2 * (third + 4), 12, () -> Component.translatable("gui.mediadisplay.look.image"),
                () -> switchSub(1), () -> appearanceSub == 1));
        y += 18;
        if (appearanceSub == 2) {
            initFrameAnimation(x, y, half);
            return;
        }
        if (appearanceSub == 1) {
            header(x, y, "gui.mediadisplay.look.corners");
            y += HEADER_STEP;
            field(x, y, panelW, "", C_TEXT, 0, null, () -> working.cornerRadius * 100.0, v -> working.cornerRadius = (float) (v / 100.0),
                    0.25, 1, 0, 50, () -> 0, false, "%.0f", "%");
            y += ROW_STEP + 2;
            info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.look.corners_info"), C_MUTED);
            return;
        }

        header(x, y, "gui.mediadisplay.look.frame");
        Component on = Component.translatable("gui.mediadisplay.look.frame_on"), off = Component.translatable("gui.mediadisplay.look.frame_off");
        int tw = Math.max(font.width(on), font.width(off)) + 10;
        addRenderableWidget(new FlatButton(x + panelW - tw, y - 2, tw, 11, () -> working.frameOn ? on : off,
                () -> change(() -> working.frameOn = !working.frameOn), () -> working.frameOn));
        y += HEADER_STEP;

        header(x, y, "gui.mediadisplay.look.style");
        y += HEADER_STEP;
        int cols = 4, gap = 3;
        int bw = (panelW - gap * (cols - 1)) / cols;
        for (int i = 0; i < FRAME_STYLE_KEYS.length; i++) {
            int style = i;
            int bx = x + (i % cols) * (bw + gap), by = y + (i / cols) * 14;
            addRenderableWidget(new FlatButton(bx, by, i % cols == cols - 1 ? x + panelW - bx : bw, 12,
                    () -> Component.translatable("gui.mediadisplay.look.style." + FRAME_STYLE_KEYS[style]),
                    () -> change(() -> {
                        working.frameStyle = style;
                        working.frameOn = true;
                    }), () -> working.frameStyle == style));
        }
        y += 2 * 14 + 4;

        String[] names = {"thickness", "gap", "opacity", "glow"};
        int lw = 0;
        for (String n : names) lw = Math.max(lw, font.width(Component.translatable("gui.mediadisplay.look." + n)));
        lw += 4;
        field(x, y, panelW, look("thickness"), C_TEXT, lw, null, () -> working.frameThickness, v -> working.frameThickness = (float) v,
                0.002, 0.05, MediaConfig.MIN_FRAME, MediaConfig.MAX_FRAME, () -> MediaConfig.DEFAULT_FRAME_THICKNESS, false, "%.3f", " bl");
        y += ROW_STEP;
        field(x, y, panelW, look("gap"), C_TEXT, lw, null, () -> working.frameGap, v -> working.frameGap = (float) v,
                0.002, 0.05, 0, MediaConfig.MAX_FRAME_GAP, () -> 0, false, "%.3f", " bl");
        y += ROW_STEP;
        field(x, y, panelW, look("opacity"), C_TEXT, lw, null, () -> working.frameOpacity * 100.0, v -> working.frameOpacity = (float) (v / 100.0),
                0.5, 1, 0, 100, () -> 100, false, "%.0f", "%");
        y += ROW_STEP;
        field(x, y, panelW, look("glow"), C_TEXT, lw, null, () -> working.frameGlow * 100.0, v -> working.frameGlow = (float) (v / 100.0),
                0.5, 1, 0, 100, () -> 0, false, "%.0f", "%");
        y += ROW_STEP + 4;

        // Kolory: kliknięcie Koloru 1/2 rozwija pod spodem próbnik (kwadrat jasności i nasycenia + pasek odcienia).
        header(x, y, "gui.mediadisplay.look.colors");
        y += HEADER_STEP;
        int sw = 12;
        int cw = half - sw - 3;
        addRenderableWidget(new FlatButton(x, y, cw, 12, () -> Component.translatable("gui.mediadisplay.look.color1"),
                () -> toggleColor(1), () -> colorOpen && colorTarget == 1));
        addRenderableWidget(new ColorSwatch(x + cw + 3, y, sw, 12, () -> working.frameColor1, () -> toggleColor(1),
                () -> colorOpen && colorTarget == 1));
        int x2 = x + half + 4;
        addRenderableWidget(new FlatButton(x2, y, x + panelW - x2 - sw - 3, 12, () -> Component.translatable("gui.mediadisplay.look.color2"),
                () -> toggleColor(2), () -> colorOpen && colorTarget == 2));
        addRenderableWidget(new ColorSwatch(x + panelW - sw, y, sw, 12, () -> working.frameColor2, () -> toggleColor(2),
                () -> colorOpen && colorTarget == 2));
        y += 17;
        if (colorOpen) {
            int ph = Mth.clamp(panelW * 3 / 5, 50, 90);
            picker = new ColorPicker(x + 1, y + 1, panelW - 2, ph, pickerListener);
            addRenderableWidget(picker);
            y += ph + 5;
            info(x, y, panelW, () -> Component.literal(String.format("#%06X", frameColor() & 0xFFFFFF)), C_MUTED);
        }
    }

    /** Rozwija próbnik dla wskazanego koloru albo zwija go, gdy już był rozwinięty. */
    private void toggleColor(int target) {
        releaseFields();
        if (colorOpen && colorTarget == target) {
            colorOpen = false;
        } else {
            colorOpen = true;
            colorTarget = target;
        }
        rebuildWidgets();
    }

    private final ColorPicker.Listener pickerListener = new ColorPicker.Listener() {
        @Override
        public float[] hsv() {
            return MediaEditorScreen.this.hsv();
        }

        @Override
        public void begin() {
            releaseFields();
            beginOp();
        }

        @Override
        public void set(float hue, float saturation, float brightness) {
            float[] h = MediaEditorScreen.this.hsv();
            h[0] = Mth.clamp(hue, 0f, 0.9999f);
            h[1] = Mth.clamp(saturation, 0f, 1f);
            h[2] = Mth.clamp(brightness, 0f, 1f);
            int rgb = Mth.hsvToRgb(h[0], h[1], h[2]) & 0xFFFFFF;
            setFrameColor(rgb);
            hsvRgb = rgb;
            working.frameOn = true;
            applyPreview();
            sendUpdate(false);
        }

        @Override
        public void end() {
            commitOp();
        }
    };

    private static final String[] ANIM_KEYS = {"none", "pulse", "lights", "alarm", "flow", "cycle", "chase", "wave", "shimmer"};

    /** Animacje ramki – lokalne, każdy gracz widzi własną fazę. */
    private void initFrameAnimation(int x, int y, int half) {
        header(x, y, "gui.mediadisplay.look.anim_header");
        y += HEADER_STEP;
        int cols = 3, gap = 3;
        int bw = (panelW - gap * (cols - 1)) / cols;
        for (int i = 0; i < ANIM_KEYS.length; i++) {
            int a = i;
            int bx = x + (i % cols) * (bw + gap), by = y + (i / cols) * 14;
            addRenderableWidget(new FlatButton(bx, by, i % cols == cols - 1 ? x + panelW - bx : bw, 12,
                    () -> Component.translatable("gui.mediadisplay.look.anim." + ANIM_KEYS[a]),
                    () -> change(() -> {
                        working.frameAnim = a;
                        if (a != MediaConfig.ANIM_NONE) working.frameOn = true;
                    }), () -> working.frameAnim == a));
        }
        y += 3 * 14 + 4;
        String[] names = {"speed", "segments", "waves"};
        int lw = 0;
        for (String n : names) lw = Math.max(lw, font.width(Component.translatable("gui.mediadisplay.look." + n)));
        lw += 4;
        field(x, y, panelW, look("speed"), C_TEXT, lw, null, () -> working.frameAnimSpeed, v -> working.frameAnimSpeed = (float) v,
                0.005, 0.1, MediaConfig.MIN_FRAME_SPEED, MediaConfig.MAX_FRAME_SPEED, () -> 1.0, false, "%.2f", "×");
        y += ROW_STEP;
        addRenderableWidget(new FlatButton(x, y, panelW, 12,
                () -> Component.translatable(working.frameAnimReverse ? "gui.mediadisplay.look.dir_ccw" : "gui.mediadisplay.look.dir_cw"),
                () -> change(() -> working.frameAnimReverse = !working.frameAnimReverse)));
        y += 18;

        header(x, y, "gui.mediadisplay.look.rainbow");
        y += HEADER_STEP;
        field(x, y, panelW, look("segments"), C_TEXT, lw, null, () -> working.rainbowSegments, v -> working.rainbowSegments = (int) Math.round(v),
                0.1, 1, 2, MediaConfig.MAX_SEGMENTS, () -> MediaConfig.DEFAULT_SEGMENTS, false, "%.0f", "");
        y += ROW_STEP;
        field(x, y, panelW, look("waves"), C_TEXT, lw, null, () -> working.rainbowWaves, v -> working.rainbowWaves = (int) Math.round(v),
                0.05, 1, 1, MediaConfig.MAX_WAVES, () -> 1, false, "%.0f", "");
        y += ROW_STEP + 4;

        // Własna paleta: kolory dodawane z Koloru 1/2 ramki, kliknięcie próbki usuwa ją.
        header(x, y, "gui.mediadisplay.look.palette");
        y += HEADER_STEP;
        int third = (panelW - 8) / 3;
        addRenderableWidget(new FlatButton(x, y, third, 12, () -> Component.translatable("gui.mediadisplay.look.pal_add1"),
                () -> change(() -> addPalette(working.frameColor1))));
        addRenderableWidget(new FlatButton(x + third + 4, y, third, 12, () -> Component.translatable("gui.mediadisplay.look.pal_add2"),
                () -> change(() -> addPalette(working.frameColor2))));
        addRenderableWidget(new FlatButton(x + 2 * (third + 4), y, panelW - 2 * (third + 4), 12,
                () -> Component.translatable("gui.mediadisplay.look.pal_clear"),
                () -> change(() -> working.rainbowPalette = new int[0])));
        y += 16;
        int sw = (panelW - 2 * (MediaConfig.MAX_PALETTE - 1)) / MediaConfig.MAX_PALETTE;
        for (int i = 0; i < MediaConfig.MAX_PALETTE; i++) {
            int idx = i;
            ColorSwatch swatch = new ColorSwatch(x + i * (sw + 2), y, sw, 10,
                    () -> idx < working.rainbowPalette.length ? working.rainbowPalette[idx] : 0x2A303B,
                    () -> {
                        if (idx < working.rainbowPalette.length) change(() -> removePalette(idx));
                    }, () -> false);
            addRenderableWidget(swatch);
        }
        y += 14;
        y = info(x, y, panelW, () -> Component.translatable(working.rainbowPalette.length == 0
                ? "gui.mediadisplay.look.pal_default" : "gui.mediadisplay.look.pal_custom"), C_MUTED) + 4;
        info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.look.anim_local"), C_MUTED);
    }

    private void addPalette(int rgb) {
        int[] p = working.rainbowPalette;
        if (p.length >= MediaConfig.MAX_PALETTE) return;
        int[] n = java.util.Arrays.copyOf(p, p.length + 1);
        n[p.length] = rgb & 0xFFFFFF;
        working.rainbowPalette = n;
    }

    private void removePalette(int idx) {
        int[] p = working.rainbowPalette;
        if (idx < 0 || idx >= p.length) return;
        int[] n = new int[p.length - 1];
        System.arraycopy(p, 0, n, 0, idx);
        System.arraycopy(p, idx + 1, n, idx, p.length - idx - 1);
        working.rainbowPalette = n;
    }

    private void switchSub(int sub) {
        if (sub == appearanceSub) return;
        releaseFields();
        appearanceSub = sub;
        panelScroll = 0;
        rebuildWidgets();
    }

    private static String look(String key) {
        return Component.translatable("gui.mediadisplay.look." + key).getString();
    }

    private int frameColor() {
        return colorTarget == 2 ? working.frameColor2 : working.frameColor1;
    }

    private void setFrameColor(int rgb) {
        if (colorTarget == 2) working.frameColor2 = rgb & 0xFFFFFF;
        else working.frameColor1 = rgb & 0xFFFFFF;
    }

    /** HSV edytowanego koloru; odcień i nasycenie zostają z ostatniej edycji, gdy kolor ich nie wyznacza. */
    private float[] hsv() {
        int rgb = frameColor();
        if (rgb != hsvRgb) {
            float[] f = java.awt.Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, null);
            if (f[2] > 0f) {
                if (f[1] > 0f) hsv[0] = f[0];
                hsv[1] = f[1];
            }
            hsv[2] = f[2];
            hsvRgb = rgb;
        }
        return hsv;
    }

    private boolean isGif() {
        return !gifId().isEmpty();
    }

    /** Pierwszy animowany GIF tego obrazu (w pokazie slajdów może nim być dowolny slajd) albo pusty tekst. */
    private String gifId() {
        for (int i = 0; i < working.slideCount(); i++) {
            MediaEntry e = ClientCatalog.get(working.slideAt(i));
            if (e != null && e.format().animated() && e.frames() > 1) return e.id();
        }
        return "";
    }

    /** Kontrolki GIF: prędkość, pauza/wznowienie, od początku, zapętlenie. Faza wg wspólnego czasu gry serwera. */
    private void initAnimation() {
        int x = panelX, y = panelY;
        animTabGif = isGif();

        // Efekty ruchu – dla zdjęć i GIF-ów; w świecie, z czasu gry serwera.
        header(x, y, "gui.mediadisplay.fx.header");
        Component offLabel = Component.translatable("gui.mediadisplay.fx.off");
        int offW = font.width(offLabel) + 10;
        addRenderableWidget(new FlatButton(x + panelW - offW, y - 2, offW, 11, () -> offLabel, () -> change(this::clearEffects)));
        y += HEADER_STEP;
        String[] names = {"spin", "bob", "shake", "swing", "pulse", "fade"};
        int lw = 0;
        for (String n : names) lw = Math.max(lw, font.width(Component.translatable("gui.mediadisplay.fx." + n)));
        lw += 4;
        int gap = 4;
        int left = (panelW - gap) * 3 / 5;
        int rightX = x + left + gap;
        int rightW = panelW - left - gap;

        field(x, y, left, label("spin"), C_TEXT, lw, null, () -> working.spinSpeed, v -> working.spinSpeed = (float) v,
                0.5, 5, -MediaConfig.MAX_SPIN, MediaConfig.MAX_SPIN, () -> 0, false, "%.0f", "°/s");
        addRenderableWidget(new FlatButton(rightX, y, rightW, ROW_H,
                () -> Component.translatable("gui.mediadisplay.fx.axis", AXIS_NAMES[working.spinAxis]),
                () -> change(() -> working.spinAxis = (working.spinAxis + 1) % 3)));
        y += ROW_STEP;
        field(x, y, left, label("bob"), C_TEXT, lw, null, () -> working.bobHeight, v -> working.bobHeight = (float) v,
                0.005, 0.1, 0, MediaConfig.MAX_BOB, () -> 0, false, "%.2f", " bl");
        periodField(rightX, y, rightW, () -> working.bobPeriod, v -> working.bobPeriod = (float) v, 2.0);
        y += ROW_STEP;
        field(x, y, left, label("shake"), C_TEXT, lw, null, () -> working.shakeStrength, v -> working.shakeStrength = (float) v,
                0.001, 0.01, 0, MediaConfig.MAX_SHAKE, () -> 0, false, "%.2f", " bl");
        y += ROW_STEP;
        field(x, y, left, label("swing"), C_TEXT, lw, null, () -> working.swingAngle, v -> working.swingAngle = (float) v,
                0.25, 5, 0, MediaConfig.MAX_SWING, () -> 0, false, "%.0f", "°");
        periodField(rightX, y, rightW, () -> working.swingPeriod, v -> working.swingPeriod = (float) v, 2.0);
        y += ROW_STEP;
        field(x, y, left, label("pulse"), C_TEXT, lw, null, () -> working.pulseAmount * 100.0, v -> working.pulseAmount = (float) (v / 100.0),
                0.25, 5, 0, 100, () -> 0, false, "%.0f", "%");
        periodField(rightX, y, rightW, () -> working.pulsePeriod, v -> working.pulsePeriod = (float) v, 1.5);
        y += ROW_STEP;
        field(x, y, left, label("fade"), C_TEXT, lw, null, () -> working.fadeAmount * 100.0, v -> working.fadeAmount = (float) (v / 100.0),
                0.25, 5, 0, 100, () -> 0, false, "%.0f", "%");
        periodField(rightX, y, rightW, () -> working.fadePeriod, v -> working.fadePeriod = (float) v, 2.0);
        y += ROW_STEP + 6;

        // Odtwarzanie GIF-a.
        header(x, y, "gui.mediadisplay.fx.gif");
        y += HEADER_STEP;
        if (!animTabGif) {
            info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.animation_static"), C_MUTED);
            return;
        }
        y = info(x, y, panelW, this::animInfo, C_TEXT) + 3;
        field(x, y, panelW, Component.translatable("gui.mediadisplay.anim_speed").getString(), C_TEXT,
                font.width(Component.translatable("gui.mediadisplay.anim_speed")) + 4, null, () -> working.animSpeed,
                v -> working.setAnimSpeed((float) v, AnimClock.gameTicks()), 0.005, 0.1,
                MediaConfig.MIN_ANIM_SPEED, MediaConfig.MAX_ANIM_SPEED, () -> 1.0, false, "%.2f", "×");
        y += ROW_STEP + 2;
        int third = (panelW - 8) / 3;
        addRenderableWidget(new FlatButton(x, y, third, 13,
                () -> Component.translatable(working.animPaused ? "gui.mediadisplay.anim_resume" : "gui.mediadisplay.anim_pause"),
                () -> change(() -> working.setAnimPaused(!working.animPaused, AnimClock.gameTicks())), () -> working.animPaused));
        addRenderableWidget(new FlatButton(x + third + 4, y, third, 13, () -> Component.translatable("gui.mediadisplay.anim_restart"),
                () -> change(() -> working.restartAnim(AnimClock.gameTicks()))));
        addRenderableWidget(new FlatButton(x + 2 * (third + 4), y, panelW - 2 * (third + 4), 13,
                () -> Component.translatable(working.animLoop ? "gui.mediadisplay.anim_loop_on" : "gui.mediadisplay.anim_loop_off"),
                () -> change(() -> working.animLoop = !working.animLoop), () -> working.animLoop));
        y += 16;
        y = info(x, y, panelW, this::animState, C_OK_TEXT) + 3;
        if (y + 20 <= panelY + panelH) info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.anim_sync"), C_MUTED);
    }

    private static final String[] AXIS_NAMES = {"X", "Y", "Z"};

    private static String label(String effect) {
        return Component.translatable("gui.mediadisplay.fx." + effect).getString();
    }

    /** Okres efektu w sekundach (prawa kolumna). */
    private void periodField(int x, int y, int w, DoubleSupplier getter, DoubleConsumer setter, double reset) {
        field(x, y, w, "", C_MUTED, 0, null, getter, setter, 0.02, 0.5, MediaConfig.MIN_PERIOD, MediaConfig.MAX_PERIOD,
                () -> reset, false, "%.1f", " s");
    }

    private void clearEffects() {
        working.spinSpeed = 0f;
        working.bobHeight = 0f;
        working.shakeStrength = 0f;
        working.swingAngle = 0f;
        working.pulseAmount = 0f;
        working.fadeAmount = 0f;
    }

    private Component animInfo() {
        String id = gifId();
        MediaEntry e = ClientCatalog.get(id);
        int frames = e == null ? 0 : e.frames();
        int ms = MediaTextureManager.durationMs(id);
        if (ms <= 0) return Component.translatable("gui.mediadisplay.anim_loading", frames);
        return Component.translatable("gui.mediadisplay.anim_info", frames, String.format(Locale.ROOT, "%.2f", ms / 1000.0));
    }

    private Component animState() {
        if (working.animPaused) return Component.translatable("gui.mediadisplay.anim_state_paused");
        int ms = MediaTextureManager.durationMs(gifId());
        if (!working.animLoop && ms > 0 && working.animElapsedMs(AnimClock.gameTicks()) >= ms) {
            return Component.translatable("gui.mediadisplay.anim_state_ended");
        }
        return Component.translatable("gui.mediadisplay.anim_state_playing", String.format(Locale.ROOT, "%.2f", working.animSpeed));
    }

    private void initLibrary() {
        int x = panelX, y = panelY;
        header(x, y, "gui.mediadisplay.tab.library");
        y += HEADER_STEP;
        y = info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.library_info"), C_MUTED) + 6;
        addRenderableWidget(new FlatButton(x, y, Math.min(panelW, 150), 13, () -> Component.translatable("gui.mediadisplay.library_open"),
                () -> openChild(new LibraryScreen(this))));
        y += 24;

        header(x, y, "gui.mediadisplay.preset_save");
        y += HEADER_STEP;
        y = info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.preset_info"), C_MUTED) + 4;
        int buttonW = 52;
        presetBox = new EditBox(font, x + 1, y + 1, panelW - buttonW - 6, 11, Component.translatable("gui.mediadisplay.preset_hint"));
        presetBox.setMaxLength(PresetLibrary.MAX_NAME);
        presetBox.setValue(presetName);
        presetBox.setResponder(s -> presetName = s);
        presetBox.setHint(Component.translatable("gui.mediadisplay.preset_hint").withStyle(s -> s.withColor(0x6B7380)));
        addRenderableWidget(presetBox);
        FlatButton save = addRenderableWidget(new FlatButton(x + panelW - buttonW, y, buttonW, 13,
                () -> Component.translatable("gui.mediadisplay.preset_button"), this::savePreset));
        save.active = working.hasMedia();
        y += 17;
        info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.preset_count", ownPresets(), PresetLibrary.MAX_PER_PLAYER), C_MUTED);
    }

    private int ownPresets() {
        if (minecraft == null || minecraft.player == null) return 0;
        int n = 0;
        for (Preset p : ClientPresets.all()) if (p.authorId().equals(minecraft.player.getUUID())) n++;
        return n;
    }

    /** Preset: materiał + skala, obroty, przesunięcia, krycie, punkt zakotwiczenia (bez orientacji bazowej). */
    private void savePreset() {
        String name = presetName.trim();
        if (name.isEmpty()) {
            setStatus(Component.translatable("error.mediadisplay.preset_name"), C_ERROR);
            return;
        }
        if (!working.hasMedia()) return;
        ModNetwork.CHANNEL.sendToServer(new PresetSavePacket(name, working.forPreset()));
        presetName = "";
        if (presetBox != null) presetBox.setValue("");
    }

    private void initMedia() {
        int x = panelX, y = panelY;
        boolean op = isOp();
        info(x, y, panelW, () -> {
            MediaEntry e = ClientCatalog.get(working.mediaId);
            if (e != null) return Component.translatable("gui.mediadisplay.media_name", e.name());
            if (working.hasMedia()) return Component.translatable("gui.mediadisplay.media_missing", working.mediaId.substring(0, 8));
            return Component.translatable("gui.mediadisplay.media_none");
        }, C_TEXT);
        y += 10;
        info(x, y, panelW, () -> {
            MediaEntry e = ClientCatalog.get(working.mediaId);
            if (e == null) return Component.empty();
            return Component.translatable("gui.mediadisplay.media_info", e.format().displayName, e.resolution(), formatSize(e.size()));
        }, C_MUTED);
        y += 13;

        int buttonW = 52;
        urlBox = new EditBox(font, x + 1, y + 1, panelW - buttonW - 6, 11, Component.translatable("gui.mediadisplay.url_hint"));
        urlBox.setMaxLength(2048);
        urlBox.setValue(urlText);
        urlBox.setResponder(s -> urlText = s);
        urlBox.setHint(Component.translatable("gui.mediadisplay.url_hint").withStyle(s -> s.withColor(0x6B7380)));
        urlBox.setEditable(op);
        urlBox.active = op;
        addRenderableWidget(urlBox);
        FlatButton importButton = addRenderableWidget(new FlatButton(x + panelW - buttonW, y, buttonW, 13,
                () -> Component.translatable("gui.mediadisplay.import"), this::importUrl));
        importButton.active = op;
        y += 17;

        int half = (panelW - 4) / 2;
        FlatButton fileButton = addRenderableWidget(new FlatButton(x, y, half, 13,
                () -> Component.translatable("gui.mediadisplay.file"), this::pickFile));
        FlatButton pasteButton = addRenderableWidget(new FlatButton(x + half + 4, y, half, 13,
                () -> Component.translatable("gui.mediadisplay.paste"), this::paste));
        fileButton.active = op;
        pasteButton.active = op;
        if (!op) {
            Tooltip tip = Tooltip.create(Component.translatable("error.mediadisplay.no_permission"));
            fileButton.setTooltip(tip);
            pasteButton.setTooltip(tip);
            importButton.setTooltip(tip);
        }
        y += 17;
        if (!op) {
            y = info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.op_only"), C_MUTED) + 2;
        }

        texts.add(new UiText(x, y, 0, () -> Component.translatable("gui.mediadisplay.library_header",
                grid == null ? 0 : grid.count()), C_HEADER));
        y += HEADER_STEP;
        grid = addRenderableWidget(new LibraryGrid(x, y, panelW, Math.max(34, panelY + panelH - y),
                () -> working.mediaId, this::selectMedia));
    }

    /** Slajdy: kolejność, czas i przejście; kliknięcie obrazu w bibliotece dodaje go na końcu pokazu. */
    private void initSlides() {
        int x = panelX, y = panelY;
        texts.add(new UiText(x, y, 0, () -> Component.translatable("gui.mediadisplay.slides.header",
                working.slideCount(), MediaConfig.MAX_SLIDES), C_HEADER));
        y += HEADER_STEP;
        SlideStrip strip = addRenderableWidget(new SlideStrip(x, y, panelW, working::mediaIds, this::selectedSlide, i -> selectedSlide = i));
        y += strip.getHeight() + 3;
        int third = (panelW - 8) / 3;
        slideEarlier = addRenderableWidget(new FlatButton(x, y, third, 12,
                () -> Component.translatable("gui.mediadisplay.slides.earlier"), () -> moveSlide(-1)));
        slideLater = addRenderableWidget(new FlatButton(x + third + 4, y, third, 12,
                () -> Component.translatable("gui.mediadisplay.slides.later"), () -> moveSlide(1)));
        slideRemove = addRenderableWidget(new FlatButton(x + 2 * (third + 4), y, panelW - 2 * (third + 4), 12,
                () -> Component.translatable("gui.mediadisplay.slides.remove"), this::removeSlide));
        updateSlideButtons();
        y += 16;

        Component time = Component.translatable("gui.mediadisplay.slides.time");
        Component fade = Component.translatable("gui.mediadisplay.slides.fade");
        int lw = Math.max(font.width(time), font.width(fade)) + 4;
        field(x, y, panelW, time.getString(), C_TEXT, lw, null, () -> working.slideSeconds, v -> working.slideSeconds = (float) v,
                0.05, 1, MediaConfig.MIN_SLIDE_SECONDS, MediaConfig.MAX_SLIDE_SECONDS, () -> MediaConfig.DEFAULT_SLIDE_SECONDS,
                false, "%.1f", " s");
        y += ROW_STEP;
        field(x, y, panelW, fade.getString(), C_TEXT, lw, null, () -> working.slideFade, v -> working.slideFade = (float) v,
                0.01, 0.5, 0, MediaConfig.MAX_SLIDE_FADE, () -> MediaConfig.DEFAULT_SLIDE_FADE, false, "%.1f", " s")
                .setTooltip(Tooltip.create(Component.translatable("gui.mediadisplay.slides.fade_tip")));
        y += ROW_STEP + 1;
        addRenderableWidget(new FlatButton(x, y, panelW, 12,
                () -> Component.translatable(working.slideStretch ? "gui.mediadisplay.slides.stretch" : "gui.mediadisplay.slides.keep"),
                () -> change(() -> working.slideStretch = !working.slideStretch)));
        y += 17;

        header(x, y, "gui.mediadisplay.slides.add");
        y += HEADER_STEP;
        if (isOp()) y = info(x, y, panelW, () -> Component.translatable("gui.mediadisplay.slides.drop"), C_MUTED) + 3;
        grid = addRenderableWidget(new LibraryGrid(x, y, panelW, Math.max(34, panelY + panelH - y),
                () -> working.hasMedia() ? working.slideAt(selectedSlide()) : "", this::addSlide));
    }

    /** Numer wybranego slajdu – zawsze istniejący (lista mogła się skrócić, np. po cofnięciu). */
    private int selectedSlide() {
        selectedSlide = Mth.clamp(selectedSlide, 0, Math.max(0, working.slideCount() - 1));
        return selectedSlide;
    }

    private void updateSlideButtons() {
        if (slideEarlier == null || slideLater == null || slideRemove == null) return;
        int i = selectedSlide(), n = working.slideCount();
        slideEarlier.active = i > 0;
        slideLater.active = i < n - 1;
        slideRemove.active = n > 1; // ostatni obraz zostaje – podmienia się go w zakładce Multimedia
    }

    private void addSlide(MediaEntry e) {
        if (!working.hasMedia()) {
            selectMedia(e);
            return;
        }
        if (working.slideCount() >= MediaConfig.MAX_SLIDES) {
            setStatus(Component.translatable("gui.mediadisplay.slides.full", MediaConfig.MAX_SLIDES), C_ERROR);
            return;
        }
        ClientPrefs.markRecent(e.id());
        List<String> ids = working.mediaIds();
        ids.add(e.id());
        setSlides(ids, ids.size() - 1);
    }

    private void moveSlide(int by) {
        int from = selectedSlide(), to = from + by;
        if (to < 0 || to >= working.slideCount()) return;
        List<String> ids = working.mediaIds();
        Collections.swap(ids, from, to);
        setSlides(ids, to);
    }

    private void removeSlide() {
        if (working.slideCount() < 2) return;
        List<String> ids = working.mediaIds();
        ids.remove(selectedSlide());
        setSlides(ids, selectedSlide);
    }

    private void setSlides(List<String> ids, int select) {
        change(() -> working.setMediaIds(ids, SlideShow::aspect));
        selectedSlide = select;
    }

    // ================================================================== operacje i historia

    private final DragNumberField.Listener fieldListener = new DragNumberField.Listener() {
        @Override
        public void begin(DragNumberField field) {
            beginOp();
        }

        @Override
        public void live(DragNumberField field) {
            applyPreview();
            sendUpdate(false);
        }

        @Override
        public void commit(DragNumberField field) {
            commitOp();
        }

        @Override
        public void cancel(DragNumberField field) {
            cancelOp();
        }
    };

    /** SHIFT + mysz w podglądzie: przesuwanie i skalowanie obrazu (jedna operacja historii na przeciągnięcie). */
    private final EditorPreview.Edits previewEdits = new EditorPreview.Edits() {
        @Override
        public void beginMove() {
            releaseFields();
            beginOp();
        }

        @Override
        public void move(org.joml.Vector3f d) {
            float maxO = (float) MediaDisplayConfig.maxOffset();
            working.offsetX = Mth.clamp(working.offsetX + d.x, -maxO, maxO);
            working.offsetY = Mth.clamp(working.offsetY + d.y, -maxO, maxO);
            working.offsetZ = Mth.clamp(working.offsetZ + d.z, -maxO, maxO);
            applyPreview();
            sendUpdate(false);
        }

        @Override
        public void endMove() {
            commitOp();
        }

        @Override
        public void scaleBy(double factor) {
            change(() -> {
                float min = (float) MediaDisplayConfig.minScale(), max = (float) MediaDisplayConfig.maxScale();
                float f = (float) factor;
                float big = Math.max(working.scaleX, working.scaleY), small = Math.min(working.scaleX, working.scaleY);
                if (big * f > max) f = max / big;
                if (small * f < min) f = min / small;
                working.scaleX *= f;
                working.scaleY *= f;
            });
        }
    };

    private void beginOp() {
        if (opSnapshot == null) opSnapshot = working.copy();
        opAspect = working.scaleX > 0f ? working.scaleY / working.scaleX : 1f;
    }

    private void commitOp() {
        applyPreview();
        if (opSnapshot != null && !same(opSnapshot, working)) {
            push(undo, opSnapshot);
            redo.clear();
        }
        opSnapshot = null;
        sendUpdate(true);
    }

    private void cancelOp() {
        if (opSnapshot != null) working.load(opSnapshot.save(new CompoundTag()));
        opSnapshot = null;
        applyPreview();
        sendUpdate(true);
    }

    /** Jednorazowa zmiana (przełącznik, kotwica, wybór materiału) = jedna pozycja historii. */
    private void change(Runnable mutation) {
        releaseFields();
        beginOp();
        mutation.run();
        commitOp();
    }

    private static boolean same(MediaConfig a, MediaConfig b) {
        return a.save(new CompoundTag()).equals(b.save(new CompoundTag()));
    }

    private static void push(Deque<MediaConfig> stack, MediaConfig c) {
        stack.push(c);
        while (stack.size() > HISTORY_LIMIT) stack.removeLast();
    }

    private void undo() {
        releaseFields();
        if (undo.isEmpty()) return;
        push(redo, working.copy());
        working.load(undo.pop().save(new CompoundTag()));
        applyPreview();
        sendUpdate(true);
    }

    private void redo() {
        releaseFields();
        if (redo.isEmpty()) return;
        push(undo, working.copy());
        working.load(redo.pop().save(new CompoundTag()));
        applyPreview();
        sendUpdate(true);
    }

    private void releaseFields() {
        for (DragNumberField f : new ArrayList<>(fields)) f.releaseIfDragging();
    }

    private boolean anyDragging() {
        for (DragNumberField f : fields) {
            if (f.isDragging()) return true;
        }
        return picker != null && picker.isPicking();
    }

    /** Lokalny podgląd w świecie – płynnie, niezależnie od autozapisu na serwerze. */
    private void applyPreview() {
        if (minecraft != null && minecraft.level != null
                && minecraft.level.getBlockEntity(pos) instanceof MediaMountBlockEntity be) {
            be.setClientPreview(working.copy());
        }
    }

    /** Autozapis: najwyżej co 50 ms (20/s); {@code force} – wartość końcowa operacji. */
    private void sendUpdate(boolean force) {
        long now = Util.getMillis();
        if (!force && now - lastSendMs < SEND_INTERVAL_MS) {
            dirty = true;
            return;
        }
        dirty = false;
        CompoundTag tag = working.save(new CompoundTag());
        if (tag.equals(lastSentTag)) return;
        if (Minecraft.getInstance().getConnection() == null) return;
        ModNetwork.CHANNEL.sendToServer(new UpdateMountPacket(pos, ++sendSeq, working.copy()));
        lastSentTag = tag;
        lastSendMs = now;
    }

    // ================================================================== zmiany wartości

    private void setScale(boolean isX, double value) {
        float min = (float) MediaDisplayConfig.minScale();
        float max = (float) MediaDisplayConfig.maxScale();
        float v = (float) value;
        if (!working.lockAspect || opAspect <= 0f) {
            if (isX) working.scaleX = Mth.clamp(v, min, max);
            else working.scaleY = Mth.clamp(v, min, max);
            return;
        }
        // Zablokowane proporcje: obie osie zmieniają się razem (jedna operacja historii).
        float r = opAspect;
        float sx = isX ? v : v / r;
        float sy = sx * r;
        if (sx > max) { sx = max; sy = sx * r; }
        if (sy > max) { sy = max; sx = sy / r; }
        if (sx < min) { sx = min; sy = sx * r; }
        if (sy < min) { sy = min; sx = sy / r; }
        working.scaleX = Mth.clamp(sx, min, max);
        working.scaleY = Mth.clamp(sy, min, max);
    }

    private double defaultScale(boolean isX) {
        MediaEntry e = ClientCatalog.get(working.mediaId);
        if (e == null) return 1.0;
        MediaConfig d = new MediaConfig();
        d.applyDefaultSize(e.width(), e.height());
        return isX ? d.scaleX : d.scaleY;
    }

    private void pickAnchor(int anchor) {
        if (anchor == working.anchor) return;
        change(() -> EditorMath.changeAnchor(working, anchor));
    }

    private void selectMedia(MediaEntry e) {
        ClientPrefs.markRecent(e.id());
        if (e.id().equals(working.mediaId)) return;
        // Nowy materiał – przy blokadzie proporcji te same proporcje co obraz, szerokość bez zmian.
        change(() -> working.switchMedia(e.id(), e.width(), e.height()));
    }

    /** Wybór materiału w bibliotece („Użyj w obrazie”) – jedna pozycja historii. */
    public void useMedia(MediaEntry e) {
        selectMedia(e);
    }

    /** Preset z biblioteki: materiał i zapisana konfiguracja; orientacja bazowa zostaje z miejsca postawienia. */
    public void usePreset(Preset p) {
        change(() -> working.applyPreset(p.config()));
    }

    // ================================================================== import

    private boolean isOp() {
        return ImportActions.isOp();
    }

    private PendingImport pendingForTab() {
        return pending.collectAll(tab == Tab.SLIDES);
    }

    private void importUrl() {
        if (ImportActions.importUrl(urlText, pendingForTab())) {
            urlText = "";
            if (urlBox != null) urlBox.setValue("");
        }
    }

    private void pickFile() {
        ImportActions.pickFile(pendingForTab());
    }

    private void paste() {
        ImportActions.paste(pendingForTab());
    }

    /** Pliki przeciągnięte z Eksploratora do okna gry – import (OP); pierwszy trafia do tego obrazu. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        ImportActions.dropFiles(paths, pendingForTab());
    }

    // ================================================================== cykl życia

    @Override
    public void tick() {
        if (!keepAlive()) return;
        if (tab == Tab.ANIMATION && animTabGif != isGif() && !anyDragging()) rebuildWidgets(); // np. cofnięcie zmiany materiału
        // Po imporcie materiał od razu trafia do tego obrazu; import z zakładki Slajdy dodaje wszystkie pliki jako slajdy.
        for (MediaEntry e = pending.poll(); e != null; e = pending.poll()) {
            if (pending.collectsAll()) addSlide(e);
            else selectMedia(e);
        }
        if (urlBox != null) urlBox.tick();
        if (presetBox != null) presetBox.tick();
    }

    /**
     * Sprawdzenia co tick (także gdy otwarta jest biblioteka): usunięcie, odległość, blokada, autozapis, sygnał „nadal edytuję”.
     *
     * @return false, gdy edytor został zamknięty
     */
    private boolean keepAlive() {
        ticksOpen++;
        Minecraft mc = minecraft;
        if (mc == null || mc.player == null || mc.level == null) {
            closeWith(null);
            return false;
        }
        if (!(mc.level.getBlockEntity(pos) instanceof MediaMountBlockEntity)) { // usunięcie wygrywa z edycją
            closeWith(Component.translatable("message.mediadisplay.editor_removed"));
            return false;
        }
        double maxRange = MediaDisplay.EDIT_RANGE + 1.0;
        if (mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > maxRange * maxRange) {
            closeWith(Component.translatable("message.mediadisplay.editor_too_far"));
            return false;
        }
        String holder = MountTracker.lockHolder(mc.level, pos);
        String me = mc.player.getGameProfile().getName();
        if (holder != null && !holder.equals(me)) {
            closeWith(Component.translatable("message.mediadisplay.locked", holder));
            return false;
        }
        if (holder == null && ticksOpen > LOCK_GRACE_TICKS) {
            closeWith(Component.translatable("message.mediadisplay.editor_lock_lost"));
            return false;
        }
        if (dirty) sendUpdate(false);
        long now = Util.getMillis();
        if (now - lastHeartbeatMs >= HEARTBEAT_MS) {
            lastHeartbeatMs = now;
            ModNetwork.CHANNEL.sendToServer(new CloseEditorPacket(pos, true));
        }
        if (deferredCorrection != null) {
            if (deferredSeq != sendSeq) deferredCorrection = null; // nowsza aktualizacja – serwer oceni ją od nowa
            else if (!anyDragging() && opSnapshot == null) applyCorrection(deferredCorrection);
        }
        return true;
    }

    /** Wywoływane co tick przez otwartą bibliotekę. */
    public boolean keepAliveFromChild() {
        return !closed && keepAlive();
    }

    private void closeWith(@Nullable Component message) {
        if (message != null && minecraft != null && minecraft.player != null) minecraft.player.displayClientMessage(message, true);
        if (suspended) { // otwarta biblioteka – zamykamy oba okna
            shutdown();
            if (minecraft != null) minecraft.setScreen(null);
        } else {
            onClose();
        }
    }

    /** Otwiera okno podrzędne (bibliotekę) bez zwalniania blokady edycji. */
    void openChild(Screen child) {
        if (minecraft == null) return;
        releaseFields();
        sendUpdate(true);
        suspended = true;
        minecraft.setScreen(child);
    }

    /**
     * Serwer poprawił aktualizację (limity, usunięty materiał). Dotyczy tylko ostatniej wysłanej;
     * w trakcie przeciągania czeka na koniec operacji.
     */
    public void serverCorrection(int seq, MediaConfig config) {
        if (seq != sendSeq) return;
        if (anyDragging() || opSnapshot != null) {
            deferredCorrection = config;
            deferredSeq = seq;
            return;
        }
        applyCorrection(config);
    }

    private void applyCorrection(MediaConfig config) {
        deferredCorrection = null;
        working.load(config.save(new CompoundTag()));
        lastSentTag = working.save(new CompoundTag());
        dirty = false;
        applyPreview();
    }

    @Override
    public void removed() {
        UiScale.restore();
        if (suspended) { // przejście do biblioteki – edycja trwa
            releaseFields();
            sendUpdate(true);
            return;
        }
        shutdown();
    }

    /** Koniec edycji: wartość końcowa, zwolnienie blokady, wyczyszczenie historii. */
    public void shutdown() {
        if (closed) return;
        closed = true;
        suspended = false;
        releaseFields();
        sendUpdate(true);
        if (Minecraft.getInstance().getConnection() != null) {
            ModNetwork.CHANNEL.sendToServer(new CloseEditorPacket(pos, false));
        }
        if (pos.equals(MountTracker.editing())) MountTracker.setEditing(null);
        undo.clear();
        redo.clear();
        if (current == this) current = null;
    }

    // ================================================================== wejście

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (menu != null && keyCode == InputConstants.KEY_ESCAPE) { // ESC zamyka samo menu, nie edytor
            menu = null;
            return true;
        }
        for (DragNumberField f : fields) {
            if (f.isDragging() || f.isTextEntryActive()) {
                f.keyPressed(keyCode, scanCode, modifiers);
                return true; // ESC w trakcie ruchu lub wpisu nie zamyka edytora
            }
        }
        boolean enter = keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER;
        boolean urlFocused = urlBox != null && urlBox.isFocused();
        boolean presetFocused = presetBox != null && presetBox.isFocused();
        if (urlFocused && enter) {
            importUrl();
            return true;
        }
        if (presetFocused && enter) {
            savePreset();
            return true;
        }
        if (!urlFocused && !presetFocused && hasControlDown() && !hasAltDown()) {
            if (keyCode == InputConstants.KEY_Z) {
                if (hasShiftDown()) redo();
                else undo();
                return true;
            }
            if (keyCode == InputConstants.KEY_Y) {
                redo();
                return true;
            }
            if (keyCode == InputConstants.KEY_V) {
                paste();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        for (DragNumberField f : fields) {
            if (f.isTextEntryActive()) return f.charTyped(c, modifiers);
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (menu != null) { // kliknięcie przy otwartym menu: polecenie albo samo zamknięcie menu
            ContextMenu m = menu;
            menu = null;
            if (m.click(mouseX, mouseY) || button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && grid != null) {
            MediaEntry e = grid.entryUnder(mouseX, mouseY);
            if (e != null) {
                menu = ContextMenu.forMedia(e).openAt((int) mouseX, (int) mouseY, width, height);
                return true;
            }
        }
        for (DragNumberField f : fields) { // klik obok ręcznego wpisu zatwierdza go
            if (f.isTextEntryActive() && !f.isMouseOver(mouseX, mouseY)) f.releaseIfDragging();
        }
        for (int i = 0; i < tabRects.size(); i++) {
            int[] r = tabRects.get(i);
            if (mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3]) {
                switchTab(Tab.values()[i]);
                return true;
            }
        }
        if (preview.mouseClicked(mouseX, mouseY, button)) {
            setFocused(null);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (preview.mouseReleased()) return true;
        boolean handled = false;
        for (DragNumberField f : new ArrayList<>(fields)) {
            if (f.isDragging()) handled |= f.mouseReleased(mouseX, mouseY, button);
        }
        if (picker != null) handled |= picker.finish(); // puszczony poza próbnikiem
        boolean handledBySuper = super.mouseReleased(mouseX, mouseY, button);
        return handled || handledBySuper;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (preview.mouseDragged(dragX, dragY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (preview.mouseScrolled(mouseX, mouseY, delta)) return true;
        if (maxScroll() > 0 && !anyDragging() && fields.stream().noneMatch(DragNumberField::isTextEntryActive) && mouseX >= panelX && mouseX < panelX + panelW
                && mouseY >= panelY && mouseY < panelY + panelH) {
            panelScroll -= (int) Math.round(delta * 20);
            applyScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    // ================================================================== rysowanie

    /** Oś edytowanego (albo wskazanego) pola – wyróżniana w podglądzie i w świecie, tylko dla edytującego. */
    @Nullable
    public EditorMath.AxisKind activeAxis() {
        for (DragNumberField f : fields) {
            if (f.isDragging()) return fieldAxes.get(f);
        }
        for (DragNumberField f : fields) {
            if (f.visible && f.isHovered()) return fieldAxes.get(f);
        }
        return null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        EditorCamera.captureBackdrop(); // pierwsza klatka widoku „Świat”: zdjęcie widoku postaci na tło
        if (preview.worldView()) { // okienko podglądu przezroczyste – widać w nim świat z kamery edytora
            int hx0 = preview.left(), hy0 = preview.top();
            int hx1 = hx0 + preview.width(), hy1 = hy0 + preview.height();
            // Dookoła okna nieruchomy widok postaci – świat w tle nie jeździ razem z kamerą podglądu.
            EditorCamera.drawBackdrop(g, width, height, hx0, hy0, hx1, hy1);
            fillAround(g, 0, 0, width, height, hx0, hy0, hx1, hy1, 0x55000000);
            fillAround(g, winX - 1, winY - 1, winX + winW + 1, winY + winH + 1, hx0, hy0, hx1, hy1, C_BORDER);
            fillAround(g, winX, winY, winX + winW, winY + winH, hx0, hy0, hx1, hy1, C_WINDOW);
        } else {
            g.fill(0, 0, width, height, 0x55000000);
            g.fill(winX - 1, winY - 1, winX + winW + 1, winY + winH + 1, C_BORDER);
            g.fill(winX, winY, winX + winW, winY + winH, C_WINDOW);
        }

        g.drawString(font, title, winX + 6, winY + 5, C_TEXT, false);
        Component esc = Component.translatable("gui.mediadisplay.esc");
        g.drawString(font, esc, winX + winW - font.width(esc) - 6, winY + 5, C_MUTED, false);

        for (int i = 0; i < tabRects.size(); i++) {
            int[] r = tabRects.get(i);
            Tab t = Tab.values()[i];
            boolean active = t == tab;
            boolean hover = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3];
            if (active || hover) g.fill(r[0], r[1], r[0] + r[2] - 2, r[1] + r[3], active ? 0xFF232A33 : 0xFF1D2229);
            if (active) g.fill(r[0], r[1] + r[3] - 1, r[0] + r[2] - 2, r[1] + r[3], C_ACCENT);
            g.drawString(font, t.title, r[0] + (r[2] - 2 - font.width(t.title)) / 2, r[1] + 3, active ? C_TEXT : C_MUTED, false);
        }
        g.fill(winX + 6, tabRects.get(0)[1] + 13, winX + winW - 6, tabRects.get(0)[1] + 14, C_BORDER);

        preview.hover(mouseX, mouseY);
        preview.render(g, font, working, activeAxis(), anyDragging() || preview.moving());

        boolean clip = maxScroll() > 0;
        int textShift = clip ? panelScroll : 0;
        int clipTop = panelY - 3, clipBottom = panelY + panelH;
        for (UiText t : texts) {
            Component text = t.text().get();
            if (t.w() <= 0) {
                int yy = t.y() - textShift;
                if (!clip || (yy >= clipTop && yy + 9 <= clipBottom)) g.drawString(font, text, t.x(), yy, t.color(), false);
            } else {
                int yy = t.y() - textShift;
                for (FormattedCharSequence line : font.split(text, t.w())) {
                    if (!clip || (yy >= clipTop && yy + 9 <= clipBottom)) g.drawString(font, line, t.x(), yy, t.color(), false);
                    yy += 10;
                }
            }
        }
        if (maxScroll() > 0) { // pasek przewijania przy prawej krawędzi panelu
            int barX = panelX + panelW + 2;
            int thumbH = Math.max(12, panelH * panelH / panelContentH);
            int thumbY = panelY + (panelH - thumbH) * panelScroll / maxScroll();
            g.fill(barX, panelY, barX + 2, panelY + panelH, 0x30FFFFFF);
            g.fill(barX, thumbY, barX + 2, thumbY + thumbH, 0x90FFFFFF);
        }

        if (backReadable != null && backMirrored != null) { // wybór tyłu ma sens tylko przy dwóch stronach
            backReadable.active = working.doubleSided;
            backMirrored.active = working.doubleSided;
        }
        updateSlideButtons();
        super.render(g, mouseX, mouseY, partialTick);

        // Stopka: stan (import, przesyłanie, błędy) albo podpowiedź sterowania.
        int footerY = winY + winH - 11;
        Component footer;
        int footerColor;
        Component status = StatusLine.current();
        if (status != null) {
            footer = status;
            footerColor = StatusLine.color();
        } else if (ClientUpload.statusText() != null) {
            footer = ClientUpload.statusText();
            footerColor = StatusLine.C_OK;
        } else {
            footer = Component.translatable("gui.mediadisplay.hint");
            footerColor = C_MUTED;
            if (font.width(footer) > winW - 12) footer = Component.translatable("gui.mediadisplay.hint_short");
        }
        String line = font.plainSubstrByWidth(footer.getString(), winW - 12);
        g.drawString(font, line, winX + 6, footerY, footerColor, false);

        if (menu != null) {
            menu.render(g, mouseX, mouseY);
        } else if (grid != null) {
            List<Component> tip = grid.tooltipAt(mouseX, mouseY);
            if (tip != null) g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
    }

    /** Prostokąt z dziurą (dziura musi leżeć wewnątrz prostokąta). */
    private static void fillAround(GuiGraphics g, int x0, int y0, int x1, int y1, int hx0, int hy0, int hx1, int hy1, int color) {
        g.fill(x0, y0, x1, hy0, color);
        g.fill(x0, hy1, x1, y1, color);
        g.fill(x0, hy0, hx0, hy1, color);
        g.fill(hx1, hy0, x1, hy1, color);
    }

    public static String formatSize(long bytes) {
        if (bytes >= 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.ROOT, "%d KB", Math.max(1, bytes / 1024));
    }
}
