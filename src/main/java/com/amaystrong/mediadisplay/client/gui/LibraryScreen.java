package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.client.ClientUpload;
import com.amaystrong.mediadisplay.client.cache.ClientPrefs;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.ClientPresets;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.MediaFormat;
import com.amaystrong.mediadisplay.media.Preset;
import com.amaystrong.mediadisplay.network.LibraryDeletePacket;
import com.amaystrong.mediadisplay.network.LibraryEditPacket;
import com.amaystrong.mediadisplay.network.LibraryTakePacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.PresetDeletePacket;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Biblioteka multimediów serwera: miniatury z nazwami, powiększony podgląd, wyszukiwanie, filtr formatu, sortowanie,
 * widoki Wszystkie / Ulubione / Ostatnie / Presety / Foldery, zaznaczanie CTRL/SHIFT.
 * Otwierana SHIFT+PPM w powietrze z Media Item w ręce („Do ręki”) albo z edytora („Użyj w obrazie” – ESC wraca do edytora).
 * Trwałe usuwanie, foldery i nazwy – tylko OP.
 */
public class LibraryScreen extends Screen {
    private static final int C_WINDOW = 0xF2161A21;
    private static final int C_BORDER = 0xFF2E3440;
    private static final int C_PANEL = 0xFF13161C;
    private static final int C_TEXT = 0xFFE6EAF0;
    private static final int C_MUTED = 0xFF8E98A6;
    private static final int C_HEADER = 0xFFB8C2CF;
    private static final int C_ACCENT = 0xFF4CAF50;
    private static final int C_STAR = 0xFFFFD54F;
    private static final int C_PRESET = 0xFF64D2FF;

    private static final int CELL = 46;
    private static final int NAME_H = 10;
    private static final int GAP = 5;
    private static final int SIDEBAR_W = 86;
    private static final int VIEW_ROW = 14;
    private static final int FOLDER_ROW = 12;
    private static final long DOUBLE_CLICK_MS = 300;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public enum View {
        ALL("all"), FAVORITES("favorites"), RECENT("recent"), PRESETS("presets"), FOLDERS("folders");

        final Component title;

        View(String key) {
            this.title = Component.translatable("gui.mediadisplay.lib.view." + key);
        }
    }

    private enum Sort {
        NEWEST("newest"), OLDEST("oldest"), NAME("name"), SIZE("size");

        final Component title;

        Sort(String key) {
            this.title = Component.translatable("gui.mediadisplay.lib.sort." + key);
        }
    }

    private enum Prompt { RENAME, FOLDER }

    /** Pozycja siatki: materiał albo preset (z materiałem, którego używa). */
    private record Item(String key, MediaEntry media, @Nullable Preset preset) {
        boolean isPreset() {
            return preset != null;
        }

        String id() {
            return preset != null ? preset.id() : media.id();
        }

        String name() {
            return preset != null ? preset.name() : media.name();
        }

        long time() {
            return preset != null ? preset.createdAt() : media.importedAt();
        }
    }

    private record ActionButton(FlatButton button, BooleanSupplier enabled) {}

    private record FolderRow(int x, int y, int w, int h, String folder) {}

    private static View lastView = View.ALL;
    private static Sort lastSort = Sort.NEWEST;
    @Nullable
    private static MediaFormat lastFormat;
    private static String lastFolder = "";

    @Nullable
    private final MediaEditorScreen parent;
    private View view = lastView;
    private Sort sort = lastSort;
    @Nullable
    private MediaFormat format = lastFormat;
    private String folder = lastFolder;
    private String search = "";
    private String urlText = "";
    private String promptText = "";
    @Nullable
    private Prompt prompt;

    private final List<Item> items = new ArrayList<>();
    private final Map<String, Item> byKey = new HashMap<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    @Nullable
    private String anchorKey;
    private String signature = "";
    private int scrollRow;
    private int folderScroll;
    @Nullable
    private String lastClickKey;
    private long lastClickMs;
    private boolean returning;
    /** Przejście do okna ustawień – edycja (gdy biblioteka jest z edytora) trwa dalej. */
    private boolean openingSettings;
    private final PendingImport pending = new PendingImport();

    @Nullable
    private EditBox searchBox;
    @Nullable
    private EditBox urlBox;
    @Nullable
    private EditBox promptBox;
    private final List<ActionButton> actions = new ArrayList<>();
    /** Menu PPM na miniaturze (np. „Kopiuj ścieżkę”). */
    @Nullable
    private ContextMenu menu;
    private final List<FolderRow> folderRows = new ArrayList<>();

    private int winX, winY, winW, winH;
    private int sideX, sideY, sideW, sideH;
    private int gridX, gridY, gridW, gridH;
    private int buttonsY;

