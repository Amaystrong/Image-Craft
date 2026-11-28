package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Rysuje obraz wystąpienia: zawsze z pełną jasnością (Fullbright), z kryciem i wybraną liczbą stron.
 * Tył przy dwóch stronach nie jest lustrzany – tekst czyta się normalnie z obu stron.
 * Typ renderowania „emissive”, żeby shadery (Oculus) nie przyciemniały obrazu.
 */
public class MediaMountRenderer implements BlockEntityRenderer<MediaMountBlockEntity> {
    public static final ResourceLocation NO_MEDIA = MediaDisplay.id("textures/misc/no_media.png");
    public static final ResourceLocation LOADING = MediaDisplay.id("textures/misc/loading.png");

    public MediaMountRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(MediaMountBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        MediaConfig c = be.getConfig();
        if (c.opacity <= 0f) return;

        ResourceLocation texture = NO_MEDIA;
        if (c.hasMedia()) {
            // Pełny obraz z cache; do tego czasu miniatura, a bez niej plansza „pobieranie”.
            ResourceLocation full = MediaTextureManager.get(c.mediaId);
            if (full == null) full = MediaTextureManager.getThumbnail(c.mediaId);
            texture = full != null ? full : LOADING;
        }

        pose.pushPose();
        // Punkt odniesienia: środek dolnej ściany bloku mocującego.
        pose.translate(0.5, 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(c.baseYaw));
        pose.translate(c.offsetX, c.offsetY, c.offsetZ);
        // Obroty wokół punktu zakotwiczenia, w lokalnych osiach obrazu.
        pose.mulPose(Axis.YP.rotationDegrees(c.rotY));
        pose.mulPose(Axis.XP.rotationDegrees(c.rotX));
        pose.mulPose(Axis.ZP.rotationDegrees(c.rotZ));

        float w = c.scaleX;
        float h = c.scaleY;
        float x0 = -c.anchorU() * w;
        float x1 = x0 + w;
        float y0 = -c.anchorV() * h;
        float y1 = y0 + h;

        PoseStack.Pose last = pose.last();
        Matrix4f m = last.pose();
        Matrix3f n = last.normal();

        // W tej przestrzeni kamera jest w (0,0,0): sprawdzamy, z której strony patrzy widz.
        Vector3f center = m.transformPosition(new Vector3f((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, 0f));
        Vector3f normal = n.transform(new Vector3f(0f, 0f, 1f));
        boolean viewerInFront = normal.dot(-center.x, -center.y, -center.z) >= 0f;

        int alpha = Math.round(c.opacity * 255f);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(texture));
        if (viewerInFront) {
            vertex(vc, m, n, x0, y0, 0f, 1f, alpha, 1f);
            vertex(vc, m, n, x1, y0, 1f, 1f, alpha, 1f);
            vertex(vc, m, n, x1, y1, 1f, 0f, alpha, 1f);
            vertex(vc, m, n, x0, y1, 0f, 0f, alpha, 1f);
        } else if (c.doubleSided) {
            // Odwrotna kolejność wierzchołków i odwrócone U: obraz czytelny od tyłu.
            vertex(vc, m, n, x0, y1, 1f, 0f, alpha, -1f);
            vertex(vc, m, n, x1, y1, 0f, 0f, alpha, -1f);
            vertex(vc, m, n, x1, y0, 0f, 1f, alpha, -1f);
            vertex(vc, m, n, x0, y0, 1f, 1f, alpha, -1f);
        }
        pose.popPose();
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v, int alpha, float nz) {
        vc.vertex(m, x, y, 0f)
                .color(255, 255, 255, alpha)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(n, 0f, 0f, nz)
                .endVertex();
    }

    @Override
    public boolean shouldRenderOffScreen(MediaMountBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    @Override
    public boolean shouldRender(MediaMountBlockEntity be, Vec3 cameraPos) {
        int range = be.getConfig().renderRange;
        return Vec3.atCenterOf(be.getBlockPos()).closerThan(cameraPos, range);
    }
}
