package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.registry.ModItems;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: CTRL+MMB – kopia multimediów z konfiguracją do ekwipunku. */
public record CopyMountPacket(BlockPos pos) {

    public static void encode(CopyMountPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
    }

    public static CopyMountPacket decode(FriendlyByteBuf buf) {
        return new CopyMountPacket(buf.readBlockPos());
    }

    public static void handle(CopyMountPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !PacketLimiter.allow(player, PacketLimiter.Kind.ACTION)) return;
        if (!ModNetwork.holdsMediaItem(player) || !ModNetwork.inEditRange(player, p.pos)) return;
        MediaMountBlockEntity be = ModNetwork.mountAt(player, p.pos);
        if (be == null) return;
        if (!player.isCreative() && !player.hasPermissions(2)) {
            player.displayClientMessage(Component.translatable("error.mediadisplay.copy_creative"), true);
            return;
        }

        ItemStack copy = MediaItem.withConfig(new ItemStack(ModItems.MEDIA_ITEM.get()), be.getConfig().copy());
        if (!player.getInventory().add(copy)) {
            player.displayClientMessage(Component.translatable("message.mediadisplay.inventory_full"), true);
            return;
        }
        player.inventoryMenu.broadcastChanges();
        player.displayClientMessage(Component.translatable("message.mediadisplay.copied"), true);
    }
}
