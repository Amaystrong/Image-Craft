package com.amaystrong.mediadisplay.registry;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MediaDisplay.MOD_ID);

    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<MediaMountBlockEntity>> MEDIA_MOUNT = BLOCK_ENTITIES.register("media_mount",
            () -> BlockEntityType.Builder.of(MediaMountBlockEntity::new, ModBlocks.MEDIA_MOUNT.get()).build(null));

    private ModBlockEntities() {}
}
