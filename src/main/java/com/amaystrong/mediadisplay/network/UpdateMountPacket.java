package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.server.EditLocks;
import com.amaystrong.mediadisplay.server.MediaLibrary;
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
        if (!EditLocks.holds(player, p.pos)) return; // tylko gracz z blokadą edycji
        EditLocks.touch(player, p.pos);
        MediaConfig incoming = p.config.sanitize();
        // Orientacja bazowa i sposób postawienia są wyznaczane tylko przy stawianiu.
        incoming.baseYaw = be.getConfig().baseYaw;
        incoming.attach = be.getConfig().attach;
        incoming.basePitch = be.getConfig().basePitch;
        // Źródło musi istnieć w bibliotece serwera.
        MediaLibrary lib = MediaLibrary.get();
        if (incoming.hasMedia() && (lib == null || lib.get(incoming.mediaId).isEmpty())) {
            incoming.mediaId = be.getConfig().mediaId;
        }
        be.setConfig(incoming);
    }
}
