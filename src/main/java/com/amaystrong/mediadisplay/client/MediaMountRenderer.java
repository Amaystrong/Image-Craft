package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.block.MediaMountBlockEntity;
import com.amaystrong.mediadisplay.block.MountTracker;
import com.amaystrong.mediadisplay.client.texture.ExtrudeShape;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Rysuje obraz wystąpienia: zawsze z pełną jasnością (Fullbright), z kryciem i wybraną liczbą stron.
 * Tył przy dwóch stronach nie jest lustrzany – tekst czyta się normalnie z obu stron.
 * Typ renderowania jak mapy w ramkach (pełna jasność, zapis głębi), dobrze obsługiwany też przez shadery.
 */
public class MediaMountRenderer implements BlockEntityRenderer<MediaMountBlockEntity> {
    /** Krycie tyłu jednostronnego obrazu w podglądach (stawianie, edycja). */
    private static final float BACK_PREVIEW_ALPHA = 0.35f;

    public static final ResourceLocation NO_MEDIA = MediaDisplay.id("textures/misc/no_media.png");
    public static final ResourceLocation LOADING = MediaDisplay.id("textures/misc/loading.png");
    /** Odległość płaszczyzny obrazu od środka bloku mocującego przy ścianie (0,5 = sama ściana). */
    public static final float WALL_INSET = 0.495f;
    /** Odstęp obrazu leżącego płasko od podłogi / sufitu (bez migotania z powierzchnią bloku). */
    public static final float SURFACE_LIFT = 0.01f;

    public MediaMountRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(MediaMountBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        // Edytowany obraz u edytującego: tył też widać (półprzezroczysty), więc obraz nie „znika” przy przesuwaniu.
        drawImage(pose, buffers, be.getConfig(), 1f, be.getBlockPos().equals(MountTracker.editing()));
    }

    /**
     * Tekstura do wyświetlenia: pełny obraz z cache (GIF – bieżąca klatka wg wspólnego czasu gry), do tego czasu
     * miniatura, a bez niej plansza „pobieranie”.
     */
    public static ResourceLocation textureFor(MediaConfig c) {
        if (!c.hasMedia()) return NO_MEDIA;
        ResourceLocation full = MediaTextureManager.frame(c.mediaId, c);
        if (full == null) full = MediaTextureManager.getThumbnail(c.mediaId);
        return full != null ? full : LOADING;
    }

