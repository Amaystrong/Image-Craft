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
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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

    @Nullable
    private static PresetLibrary instance;

    private final Path file;
    private final Map<String, Preset> presets = new LinkedHashMap<>();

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

    public static void stop() {
        instance = null;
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
        MediaLibrary lib = MediaLibrary.get();
        if (!config.hasMedia() || lib == null || lib.get(config.mediaId).isEmpty()) return "error.mediadisplay.preset_no_media";
        if (presets.size() >= MAX_TOTAL) return "error.mediadisplay.preset_limit_total";
        UUID author = player.getUUID();
        long own = presets.values().stream().filter(p -> p.authorId().equals(author)).count();
        if (own >= MAX_PER_PLAYER) return "error.mediadisplay.preset_limit";
        Preset preset = new Preset(UUID.randomUUID().toString(), name, config, author, player.getGameProfile().getName(),
                System.currentTimeMillis());
        presets.put(preset.id(), preset);
        save();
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
            save();
            broadcast(List.of(), removed);
        }
        return removed.size();
    }

    /** Materiał usunięty z biblioteki – powiązane presety znikają razem z nim. */
    public void removeByMedia(Set<String> mediaIds) {
        List<String> removed = new ArrayList<>();
        presets.values().removeIf(p -> {
            if (!mediaIds.contains(p.mediaId())) return false;
            removed.add(p.id());
            return true;
        });
        if (!removed.isEmpty()) {
            save();
            broadcast(List.of(), removed);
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

    /** Pakiet mieści najwyżej {@link ModNetwork#MAX_IDS} usuniętych identyfikatorów – dłuższa lista idzie w kilku paczkach. */
    private static void broadcast(List<Preset> added, List<String> removed) {
        int i = 0;
        do {
            List<String> page = removed.subList(i, Math.min(removed.size(), i + ModNetwork.MAX_IDS));
            ModNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), new PresetSyncPacket(false, i == 0 ? added : List.of(), List.copyOf(page)));
            i += ModNetwork.MAX_IDS;
        } while (i < removed.size());
    }

    // ------------------------------------------------------------------ zapis

    private void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement el : root.getAsJsonArray("presets")) {
                try {
                    JsonObject o = el.getAsJsonObject();
                    CompoundTag tag = TagParser.parseTag(o.get("config").getAsString());
                    Preset p = new Preset(o.get("id").getAsString(), cleanName(o.get("name").getAsString()),
                            MediaConfig.fromTag(tag).sanitize(), UUID.fromString(o.get("authorId").getAsString()),
                            o.get("authorName").getAsString(), o.get("createdAt").getAsLong());
                    presets.put(p.id(), p);
                } catch (Exception ex) {
                    MediaDisplay.LOGGER.warn("Pominieto uszkodzony preset w {}", file, ex);
                }
            }
            MediaDisplay.LOGGER.info("Presety MediaDisplay: {}", presets.size());
        } catch (Exception ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie wczytac {}", file, ex);
        }
    }

    private void save() {
        JsonArray arr = new JsonArray();
        for (Preset p : presets.values()) {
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
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            MediaDisplay.LOGGER.error("Nie udalo sie zapisac {}", file, ex);
        }
    }
}
