package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: natychmiast usuń wskazany blok mocujący (bez dźwięku i cząsteczek). */
public record RemoveMountPacket(BlockPos pos) {

    public static void encode(RemoveMountPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
    }

    public static RemoveMountPacket decode(FriendlyByteBuf buf) {
        return new RemoveMountPacket(buf.readBlockPos());
    }

    public static void handle(RemoveMountPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !ModNetwork.holdsMediaItem(player) || !ModNetwork.inEditRange(player, p.pos)) return;
        MediaMountBlockEntity be = ModNetwork.mountAt(player, p.pos);
        if (be == null || !player.level().mayInteract(player, p.pos)) return;
        // TODO etap 6: odmowa, gdy wystąpienie jest zablokowane przez innego edytora.
        player.level().removeBlock(p.pos, false);
    }
}
