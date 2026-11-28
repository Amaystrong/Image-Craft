package com.amaystrong.mediadisplay.block;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.registry.ModBlockEntities;
import com.amaystrong.mediadisplay.server.ServerMounts;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

public class MediaMountBlockEntity extends BlockEntity {
    private MediaConfig config = new MediaConfig();

    public MediaMountBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.MEDIA_MOUNT.get(), pos, state);
    }

    public MediaConfig getConfig() {
        return config;
    }

    /** Ustawia konfigurację, zapisuje chunk i wysyła zmianę do klientów. */
    public void setConfig(MediaConfig newConfig) {
        this.config = newConfig;
        setChanged();
        if (level != null && !level.isClientSide) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.put("Media", config.save(new CompoundTag()));
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        config = MediaConfig.fromTag(tag.getCompound("Media"));
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        // Edytor tego klienta ma pierwszeństwo – opóźnione echo z serwera nie cofa podglądu w trakcie przeciągania.
        if (worldPosition.equals(MountTracker.editing())) return;
        super.onDataPacket(net, pkt);
    }

    /** Lokalny podgląd edycji (tylko klient). */
    public void setClientPreview(MediaConfig preview) {
        this.config = preview;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null) return;
        if (level.isClientSide) MountTracker.add(this);
        else ServerMounts.add(this); // m.in. sprawdzenie, czy materiał nie został w międzyczasie usunięty
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level == null) return;
        if (level.isClientSide) MountTracker.remove(this);
        else ServerMounts.remove(this);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level == null) return;
        if (level.isClientSide) MountTracker.remove(this);
        else ServerMounts.remove(this);
    }

    @Override
    public AABB getRenderBoundingBox() {
        // Obraz może być dużo większy niż blok i przesunięty; culling robi renderer.
        return INFINITE_EXTENT_AABB;
    }
}