    /** @param parent edytor, z którego otwarto bibliotekę, albo null (SHIFT+PPM z Media Item w ręce) */
    public LibraryScreen(@Nullable MediaEditorScreen parent) {
        super(Component.translatable("gui.mediadisplay.lib.title"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ================================================================== układ

    @Override
    protected void init() {
        UiScale.apply(this);
        menu = null;
        openingSettings = false;
        actions.clear();
        searchBox = null;
        urlBox = null;
        promptBox = null;

        winW = Math.min(width - 12, 480);
        winH = Math.min(height - 10, 280);
        winX = (width - winW) / 2;
        winY = (height - winH) / 2;
        boolean op = ImportActions.isOp();

        int top = winY + 18;
        sideX = winX + 6;
        sideW = SIDEBAR_W;
        gridX = sideX + sideW + 6;
        gridW = winX + winW - 6 - gridX;
        buttonsY = winY + winH - 30;
        sideY = top;
        sideH = buttonsY - 4 - top;

        { // ustawienia cache i pobierania – także z biblioteki otwartej w edytorze (edycja trwa w tle)
            Component settings = Component.translatable("gui.mediadisplay.lib.settings");
            int sw = font.width(settings) + 10;
            addRenderableWidget(new FlatButton(winX + 6 + font.width(title) + 10, winY + 3, sw, 12, () -> settings,
                    () -> {
                        openingSettings = true;
                        minecraft.setScreen(new ClientSettingsScreen(this));
                    }));
        }

        // Wyszukiwanie, format, sortowanie.
        int sortW = Math.min(100, Math.max(70, gridW / 4));
        int formatW = Math.min(84, Math.max(60, gridW / 5));
        searchBox = new EditBox(font, gridX + 1, top + 1, gridW - sortW - formatW - 10, 11, Component.translatable("gui.mediadisplay.lib.search"));
        searchBox.setMaxLength(64);
        searchBox.setValue(search);
        searchBox.setResponder(s -> {
            search = s;
            scrollRow = 0;
        });
        searchBox.setHint(Component.translatable("gui.mediadisplay.lib.search").withStyle(s -> s.withColor(0x6B7380)));
        addRenderableWidget(searchBox);
        addRenderableWidget(new FlatButton(gridX + gridW - sortW - formatW - 4, top, formatW, 13,
                () -> Component.translatable("gui.mediadisplay.lib.format",
                        format == null ? Component.translatable("gui.mediadisplay.lib.format_all") : Component.literal(format.displayName)),
                this::cycleFormat));
        FlatButton sortButton = addRenderableWidget(new FlatButton(gridX + gridW - sortW, top, sortW, 13,
                () -> Component.translatable("gui.mediadisplay.lib.sort", sort.title), this::cycleSort));
        actions.add(new ActionButton(sortButton, () -> view != View.RECENT));

        int y = top + 17;
        if (op) { // Import nowych materiałów (tylko OP).
            // Szerokość przycisków wg tekstu (np. „Paste (Ctrl+V)” nie jest ucięty).
            Component tImport = Component.translatable("gui.mediadisplay.import");
            Component tFile = Component.translatable("gui.mediadisplay.lib.file");
            Component tPaste = Component.translatable("gui.mediadisplay.paste");
            int wImport = Math.max(40, font.width(tImport) + 10);
            int wFile = Math.max(40, font.width(tFile) + 10);
            int wPaste = Math.max(40, font.width(tPaste) + 10);
            int buttonsW = wImport + wFile + wPaste + 12;
            urlBox = new EditBox(font, gridX + 1, y + 1, Math.max(40, gridW - buttonsW - 2), 11, Component.translatable("gui.mediadisplay.url_hint"));
            urlBox.setMaxLength(2048);
            urlBox.setValue(urlText);
            urlBox.setResponder(s -> urlText = s);
            urlBox.setHint(Component.translatable("gui.mediadisplay.url_hint").withStyle(s -> s.withColor(0x6B7380)));
            addRenderableWidget(urlBox);
            int bx = gridX + gridW - buttonsW + 4;
            addRenderableWidget(new FlatButton(bx, y, wImport, 13, () -> tImport, this::importUrl));
            bx += wImport + 4;
            addRenderableWidget(new FlatButton(bx, y, wFile, 13, () -> tFile, () -> ImportActions.pickFile(pending)));
            bx += wFile + 4;
            addRenderableWidget(new FlatButton(bx, y, wPaste, 13, () -> tPaste, () -> ImportActions.paste(pending)));
            y += 17;
        }
        gridY = y;
        gridH = buttonsY - 4 - gridY;

        if (prompt != null) initPrompt();
        else initActions(op);
    }

    private void initActions(boolean op) {
        record Spec(Supplier<Component> label, Runnable action, BooleanSupplier enabled, boolean right) {}
        List<Spec> specs = new ArrayList<>();
        specs.add(new Spec(() -> Component.translatable(parent != null ? "gui.mediadisplay.lib.use" : "gui.mediadisplay.lib.to_hand"),
                this::primary, this::canPrimary, false));
        specs.add(new Spec(() -> Component.translatable("gui.mediadisplay.lib.to_inventory"), this::toInventory, this::canInventory, false));
        specs.add(new Spec(() -> Component.translatable(allFavorite() ? "gui.mediadisplay.lib.unfavorite" : "gui.mediadisplay.lib.favorite"),
                this::toggleFavorite, () -> !selected.isEmpty(), false));
        if (view == View.PRESETS) {
            specs.add(new Spec(() -> Component.translatable("gui.mediadisplay.lib.delete_preset"), this::deletePresets,
                    this::canDeletePresets, true));
        } else if (op) {
            specs.add(new Spec(() -> Component.translatable("gui.mediadisplay.lib.folder"), () -> openPrompt(Prompt.FOLDER),
                    () -> !selected.isEmpty(), false));
            specs.add(new Spec(() -> Component.translatable("gui.mediadisplay.lib.rename"), () -> openPrompt(Prompt.RENAME),
                    () -> selected.size() == 1, false));
            specs.add(new Spec(() -> Component.translatable("gui.mediadisplay.lib.delete"), this::deleteFromServer,
                    () -> !selected.isEmpty(), true));
        }
        int avail = winW - 12;
        int gaps = 4 * (specs.size() - 1);
        int total = gaps;
        int[] widths = new int[specs.size()];
        for (int i = 0; i < specs.size(); i++) {
            widths[i] = font.width(specs.get(i).label().get()) + 12;
            total += widths[i];
        }
        if (total > avail) { // wąskie okno – przyciski proporcjonalnie węższe
            float k = (float) (avail - gaps) / (total - gaps);
            for (int i = 0; i < widths.length; i++) widths[i] = Math.max(24, (int) (widths[i] * k));
        }
        int x = winX + 6;
        for (int i = 0; i < specs.size(); i++) {
            Spec s = specs.get(i);
            int bx = s.right() ? winX + winW - 6 - widths[i] : x;
            FlatButton b = addRenderableWidget(new FlatButton(bx, buttonsY, widths[i], 13, s.label(), s.action()));
            actions.add(new ActionButton(b, s.enabled()));
            x += widths[i] + 4;
        }
    }

    private void initPrompt() {
        Component label = Component.translatable(prompt == Prompt.RENAME ? "gui.mediadisplay.lib.new_name" : "gui.mediadisplay.lib.folder_name");
        int lw = font.width(label) + 6;
        int bw = 56;
        int x = winX + 6 + lw;
        int w = winW - 12 - lw - 2 * (bw + 4);
        promptBox = new EditBox(font, x + 1, buttonsY + 1, w - 2, 11, label);
        promptBox.setMaxLength(prompt == Prompt.RENAME ? 64 : 32);
        promptBox.setValue(promptText);
        promptBox.setResponder(s -> promptText = s);
        if (prompt == Prompt.FOLDER) {
            promptBox.setHint(Component.translatable("gui.mediadisplay.lib.folder_hint").withStyle(s -> s.withColor(0x6B7380)));
        }
        addRenderableWidget(promptBox);
        addRenderableWidget(new FlatButton(x + w + 4, buttonsY, bw, 13, () -> Component.translatable("gui.mediadisplay.lib.ok"), this::confirmPrompt));
        addRenderableWidget(new FlatButton(x + w + bw + 8, buttonsY, bw, 13, () -> Component.translatable("gui.mediadisplay.lib.cancel"),
                this::cancelPrompt));
        setFocused(promptBox);
    }

    // ================================================================== dane

    private void refreshItems() {
        String sig = ClientCatalog.revision() + "/" + ClientPresets.revision() + "/" + ClientPrefs.revision() + "/" + view + "/"
                + sort + "/" + format + "/" + folder + "/" + search;
        if (sig.equals(signature)) return;
        signature = sig;

        List<Item> base = new ArrayList<>();
        switch (view) {
            case ALL -> {
                for (MediaEntry e : ClientCatalog.all()) base.add(mediaItem(e));
            }
            case FOLDERS -> {
                List<String> folders = folders();
                if (!folders.isEmpty() && !folders.contains(folder)) folder = folders.get(0);
                lastFolder = folder;
                for (MediaEntry e : ClientCatalog.all()) if (e.folder().equals(folder)) base.add(mediaItem(e));
            }
            case PRESETS -> {
                for (Preset p : ClientPresets.all()) {
                    Item it = presetItem(p);
                    if (it != null) base.add(it);
                }
            }
            case FAVORITES -> {
                for (MediaEntry e : ClientCatalog.all()) if (ClientPrefs.isFavorite(e.id())) base.add(mediaItem(e));
                for (Preset p : ClientPresets.all()) {
                    Item it = presetItem(p);
                    if (it != null && ClientPrefs.isFavorite(it.key())) base.add(it);
                }
            }
            case RECENT -> {
                for (String key : ClientPrefs.recent()) {
                    Item it = itemForKey(key);
                    if (it != null) base.add(it);
                }
            }
        }

        String q = search.trim().toLowerCase(Locale.ROOT);
        items.clear();
        byKey.clear();
        for (Item it : base) {
            if (format != null && it.media().format() != format) continue;
            if (!q.isEmpty() && !matches(it, q)) continue;
            items.add(it);
        }
        if (view != View.RECENT) items.sort(comparator());
        for (Item it : items) byKey.put(it.key(), it);
        selected.retainAll(byKey.keySet());
        if (anchorKey != null && !byKey.containsKey(anchorKey)) anchorKey = null;
        scrollRow = Mth.clamp(scrollRow, 0, maxScroll());
    }

    private static Item mediaItem(MediaEntry e) {
        return new Item(e.id(), e, null);
    }

    @Nullable
    private static Item presetItem(Preset p) {
        MediaEntry e = ClientCatalog.get(p.mediaId());
        return e == null ? null : new Item(ClientPrefs.presetKey(p.id()), e, p);
    }

    @Nullable
    private static Item itemForKey(String key) {
        if (key.startsWith("p:")) {
            Preset p = ClientPresets.get(key.substring(2));
            return p == null ? null : presetItem(p);
        }
        MediaEntry e = ClientCatalog.get(key);
        return e == null ? null : mediaItem(e);
    }

    private static boolean matches(Item it, String q) {
        MediaEntry e = it.media();
        if (e.name().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (e.authorName().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (e.folder().toLowerCase(Locale.ROOT).contains(q)) return true;
        Preset p = it.preset();
        return p != null && (p.name().toLowerCase(Locale.ROOT).contains(q) || p.authorName().toLowerCase(Locale.ROOT).contains(q));
    }

    private Comparator<Item> comparator() {
        Comparator<Item> byName = Comparator.comparing(Item::name, String.CASE_INSENSITIVE_ORDER);
        return switch (sort) {
            case NEWEST -> Comparator.comparingLong(Item::time).reversed().thenComparing(byName);
            case OLDEST -> Comparator.comparingLong(Item::time).thenComparing(byName);
            case NAME -> byName.thenComparing(Comparator.comparingLong(Item::time).reversed());
            case SIZE -> Comparator.comparingLong((Item it) -> it.media().size()).reversed().thenComparing(byName);
        };
    }

    /** Foldery biblioteki (pusty = „bez folderu”, jeśli są takie materiały). */
    private static List<String> folders() {
        Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        boolean loose = false;
        for (MediaEntry e : ClientCatalog.all()) {
            if (e.folder().isEmpty()) loose = true;
            else set.add(e.folder());
        }
        List<String> list = new ArrayList<>(set);
        if (loose) list.add("");
        return list;
    }

    private List<Item> selectedItems() {
        List<Item> list = new ArrayList<>();
        for (String k : selected) {
            Item it = byKey.get(k);
            if (it != null) list.add(it);
        }
        return list;
    }

    // ================================================================== akcje

    private boolean isOp() {
        return ImportActions.isOp();
    }

    private boolean holdingMediaItem() {
        return minecraft != null && minecraft.player != null && minecraft.player.getMainHandItem().getItem() instanceof MediaItem;
    }

    private boolean canPrimary() {
        return selected.size() == 1 && (parent != null || holdingMediaItem());
    }

    private boolean canInventory() {
        return !selected.isEmpty() && minecraft != null && minecraft.player != null
                && (minecraft.player.isCreative() || isOp());
    }

    private boolean canDeletePresets() {
        if (selected.isEmpty() || minecraft == null || minecraft.player == null) return false;
        if (isOp()) return true;
        for (Item it : selectedItems()) {
            if (it.preset() == null || !it.preset().authorId().equals(minecraft.player.getUUID())) return false;
        }
        return true;
    }

    private boolean allFavorite() {
        if (selected.isEmpty()) return false;
        for (String k : selected) if (!ClientPrefs.isFavorite(k)) return false;
        return true;
    }

    /** Do ręki (podmiana w trzymanym Media Item) albo – z edytora – użycie w edytowanym obrazie. */
    private void primary() {
        if (!canPrimary()) return;
        Item it = selectedItems().get(0);
        ClientPrefs.markRecent(it.key());
        if (parent != null) {
            if (it.preset() != null) parent.usePreset(it.preset());
            else parent.useMedia(it.media());
            onClose();
            return;
        }
        ModNetwork.CHANNEL.sendToServer(new LibraryTakePacket(it.isPreset(), List.of(it.id()), false));
        onClose();
    }

    private void toInventory() {
        if (!canInventory()) return;
        List<Item> list = selectedItems();
        List<String> ids = new ArrayList<>();
        boolean presets = view == View.PRESETS;
        for (Item it : list) {
            if (it.isPreset() != presets) continue;
            ids.add(it.id());
        }
        if (ids.isEmpty()) { // widok mieszany (Ulubione/Ostatnie) – osobno materiały i presety
            presets = !presets;
            for (Item it : list) if (it.isPreset() == presets) ids.add(it.id());
        }
        if (ids.isEmpty()) return;
        for (Item it : list) ClientPrefs.markRecent(it.key());
        ModNetwork.CHANNEL.sendToServer(new LibraryTakePacket(presets, ids, true));
    }

    private void toggleFavorite() {
        if (selected.isEmpty()) return;
        ClientPrefs.setFavorite(new ArrayList<>(selected), !allFavorite());
    }

    private void deleteFromServer() {
        if (!isOp() || selected.isEmpty()) return;
        List<String> ids = new ArrayList<>();
        for (Item it : selectedItems()) if (!it.isPreset()) ids.add(it.id());
        if (ids.isEmpty()) return;
        // Bez okna potwierdzenia (specyfikacja); usunięcie nie podlega cofaniu.
        sendBatched(ids, LibraryDeletePacket::new);
        selected.clear();
        anchorKey = null;
    }

    private void deletePresets() {
        if (!canDeletePresets()) return;
        List<String> ids = new ArrayList<>();
        for (Item it : selectedItems()) if (it.preset() != null) ids.add(it.preset().id());
        if (ids.isEmpty()) return;
        sendBatched(ids, PresetDeletePacket::new);
        selected.clear();
        anchorKey = null;
    }

    /** Pakiet mieści najwyżej {@link ModNetwork#MAX_IDS} identyfikatorów – większe zaznaczenie idzie w kilku paczkach. */
    private static void sendBatched(List<String> ids, Function<List<String>, Object> packet) {
        for (int i = 0; i < ids.size(); i += ModNetwork.MAX_IDS) {
            ModNetwork.CHANNEL.sendToServer(packet.apply(List.copyOf(ids.subList(i, Math.min(ids.size(), i + ModNetwork.MAX_IDS)))));
        }
    }

    private void openPrompt(Prompt p) {
        List<Item> list = selectedItems();
        if (list.isEmpty() || !isOp()) return;
        if (p == Prompt.RENAME) {
            if (list.size() != 1) return;
            promptText = list.get(0).media().name();
        } else {
            String common = list.get(0).media().folder();
            for (Item it : list) if (!it.media().folder().equals(common)) common = "";
            promptText = common;
        }
        prompt = p;
        rebuildWidgets();
    }

    private void confirmPrompt() {
        if (prompt == null) return;
        List<String> ids = new ArrayList<>();
        for (Item it : selectedItems()) if (!it.isPreset()) ids.add(it.id());
        String text = promptText.trim();
        if (!ids.isEmpty()) {
            if (prompt == Prompt.RENAME && !text.isEmpty()) {
                sendBatched(ids, batch -> new LibraryEditPacket(batch, text, null));
            } else if (prompt == Prompt.FOLDER) {
                sendBatched(ids, batch -> new LibraryEditPacket(batch, null, text));
            }
        }
        cancelPrompt();
    }

    private void cancelPrompt() {
        prompt = null;
        promptText = "";
        rebuildWidgets();
    }

    private void importUrl() {
        if (ImportActions.importUrl(urlText, pending)) {
            urlText = "";
            if (urlBox != null) urlBox.setValue("");
        }
    }

    private void cycleFormat() {
        MediaFormat[] all = MediaFormat.values();
        format = format == null ? all[0] : format.ordinal() + 1 < all.length ? all[format.ordinal() + 1] : null;
        lastFormat = format;
        scrollRow = 0;
    }

    private void cycleSort() {
        sort = Sort.values()[(sort.ordinal() + 1) % Sort.values().length];
        lastSort = sort;
    }

    private void switchView(View v) {
        if (v == view) return;
        view = v;
        lastView = v;
        selected.clear();
        anchorKey = null;
        scrollRow = 0;
        prompt = null;
        rebuildWidgets();
    }

    /** Zaznacz i pokaż materiał (np. właśnie zaimportowany). */
    private void reveal(String key) {
        refreshItems();
        int index = indexOf(key);
        if (index < 0) return;
        selected.clear();
        selected.add(key);
        anchorKey = key;
        int row = index / columns();
        if (row < scrollRow) scrollRow = row;
        if (row >= scrollRow + visibleRows()) scrollRow = row - visibleRows() + 1;
        scrollRow = Mth.clamp(scrollRow, 0, maxScroll());
    }

    private int indexOf(String key) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).key().equals(key)) return i;
        return -1;
    }

    // ================================================================== siatka

    private int columns() {
        return Math.max(1, (gridW - 6 + GAP) / (CELL + GAP));
    }

    private int rowHeight() {
        return CELL + NAME_H + GAP;
    }

    private int visibleRows() {
        return Math.max(1, (gridH - 6 + GAP) / rowHeight());
    }

    private int maxScroll() {
        int cols = columns();
        int rows = (items.size() + cols - 1) / cols;
        return Math.max(0, rows - visibleRows());
    }

    private int gridLeft() {
        int cols = columns();
        int used = cols * (CELL + GAP) - GAP;
        return gridX + Math.max(3, (gridW - used) / 2);
    }

    @Nullable
    private Item itemAt(double mx, double my) {
        if (mx < gridX || mx >= gridX + gridW || my < gridY || my >= gridY + gridH) return null;
        int cols = columns();
        int cx = (int) Math.floor((mx - gridLeft()) / (CELL + GAP));
        int cy = (int) Math.floor((my - gridY - 3) / rowHeight());
        if (cx < 0 || cx >= cols || cy < 0 || cy >= visibleRows()) return null;
        double inX = mx - gridLeft() - cx * (CELL + GAP);
        double inY = my - gridY - 3 - cy * rowHeight();
        if (inX >= CELL || inY >= CELL + NAME_H) return null;
        int index = (cy + scrollRow) * cols + cx;
        return index >= 0 && index < items.size() ? items.get(index) : null;
    }

    private void clickItem(Item it) {
        String key = it.key();
        long now = Util.getMillis();
        boolean doubleClick = key.equals(lastClickKey) && now - lastClickMs < DOUBLE_CLICK_MS && !hasControlDown() && !hasShiftDown();
        lastClickKey = key;
        lastClickMs = now;
        if (hasShiftDown() && anchorKey != null && indexOf(anchorKey) >= 0) {
            // SHIFT – zakres w aktualnej kolejności (z CTRL – dodany do zaznaczenia).
            int a = indexOf(anchorKey), b = indexOf(key);
            if (!hasControlDown()) selected.clear();
            for (int i = Math.min(a, b); i <= Math.max(a, b); i++) selected.add(items.get(i).key());
            return;
        }
        if (hasControlDown()) { // CTRL – wybór/odznaczenie pojedynczej pozycji
            if (!selected.remove(key)) selected.add(key);
            anchorKey = key;
            return;
        }
        selected.clear();
        selected.add(key);
        anchorKey = key;
        if (doubleClick) {
            if (canPrimary()) primary();
            else if (canInventory()) toInventory();
        }
    }

    // ================================================================== cykl życia

    @Override
    public void tick() {
        if (parent != null && !parent.keepAliveFromChild()) return;
        if (searchBox != null) searchBox.tick();
        if (urlBox != null) urlBox.tick();
        if (promptBox != null) promptBox.tick();
        MediaEntry imported = pending.poll();
        if (imported != null) {
            if (view != View.ALL && view != View.FOLDERS) switchView(View.ALL);
            if (view == View.FOLDERS) folder = imported.folder();
            reveal(imported.id());
        }
    }

    @Override
    public void onClose() {
        if (parent != null && minecraft != null) { // ESC wraca do edytora
            returning = true;
            minecraft.setScreen(parent);
            return;
        }
        super.onClose();
    }

    @Override
    public void removed() {
        UiScale.restore();
        if (parent != null && !returning && !openingSettings) parent.shutdown(); // zamknięcie z zewnątrz – edytor też się kończy
    }

    /** Co tick okna ustawień otwartego z tej biblioteki: edycja w tle trwa (blokada, sygnał dla serwera). */
    void tickFromSettings() {
        if (parent != null) parent.keepAliveFromChild();
    }

    /** Okno ustawień zamknięte inaczej niż powrotem do biblioteki – edycja też się kończy. */
    void settingsClosedExternally() {
        if (parent != null) parent.shutdown();
    }

    // ================================================================== wejście

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (menu != null && keyCode == InputConstants.KEY_ESCAPE) { // ESC zamyka samo menu
            menu = null;
            return true;
        }
        boolean enter = keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER;
        if (prompt != null) {
            if (keyCode == InputConstants.KEY_ESCAPE) {
                cancelPrompt();
                return true;
            }
            if (enter) {
                confirmPrompt();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        boolean urlFocused = urlBox != null && urlBox.isFocused();
        boolean searchFocused = searchBox != null && searchBox.isFocused();
        if (urlFocused && enter) {
            importUrl();
            return true;
        }
        if (!urlFocused && !searchFocused) {
            if (hasControlDown() && keyCode == InputConstants.KEY_A) {
                refreshItems();
                selected.clear();
                for (Item it : items) selected.add(it.key());
                return true;
            }
            if (hasControlDown() && keyCode == InputConstants.KEY_V && isOp()) {
                ImportActions.paste(pending);
                return true;
            }
            if (enter && canPrimary()) {
                primary();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Pliki przeciągnięte z Eksploratora do okna gry – import do biblioteki (OP). */
    @Override
    public void onFilesDrop(List<Path> paths) {
        ImportActions.dropFiles(paths, pending);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (menu != null) { // kliknięcie przy otwartym menu: polecenie albo samo zamknięcie menu
            ContextMenu m = menu;
            menu = null;
            if (m.click(mouseX, mouseY) || button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && prompt == null) {
            Item it = itemAt(mouseX, mouseY);
            if (it != null && it.media() != null) {
                menu = ContextMenu.forMedia(it.media()).openAt((int) mouseX, (int) mouseY, width, height);
                return true;
            }
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            for (View v : View.values()) {
                int ry = sideY + 4 + v.ordinal() * VIEW_ROW;
                if (mouseX >= sideX && mouseX < sideX + sideW && mouseY >= ry && mouseY < ry + VIEW_ROW - 1) {
                    setFocused(null);
                    switchView(v);
                    return true;
                }
            }
            for (FolderRow r : folderRows) {
                if (mouseX >= r.x() && mouseX < r.x() + r.w() && mouseY >= r.y() && mouseY < r.y() + r.h()) {
                    if (!r.folder().equals(folder)) {
                        folder = r.folder();
                        lastFolder = folder;
                        selected.clear();
                        anchorKey = null;
                        scrollRow = 0;
                    }
                    return true;
                }
            }
            if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
                setFocused(null);
                Item it = itemAt(mouseX, mouseY);
                if (it != null) {
                    clickItem(it);
                } else if (!hasControlDown() && !hasShiftDown()) {
                    selected.clear();
                    anchorKey = null;
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
            scrollRow = Mth.clamp(scrollRow - (int) Math.signum(delta), 0, maxScroll());
            return true;
        }
        if (view == View.FOLDERS && mouseX >= sideX && mouseX < sideX + sideW && mouseY >= sideY && mouseY < sideY + sideH) {
            folderScroll = Math.max(0, folderScroll - (int) Math.signum(delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    // ================================================================== rysowanie

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        refreshItems();
        for (ActionButton a : actions) a.button().active = a.enabled().getAsBoolean();

        g.fill(0, 0, width, height, 0x66000000);
        g.fill(winX - 1, winY - 1, winX + winW + 1, winY + winH + 1, C_BORDER);
        g.fill(winX, winY, winX + winW, winY + winH, C_WINDOW);
        g.drawString(font, title, winX + 6, winY + 5, C_TEXT, false);
        Component esc = Component.translatable(parent != null ? "gui.mediadisplay.lib.esc_back" : "gui.mediadisplay.esc");
        int escX = winX + winW - font.width(esc) - 6;
        g.drawString(font, esc, escX, winY + 5, C_MUTED, false);
        if (isOp()) g.drawString(font, "OP", escX - font.width("OP") - 8, winY + 5, C_ACCENT, false);

        renderSidebar(g, mouseX, mouseY);
        Item hover = renderGrid(g, mouseX, mouseY);

        if (prompt != null) {
            Component label = Component.translatable(prompt == Prompt.RENAME ? "gui.mediadisplay.lib.new_name" : "gui.mediadisplay.lib.folder_name");
            g.drawString(font, label, winX + 6, buttonsY + 3, C_HEADER, false);
        }

        super.render(g, mouseX, mouseY, partialTick);

        // Stopka: stan albo liczba zaznaczonych i podpowiedź.
        int footerY = winY + winH - 11;
        Component status = StatusLine.current();
        Component footer;
        int color;
        if (status != null) {
            footer = status;
            color = StatusLine.color();
        } else if (ClientUpload.statusText() != null) {
            footer = ClientUpload.statusText();
            color = StatusLine.C_OK;
        } else {
            footer = Component.translatable("gui.mediadisplay.lib.footer", selected.size());
            color = C_MUTED;
        }
        Component count = Component.translatable("gui.mediadisplay.lib.count", items.size());
        int countW = font.width(count);
        g.drawString(font, font.plainSubstrByWidth(footer.getString(), winW - 20 - countW), winX + 6, footerY, color, false);
        g.drawString(font, count, winX + winW - 6 - countW, footerY, C_MUTED, false);

        if (menu != null) menu.render(g, mouseX, mouseY);
        else if (hover != null && prompt == null) renderHoverPreview(g, hover, mouseX, mouseY);
    }

    private void renderSidebar(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(sideX, sideY, sideX + sideW, sideY + sideH, C_PANEL);
        for (View v : View.values()) {
            int ry = sideY + 4 + v.ordinal() * VIEW_ROW;
            boolean active = v == view;
            boolean hover = mouseX >= sideX && mouseX < sideX + sideW && mouseY >= ry && mouseY < ry + VIEW_ROW - 1;
            if (active || hover) g.fill(sideX + 2, ry, sideX + sideW - 2, ry + VIEW_ROW - 1, active ? 0xFF232A33 : 0xFF1D2229);
            if (active) g.fill(sideX + 2, ry, sideX + 4, ry + VIEW_ROW - 1, C_ACCENT);
            g.drawString(font, font.plainSubstrByWidth(v.title.getString(), sideW - 14), sideX + 8, ry + 3, active ? C_TEXT : C_MUTED, false);
        }
        folderRows.clear();
        if (view != View.FOLDERS) return;
        List<String> folders = folders();
        int top = sideY + 4 + View.values().length * VIEW_ROW + 4;
        g.fill(sideX + 6, top - 3, sideX + sideW - 6, top - 2, C_BORDER);
        if (folders.isEmpty()) {
            g.drawString(font, Component.translatable("gui.mediadisplay.lib.no_folders"), sideX + 8, top + 2, 0xFF5B6576, false);
            return;
        }
        int fit = Math.max(1, (sideY + sideH - top - 2) / FOLDER_ROW);
        folderScroll = Mth.clamp(folderScroll, 0, Math.max(0, folders.size() - fit));
        for (int i = 0; i < fit && i + folderScroll < folders.size(); i++) {
            String f = folders.get(i + folderScroll);
            int ry = top + i * FOLDER_ROW;
            boolean active = f.equals(folder);
            boolean hover = mouseX >= sideX && mouseX < sideX + sideW && mouseY >= ry && mouseY < ry + FOLDER_ROW;
            if (active || hover) g.fill(sideX + 6, ry, sideX + sideW - 2, ry + FOLDER_ROW - 1, active ? 0xFF24402A : 0xFF1D2229);
            String label = f.isEmpty() ? Component.translatable("gui.mediadisplay.lib.no_folder").getString() : f;
            g.drawString(font, font.plainSubstrByWidth(label, sideW - 18), sideX + 10, ry + 2, active ? C_TEXT : C_MUTED, false);
            folderRows.add(new FolderRow(sideX, ry, sideW, FOLDER_ROW, f));
        }
    }

    @Nullable
    private Item renderGrid(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(gridX, gridY, gridX + gridW, gridY + gridH, C_PANEL);
        if (items.isEmpty()) {
            g.drawCenteredString(font, emptyMessage(), gridX + gridW / 2, gridY + gridH / 2 - 4, C_MUTED);
            return null;
        }
        Item hover = itemAt(mouseX, mouseY);
        int cols = columns();
        int rows = visibleRows();
        int left = gridLeft();
        g.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int index = (r + scrollRow) * cols + c;
                if (index >= items.size()) break;
                Item it = items.get(index);
                int x = left + c * (CELL + GAP);
                int y = gridY + 3 + r * rowHeight();
                boolean sel = selected.contains(it.key());
                int border = sel ? C_ACCENT : it == hover ? 0xFFE6EAF0 : 0xFF2E3440;
                if (sel) g.fill(x - 2, y - 2, x + CELL + 2, y + CELL + 2, 0x664CAF50);
                g.fill(x - 1, y - 1, x + CELL + 1, y + CELL + 1, border);
                g.fill(x, y, x + CELL, y + CELL, 0xFF0D0F13);
                drawImage(g, it.media(), x + 1, y + 1, CELL - 2, CELL - 2, false);
                if (it.media().format().animated()) {
                    g.drawString(font, "GIF", x + CELL - font.width("GIF") - 1, y + CELL - 9, C_STAR, true);
                }
                if (it.isPreset()) g.drawString(font, "P", x + CELL - font.width("P") - 2, y + 2, C_PRESET, true);
                if (ClientPrefs.isFavorite(it.key())) g.drawString(font, "★", x + 2, y + 2, C_STAR, true);
                String name = font.plainSubstrByWidth(it.name(), CELL + GAP - 1);
                g.drawString(font, name, x + (CELL - font.width(name)) / 2, y + CELL + 2, sel ? C_TEXT : C_MUTED, false);
            }
        }
        g.disableScissor();
        int maxScroll = maxScroll();
        if (maxScroll > 0) {
            int barH = Math.max(8, gridH * rows / (rows + maxScroll));
            int barY = gridY + (gridH - barH) * scrollRow / maxScroll;
            g.fill(gridX + gridW - 2, gridY, gridX + gridW, gridY + gridH, 0xFF1E222A);
            g.fill(gridX + gridW - 2, barY, gridX + gridW, barY + barH, 0xFF5B6576);
        }
        return hover;
    }

    private Component emptyMessage() {
        if (!search.isBlank() || format != null) return Component.translatable("gui.mediadisplay.lib.no_results");
        return switch (view) {
            case FAVORITES -> Component.translatable("gui.mediadisplay.lib.empty_favorites");
            case RECENT -> Component.translatable("gui.mediadisplay.lib.empty_recent");
            case PRESETS -> Component.translatable("gui.mediadisplay.lib.empty_presets");
            default -> Component.translatable("gui.mediadisplay.library_empty");
        };
    }

    /** Miniatura (albo pełny obraz w podglądzie) dopasowana proporcjami do pola. */
    private void drawImage(GuiGraphics g, MediaEntry e, int x, int y, int w, int h, boolean full) {
        ResourceLocation tex = full ? MediaTextureManager.preview(e.id()) : null; // GIF animowany w podglądzie
        if (tex == null) tex = MediaTextureManager.getThumbnail(e.id());
        if (tex == null) {
            String s = e.format().displayName;
            g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2, 0xFF5B6576, false);
            return;
        }
        float aspect = (float) e.width() / Math.max(1, e.height());
        int dw = w, dh = h;
        if (aspect >= (float) w / h) dh = Math.max(1, Math.round(w / aspect));
        else dw = Math.max(1, Math.round(h * aspect));
        RenderSystem.enableBlend();
        g.blit(tex, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    /** Powiększony podgląd z nazwą, formatem, rozdzielczością, rozmiarem, autorem i datą. */
    private void renderHoverPreview(GuiGraphics g, Item it, int mouseX, int mouseY) {
        MediaEntry e = it.media();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(it.name()).withStyle(s -> s.withColor(0xFFFFFF)));
        if (it.preset() != null) {
            lines.add(Component.translatable("gui.mediadisplay.lib.preset_of", e.name(), it.preset().authorName())
                    .withStyle(s -> s.withColor(0x64D2FF)));
        }
        lines.add(Component.translatable("gui.mediadisplay.media_info", e.format().displayName, e.resolution(),
                MediaEditorScreen.formatSize(e.size())).withStyle(s -> s.withColor(0xA0A8B4)));
        lines.add(Component.translatable("gui.mediadisplay.author", e.authorName(),
                Instant.ofEpochMilli(e.importedAt()).atZone(ZoneId.systemDefault()).format(DATE_FMT)).withStyle(s -> s.withColor(0x7A8494)));
        if (!e.folder().isEmpty()) {
            lines.add(Component.translatable("gui.mediadisplay.lib.in_folder", e.folder()).withStyle(s -> s.withColor(0x7A8494)));
        }
        int textW = 0;
        for (Component c : lines) textW = Math.max(textW, font.width(c));
        int maxImg = Math.min(128, Math.max(48, height / 3));
        float aspect = (float) e.width() / Math.max(1, e.height());
        int iw = aspect >= 1f ? maxImg : Math.max(1, Math.round(maxImg * aspect));
        int ih = aspect >= 1f ? Math.max(1, Math.round(maxImg / aspect)) : maxImg;
        int pw = Math.max(iw, textW) + 10;
        int ph = ih + 10 + lines.size() * 10 + 2;
        int px = mouseX + 14;
        if (px + pw > width - 4) px = mouseX - 14 - pw;
        px = Math.max(4, px);
        int py = Mth.clamp(mouseY - 10, 4, Math.max(4, height - ph - 4));

        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, 0xFF3B4250);
        g.fill(px, py, px + pw, py + ph, 0xF50F1216);
        drawImage(g, e, px + (pw - iw) / 2, py + 5, iw, ih, true);
        int ty = py + ih + 9;
        for (Component c : lines) {
            g.drawString(font, c, px + 5, ty, 0xFFFFFFFF, false);
            ty += 10;
        }
        g.pose().popPose();
    }
}
