package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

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

    /** Materiały usunięte z biblioteki: znikają z pokazu slajdów, a gdy nie zostaje żaden obraz – całe wystąpienie. */
    static void dropMedia(MinecraftServer server, MediaMountBlockEntity be, Predicate<String> gone) {
        MediaLibrary lib = MediaLibrary.get();
        MediaConfig c = be.getConfig().copy();
        if (lib == null || !c.removeMedia(gone, lib::aspect)) return;
        if (c.hasMedia()) be.setConfig(c);
        else removeMount(server, be);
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
            dropMedia(server, be, lib::isDeleted);
        }
    }

    static void clear() {
        LOADED.clear();
        CHECK.clear();
    }
}
