package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.client.gui.MediaEditorScreen;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Obrysy bloków mocujących – widoczne tylko dla gracza trzymającego Media Item.
 * Standardowy: błękitny, wskazany: biały, edytowany (zablokowany): pomarańczowo-złoty z kłódką.
 * W otwartym edytorze wszystkie są dużo słabsze.
 */
public final class MountOutlineRenderer {
    private static final float[] STANDARD = {0.35f, 0.80f, 1.00f};
    private static final float[] TARGETED = {1.00f, 1.00f, 1.00f};
    private static final float[] LOCKED = {1.00f, 0.72f, 0.20f};
    private static final ResourceLocation PADLOCK = MediaDisplay.id("textures/misc/padlock.png");
    private static final float FILL_ALPHA = 0.15f;
    /** W otwartym edytorze obrysy i wypełnienie są dużo słabsze, żeby nie zasłaniały obrazu w podglądzie. */
    private static final float EDITOR_FILL_ALPHA = 0.035f;
    static final float EDITOR_LINE_ALPHA = 0.3f;

    private MountOutlineRenderer() {}

    /** Obrysy są rysowane (gracz trzyma Media Item). */
    static boolean active(Minecraft mc) {
        return mc.level != null && ClientForgeEvents.holdingMediaItem(mc.player);
    }

    public static void render(PoseStack pose, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc)) return;
        MediaEditorScreen editor = MediaEditorScreen.current();
        boolean editing = editor != null && mc.screen == editor;
        float fillAlpha = editing ? EDITOR_FILL_ALPHA : FILL_ALPHA;
        float lineAlpha = editing ? EDITOR_LINE_ALPHA : 1.0f;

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
            float[] c = colorFor(be, target);
            AABB box = new AABB(be.getBlockPos()).deflate(0.004);
            LevelRenderer.addChainedFilledBoxVertices(pose, fill, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                    c[0], c[1], c[2], fillAlpha);
        }
        buffers.endBatch(RenderType.debugFilledBox());

        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (MediaMountBlockEntity be : mounts) {
            if (be.getLevel() != mc.level || Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(cam) > maxSq) continue;
            float[] c = colorFor(be, target);
            AABB box = new AABB(be.getBlockPos()).deflate(0.002);
            LevelRenderer.renderLineBox(pose, lines, box, c[0], c[1], c[2], lineAlpha);
        }
        buffers.endBatch(RenderType.lines());

        // Kłódka nad obrazami, które edytuje ktoś inny.
        String me = mc.player.getGameProfile().getName();
        VertexConsumer icon = buffers.getBuffer(RenderType.text(PADLOCK));
        for (MediaMountBlockEntity be : mounts) {
            String holder = MountTracker.lockHolder(mc.level, be.getBlockPos());
            if (holder == null || holder.equals(me) || be.getLevel() != mc.level
                    || Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(cam) > maxSq) continue;
            pose.pushPose();
            pose.translate(be.getBlockPos().getX() + 0.5, be.getBlockPos().getY() + 0.5, be.getBlockPos().getZ() + 0.5);
            pose.mulPose(camera.rotation());
            Matrix4f m = pose.last().pose();
            float h = 0.22f;
            // Obie kolejności wierzchołków – kłódka jest symetryczna, więc widać ją z każdej strony.
            iconVertex(icon, m, -h, -h, 0f, 1f);
            iconVertex(icon, m, h, -h, 1f, 1f);
            iconVertex(icon, m, h, h, 1f, 0f);
            iconVertex(icon, m, -h, h, 0f, 0f);
            iconVertex(icon, m, -h, h, 0f, 0f);
            iconVertex(icon, m, h, h, 1f, 0f);
            iconVertex(icon, m, h, -h, 1f, 1f);
            iconVertex(icon, m, -h, -h, 0f, 1f);
            pose.popPose();
        }
        buffers.endBatch(RenderType.text(PADLOCK));

        pose.popPose();
    }

    private static float[] colorFor(MediaMountBlockEntity be, MediaMountBlockEntity target) {
        if (MountTracker.lockHolder(be.getLevel(), be.getBlockPos()) != null) return LOCKED;
        return be == target ? TARGETED : STANDARD;
    }

    private static void iconVertex(VertexConsumer vc, Matrix4f m, float x, float y, float u, float v) {
        vc.vertex(m, x, y, 0f).color(255, 255, 255, 255).uv(u, v).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }
}
