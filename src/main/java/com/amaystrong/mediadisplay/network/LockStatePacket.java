package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MountTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Serwer → klient: kto edytuje wystąpienie (pusty = nikt). Obrys „edytowany” i komunikaty. */
public record LockStatePacket(BlockPos pos, String holder) {

    public static void encode(LockStatePacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeUtf(p.holder, 64);
    }

    public static LockStatePacket decode(FriendlyByteBuf buf) {
        return new LockStatePacket(buf.readBlockPos(), buf.readUtf(64));
    }

    public static void handle(LockStatePacket p, Supplier<NetworkEvent.Context> ctx) {
        MountTracker.setLock(p.pos, p.holder);
    }
}
