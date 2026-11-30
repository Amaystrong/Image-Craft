package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.gui.AxisOverlay;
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
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Pomoce edytora w świecie (widoczne tylko dla edytującego): słaby obrys obrazu, punkt zakotwiczenia, słaby obrys
 * bloku mocującego i osie (X czerwona, Y zielona, Z niebieska) – krótkie cały czas, a oś pola pod kursorem dłuższa
 * i jaśniejsza.
 */
public final class EditorAxisRenderer {
    private EditorAxisRenderer() {}

    public static void render(PoseStack pose, Camera camera, Matrix4f projection) {
        MediaEditorScreen editor = MediaEditorScreen.current();
        if (editor == null || Minecraft.getInstance().screen != editor) {
            AxisOverlay.invalidate();
            return;
        }
        Matrix4f view = new Matrix4f(pose.last().pose());
        MediaConfig c = editor.working();
        BlockPos pos = editor.pos();
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();

        // Obrys bloku mocującego – gdy nie rysuje go już MountOutlineRenderer (Media Item w ręce).
        if (!MountOutlineRenderer.active(Minecraft.getInstance())) {
            pose.pushPose();
            pose.translate(-cam.x, -cam.y, -cam.z);
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), new AABB(pos).deflate(0.002),
                    0.35f, 0.80f, 1.00f, MountOutlineRenderer.EDITOR_LINE_ALPHA);
            pose.popPose();
        }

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
        for (int i = 0; i < 4; i++) line(vc, m, n, corners[i], corners[(i + 1) % 4], 0xFFFFFF, 70);
        Vector3f anchor = EditorMath.anchorPoint(c);
        float k = 0.08f;
        line(vc, m, n, new Vector3f(anchor).add(-k, 0, 0), new Vector3f(anchor).add(k, 0, 0), 0x4CAF50, 255);
        line(vc, m, n, new Vector3f(anchor).add(0, -k, 0), new Vector3f(anchor).add(0, k, 0), 0x4CAF50, 255);
        line(vc, m, n, new Vector3f(anchor).add(0, 0, -k), new Vector3f(anchor).add(0, 0, k), 0x4CAF50, 255);

        // Osie X/Y/Z: tylko rzut na ekran – rysuje je okno edytora na wierzchu (widoczne także w ziemi).
        EditorMath.AxisKind axis = editor.activeAxis();
        Vector3f[] tips = AxisOverlay.tips(c, anchor, axis);
        Vector3f origin = new Vector3f((float) (pos.getX() + 0.5 - cam.x),
                (float) (pos.getY() + (c.attach == MediaConfig.ATTACH_CEILING ? 1.0 : 0.0) - cam.y), (float) (pos.getZ() + 0.5 - cam.z));
        float yawRad = c.baseYaw * Mth.DEG_TO_RAD;
        Vector3f anchorRel = new Vector3f(anchor).rotateY(yawRad).add(origin);
        Vector3f[] tipsRel = new Vector3f[4];
        for (int i = 0; i < 4; i++) tipsRel[i] = tips[i] == null ? null : new Vector3f(tips[i]).rotateY(yawRad).add(origin);
        AxisOverlay.capture(projection, view, anchorRel, tipsRel, axis);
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
