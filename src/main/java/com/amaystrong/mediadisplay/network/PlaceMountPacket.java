package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.block.MediaMountBlock;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.registry.ModBlocks;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import com.amaystrong.mediadisplay.server.PacketLimiter;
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
 * @param attach    na czym postawiono (MediaConfig.ATTACH_*): na ścianie obraz przylega do ściany
 * @param basePitch na podłodze −90° (leży płasko, gracz patrzył w dół) albo 0° (stoi);
 *                  na suficie +90° (płasko, gracz patrzył w górę) albo 0° (wisi)
 */
public record PlaceMountPacket(BlockPos pos, float baseYaw, int attach, float basePitch) {

    public static void encode(PlaceMountPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeFloat(p.baseYaw);
        buf.writeVarInt(p.attach);
        buf.writeFloat(p.basePitch);
    }

    public static PlaceMountPacket decode(FriendlyByteBuf buf) {
        return new PlaceMountPacket(buf.readBlockPos(), buf.readFloat(), buf.readVarInt(), buf.readFloat());
    }

    public static void handle(PlaceMountPacket p, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !PacketLimiter.allow(player, PacketLimiter.Kind.ACTION)) return;
        if (!ModNetwork.holdsMediaItem(player) || !ModNetwork.inEditRange(player, p.pos)) return;
        ServerLevel level = player.serverLevel();
        if (!level.isLoaded(p.pos) || !level.isInWorldBounds(p.pos) || !level.mayInteract(player, p.pos)) return;

        BlockState existing = level.getBlockState(p.pos);
        if (!MediaMountBlock.canPlaceAt(existing)) return; // tylko wolne miejsce albo woda

        ItemStack stack = player.getMainHandItem();
        boolean preset = MediaItem.presetName(stack) != null; // preset zapamiętuje obroty
        MediaConfig config = MediaItem.getConfig(stack).copyForPlacement(p.baseYaw, p.attach, p.basePitch, preset).sanitize();
        MediaLibrary lib = MediaLibrary.get();
        if (config.hasMedia() && (lib == null || lib.get(config.mediaId).isEmpty())) config.mediaId = ""; // materiał usunięty

        if (!level.setBlock(p.pos, ModBlocks.MEDIA_MOUNT.get().stateFor(existing.getFluidState()), 3)) return;
        if (level.getBlockEntity(p.pos) instanceof MediaMountBlockEntity be) {
            be.setConfig(config);
        }
    }
}
