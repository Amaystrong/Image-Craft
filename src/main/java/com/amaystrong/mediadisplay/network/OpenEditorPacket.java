package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.server.EditLocks;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/** Klient → serwer: prośba o otwarcie edytora (przyznanie blokady). */
public record OpenEditorPacket(BlockPos pos) {

    public static void encode(OpenEditorPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
    }

    public static OpenEditorPacket decode(FriendlyByteBuf buf) {
        return new OpenEditorPacket(buf.readBlockPos());
    }

    public static void handle(OpenEditorPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !PacketLimiter.allow(player, PacketLimiter.Kind.ACTION)) return;
        if (!ModNetwork.holdsMediaItem(player) || !ModNetwork.inEditRange(player, p.pos)) return;
        MediaMountBlockEntity be = ModNetwork.mountAt(player, p.pos);
        if (be == null || !player.level().mayInteract(player, p.pos)) return;
        String holder = EditLocks.tryAcquire(player, p.pos);
        if (holder != null) {
            player.displayClientMessage(Component.translatable("message.mediadisplay.locked", holder), true);
            return;
        }
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EditorGrantedPacket(p.pos, be.getConfig().copy()));
    }
}
