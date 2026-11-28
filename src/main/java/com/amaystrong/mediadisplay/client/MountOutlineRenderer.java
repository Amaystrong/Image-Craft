package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Obrysy bloków mocujących – widoczne tylko dla gracza trzymającego Media Item.
 * Standardowy: błękitny, wskazany: biały. (Edytowany pomarańczowo-złoty – etap 6.)
 */
public final class MountOutlineRenderer {
    private static final float[] STANDARD = {0.35f, 0.80f, 1.00f};
    private static final float[] TARGETED = {1.00f, 1.00f, 1.00f};
    private static final float FILL_ALPHA = 0.15f;

    private MountOutlineRenderer() {}

    public static void render(PoseStack pose, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !ClientForgeEvents.holdingMediaItem(mc.player)) return;

        List<MediaMountBlockEntity> mounts = MountTracker.snapshot();
        if (mounts.isEmpty()) return;

        MediaMountBlockEntity target = MountRaycast.pick(partialTick).orElse(null);
        Vec3 cam = camera.getPosition();
        double maxSq = MediaDisplay.EDIT_RANGE * MediaDisplay.EDIT_RANGE;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);

        VertexConsumer fill = buffers.getBuffer(RenderType.debugFilledBox());
        for (MediaMountBlockEntity be : mounts) {
            if (be.getLevel() != mc.level || Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(cam) > maxSq) continue;
            float[] c = be == target ? TARGETED : STANDARD;
            AABB box = new AABB(be.getBlockPos()).deflate(0.004);
            LevelRenderer.addChainedFilledBoxVertices(pose, fill, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                    c[0], c[1], c[2], FILL_ALPHA);
        }
        buffers.endBatch(RenderType.debugFilledBox());

        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (MediaMountBlockEntity be : mounts) {
            if (be.getLevel() != mc.level || Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(cam) > maxSq) continue;
            float[] c = be == target ? TARGETED : STANDARD;
            AABB box = new AABB(be.getBlockPos()).deflate(0.002);
            LevelRenderer.renderLineBox(pose, lines, box, c[0], c[1], c[2], 1.0f);
        }
        buffers.endBatch(RenderType.lines());

        pose.popPose();
    }
}
