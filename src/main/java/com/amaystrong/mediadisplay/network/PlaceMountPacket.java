package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Klient → serwer: postaw blok mocujący z konfiguracją trzymanego Media Item.
 *
 * @param baseYaw orientacja bazowa (przód skierowany do stawiającego)
 * @param onWall  stawianie na ścianie bloku – nowy, pusty Media Item dosuwa obraz do ściany
 */
public record PlaceMountPacket(BlockPos pos, float baseYaw, boolean onWall) {

    public static void encode(PlaceMountPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeFloat(p.baseYaw);
        buf.writeBoolean(p.onWall);
    }

    public static PlaceMountPacket decode(FriendlyByteBuf buf) {
        return new PlaceMountPacket(buf.readBlockPos(), buf.readFloat(), buf.readBoolean());
    }

    public static void handle(PlaceMountPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !ModNetwork.holdsMediaItem(player) || !ModNetwork.inEditRange(player, p.pos)) return;
        ServerLevel level = player.serverLevel();
        if (!level.isLoaded(p.pos) || !level.isInWorldBounds(p.pos) || !level.mayInteract(player, p.pos)) return;

        BlockState existing = level.getBlockState(p.pos);
        if (!existing.isAir()) return; // tylko wolne miejsce

        ItemStack stack = player.getMainHandItem();
        boolean fresh = !MediaItem.hasConfig(stack);
        MediaConfig config = MediaItem.getConfig(stack).copyForPlacement(p.baseYaw);
        if (fresh && p.onWall) {
            config.offsetZ = -0.49f; // obraz tuż przy ścianie
        }
        config.sanitize();

        if (!level.setBlock(p.pos, ModBlocks.MEDIA_MOUNT.get().defaultBlockState(), 3)) return;
        if (level.getBlockEntity(p.pos) instanceof MediaMountBlockEntity be) {
            be.setConfig(config);
        }
    }
}
