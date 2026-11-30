package com.amaystrong.mediadisplay.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Lista bloków mocujących załadowanych po stronie klienta (do raycastu i obrysów).
 * Używana tylko w wątku renderowania klienta.
 */
public final class MountTracker {
    private static final Set<MediaMountBlockEntity> CLIENT_MOUNTS = Collections.newSetFromMap(new WeakHashMap<>());
    /** Kto edytuje dane wystąpienie w danym wymiarze (wg serwera). */
    private static final Map<GlobalPos, String> LOCKS = new HashMap<>();
    /** Wystąpienie edytowane przez tego klienta: dane z serwera nie nadpisują lokalnego podglądu. */
    @Nullable
    private static volatile BlockPos editingPos;

    private MountTracker() {}

    static void add(MediaMountBlockEntity be) {
        CLIENT_MOUNTS.add(be);
    }

    static void remove(MediaMountBlockEntity be) {
        CLIENT_MOUNTS.remove(be);
    }

    public static List<MediaMountBlockEntity> snapshot() {
        List<MediaMountBlockEntity> list = new ArrayList<>(CLIENT_MOUNTS.size());
        for (MediaMountBlockEntity be : CLIENT_MOUNTS) {
            if (be != null && !be.isRemoved()) list.add(be);
        }
        return list;
    }

    public static void clear() {
        CLIENT_MOUNTS.clear();
        LOCKS.clear();
        editingPos = null;
    }

    public static void setLock(ResourceKey<Level> dimension, BlockPos pos, String holder) {
        GlobalPos key = GlobalPos.of(dimension, pos.immutable());
        if (holder == null || holder.isEmpty()) LOCKS.remove(key);
        else LOCKS.put(key, holder);
    }

    @Nullable
    public static String lockHolder(@Nullable Level level, BlockPos pos) {
        return level == null ? null : LOCKS.get(GlobalPos.of(level.dimension(), pos));
    }

    public static void setEditing(@Nullable BlockPos pos) {
        editingPos = pos == null ? null : pos.immutable();
    }

    @Nullable
    public static BlockPos editing() {
        return editingPos;
    }
}
