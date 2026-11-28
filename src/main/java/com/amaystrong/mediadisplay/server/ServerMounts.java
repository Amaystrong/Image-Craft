package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Bloki mocujące załadowane po stronie serwera – do trwałego usuwania materiałów.
 * Wystąpienia usuniętych materiałów z chunków wczytanych później znikają w najbliższym ticku serwera.
 * Wątek serwera.
 */
public final class ServerMounts {
    private static final Set<MediaMountBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<MediaMountBlockEntity> CHECK = new ArrayList<>();

    private ServerMounts() {}

    public static void add(MediaMountBlockEntity be) {
        LOADED.add(be);
        CHECK.add(be);
    }

    public static void remove(MediaMountBlockEntity be) {
        LOADED.remove(be);
    }

    public static List<MediaMountBlockEntity> snapshot() {
        List<MediaMountBlockEntity> list = new ArrayList<>(LOADED.size());
        for (MediaMountBlockEntity be : LOADED) {
            if (be != null && !be.isRemoved()) list.add(be);
        }
        return list;
    }

    /** Usuwa wystąpienie razem z blokadą edycji (bez dźwięku i cząsteczek). */
    static void removeMount(MinecraftServer server, MediaMountBlockEntity be) {
        if (be.isRemoved() || !(be.getLevel() instanceof ServerLevel level)) return;
        if (level.getBlockEntity(be.getBlockPos()) != be) return;
        level.removeBlock(be.getBlockPos(), false);
        EditLocks.forget(level.dimension(), be.getBlockPos(), server);
    }

    /** Sprawdzenie świeżo wczytanych wystąpień (niezaładowane chunki w chwili usuwania materiału). */
    static void tick(MinecraftServer server) {
        if (CHECK.isEmpty()) return;
        MediaLibrary lib = MediaLibrary.get();
        List<MediaMountBlockEntity> batch = new ArrayList<>(CHECK);
        CHECK.clear();
        if (lib == null) return;
        for (MediaMountBlockEntity be : batch) {
            if (lib.isDeleted(be.getConfig().mediaId)) removeMount(server, be);
        }
    }

    static void clear() {
        LOADED.clear();
        CHECK.clear();
    }
}
