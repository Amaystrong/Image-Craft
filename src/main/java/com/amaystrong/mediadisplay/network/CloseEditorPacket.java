package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.server.EditLocks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Klient → serwer: edytor zamknięty (zwolnij blokadę) albo sygnał „nadal edytuję”. */
public record CloseEditorPacket(BlockPos pos, boolean heartbeatOnly) {

    public static void encode(CloseEditorPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeBoolean(p.heartbeatOnly);
    }

    public static CloseEditorPacket decode(FriendlyByteBuf buf) {
        return new CloseEditorPacket(buf.readBlockPos(), buf.readBoolean());
    }

    public static void handle(CloseEditorPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null) return;
        if (p.heartbeatOnly) EditLocks.touch(player, p.pos);
        else EditLocks.release(player, p.pos);
    }
}
