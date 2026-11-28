package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: nowa konfiguracja wystąpienia (autozapis z edytora, etap 5). */
public record UpdateMountPacket(BlockPos pos, MediaConfig config) {

    public static void encode(UpdateMountPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        p.config.write(buf);
    }

    public static UpdateMountPacket decode(FriendlyByteBuf buf) {
        return new UpdateMountPacket(buf.readBlockPos(), MediaConfig.read(buf));
    }

    public static void handle(UpdateMountPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !ModNetwork.inEditRange(player, p.pos)) return;
        MediaMountBlockEntity be = ModNetwork.mountAt(player, p.pos);
        if (be == null || !player.level().mayInteract(player, p.pos)) return;
        // TODO etap 6: tylko gracz posiadający blokadę edycji tego wystąpienia.
        MediaConfig incoming = p.config.sanitize();
        // Orientacja bazowa jest wyznaczana tylko przy stawianiu.
        incoming.baseYaw = be.getConfig().baseYaw;
        be.setConfig(incoming);
    }
}
