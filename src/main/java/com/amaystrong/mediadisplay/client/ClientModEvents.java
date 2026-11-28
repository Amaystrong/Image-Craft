package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.item.MediaTooltip;
import com.amaystrong.mediadisplay.registry.ModBlockEntities;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraft.Util;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = MediaDisplay.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientModEvents {
    private ClientModEvents() {}

    /**
     * CTRL+V w edytorze czyta skopiowane pliki i zrzuty ekranu przez schowek AWT, który nie działa w trybie
     * „headless”. Na Windows/Linux go wyłączamy (macOS zostaje bez zmian – AWT koliduje tam z oknem gry).
     */
    @SubscribeEvent
    public static void clientSetup(FMLClientSetupEvent event) {
        if (Util.getPlatform() != Util.OS.OSX) System.setProperty("java.awt.headless", "false");
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.MEDIA_MOUNT.get(), MediaMountRenderer::new);
    }

    @SubscribeEvent
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(MediaItemRenderer.ICON_MODEL);
    }

    @SubscribeEvent
    public static void registerTooltips(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(MediaTooltip.class, MediaTooltipRenderer::new);
    }

    @SubscribeEvent
    public static void registerOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("downloads", DownloadHud.OVERLAY);
    }
}
