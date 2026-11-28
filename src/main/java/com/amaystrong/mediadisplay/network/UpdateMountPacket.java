package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.server.EditLocks;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import com.amaystrong.mediadisplay.server.PacketLimiter;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/**
 * Klient → serwer: nowa konfiguracja wystąpienia (autozapis z edytora).
 * Serwer sprawdza blokadę, zasięg i limity; gdy musi coś poprawić, odsyła edytorowi wersję ostateczną.
 *
 * @param seq kolejny numer aktualizacji – korekta serwera dotyczy tylko najnowszej
 */
public record UpdateMountPacket(BlockPos pos, int seq, MediaConfig config) {

    public static void encode(UpdateMountPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeVarInt(p.seq);
        p.config.write(buf);
    }

    public static UpdateMountPacket decode(FriendlyByteBuf buf) {
        return new UpdateMountPacket(buf.readBlockPos(), buf.readVarInt(), MediaConfig.read(buf));
    }

    public static void handle(UpdateMountPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !ModNetwork.inEditRange(player, p.pos)) return;
        MediaMountBlockEntity be = ModNetwork.mountAt(player, p.pos);
        if (be == null || !player.level().mayInteract(player, p.pos)) return;
        if (!EditLocks.holds(player, p.pos)) return; // tylko gracz z blokadą edycji
        if (!PacketLimiter.allow(player, PacketLimiter.Kind.EDIT)) return;
        EditLocks.touch(player, p.pos);
        CompoundTag requested = p.config.save(new CompoundTag());
        MediaConfig incoming = p.config.copy().sanitize();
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
        if (!incoming.save(new CompoundTag()).equals(requested)) {
            // Poza limitami serwera albo niedozwolona zmiana – edytor dostaje stan rzeczywisty.
            ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EditorSyncPacket(p.pos, p.seq, incoming.copy()));
        }
    }
}
