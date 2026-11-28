package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplayConfig;
import com.amaystrong.mediadisplay.network.FileChunkPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wysyłanie plików do graczy kawałkami przez połączenie gry (bez dodatkowego portu).
 * Klient prosi o kolejne fragmenty sam (kontrola przepływu po jego stronie), a serwer
 * odpowiada z limitem przepustowości na gracza i łącznym, żeby nie zagłuszać zwykłych pakietów.
 * Wszystko w wątku serwera.
 */
public final class ServerTransfer {
    public static final int CHUNK_SIZE = 32 * 1024;
    private static final int MAX_QUEUE_PER_PLAYER = 64;

    public record Request(String id, boolean thumbnail, long offset, int length) {}

    private static final Map<UUID, ArrayDeque<Request>> QUEUES = new HashMap<>();
    private static int roundRobin;

    private ServerTransfer() {}

    public static void enqueue(ServerPlayer player, Request r) {
        ArrayDeque<Request> q = QUEUES.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
        if (q.size() < MAX_QUEUE_PER_PLAYER) q.add(r);
    }

    /** Materiały usunięte z biblioteki – anulowanie zaległych fragmentów. */
    public static void dropMedia(java.util.Set<String> ids) {
        for (ArrayDeque<Request> q : QUEUES.values()) q.removeIf(r -> ids.contains(r.id()));
    }

    public static void forget(UUID player) {
        QUEUES.remove(player);
    }

    public static void clear() {
        QUEUES.clear();
    }

    static void tick(MinecraftServer server) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null || QUEUES.isEmpty()) return;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;

        long totalBudget = MediaDisplayConfig.sendBytesPerTickTotal();
        long perPlayer = MediaDisplayConfig.sendBytesPerTickPerPlayer();
        int n = players.size();
        roundRobin = (roundRobin + 1) % n;
        for (int i = 0; i < n && totalBudget > 0; i++) {
            ServerPlayer player = players.get((roundRobin + i) % n);
            ArrayDeque<Request> q = QUEUES.get(player.getUUID());
            if (q == null || q.isEmpty()) continue;
            long budget = perPlayer;
            while (!q.isEmpty() && budget > 0 && totalBudget > 0) {
                Request r = q.poll();
                int len = Math.max(1, Math.min(r.length(), CHUNK_SIZE));
                MediaLibrary.Chunk chunk = lib.readChunk(r.id(), r.thumbnail(), r.offset(), len);
                FileChunkPacket pkt = chunk == null
                        ? FileChunkPacket.missing(r.id(), r.thumbnail())
                        : new FileChunkPacket(r.id(), r.thumbnail(), r.offset(), chunk.total(), chunk.data());
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), pkt);
                int sent = chunk == null ? 64 : chunk.data().length;
                budget -= sent;
                totalBudget -= sent;
            }
        }
    }
}
