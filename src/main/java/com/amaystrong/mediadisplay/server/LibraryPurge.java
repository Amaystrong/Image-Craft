package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.item.MediaItem;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.Set;

/**
 * Skutki trwałego usunięcia materiałów: wystąpienia w świecie znikają, kopie w ekwipunkach zamieniają się
 * w pusty Media Item, powiązane presety i transfery są usuwane. Niezaładowane chunki i gracze offline –
 * przy następnym wczytaniu (lista usuniętych w {@link MediaLibrary}). Wątek serwera.
 */
public final class LibraryPurge {
    private LibraryPurge() {}

    public static void purge(MinecraftServer server, Set<String> ids) {
        if (ids.isEmpty()) return;
        for (MediaMountBlockEntity be : ServerMounts.snapshot()) {
            if (ids.contains(be.getConfig().mediaId)) ServerMounts.removeMount(server, be);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) cleanPlayer(player, ids);
        PresetLibrary presets = PresetLibrary.get();
        if (presets != null) presets.removeByMedia(ids);
        ServerTransfer.dropMedia(ids);
    }

    /** Ekwipunek, skrzynia Kresu i przedmiot trzymany kursorem. */
    static void cleanPlayer(ServerPlayer player, Set<String> ids) {
        boolean changed = cleanContainer(player.getInventory(), ids);
        changed |= cleanContainer(player.getEnderChestInventory(), ids);
        ItemStack carried = player.containerMenu.getCarried();
        if (matches(carried, ids)) {
            MediaItem.clearMedia(carried);
            changed = true;
        }
        if (changed) {
            player.getInventory().setChanged();
            player.containerMenu.broadcastChanges();
        }
    }

    /** Gracz, który był offline w chwili usuwania: czyszczenie wg listy usuniętych materiałów. */
    static void cleanOnLogin(ServerPlayer player) {
        MediaLibrary lib = MediaLibrary.get();
        if (lib == null) return;
        boolean changed = cleanDeleted(player.getInventory(), lib);
        changed |= cleanDeleted(player.getEnderChestInventory(), lib);
        if (changed) player.containerMenu.broadcastChanges();
    }

    private static boolean matches(ItemStack stack, Set<String> ids) {
        return stack.getItem() instanceof MediaItem && MediaItem.hasConfig(stack) && ids.contains(MediaItem.getConfig(stack).mediaId);
    }

    private static boolean cleanContainer(Container c, Set<String> ids) {
        boolean changed = false;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (matches(stack, ids)) {
                MediaItem.clearMedia(stack);
                changed = true;
            }
        }
        if (changed) c.setChanged();
        return changed;
    }

    private static boolean cleanDeleted(Container c, MediaLibrary lib) {
        boolean changed = false;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack stack = c.getItem(i);
            if (MediaItem.refersToDeleted(stack)) {
                MediaItem.clearMedia(stack);
                changed = true;
            }
        }
        if (changed) c.setChanged();
        return changed;
    }
}
