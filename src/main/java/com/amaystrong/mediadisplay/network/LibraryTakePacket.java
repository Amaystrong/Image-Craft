package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.media.Preset;
import com.amaystrong.mediadisplay.registry.ModItems;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import com.amaystrong.mediadisplay.server.PresetLibrary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * Klient → serwer: materiał lub preset z biblioteki „do ręki” (podmiana w trzymanym Media Item – każdy gracz)
 * albo „do ekwipunku” (nowe Media Itemy – tryb kreatywny lub OP).
 */
public record LibraryTakePacket(boolean preset, List<String> ids, boolean toInventory) {

    public static void encode(LibraryTakePacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.preset);
        ModNetwork.writeIds(buf, p.ids);
        buf.writeBoolean(p.toInventory);
    }

    public static LibraryTakePacket decode(FriendlyByteBuf buf) {
        return new LibraryTakePacket(buf.readBoolean(), ModNetwork.readIds(buf), buf.readBoolean());
    }

    public static void handle(LibraryTakePacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || p.ids.isEmpty() || !PacketLimiter.allow(player, PacketLimiter.Kind.LIBRARY)) return;
        if (p.toInventory) toInventory(player, p);
        else toHand(player, p);
    }

    private static void toHand(ServerPlayer player, LibraryTakePacket p) {
        if (!ModNetwork.holdsMediaItem(player)) {
            player.displayClientMessage(Component.translatable("message.mediadisplay.hold_item"), true);
            return;
        }
        ItemStack stack = player.getMainHandItem();
        String id = p.ids.get(0);
        if (p.preset) {
            Preset preset = preset(id);
            if (preset == null) return;
            MediaItem.withPreset(stack, preset.config().copy(), preset.name());
            player.displayClientMessage(Component.translatable("message.mediadisplay.took_hand", preset.name()), true);
        } else {
            MediaEntry e = entry(id);
            if (e == null) return;
            MediaConfig c = MediaItem.hasConfig(stack) ? MediaItem.getConfig(stack) : new MediaConfig();
            c.setMediaIds(c.mediaIds().stream().limit(1).toList(), x -> 0.0); // wybrany obraz zamiast całego pokazu slajdów
            c.switchMedia(e.id(), e.width(), e.height());
            MediaItem.withConfig(stack, c.sanitize());
            MediaItem.clearPreset(stack); // to już nie jest preset
            player.displayClientMessage(Component.translatable("message.mediadisplay.took_hand", e.name()), true);
        }
        player.inventoryMenu.broadcastChanges();
    }

    private static void toInventory(ServerPlayer player, LibraryTakePacket p) {
        if (!player.isCreative() && !player.hasPermissions(2)) {
            player.displayClientMessage(Component.translatable("error.mediadisplay.inventory_creative"), true);
            return;
        }
        int added = 0;
        for (String id : p.ids.subList(0, Math.min(p.ids.size(), 36))) {
            ItemStack stack;
            if (p.preset) {
                Preset preset = preset(id);
                if (preset == null) continue;
                stack = MediaItem.withPreset(new ItemStack(ModItems.MEDIA_ITEM.get()), preset.config().copy(), preset.name());
            } else {
                MediaEntry e = entry(id);
                if (e == null) continue;
                stack = MediaItem.withConfig(new ItemStack(ModItems.MEDIA_ITEM.get()), MediaConfig.defaultFor(e));
            }
            if (!player.getInventory().add(stack)) {
                player.inventoryMenu.broadcastChanges();
                player.displayClientMessage(Component.translatable("message.mediadisplay.inventory_full"), true);
                return;
            }
            added++;
        }
        player.inventoryMenu.broadcastChanges();
        if (added > 0) player.displayClientMessage(Component.translatable("message.mediadisplay.took_inventory", added), true);
    }

    @Nullable
    private static Preset preset(String id) {
        PresetLibrary lib = PresetLibrary.get();
        Preset preset = lib == null ? null : lib.preset(id);
        MediaLibrary media = MediaLibrary.get();
        if (preset == null || media == null || media.get(preset.mediaId()).isEmpty()) return null;
        return preset;
    }

    @Nullable
    private static MediaEntry entry(String id) {
        MediaLibrary lib = MediaLibrary.get();
        return lib == null ? null : lib.get(id).orElse(null);
    }
}
