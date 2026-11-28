package com.amaystrong.mediadisplay.network;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.item.MediaItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import org.jetbrains.annotations.Nullable;

public final class ModNetwork {
    private static final String PROTOCOL = "4";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            MediaDisplay.id("main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private ModNetwork() {}

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(PlaceMountPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PlaceMountPacket::encode).decoder(PlaceMountPacket::decode)
                .consumerMainThread(PlaceMountPacket::handle).add();
        CHANNEL.messageBuilder(RemoveMountPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RemoveMountPacket::encode).decoder(RemoveMountPacket::decode)
                .consumerMainThread(RemoveMountPacket::handle).add();
        CHANNEL.messageBuilder(CopyMountPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CopyMountPacket::encode).decoder(CopyMountPacket::decode)
                .consumerMainThread(CopyMountPacket::handle).add();
        CHANNEL.messageBuilder(UpdateMountPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UpdateMountPacket::encode).decoder(UpdateMountPacket::decode)
                .consumerMainThread(UpdateMountPacket::handle).add();
        CHANNEL.messageBuilder(CatalogSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CatalogSyncPacket::encode).decoder(CatalogSyncPacket::decode)
                .consumerMainThread(CatalogSyncPacket::handle).add();
        CHANNEL.messageBuilder(FileChunkPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FileChunkPacket::encode).decoder(FileChunkPacket::decode)
                .consumerMainThread(FileChunkPacket::handle).add();
        CHANNEL.messageBuilder(RequestChunkPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RequestChunkPacket::encode).decoder(RequestChunkPacket::decode)
                .consumerMainThread(RequestChunkPacket::handle).add();
        CHANNEL.messageBuilder(UploadBeginPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UploadBeginPacket::encode).decoder(UploadBeginPacket::decode)
                .consumerMainThread(UploadBeginPacket::handle).add();
        CHANNEL.messageBuilder(UploadChunkPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UploadChunkPacket::encode).decoder(UploadChunkPacket::decode)
                .consumerMainThread(UploadChunkPacket::handle).add();
        CHANNEL.messageBuilder(ImportUrlPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ImportUrlPacket::encode).decoder(ImportUrlPacket::decode)
                .consumerMainThread(ImportUrlPacket::handle).add();
        CHANNEL.messageBuilder(LockStatePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LockStatePacket::encode).decoder(LockStatePacket::decode)
                .consumerMainThread(LockStatePacket::handle).add();
        CHANNEL.messageBuilder(OpenEditorPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(OpenEditorPacket::encode).decoder(OpenEditorPacket::decode)
                .consumerMainThread(OpenEditorPacket::handle).add();
        CHANNEL.messageBuilder(EditorGrantedPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EditorGrantedPacket::encode).decoder(EditorGrantedPacket::decode)
                .consumerMainThread(EditorGrantedPacket::handle).add();
        CHANNEL.messageBuilder(CloseEditorPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CloseEditorPacket::encode).decoder(CloseEditorPacket::decode)
                .consumerMainThread(CloseEditorPacket::handle).add();
    }

    // --- Wspólne walidacje po stronie serwera ---

    static boolean holdsMediaItem(ServerPlayer player) {
        return player.getMainHandItem().getItem() instanceof MediaItem;
    }

    /** Zasięg edycji: 64 bloki od oczu gracza do środka bloku (z niewielkim marginesem). */
    static boolean inEditRange(ServerPlayer player, BlockPos pos) {
        double max = MediaDisplay.EDIT_RANGE + 1.0;
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= max * max;
    }

    @Nullable
    static MediaMountBlockEntity mountAt(ServerPlayer player, BlockPos pos) {
        if (!player.level().isLoaded(pos)) return null;
        return player.level().getBlockEntity(pos) instanceof MediaMountBlockEntity be ? be : null;
    }
}
