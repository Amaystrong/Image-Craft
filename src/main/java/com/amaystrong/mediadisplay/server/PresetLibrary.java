package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.Preset;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.PresetSyncPacket;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Presety serwera: world/mediadisplay/presets.json. Preset = materiał + zapisana konfiguracja
 * (bez orientacji bazowej). Zapisuje każdy gracz, usuwa autor albo OP. Wątek serwera.
 */
public final class PresetLibrary {
    public static final int MAX_PER_PLAYER = 64;
    public static final int MAX_TOTAL = 2048;
    public static final int MAX_NAME = 32;
    private static final int SYNC_PAGE = 256;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final long SAVE_INTERVAL_MS = 5_000;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MediaDisplay-Presets");
        t.setDaemon(true);
        return t;
    });
    @Nullable
    private static PresetLibrary instance;

    private final Path file;
    private final Map<String, Preset> presets = new LinkedHashMap<>();
    private boolean dirty;
    private long lastSaveMs;

    private PresetLibrary(MinecraftServer server) {
        this.file = server.getWorldPath(LevelResource.ROOT).resolve("mediadisplay").resolve("presets.json");
    }

    @Nullable
    public static PresetLibrary get() {
        return instance;
    }

    public static void start(MinecraftServer server) {
        PresetLibrary lib = new PresetLibrary(server);
        lib.load();
        instance = lib;
    }

    /** Zamknięcie świata: niezapisane zmiany trafiają na dysk, zanim serwer się wyłączy. */
    public static void stop() {
        PresetLibrary lib = instance;
        instance = null;
        if (lib == null) return;
        if (lib.dirty) lib.saveAsync();
        try {
            IO.submit(() -> {}).get(30, TimeUnit.SECONDS); // także zapis rozpoczęty wcześniej
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException ex) {
            MediaDisplay.LOGGER.error("Presety mogly nie zostac zapisane", ex);
        }
    }

    @Nullable
    public Preset preset(String id) {
        return presets.get(id);
    }

    public List<Preset> all() {
        List<Preset> list = new ArrayList<>(presets.values());
        list.sort(Comparator.comparingLong(Preset::createdAt).reversed());
        return list;
    }

    public static String cleanName(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "").trim();
        if (s.length() > MAX_NAME) s = s.substring(0, MAX_NAME).trim();
        return s;
    }

    /** Nowy preset; zwraca go albo klucz tłumaczenia błędu (String). */
    public Object create(ServerPlayer player, String rawName, MediaConfig rawConfig) {
        String name = cleanName(rawName);
        if (name.isEmpty()) return "error.mediadisplay.preset_name";
        MediaConfig config = rawConfig.copy().sanitize();
        config.baseYaw = 0f;
        config.basePitch = 0f;
        config.attach = MediaConfig.ATTACH_AIR;
        MediaLibrary.dropUnknown(config);
        if (!config.hasMedia()) return "error.mediadisplay.preset_no_media";
        if (presets.size() >= MAX_TOTAL) return "error.mediadisplay.preset_limit_total";
        UUID author = player.getUUID();
        long own = presets.values().stream().filter(p -> p.authorId().equals(author)).count();
        if (own >= MAX_PER_PLAYER) return "error.mediadisplay.preset_limit";
        Preset preset = new Preset(UUID.randomUUID().toString(), name, config, author, player.getGameProfile().getName(),
                System.currentTimeMillis());
        presets.put(preset.id(), preset);
        markDirty();
        broadcast(List.of(preset), List.of());
        return preset;
    }

    /** Usuwa presety, do których gracz ma prawo (autor albo OP); zwraca liczbę usuniętych. */
    public int delete(ServerPlayer player, Collection<String> ids) {
        boolean op = player.hasPermissions(2);
        List<String> removed = new ArrayList<>();
        for (String id : ids) {
            Preset p = presets.get(id);
            if (p == null || !(op || p.authorId().equals(player.getUUID()))) continue;
            presets.remove(id);
            removed.add(id);
        }
        if (!removed.isEmpty()) {
            markDirty();
            broadcast(List.of(), removed);
        }
        return removed.size();
    }

    /** Materiał usunięty z biblioteki: znika ze slajdów presetów, a presety bez żadnego obrazu znikają razem z nim. */
    public void removeByMedia(Set<String> mediaIds) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        List<String> removed = new ArrayList<>();
        List<Preset> changed = new ArrayList<>();
        for (Preset p : List.copyOf(presets.values())) {
            MediaConfig c = p.config().copy();
            if (!c.removeMedia(mediaIds::contains, lib::aspect)) continue;
            if (c.hasMedia()) {
                Preset n = new Preset(p.id(), p.name(), c, p.authorId(), p.authorName(), p.createdAt());
                presets.put(n.id(), n);
                changed.add(n);
            } else {
                presets.remove(p.id());
                removed.add(p.id());
            }
        }
        if (!removed.isEmpty() || !changed.isEmpty()) {
            markDirty();
            broadcast(changed, removed);
        }
    }

    public void sendAll(ServerPlayer player) {
        List<Preset> all = all();
        PacketDistributor.PacketTarget target = PacketDistributor.PLAYER.with(() -> player);
        if (all.isEmpty()) {
            ModNetwork.CHANNEL.send(target, new PresetSyncPacket(true, List.of(), List.of()));
            return;
        }
        for (int i = 0; i < all.size(); i += SYNC_PAGE) {
            List<Preset> page = all.subList(i, Math.min(all.size(), i + SYNC_PAGE));
            ModNetwork.CHANNEL.send(target, new PresetSyncPacket(i == 0, List.copyOf(page), List.of()));
        }
    }

    /** Dłuższe listy idą w kilku pakietach (limit identyfikatorów i rozmiaru pakietu). */
    private static void broadcast(List<Preset> added, List<String> removed) {
        for (int i = 0; i < added.size(); i += SYNC_PAGE) {
            send(added.subList(i, Math.min(added.size(), i + SYNC_PAGE)), List.of());
        }
        for (int i = 0; i < removed.size(); i += ModNetwork.MAX_IDS) {
            send(List.of(), removed.subList(i, Math.min(removed.size(), i + ModNetwork.MAX_IDS)));
        }
    }

    private static void send(List<Preset> added, List<String> removed) {
        ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), new PresetSyncPacket(false, List.copyOf(added), List.copyOf(removed)));
    }

    // ------------------------------------------------------------------ zapis

    private void load() {
        JsonStore.Loaded loaded = JsonStore.read(file, "presets");
        if (loaded.root() == null) return;
        int bad = 0;
        for (JsonElement el : loaded.root().getAsJsonArray("presets")) {
            try {
                JsonObject o = el.getAsJsonObject();
                CompoundTag tag = TagParser.parseTag(o.get("config").getAsString());
                Preset p = new Preset(o.get("id").getAsString(), cleanName(o.get("name").getAsString()),
                        MediaConfig.fromTag(tag).sanitize(), UUID.fromString(o.get("authorId").getAsString()),
                        o.get("authorName").getAsString(), o.get("createdAt").getAsLong());
                presets.put(p.id(), p);
            } catch (Exception ex) {
                bad++;
                MediaDisplay.LOGGER.warn("Pominieto uszkodzony preset w {}", file, ex);
            }
        }
        if (bad > 0 && !loaded.damaged()) JsonStore.keepDamaged(file); // pominięte presety zostają w kopii
        MediaDisplay.LOGGER.info("Presety MediaDisplay: {}", presets.size());
    }

    /** Zmiana do zapisania – plik zapisuje zbiorczo {@link #tick()}, a nie każda zmiana osobno. */
    private void markDirty() {
        dirty = true;
    }

    /** Co sekundę: najwyżej jeden zapis na {@link #SAVE_INTERVAL_MS}, w osobnym wątku. Wątek serwera. */
    static void tick() {
        PresetLibrary lib = instance;
        if (lib == null || !lib.dirty || System.currentTimeMillis() - lib.lastSaveMs < SAVE_INTERVAL_MS) return;
        lib.saveAsync();
    }

    private void saveAsync() {
        dirty = false;
        lastSaveMs = System.currentTimeMillis();
        List<Preset> snapshot = List.copyOf(presets.values());
        IO.execute(() -> write(file, snapshot));
    }

    private static void write(Path file, List<Preset> presets) {
        JsonArray arr = new JsonArray();
        for (Preset p : presets) {
            JsonObject o = new JsonObject();
            o.addProperty("id", p.id());
            o.addProperty("name", p.name());
            o.addProperty("authorId", p.authorId().toString());
            o.addProperty("authorName", p.authorName());
            o.addProperty("createdAt", p.createdAt());
            o.addProperty("config", p.config().save(new CompoundTag()).toString());
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("presets", arr);
        try {
            JsonStore.write(file, GSON.toJson(root));
        } catch (IOException ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie zapisac {}", file, ex);
        }
    }
}
