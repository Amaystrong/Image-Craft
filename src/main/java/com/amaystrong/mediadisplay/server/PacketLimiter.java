package com.amaystrong.mediadisplay.server;

import net.minecraft.server.level.ServerPlayer;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Kontrola serwerowa: limit tempa pakietów od jednego gracza (kubełek żetonów na rodzaj pakietu).
 * Zwykły klient mieści się w limitach z zapasem; zmodyfikowany nie zasypie serwera zmianami.
 * Wątek serwera.
 */
public final class PacketLimiter {
    public enum Kind {
        /** Autozapis edytora (klient wysyła najwyżej 20/s). */
        EDIT(30, 45),
        /** Stawianie, usuwanie, kopiowanie, otwieranie edytora. */
        ACTION(10, 20),
        /** Import, biblioteka. */
        LIBRARY(5, 12),
        /** Zapis i usuwanie presetów: zmiana trafia do wszystkich graczy, więc zwykle najwyżej jedna na 2 s. */
        PRESET(0.5, 4),
        /** Początek przesyłania pliku (kolejne pliki importu wielu plików; klient wysyła najwyżej ~8/s). */
        UPLOAD(10, 20);

        final double perSecond;
        final double burst;

        Kind(double perSecond, double burst) {
            this.perSecond = perSecond;
            this.burst = burst;
        }
    }

    private static final class Bucket {
        double tokens;
        long lastNanos;
    }

    private static final Map<UUID, EnumMap<Kind, Bucket>> BUCKETS = new HashMap<>();

    private PacketLimiter() {}

    /** Zużywa żeton; false – pakiet należy pominąć. */
    public static boolean allow(ServerPlayer player, Kind kind) {
        Bucket b = BUCKETS.computeIfAbsent(player.getUUID(), k -> new EnumMap<>(Kind.class)).computeIfAbsent(kind, k -> {
            Bucket nb = new Bucket();
            nb.tokens = k.burst;
            nb.lastNanos = System.nanoTime();
            return nb;
        });
        long now = System.nanoTime();
        b.tokens = Math.min(kind.burst, b.tokens + (now - b.lastNanos) / 1e9 * kind.perSecond);
        b.lastNanos = now;
        if (b.tokens < 1.0) return false;
        b.tokens -= 1.0;
        return true;
    }

    public static void forget(UUID player) {
        BUCKETS.remove(player);
    }

    public static void clear() {
        BUCKETS.clear();
    }
}
