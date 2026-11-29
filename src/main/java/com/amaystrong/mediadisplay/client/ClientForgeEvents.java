package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.client.cache.DownloadManager;
import com.amaystrong.mediadisplay.client.cache.ClientPrefs;
import com.amaystrong.mediadisplay.client.gui.LibraryScreen;
import com.amaystrong.mediadisplay.client.gui.StatusLine;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.ClientPresets;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.network.CopyMountPacket;
import com.amaystrong.mediadisplay.network.ModNetwork;
import com.amaystrong.mediadisplay.network.OpenEditorPacket;
import com.amaystrong.mediadisplay.network.PlaceMountPacket;
import com.amaystrong.mediadisplay.network.RemoveMountPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Path;
import java.util.List;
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
                // Centralny edytor – serwer najpierw przyznaje blokadę edycji (jeden edytujący na obraz).
                ModNetwork.CHANNEL.sendToServer(new OpenEditorPacket(target.get().getBlockPos()));
            } else if (player.isShiftKeyDown() && MountRaycast.aimingAtAir(pt)) {
                mc.setScreen(new LibraryScreen(null)); // biblioteka: „Do ręki” podmienia obraz w trzymanym Media Item
            } else {
                MountRaycast.placement(pt).ifPresent(t ->
                        ModNetwork.CHANNEL.sendToServer(new PlaceMountPacket(t.pos(), t.baseYaw(), t.attach(), t.basePitch())));
            }
        }
        // MMB obsługuje onClientTick (vanilla nie wywołuje tego zdarzenia, gdy za obrazem nie ma bloku).
    }

    /**
     * CTRL+MMB – kopia obrazu do ekwipunku. Kliknięcia odbieramy przed vanilla, bo vanilla zgłasza „pick block”
     * tylko wtedy, gdy celownik trafia w blok – a obraz bez bloku za sobą to dla niej powietrze.
     */
    private static void handlePickKey(Minecraft mc) {
        if (mc.screen != null || mc.player == null || !holdingMediaItem(mc.player)) return;
        boolean clicked = false;
        while (mc.options.keyPickItem.consumeClick()) clicked = true; // bez vanilla „pick block” z Media Item w ręce
        if (!clicked || !Screen.hasControlDown()) return;
        MountRaycast.pick(mc.getFrameTime())
                .ifPresent(be -> ModNetwork.CHANNEL.sendToServer(new CopyMountPacket(be.getBlockPos())));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START) {
            handlePickKey(mc);
            return;
        }
        if (!mc.options.keyAttack.isDown()) attackLatch = false;
        if (!mc.options.keyUse.isDown()) useLatch = false;
        DownloadManager.tick();
        MediaPathCopy.tick();
        MediaTextureManager.tick();
        ClientUpload.tick();
    }

    // --- Widok „Świat” edytora: kamera krąży wokół obrazu tylko na czas klatki ---

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) EditorCamera.beginFrame();
        else EditorCamera.endFrame();
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (EditorCamera.active()) event.setCanceled(true);
    }

    /** Własna postać nie zasłania obrazu w widoku „Świat”. */
    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        if (EditorCamera.active() && event.getEntity() == Minecraft.getInstance().player) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onBlockHighlight(RenderHighlightEvent.Block event) {
        if (EditorCamera.active()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (EditorCamera.active() && event.usedConfiguredFov()) event.setFOV(EditorCamera.fov());
    }

    @SubscribeEvent
    public static void onGuiOverlay(RenderGuiOverlayEvent.Pre event) {
        if (EditorCamera.active() && event.getOverlay().id().equals(VanillaGuiOverlay.CROSSHAIR.id())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            EditorCamera.applyNearClip(event.getProjectionMatrix()); // podgląd przez zasłaniające obraz bloki
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (EditorCamera.capturing()) return; // zdjęcie tła edytora – sam świat, bez obrysów i osi
        MountOutlineRenderer.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
        PlacementPreview.render(event.getPoseStack(), event.getCamera(), event.getPartialTick());
        EditorAxisRenderer.render(event.getPoseStack(), event.getCamera(), event.getProjectionMatrix());
    }

    /** Komunikaty serwera MediaDisplay (import, błędy) trafiają też do linii stanu edytora i biblioteki. */
    @SubscribeEvent
    public static void onChat(ClientChatReceivedEvent event) {
        if (!(event.getMessage().getContents() instanceof TranslatableContents tc)) return;
        String key = tc.getKey();
        if (key.startsWith("message.mediadisplay.") || key.startsWith("error.mediadisplay.")) {
            StatusLine.post(event.getMessage());
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        MountTracker.clear();
        ClientCatalog.clear();
        ClientPresets.clear();
        ClientPrefs.clear();
        DownloadManager.reset();
        MediaTextureManager.clear();
        ClientUpload.reset();
        MediaPathCopy.reset();
        EditorCamera.clear();
    }

    /** /mdupload <ścieżka do pliku> – import pliku z dysku przez OP bez otwierania edytora. */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("mdupload")
                .then(Commands.argument("path", StringArgumentType.greedyString())
                        .executes(ctx -> {
                            String raw = StringArgumentType.getString(ctx, "path").trim();
                            if (raw.length() > 1 && raw.startsWith("\"") && raw.endsWith("\"")) raw = raw.substring(1, raw.length() - 1);
                            ClientUpload.enqueueFiles(List.of(Path.of(raw)));
                            return 1;
                        })));
    }
}
