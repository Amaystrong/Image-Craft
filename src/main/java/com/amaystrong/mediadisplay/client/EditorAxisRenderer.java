package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.gui.EditorMath;
import com.amaystrong.mediadisplay.client.gui.MediaEditorScreen;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Pomoce edytora w świecie (widoczne tylko dla edytującego): obrys obrazu, punkt zakotwiczenia,
 * obrys bloku mocującego i wyróżniona edytowana oś (X czerwona, Y zielona, Z niebieska).
 */
public final class EditorAxisRenderer {
    private EditorAxisRenderer() {}

    public static void render(PoseStack pose, Camera camera) {
        MediaEditorScreen editor = MediaEditorScreen.current();
        if (editor == null || Minecraft.getInstance().screen != editor) return;
        MediaConfig c = editor.working();
        BlockPos pos = editor.pos();
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();

        // Obrys bloku mocującego.
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), new AABB(pos).deflate(0.002),
                0.35f, 0.80f, 1.00f, 0.45f);
        pose.popPose();

        pose.pushPose();
        pose.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
        pose.translate(0.5, c.attach == MediaConfig.ATTACH_CEILING ? 1.0 : 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(c.baseYaw));
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();

        // Obrys obrazu (widoczny też przy kryciu 0%) i punkt zakotwiczenia.
        Vector3f[] corners = {
                EditorMath.imagePoint(c, 0, 0), EditorMath.imagePoint(c, 1, 0),
                EditorMath.imagePoint(c, 1, 1), EditorMath.imagePoint(c, 0, 1)};
        for (int i = 0; i < 4; i++) line(vc, m, n, corners[i], corners[(i + 1) % 4], 0xFFFFFF, 150);
        Vector3f anchor = EditorMath.anchorPoint(c);
        float k = 0.08f;
        line(vc, m, n, new Vector3f(anchor).add(-k, 0, 0), new Vector3f(anchor).add(k, 0, 0), 0x4CAF50, 255);
        line(vc, m, n, new Vector3f(anchor).add(0, -k, 0), new Vector3f(anchor).add(0, k, 0), 0x4CAF50, 255);
        line(vc, m, n, new Vector3f(anchor).add(0, 0, -k), new Vector3f(anchor).add(0, 0, k), 0x4CAF50, 255);

        EditorMath.AxisKind axis = editor.activeAxis();
        if (axis != null) {
            Vector3f dir = axis.direction(c);
            float half = axis.halfLength(c);
            Vector3f a = new Vector3f(dir).mul(-half).add(anchor);
            Vector3f b = new Vector3f(dir).mul(half).add(anchor);
            line(vc, m, n, a, b, axis.color & 0xFFFFFF, 255);
        }
        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }

    private static void line(VertexConsumer vc, Matrix4f m, Matrix3f n, Vector3f a, Vector3f b, int rgb, int alpha) {
        Vector3f d = new Vector3f(b).sub(a);
        if (d.lengthSquared() < 1e-8f) return;
        d.normalize();
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, bl = rgb & 0xFF;
        vc.vertex(m, a.x, a.y, a.z).color(r, g, bl, alpha).normal(n, d.x, d.y, d.z).endVertex();
        vc.vertex(m, b.x, b.y, b.z).color(r, g, bl, alpha).normal(n, d.x, d.y, d.z).endVertex();
    }
}
