package com.amaystrong.mediadisplay.client.cache;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Osobiste ustawienia biblioteki tego gracza dla bieżącego serwera (lub świata): ulubione i ostatnio używane.
 * Plik: mediadisplay/cache/servers/&lt;serwer&gt;.json (ręczne czyszczenie cache go nie usuwa).
 * Klucze: identyfikator materiału albo „p:” + identyfikator presetu.
 */
public final class ClientPrefs {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int RECENT_LIMIT = 40;

    private static final Set<String> FAVORITES = new LinkedHashSet<>();
    private static final List<String> RECENT = new ArrayList<>();
    @Nullable
    private static String loadedKey;
    @Nullable
    private static Object keySource;
    private static String cachedKey = "unknown";
    private static int revision;

    private ClientPrefs() {}

    public static String presetKey(String presetId) {
        return "p:" + presetId;
    }

    /** Klucz serwera: świat jednoosobowy po nazwie folderu, serwer po adresie. */
    private static String serverKey() {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer sp = mc.getSingleplayerServer();
        ServerData sd = mc.getCurrentServer();
        Object source = sp != null ? sp : sd;
        if (source != null && source == keySource) return cachedKey;
        String key;
        if (sp != null) {
            Path dir = sp.getWorldPath(LevelResource.ROOT).normalize().getFileName();
            key = "sp-" + (dir == null ? "world" : dir);
        } else {
            key = sd != null ? "mp-" + sd.ip : "unknown";
        }
        keySource = source;
        cachedKey = key;
        return key;
    }

    private static Path file(String key) {
        String safe = key.replaceAll("[^A-Za-z0-9._-]", "_");
        return ClientCache.dir("servers").resolve(safe + ".json");
    }

    private static void ensureLoaded() {
        String key = serverKey();
        if (key.equals(loadedKey)) return;
        loadedKey = key;
        FAVORITES.clear();
        RECENT.clear();
        revision++;
        Path f = file(key);
        if (!Files.isRegularFile(f)) return;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            if (o.has("favorites")) for (JsonElement e : o.getAsJsonArray("favorites")) FAVORITES.add(e.getAsString());
            if (o.has("recent")) for (JsonElement e : o.getAsJsonArray("recent")) RECENT.add(e.getAsString());
        } catch (Exception ex) {
            MediaDisplay.LOGGER.warn("Nie udalo sie wczytac {}", f, ex);
        }
    }

    private static void save() {
        if (loadedKey == null) return;
        JsonObject o = new JsonObject();
        JsonArray fav = new JsonArray();
        FAVORITES.forEach(fav::add);
        JsonArray rec = new JsonArray();
        RECENT.forEach(rec::add);
        o.addProperty("version", 1);
        o.add("favorites", fav);
        o.add("recent", rec);
        Path f = file(loadedKey);
        try {
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            MediaDisplay.LOGGER.warn("Nie udalo sie zapisac {}", f, ex);
        }
    }

    public static boolean isFavorite(String key) {
        ensureLoaded();
        return FAVORITES.contains(key);
    }

    public static void setFavorite(Collection<String> keys, boolean favorite) {
        ensureLoaded();
        boolean changed = favorite ? FAVORITES.addAll(keys) : FAVORITES.removeAll(keys);
        if (!changed) return;
        revision++;
        save();
    }

    public static void markRecent(String key) {
        ensureLoaded();
        if (!RECENT.isEmpty() && RECENT.get(0).equals(key)) return;
        RECENT.remove(key);
        RECENT.add(0, key);
        while (RECENT.size() > RECENT_LIMIT) RECENT.remove(RECENT.size() - 1);
        revision++;
        save();
    }

    /** Od najnowszego. */
    public static List<String> recent() {
        ensureLoaded();
        return new ArrayList<>(RECENT);
    }

    public static int revision() {
        ensureLoaded();
        return revision;
    }

    /** Wyjście z serwera – przy następnym wejściu wczytamy ustawienia właściwego serwera. */
    public static void clear() {
        loadedKey = null;
        keySource = null;
        FAVORITES.clear();
        RECENT.clear();
        revision++;
    }
}
