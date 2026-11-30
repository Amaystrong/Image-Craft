package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Podgląd miejsca postawienia – widoczny tylko lokalnie dla trzymającego Media Item. Obrys bloku mocującego
 * jest zawsze, a półprzezroczysty obraz (konfiguracja przedmiotu i orientacja po postawieniu) tylko
 * przy przytrzymanym ALT.
 */
public final class PlacementPreview {
    private static final float PREVIEW_ALPHA = 0.45f;

    private PlacementPreview() {}

    public static void render(PoseStack pose, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || mc.screen != null || mc.options.hideGui || !ClientForgeEvents.holdingMediaItem(player)) return;
        // Na istniejącym mocowaniu PPM otwiera edytor, a SHIFT+PPM w powietrze – bibliotekę: wtedy bez podglądu.
        if (MountRaycast.pick(partialTick).isPresent()) return;
        if (player.isShiftKeyDown() && MountRaycast.aimingAtAir(partialTick)) return;

        Optional<MountRaycast.PlacementTarget> target = MountRaycast.placement(partialTick);
        if (target.isEmpty()) return;
        MountRaycast.PlacementTarget t = target.get();
        BlockPos pos = t.pos();
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        if (Screen.hasAltDown()) {
            ItemStack held = player.getMainHandItem();
            MediaConfig config = MediaItem.getConfig(held)
                    .copyForPlacement(t.baseYaw(), t.attach(), t.basePitch(), MediaItem.presetName(held) != null).sanitize();
            pose.pushPose();
            pose.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
            MediaMountRenderer.drawImage(pose, buffers, config, PREVIEW_ALPHA, true);
            pose.popPose();
            buffers.endBatch(RenderType.text(MediaMountRenderer.textureFor(config)));
            buffers.endBatch(RenderType.text(FrameRenderer.WHITE));
            buffers.endBatch(MediaRenderTypes.glow(FrameRenderer.WHITE));
        }

        // Delikatny obrys bloku mocującego, który powstanie.
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), new AABB(pos).deflate(0.002),
                0.35f, 0.80f, 1.00f, 0.5f);
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
}
