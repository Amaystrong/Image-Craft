package com.amaystrong.mediadisplay.server;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.item.MediaItem;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.Set;
import java.util.function.Predicate;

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
            ServerMounts.dropMedia(server, be, ids::contains);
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
        changed |= MediaItem.dropMedia(carried, ids::contains);
        if (changed) {
            player.getInventory().setChanged();
            player.containerMenu.broadcastChanges();
        }
    }

    /** Gracz, który był offline w chwili usuwania: czyszczenie wg listy usuniętych materiałów. */
    static void cleanOnLogin(ServerPlayer player) {
        if (MediaLibrary.get() == null) return;
        boolean changed = cleanDeleted(player.getInventory());
        changed |= cleanDeleted(player.getEnderChestInventory());
        if (changed) player.containerMenu.broadcastChanges();
    }

    private static boolean cleanContainer(Container c, Set<String> ids) {
        return clean(c, stack -> MediaItem.dropMedia(stack, ids::contains));
    }

    private static boolean cleanDeleted(Container c) {
        return clean(c, MediaItem::dropDeleted);
    }

    /** @param drop zmienia przedmiot i zwraca true, gdy coś z niego usunięto */
    private static boolean clean(Container c, Predicate<ItemStack> drop) {
        boolean changed = false;
        for (int i = 0; i < c.getContainerSize(); i++) changed |= drop.test(c.getItem(i));
        if (changed) c.setChanged();
        return changed;
    }
}
