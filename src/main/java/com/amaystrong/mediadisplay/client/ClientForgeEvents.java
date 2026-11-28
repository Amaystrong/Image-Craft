package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.network.CopyMountPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.PlaceMountPacket;
import com.amaystrong.mediadisplay.network.RemoveMountPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;

@Mod.EventBusSubscriber(modid = MediaDisplay.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientForgeEvents {
    /** Jedno kliknięcie = jedna akcja (bez powtarzania przy przytrzymaniu przycisku). */
    private static boolean attackLatch;
    private static boolean useLatch;

    private ClientForgeEvents() {}

    public static boolean holdingMediaItem(LocalPlayer player) {
        return player != null && player.getMainHandItem().getItem() instanceof MediaItem;
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!holdingMediaItem(player)) return;

        // Z Media Item w ręce żadna akcja vanilla nie zachodzi i nie ma animacji ręki.
        event.setCanceled(true);
        event.setSwingHand(false);

        float pt = mc.getFrameTime();
        Optional<MediaMountBlockEntity> target = MountRaycast.pick(pt);

        if (event.isAttack()) {
            if (attackLatch) return;
            attackLatch = true;
            target.ifPresent(be -> ModNetwork.CHANNEL.sendToServer(new RemoveMountPacket(be.getBlockPos())));
        } else if (event.isUseItem()) {
            if (useLatch) return;
            useLatch = true;
            if (target.isPresent()) {
                // Etap 5: centralny edytor. Na razie tylko informacja.
                player.displayClientMessage(Component.translatable("message.mediadisplay.editor_soon"), true);
            } else if (player.isShiftKeyDown() && MountRaycast.aimingAtAir(pt)) {
                // Etap 7: biblioteka.
                player.displayClientMessage(Component.translatable("message.mediadisplay.library_soon"), true);
            } else {
                MountRaycast.placement(pt).ifPresent(t ->
                        ModNetwork.CHANNEL.sendToServer(new PlaceMountPacket(t.pos(), t.baseYaw(), t.onWall())));
            }
        } else if (event.isPickBlock()) {
            if (Screen.hasControlDown()) {
                target.ifPresent(be -> ModNetwork.CHANNEL.sendToServer(new CopyMountPacket(be.getBlockPos())));
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyAttack.isDown()) attackLatch = false;
        if (!mc.options.keyUse.isDown()) useLatch = false;
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        MountOutlineRenderer.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        MountTracker.clear();
    }
}
