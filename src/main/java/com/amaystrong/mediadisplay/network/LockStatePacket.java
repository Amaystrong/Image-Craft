package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MountTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Serwer → klient: kto edytuje wystąpienie w danym wymiarze (pusty = nikt). Obrys „edytowany” i komunikaty. */
public record LockStatePacket(ResourceKey<Level> dimension, BlockPos pos, String holder) {

    public static void encode(LockStatePacket p, FriendlyByteBuf buf) {
        buf.writeResourceKey(p.dimension);
        buf.writeBlockPos(p.pos);
        buf.writeUtf(p.holder, 64);
    }

    public static LockStatePacket decode(FriendlyByteBuf buf) {
        return new LockStatePacket(buf.readResourceKey(Registries.DIMENSION), buf.readBlockPos(), buf.readUtf(64));
    }

    public static void handle(LockStatePacket p, Supplier<NetworkEvent.Context> ctx) {
        MountTracker.setLock(p.dimension, p.pos, p.holder);
    }
}
