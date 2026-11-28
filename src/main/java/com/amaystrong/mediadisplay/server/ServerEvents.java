package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.network.CatalogSyncPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.List;

@Mod.EventBusSubscriber(modid = MediaDisplay.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ServerEvents {
    private static final int CATALOG_PAGE = 256;

    private ServerEvents() {}

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        MediaLibrary.start(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        MediaLibrary.stop();
        ServerTransfer.clear();
        UploadManager.clear();
        EditLocks.clear();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        MediaCommands.register(event.getDispatcher());
    }

    /** Po wejściu klient dostaje katalog identyfikatorów; logowanie nie czeka na pliki. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        EditLocks.sendAll(player);
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        List<MediaEntry> all = lib.entries();
        PacketDistributor.PacketTarget target = PacketDistributor.PLAYER.with(() -> player);
        if (all.isEmpty()) {
            ModNetwork.CHANNEL.send(target, new CatalogSyncPacket(true, List.of()));
            return;
        }
        for (int i = 0; i < all.size(); i += CATALOG_PAGE) {
            List<MediaEntry> page = all.subList(i, Math.min(all.size(), i + CATALOG_PAGE));
            ModNetwork.CHANNEL.send(target, new CatalogSyncPacket(i == 0, List.copyOf(page)));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ServerTransfer.forget(event.getEntity().getUUID());
        UploadManager.forget(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer player) EditLocks.releaseAll(player.server, player.getUUID());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) EditLocks.releaseAll(player.server, player.getUUID());
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            EditLocks.releaseAll(player.server, player.getUUID());
            EditLocks.sendAll(player);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        ServerTransfer.tick(server);
        if (server.getTickCount() % 20 == 0) EditLocks.tick(server);
    }
}
