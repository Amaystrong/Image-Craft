package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.gui.EditorMath;
import com.amaystrong.mediadisplay.client.gui.MediaEditorScreen;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Wyróżnienie edytowanej osi w świecie (X czerwona, Y zielona, Z niebieska) – widoczne tylko dla edytującego. */
public final class EditorAxisRenderer {
    private EditorAxisRenderer() {}

    public static void render(PoseStack pose, Camera camera) {
        MediaEditorScreen editor = MediaEditorScreen.current();
        if (editor == null || Minecraft.getInstance().screen != editor) return;
        EditorMath.AxisKind axis = editor.activeAxis();
        if (axis == null) return;
        MediaConfig c = editor.working();
        BlockPos pos = editor.pos();
        Vec3 cam = camera.getPosition();

        pose.pushPose();
        pose.translate(pos.getX() - cam.x, pos.getY() - cam.y, pos.getZ() - cam.z);
        pose.translate(0.5, c.attach == MediaConfig.ATTACH_CEILING ? 1.0 : 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(c.baseYaw));

        Vector3f anchor = EditorMath.anchorPoint(c);
        Vector3f dir = axis.direction(c);
        float half = axis.halfLength(c);
        Vector3f a = new Vector3f(dir).mul(-half).add(anchor);
        Vector3f b = new Vector3f(dir).mul(half).add(anchor);

        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        int r = (axis.color >> 16) & 0xFF, g = (axis.color >> 8) & 0xFF, bl = axis.color & 0xFF;
        vc.vertex(m, a.x, a.y, a.z).color(r, g, bl, 255).normal(n, dir.x, dir.y, dir.z).endVertex();
        vc.vertex(m, b.x, b.y, b.z).color(r, g, bl, 255).normal(n, dir.x, dir.y, dir.z).endVertex();
        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }
}
