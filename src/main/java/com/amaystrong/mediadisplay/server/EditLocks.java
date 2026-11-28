package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.network.LockStatePacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Serwer przyznaje blokadę edycji jednemu graczowi na wystąpienie. Inni widzą zmiany, ale nie mogą
 * edytować ani niszczyć. Zwolnienie: zamknięcie edytora, rozłączenie, śmierć, zmiana wymiaru,
 * awaryjnie po 60 s bez sygnału od edytora. Wątek serwera.
 */
public final class EditLocks {
    private static final long TIMEOUT_MS = 60_000;

    private record Lock(UUID player, String name, long lastSeen) {}

    private static final Map<GlobalPos, Lock> LOCKS = new HashMap<>();

    private EditLocks() {}

    private static GlobalPos key(ResourceKey<Level> dim, BlockPos pos) {
        return GlobalPos.of(dim, pos.immutable());
    }

    /** Próba przejęcia blokady; zwraca nazwę obecnego edytora albo null, gdy się udało. */
    @Nullable
    public static String tryAcquire(ServerPlayer player, BlockPos pos) {
        GlobalPos k = key(player.level().dimension(), pos);
        Lock lock = LOCKS.get(k);
        if (lock != null && !lock.player.equals(player.getUUID())) return lock.name;
        // Jeden gracz edytuje jedno wystąpienie naraz.
        releaseAll(player.server, player.getUUID());
        LOCKS.put(k, new Lock(player.getUUID(), player.getGameProfile().getName(), System.currentTimeMillis()));
        broadcast(player.server, k, player.getGameProfile().getName());
        return null;
    }

    public static boolean holds(ServerPlayer player, BlockPos pos) {
        Lock lock = LOCKS.get(key(player.level().dimension(), pos));
        return lock != null && lock.player.equals(player.getUUID());
    }

    /** Nazwa edytora, jeśli wystąpienie jest zablokowane przez kogoś innego niż {@code player}. */
    @Nullable
    public static String lockedByOther(ServerPlayer player, BlockPos pos) {
        Lock lock = LOCKS.get(key(player.level().dimension(), pos));
        return lock != null && !lock.player.equals(player.getUUID()) ? lock.name : null;
    }

    public static void touch(ServerPlayer player, BlockPos pos) {
        GlobalPos k = key(player.level().dimension(), pos);
        Lock lock = LOCKS.get(k);
        if (lock != null && lock.player.equals(player.getUUID())) {
            LOCKS.put(k, new Lock(lock.player, lock.name, System.currentTimeMillis()));
        }
    }

    public static void release(ServerPlayer player, BlockPos pos) {
        GlobalPos k = key(player.level().dimension(), pos);
        Lock lock = LOCKS.get(k);
        if (lock != null && lock.player.equals(player.getUUID())) {
            LOCKS.remove(k);
            broadcast(player.server, k, "");
        }
    }

    /** Wystąpienie zniknęło – blokada nie ma już sensu. */
    public static void forget(ResourceKey<Level> dim, BlockPos pos, MinecraftServer server) {
        GlobalPos k = key(dim, pos);
        if (LOCKS.remove(k) != null) broadcast(server, k, "");
    }

    public static void releaseAll(MinecraftServer server, UUID player) {
        Iterator<Map.Entry<GlobalPos, Lock>> it = LOCKS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<GlobalPos, Lock> e = it.next();
            if (e.getValue().player.equals(player)) {
                it.remove();
                broadcast(server, e.getKey(), "");
            }
        }
    }

    static void tick(MinecraftServer server) {
        if (LOCKS.isEmpty()) return;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<GlobalPos, Lock>> it = LOCKS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<GlobalPos, Lock> e = it.next();
            if (now - e.getValue().lastSeen > TIMEOUT_MS || server.getPlayerList().getPlayer(e.getValue().player) == null) {
                it.remove();
                broadcast(server, e.getKey(), "");
            }
        }
    }

    /** Stan blokad dla gracza, który właśnie wszedł albo zmienił wymiar. */
    static void sendAll(ServerPlayer player) {
        for (Map.Entry<GlobalPos, Lock> e : LOCKS.entrySet()) {
            if (e.getKey().dimension().equals(player.level().dimension())) {
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new LockStatePacket(e.getKey().pos(), e.getValue().name));
            }
        }
    }

    static void clear() {
        LOCKS.clear();
    }

    private static void broadcast(MinecraftServer server, GlobalPos k, String holder) {
        LockStatePacket pkt = new LockStatePacket(k.pos(), holder);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level().dimension().equals(k.dimension())) {
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), pkt);
            }
        }
    }
}
