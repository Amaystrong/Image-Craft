package com.amaystrong.mediadisplay.registry;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlock;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, MediaDisplay.MOD_ID);

    public static final RegistryObject<MediaMountBlock> MEDIA_MOUNT = BLOCKS.register("media_mount", MediaMountBlock::new);

    private ModBlocks() {}
}
