package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.data.MediaConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Serwer → klient: blokada przyznana, otwórz edytor z aktualną konfiguracją. */
public record EditorGrantedPacket(BlockPos pos, MediaConfig config) {

    public static void encode(EditorGrantedPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        p.config.write(buf);
    }

    public static EditorGrantedPacket decode(FriendlyByteBuf buf) {
        return new EditorGrantedPacket(buf.readBlockPos(), MediaConfig.read(buf));
    }

    public static void handle(EditorGrantedPacket p, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.amaystrong.mediadisplay.client.gui.MediaEditorScreen.open(p.pos, p.config));
    }
}