    /**
     * Rysuje obraz wystąpienia. {@code pose} ma początek w narożniku bloku mocującego (jak w BER).
     *
     * @param alphaMul  mnożnik krycia (podgląd stawiania jest półprzezroczysty)
     * @param bothSides wymuś widoczność z obu stron (podgląd)
     */
    public static void drawImage(PoseStack pose, MultiBufferSource buffers, MediaConfig c, float alphaMul, boolean bothSides) {
        boolean fx = c.hasEffects();
        double t = fx ? MotionEffects.seconds() : 0.0;
        float opacity = c.opacity * alphaMul * (fx ? MotionEffects.fade(c, t) : 1f);
        if (opacity <= 0f) return;
        ResourceLocation texture = textureFor(c);

        pose.pushPose();
        // Punkt odniesienia: środek dolnej ściany bloku mocującego (pod sufitem – górnej).
        pose.translate(0.5, c.attach == MediaConfig.ATTACH_CEILING ? 1.0 : 0.0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(c.baseYaw));
        Vector3f inset = attachInset(c); // przy ścianie obraz przylega do ściany, na podłodze/suficie – do powierzchni
        pose.translate(inset.x, inset.y, inset.z);
        pose.translate(c.offsetX, c.offsetY, c.offsetZ);
        if (fx) { // unoszenie w górę świata i drżenie
            Vector3f shake = MotionEffects.shake(c, t);
            pose.translate(shake.x, MotionEffects.bob(c, t) + shake.y, shake.z);
        }
        if (c.basePitch != 0f) {
            pose.mulPose(Axis.XP.rotationDegrees(c.basePitch)); // płasko na podłodze lub suficie
        }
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
        if (fx) {
            if (c.swingAngle > 0f) pose.mulPose(Axis.ZP.rotationDegrees(MotionEffects.swing(c, t))); // wahadło wokół punktu zakotwiczenia
            if (c.pulseAmount > 0f) { // rozmiar rośnie od punktu zakotwiczenia, jak przy skalowaniu
                float k = MotionEffects.pulse(c, t);
                pose.scale(k, k, k);
            }
            if (c.spinSpeed != 0f) { // obrót ciągły przez środek obrazu
                float cx = (x0 + x1) * 0.5f, cy = (y0 + y1) * 0.5f;
                Axis axis = c.spinAxis == MediaConfig.AXIS_X ? Axis.XP : c.spinAxis == MediaConfig.AXIS_Z ? Axis.ZP : Axis.YP;
                pose.translate(cx, cy, 0f);
                pose.mulPose(axis.rotationDegrees(MotionEffects.spin(c, t)));
                pose.translate(-cx, -cy, 0f);
            }
        }

        PoseStack.Pose last = pose.last();
        Matrix4f m = last.pose();
        Matrix3f n = last.normal();

        // W tej przestrzeni kamera jest w (0,0,0): sprawdzamy, z której strony patrzy widz.
        Vector3f center = m.transformPosition(new Vector3f((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, 0f));
        Vector3f normal = n.transform(new Vector3f(0f, 0f, 1f));
        boolean viewerInFront = normal.dot(-center.x, -center.y, -center.z) >= 0f;

        int alpha = Math.max(1, Math.round(opacity * 255f));
        // Ten sam typ co mapy w ramkach: pełna jasność, przezroczystość i zapis głębi,
        // więc chmury, cząsteczki i inne obiekty za obrazem są przez niego zasłaniane.
        VertexConsumer vc = buffers.getBuffer(RenderType.text(texture));
        if (c.scaleZ > 0f) {
            drawExtruded(vc, m, c, x0, y0, x1, y1, alpha);
        } else if (viewerInFront) {
            vertex(vc, m, x0, y0, 0f, 1f, alpha);
            vertex(vc, m, x1, y0, 1f, 1f, alpha);
            vertex(vc, m, x1, y1, 1f, 0f, alpha);
            vertex(vc, m, x0, y1, 0f, 0f, alpha);
        } else if (c.doubleSided || bothSides) {
            // Odwrotna kolejność wierzchołków. Domyślnie także odwrócone U: od tyłu obraz jest czytelny, nie lustrzany;
            // z „Tył: lustrzany” U zostaje jak z przodu – prawdziwe odbicie (np. dla zdjęć).
            // Tył jednostronnego obrazu (tylko podglądy) – wyraźnie przygaszony.
            int back = c.doubleSided ? alpha : Math.max(1, Math.round(alpha * BACK_PREVIEW_ALPHA));
            float uL = c.doubleSided && c.mirrorBack ? 0f : 1f, uR = 1f - uL;
            vertex(vc, m, x0, y1, uL, 0f, back);
            vertex(vc, m, x1, y1, uR, 0f, back);
            vertex(vc, m, x1, y0, uR, 1f, back);
            vertex(vc, m, x0, y0, uL, 1f, back);
        }
        pose.popPose();
    }

    /**
     * Położenie punktu zakotwiczenia obrazu (przed przesunięciem gracza) w układzie po orientacji bazowej:
     * przy powierzchni, na której postawiono obraz, w punkcie bloku odpowiadającym kotwicy – lewa kotwica
     * przy lewej krawędzi bloku, prawa przy prawej, górna przy górnej itd. Obraz 1×1 przy każdej kotwicy
     * pokrywa blok dokładnie; domyślne kotwice dają to samo położenie co wcześniej.
     */
    public static Vector3f attachInset(MediaConfig c) {
        Vector3f p;
        if (c.attach == MediaConfig.ATTACH_WALL) p = new Vector3f(0f, 0f, -WALL_INSET);
        else if (c.flat() && c.attach == MediaConfig.ATTACH_FLOOR) p = new Vector3f(0f, SURFACE_LIFT, 0f);
        else if (c.flat() && c.attach == MediaConfig.ATTACH_CEILING) p = new Vector3f(0f, -SURFACE_LIFT, 0f);
        else p = new Vector3f();
        // Punkt odniesienia leży na dolnej krawędzi bloku (pod sufitem – na górnej, płasko – na środku).
        float vRef = c.flat() ? 0.5f : c.attach == MediaConfig.ATTACH_CEILING ? 1f : 0f;
        Vector3f face = new Vector3f(c.anchorU() - 0.5f, c.anchorV() - vRef, 0f);
        if (c.basePitch != 0f) face.rotateX(c.basePitch * Mth.DEG_TO_RAD); // płasko – w płaszczyźnie podłogi/sufitu
        return p.add(face);
    }

    /**
     * Obraz wytłoczony na grubość {@code scaleZ}: przód odsunięty od ściany o grubość, tył w płaszczyźnie obrazu,
     * boki wzdłuż obrysu nieprzezroczystych pikseli w kolorach brzegu obrazu. Bryła jest pełna, więc tył widać zawsze
     * (przy jednej stronie – jako prawdziwe odbicie). Niewidoczne ściany odrzuca bufor głębi i kolejność wierzchołków.
     */
    private static void drawExtruded(VertexConsumer vc, Matrix4f m, MediaConfig c, float x0, float y0, float x1, float y1, int alpha) {
        float d = c.scaleZ;
        vertex(vc, m, x0, y0, d, 0f, 1f, alpha);
        vertex(vc, m, x1, y0, d, 1f, 1f, alpha);
        vertex(vc, m, x1, y1, d, 1f, 0f, alpha);
        vertex(vc, m, x0, y1, d, 0f, 0f, alpha);
        float uL = !c.doubleSided || c.mirrorBack ? 0f : 1f, uR = 1f - uL;
        vertex(vc, m, x0, y1, 0f, uL, 0f, alpha);
        vertex(vc, m, x1, y1, 0f, uR, 0f, alpha);
        vertex(vc, m, x1, y0, 0f, uR, 1f, alpha);
        vertex(vc, m, x0, y0, 0f, uL, 1f, alpha);

        ExtrudeShape shape = c.hasMedia() ? MediaTextureManager.shape(c.mediaId) : ExtrudeShape.RECT;
        float[] e = shape.edges();
        float w = x1 - x0, h = y1 - y0;
        for (int i = 0, n = shape.count(); i < n; i++) {
            int o = i * 8;
            float ax = x0 + e[o] * w, ay = y1 - e[o + 1] * h;
            float bx = x0 + e[o + 2] * w, by = y1 - e[o + 3] * h;
            float au = e[o + 4], av = e[o + 5], bu = e[o + 6], bv = e[o + 7];
            // Obie strony ścianki – kierunek na zewnątrz zależy od tego, po której stronie krawędzi leży kształt.
            vertex(vc, m, ax, ay, 0f, au, av, alpha);
            vertex(vc, m, bx, by, 0f, bu, bv, alpha);
            vertex(vc, m, bx, by, d, bu, bv, alpha);
            vertex(vc, m, ax, ay, d, au, av, alpha);
            vertex(vc, m, ax, ay, d, au, av, alpha);
            vertex(vc, m, bx, by, d, bu, bv, alpha);
            vertex(vc, m, bx, by, 0f, bu, bv, alpha);
            vertex(vc, m, ax, ay, 0f, au, av, alpha);
        }
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, float x, float y, float u, float v, int alpha) {
        vertex(vc, m, x, y, 0f, u, v, alpha);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, float x, float y, float z, float u, float v, int alpha) {
        vc.vertex(m, x, y, z)
                .color(255, 255, 255, alpha)
                .uv(u, v)
                .uv2(LightTexture.FULL_BRIGHT)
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
        if (be.getBlockPos().equals(MountTracker.editing())) return true; // edytowany – zawsze widoczny u edytującego
        int range = be.getConfig().renderRange;
        return Vec3.atCenterOf(be.getBlockPos()).closerThan(cameraPos, range);
    }
}
