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
        boolean editing = be.getBlockPos().equals(MountTracker.editing());
        MediaConfig c = be.getConfig();
        if (TranslucentQueue.needed(c, editing)) {
            TranslucentQueue.add(pose, c, editing, editing && EditorCamera.active()); // rysowany później, posortowany z innymi przezroczystymi
            return;
        }
        drawImage(pose, buffers, c, 1f, editing);
    }

    /**
     * Tekstura do wyświetlenia: pełny obraz z cache (GIF – bieżąca klatka wg wspólnego czasu gry), do tego czasu
     * miniatura, a bez niej plansza „pobieranie”.
     */
    private static ResourceLocation textureFor(String mediaId, MediaConfig c) {
        if (mediaId.isEmpty()) return NO_MEDIA;
        ResourceLocation full = MediaTextureManager.frame(mediaId, c);
        if (full == null) full = MediaTextureManager.getThumbnail(mediaId);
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
        float fade = alphaMul * (fx ? MotionEffects.fade(c, t) : 1f);
        float opacity = c.opacity * fade;
        float frameOpacity = c.frameOn ? c.frameOpacity * fade : 0f;
        if (opacity <= 0f && frameOpacity <= 0f) return;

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

        int alpha = opacity <= 0f ? 0 : Math.max(1, Math.round(opacity * 255f));
        int frameAlpha = c.frameOn && frameOpacity > 0f ? Math.max(1, Math.round(frameOpacity * 255f)) : 0;
        drawBody(buffers, m, c, x0, y0, x1, y1, alpha, frameAlpha, viewerInFront, bothSides);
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
     * Obraz z ramką w lokalnym układzie obrazu ({@code m}): prostokąt x0..x1 × y0..y1 w z = 0, przód w +Z.
     * Wspólne dla świata, podglądu stawiania i schematu w edytorze.
     *
     * @param viewerInFront widz patrzy na przód obrazu
     * @param bothSides     wymuś widoczność tyłu (podglądy) – przy jednej stronie przygaszony
     */
    public static void drawBody(MultiBufferSource buffers, Matrix4f m, MediaConfig c, float x0, float y0, float x1, float y1,
                                int alpha, int frameAlpha, boolean viewerInFront, boolean bothSides) {
        boolean extruded = c.scaleZ > 0f;
        float depth = extruded ? c.scaleZ : 0f;
        boolean showFront = extruded || viewerInFront;
        boolean showBack = extruded || (!viewerInFront && (c.doubleSided || bothSides));
        // Tył jednostronnego obrazu (tylko podglądy) – wyraźnie przygaszony; bryła wytłoczona jest pełna.
        float backMul = c.doubleSided || extruded ? 1f : BACK_PREVIEW_ALPHA;
        // Od tyłu domyślnie czytelny (odwrócone U); „Tył: lustrzany” i tył bryły jednostronnej – prawdziwe odbicie.
        boolean flipBack = c.doubleSided && !c.mirrorBack;
        if (alpha > 0) {
            // Ten sam typ co mapy w ramkach: pełna jasność, przezroczystość i zapis głębi,
            // więc chmury, cząsteczki i inne obiekty za obrazem są przez niego zasłaniane.
            SlideShow.State slide = SlideShow.at(c);
            if (c.isSlideshow()) MediaTextureManager.frame(slide.next(), c); // następny slajd wczytuje się z wyprzedzeniem
            float t = slide.progress();
            if (t <= 0f || extruded) { // bryły nie przenikają się – zmiana w połowie przejścia
                String id = t < 0.5f ? slide.current() : slide.next();
                ResourceLocation tex = textureFor(id, c);
                float[] r = SlideShow.fit(c, id, x0, y0, x1, y1);
                slide(buffers.getBuffer(RenderType.text(tex)), m, c, r, depth, alpha, showFront, showBack, backMul, flipBack);
                if (extruded) sides(buffers.getBuffer(RenderType.text(tex)), m, c, id, r[0], r[1], r[2], r[3], depth, alpha);
            } else {
                float[] from = SlideShow.fit(c, slide.current(), x0, y0, x1, y1);
                float[] to = SlideShow.fit(c, slide.next(), x0, y0, x1, y1);
                // Gdy nowy slajd w całości zakrywa poprzedni, poprzedni zostaje pod nim nieprzezroczysty – bez prześwitu tła.
                boolean covers = alpha == 255 && MediaTextureManager.shape(slide.next()) == ExtrudeShape.RECT
                        && to[0] <= from[0] + 1e-3f && to[1] <= from[1] + 1e-3f && to[2] >= from[2] - 1e-3f && to[3] >= from[3] - 1e-3f;
                int fromAlpha = covers ? alpha : Math.round(alpha * (1f - t));
                int toAlpha = Math.round(alpha * t);
                // Poprzedni slajd bez zapisu głębi, bo oba leżą w tej samej płaszczyźnie.
                if (fromAlpha > 0) {
                    slide(buffers.getBuffer(MediaRenderTypes.glow(textureFor(slide.current(), c))), m, c, from, depth, fromAlpha,
                            showFront, showBack, backMul, flipBack);
                }
                if (toAlpha > 0) {
                    slide(buffers.getBuffer(RenderType.text(textureFor(slide.next(), c))), m, c, to, depth, toAlpha,
                            showFront, showBack, backMul, flipBack);
                }
            }
        }
        if (frameAlpha > 0) {
            VertexConsumer fv = buffers.getBuffer(RenderType.text(FrameRenderer.WHITE));
            FrameRenderer.draw(fv, m, c, x0, y0, x1, y1, frameAlpha, showFront, showBack,
                    Math.max(1, Math.round(frameAlpha * backMul)), depth);
            if (FrameRenderer.hasGlow(c)) { // poświata na końcu i bez zapisu głębi
                VertexConsumer gv = buffers.getBuffer(MediaRenderTypes.glow(FrameRenderer.WHITE));
                FrameRenderer.drawGlow(gv, m, c, x0, y0, x1, y1, frameAlpha, showFront, showBack,
                        Math.max(1, Math.round(frameAlpha * backMul)), depth);
            }
        }
    }

    /** Przód i tył jednego slajdu w prostokącie {@code r} = {x0, y0, x1, y1}. */
    private static void slide(VertexConsumer vc, Matrix4f m, MediaConfig c, float[] r, float depth, int alpha,
                              boolean showFront, boolean showBack, float backMul, boolean flipBack) {
        if (showFront) face(vc, m, c, r[0], r[1], r[2], r[3], depth, alpha, true, false);
        if (showBack) face(vc, m, c, r[0], r[1], r[2], r[3], 0f, Math.max(1, Math.round(alpha * backMul)), false, flipBack);
    }

    /** Płaszczyzna obrazu (z zaokrąglonymi rogami – jako wachlarz z obrysu). */
    private static void face(VertexConsumer vc, Matrix4f m, MediaConfig c, float x0, float y0, float x1, float y1,
                             float z, int alpha, boolean front, boolean flipU) {
        float w = x1 - x0, h = y1 - y0;
        float r = FrameRenderer.radius(c, w, h);
        if (r <= 0f) {
            float uL = flipU ? 1f : 0f, uR = 1f - uL;
            if (front) {
                vertex(vc, m, x0, y0, z, uL, 1f, alpha);
                vertex(vc, m, x1, y0, z, uR, 1f, alpha);
                vertex(vc, m, x1, y1, z, uR, 0f, alpha);
                vertex(vc, m, x0, y1, z, uL, 0f, alpha);
            } else {
                vertex(vc, m, x0, y1, z, uL, 0f, alpha);
                vertex(vc, m, x1, y1, z, uR, 0f, alpha);
                vertex(vc, m, x1, y0, z, uR, 1f, alpha);
                vertex(vc, m, x0, y0, z, uL, 1f, alpha);
            }
            return;
        }
        FrameRenderer.Path p = FrameRenderer.outline(x0, y0, x1, y1, r, 0f);
        float cx = (x0 + x1) * 0.5f, cy = (y0 + y1) * 0.5f;
        float cu = 0.5f, cv = 0.5f;
        for (int i = 0; i + 1 < p.n; i++) {
            int a = front ? i : i + 1, b = front ? i + 1 : i;
            float ua = (p.x[a] - x0) / w, va = 1f - (p.y[a] - y0) / h;
            float ub = (p.x[b] - x0) / w, vb = 1f - (p.y[b] - y0) / h;
            if (flipU) {
                ua = 1f - ua;
                ub = 1f - ub;
            }
            vertex(vc, m, cx, cy, z, cu, cv, alpha);
            vertex(vc, m, p.x[a], p.y[a], z, ua, va, alpha);
            vertex(vc, m, p.x[b], p.y[b], z, ub, vb, alpha);
            vertex(vc, m, p.x[b], p.y[b], z, ub, vb, alpha);
        }
    }

    /**
     * Boki wytłoczenia: wzdłuż obrysu nieprzezroczystych pikseli w kolorach brzegu obrazu (przy zaokrąglonych
     * rogach obraz bez przezroczystości ma boki po łuku). Obie strony ścianki – kierunek na zewnątrz zależy od tego,
     * po której stronie krawędzi leży kształt; niewidoczne ścianki zasłania bufor głębi.
     */
    private static void sides(VertexConsumer vc, Matrix4f m, MediaConfig c, String mediaId, float x0, float y0, float x1, float y1, float d, int alpha) {
        float w = x1 - x0, h = y1 - y0;
        float r = FrameRenderer.radius(c, w, h);
        ExtrudeShape shape = !mediaId.isEmpty() ? MediaTextureManager.shape(mediaId) : ExtrudeShape.RECT;
        if (r > 0f && shape == ExtrudeShape.RECT) {
            FrameRenderer.Path p = FrameRenderer.outline(x0, y0, x1, y1, r, 0f);
            float in = 0.002f * Math.min(Math.abs(w), Math.abs(h));
            for (int i = 0; i + 1 < p.n; i++) {
                int j = i + 1;
                float au = (p.x[i] - p.nx[i] * in - x0) / w, av = 1f - (p.y[i] - p.ny[i] * in - y0) / h;
                float bu = (p.x[j] - p.nx[j] * in - x0) / w, bv = 1f - (p.y[j] - p.ny[j] * in - y0) / h;
                sideQuad(vc, m, p.x[i], p.y[i], p.x[j], p.y[j], au, av, bu, bv, d, alpha);
            }
            return;
        }
        float[] e = shape.edges();
        for (int i = 0, n = shape.count(); i < n; i++) {
            int o = i * 8;
            float ax = x0 + e[o] * w, ay = y1 - e[o + 1] * h;
            float bx = x0 + e[o + 2] * w, by = y1 - e[o + 3] * h;
            if (r > 0f && (!FrameRenderer.inside(ax, ay, x0, y0, x1, y1, r) || !FrameRenderer.inside(bx, by, x0, y0, x1, y1, r))) {
                continue; // krawędź w odciętym rogu
            }
            sideQuad(vc, m, ax, ay, bx, by, e[o + 4], e[o + 5], e[o + 6], e[o + 7], d, alpha);
        }
    }

    private static void sideQuad(VertexConsumer vc, Matrix4f m, float ax, float ay, float bx, float by,
                                 float au, float av, float bu, float bv, float d, int alpha) {
        vertex(vc, m, ax, ay, 0f, au, av, alpha);
        vertex(vc, m, bx, by, 0f, bu, bv, alpha);
        vertex(vc, m, bx, by, d, bu, bv, alpha);
        vertex(vc, m, ax, ay, d, au, av, alpha);
        vertex(vc, m, ax, ay, d, au, av, alpha);
        vertex(vc, m, bx, by, d, bu, bv, alpha);
        vertex(vc, m, bx, by, 0f, bu, bv, alpha);
        vertex(vc, m, ax, ay, 0f, au, av, alpha);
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
