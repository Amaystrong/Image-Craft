package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Serwer → klient: serwer poprawił aktualizację z edytora (limity, usunięty materiał) – oto stan ostateczny. */
public record EditorSyncPacket(BlockPos pos, int seq, MediaConfig config) {

    public static void encode(EditorSyncPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeVarInt(p.seq);
        p.config.write(buf);
    }

    public static EditorSyncPacket decode(FriendlyByteBuf buf) {
        return new EditorSyncPacket(buf.readBlockPos(), buf.readVarInt(), MediaConfig.read(buf));
    }

    public static void handle(EditorSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.amaystrong.mediadisplay.client.ClientPacketHandlers.editorSync(p));
    }
}
