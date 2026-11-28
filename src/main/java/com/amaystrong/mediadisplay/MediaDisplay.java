package com.amaystrong.mediadisplay;

import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.registry.ModBlockEntities;
import com.amaystrong.mediadisplay.registry.ModBlocks;
import com.amaystrong.mediadisplay.registry.ModCreativeTabs;
import com.amaystrong.mediadisplay.registry.ModItems;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(MediaDisplay.MOD_ID)
public class MediaDisplay {
    public static final String MOD_ID = "mediadisplay";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** Stały zasięg edycji (wskazanie, edycja, usuwanie, kopiowanie) – specyfikacja, rozdz. 02. */
    public static final double EDIT_RANGE = 64.0;

    public MediaDisplay() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModBlocks.BLOCKS.register(modBus);
        ModItems.ITEMS.register(modBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modBus);
        ModCreativeTabs.TABS.register(modBus);
        ModNetwork.register();
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, MediaDisplayConfig.SERVER_SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, MediaDisplayConfig.CLIENT_SPEC);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> com.amaystrong.mediadisplay.client.ClientConfigScreen::register);
    }

    public static ResourceLocation id(String path) {
        return new ResourceLocation(MOD_ID, path);
    }
}
