package com.amaystrong.mediadisplay.block;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Lista bloków mocujących załadowanych po stronie klienta (do raycastu i obrysów).
 * Używana tylko w wątku renderowania klienta.
 */
public final class MountTracker {
    private static final Set<MediaMountBlockEntity> CLIENT_MOUNTS = Collections.newSetFromMap(new WeakHashMap<>());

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
    }
}
