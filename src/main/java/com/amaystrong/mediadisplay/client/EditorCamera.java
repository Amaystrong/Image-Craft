package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.client.gui.EditorMath;
import com.amaystrong.mediadisplay.client.gui.EditorPreview;
import com.amaystrong.mediadisplay.client.gui.MediaEditorScreen;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Widok „Świat” w edytorze: na czas edycji kamera gry odczepia się od postaci i krąży wokół obrazu,
 * a pole podglądu w edytorze jest okienkiem na prawdziwy świat. Obraz ustawia się tak, żeby obraz był
 * na środku tego okienka. Postać stoi w miejscu, a serwer niczego nie widzi – zmienia się tylko lokalny widok.
 * <p>
 * Działa przez podstawienie na czas jednej klatki niewidzialnej „kamery” (encji spoza świata) jako
 * {@code Minecraft.cameraEntity}; po klatce wraca postać, więc ticki gry, celowanie i ruch się nie zmieniają.
 * <p>
 * Obraz trafia na środek okienka przez przesunięcie kamery równolegle do ekranu (bez jej obracania), więc działa
 * to tak samo dla obrazów na ścianie, na podłodze i na suficie. Gdy między kamerą a obrazem są bloki (np. podłoga
 * pod obrazem na suficie przy oddalaniu), bliska płaszczyzna obcinania przesuwa się tuż za nie – widać obraz
 * „przez” podłogę zamiast czarnego ekranu.
 * <p>
 * Poza okienkiem podglądu widać nieruchomy widok postaci: w pierwszej klatce edytora (jeszcze z kamery postaci,
 * bez HUD-u i ręki) robimy jego zdjęcie i rysujemy je jako tło dookoła okna edytora.
 */
public final class EditorCamera {
    private static final float ROTATE_SPEED = 0.5f;
    private static final float MIN_ZOOM = 0.2f, MAX_ZOOM = 8f;
    /** Część okienka podglądu, którą zajmuje obraz przy dopasowaniu. */
    private static final double FILL = 0.8;
    /** Czas (s), w którym kamera nadrabia większość ruchu obrazu – krótki, żeby nadążała przy szybkim przeciąganiu. */
    private static final double FOLLOW_TIME = 0.05;
    /** Największe dopuszczalne opóźnienie kamery jako ułamek połowy okienka – obraz nie wyjdzie poza podgląd. */
    private static final double MAX_LAG = 0.08;
    /** Gdy obraz rośnie, kamera od razu odsuwa się co najmniej na tyle, żeby obraz zajmował najwyżej ~89% okienka. */
    private static final double MIN_FIT_RATIO = 0.9;
    /** Zoom po otwarciu i po resecie (MMB): poniżej 1 – kamera trochę dalej, widać więcej otoczenia. */
    private static final float RESET_ZOOM = 0.75f;

    @Nullable
    private static CameraEntity camera;
    @Nullable
    private static Object owner;
    private static boolean active;
    @Nullable
    private static CameraType savedType;

    private static float yaw, pitch;
    private static float zoom = RESET_ZOOM;
    private static final Vector3f target = new Vector3f();
    private static double fitDistance = -1;
    private static boolean needsReset;
    private static long lastFrameMs;

    /** Zdjęcie widoku postaci – nieruchome tło dookoła okna edytora. */
    @Nullable
    private static TextureTarget backdrop;
    @Nullable
    private static Object backdropOwner;
    private static boolean backdropReady;
    private static boolean capturing;
    private static boolean savedHideGui;

    /** Środek okienka podglądu w ekranie (NDC −1..1) – tam przesuwany jest środek perspektywy. */
    private static float lensX, lensY;
    /** Odległość bliskiej płaszczyzny obcinania w tej klatce (0 – zwykła). */
    private static float nearClip;
    /** Czy wyłączyliśmy pomijanie zasłoniętych sekcji świata (kamera bywa w środku bloków). */
    private static boolean cullOverride;
    private static boolean savedSmartCull = true;

    private EditorCamera() {}

    /** Czy w tej klatce obraz gry pochodzi z kamery edytora (wtedy bez ręki, celownika, obrysu bloku i własnej postaci). */
    public static boolean active() {
        return active;
    }

    public static void rotate(double dx, double dy) {
        yaw = Mth.wrapDegrees(yaw + (float) dx * ROTATE_SPEED);
        pitch = Mth.clamp(pitch + (float) dy * ROTATE_SPEED, -89f, 89f);
    }

    public static void zoom(double delta) {
        zoom = Mth.clamp(zoom * (float) Math.pow(1.15, delta), MIN_ZOOM, MAX_ZOOM);
    }

    /** Powrót do widoku na wprost obrazu i dopasowania. */
    public static void resetView() {
        needsReset = true;
    }

    /**
     * Przesunięcie w świecie (bloki) odpowiadające przesunięciu kursora o (dx, dy) pikseli GUI
     * w płaszczyźnie obrazu – w prawo i w górę ekranu kamery edytora.
     */
    public static Vector3f screenDelta(double dx, double dy) {
        Minecraft mc = Minecraft.getInstance();
        double screenH = mc.screen != null ? mc.screen.height : mc.getWindow().getGuiScaledHeight();
        if (fitDistance <= 0 || screenH <= 0) return new Vector3f();
        double t = Math.tan(Math.toRadians(fov()) / 2.0);
        float k = (float) (2.0 * t * (fitDistance / zoom) / screenH);
        Quaternionf rot = new Quaternionf().rotationYXZ(-yaw * Mth.DEG_TO_RAD, pitch * Mth.DEG_TO_RAD, 0f);
        Vector3f up = rot.transform(new Vector3f(0f, 1f, 0f));
        Vector3f left = rot.transform(new Vector3f(1f, 0f, 0f));
        return left.mul((float) -dx * k).add(up.mul((float) -dy * k));
    }

    /** Pionowy kąt widzenia kamery edytora – stały, bez efektów biegu czy wody. */
    public static double fov() {
        return Minecraft.getInstance().options.fov().get();
    }

    /** Początek klatki: podstawia kamerę edytora, gdy edytor jest otwarty w widoku „Świat”. */
    public static void beginFrame() {
        Minecraft mc = Minecraft.getInstance();
        MediaEditorScreen editor = MediaEditorScreen.current();
        LocalPlayer player = mc.player;
        if (editor == null || mc.screen != editor || mc.level == null || player == null
                || mc.cameraEntity != player || !editor.preview().worldView()) {
            if (cullOverride) { // koniec podglądu: zwykłe pomijanie zasłoniętych sekcji wraca
                cullOverride = false;
                mc.levelRenderer.needsUpdate();
            }
            return; // ten sam edytor po powrocie (np. z biblioteki) zachowuje ustawienie kamery
        }
        EditorPreview preview = editor.preview();
        if (backdropOwner != preview) {
            // Pierwsza klatka: jeszcze z kamery postaci, bez HUD-u, ręki i obrysu bloku – zdjęcie na tło.
            backdropOwner = preview;
            backdropReady = false;
            capturing = true;
            savedHideGui = mc.options.hideGui;
            mc.options.hideGui = true;
            return;
        }
        MediaConfig c = editor.working();
        BlockPos pos = editor.pos();

        // Obraz w świecie: środek i promień (bez efektów ruchu – kamera nie skacze razem z obrazem).
        Vector3f base = new Vector3f(pos.getX() + 0.5f, pos.getY() + (c.attach == MediaConfig.ATTACH_CEILING ? 1f : 0f), pos.getZ() + 0.5f);
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        float[][] uv = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        Vector3f[] corners = new Vector3f[4];
        for (int i = 0; i < 4; i++) {
            Vector3f w = EditorMath.imagePoint(c, uv[i][0], uv[i][1]).rotateY(c.baseYaw * Mth.DEG_TO_RAD).add(base);
            corners[i] = w;
            min.min(w);
            max.max(w);
        }
        Vector3f center = new Vector3f(min).add(max).mul(0.5f);
        double radius = Math.max(0.5, new Vector3f(max).sub(min).length() * 0.5);

        // Okienko podglądu na ekranie.
        double screenW = mc.getWindow().getGuiScaledWidth();
        double screenH = mc.getWindow().getGuiScaledHeight();
        if (screenW <= 0 || screenH <= 0 || preview.width() <= 0 || preview.height() <= 0) return;
        double t = Math.tan(Math.toRadians(fov()) / 2.0);
        double aspect = screenW / screenH;
        double fracH = preview.height() / screenH;
        double fracW = preview.width() / screenW;
        double fit = Math.max(0.6, Math.max(radius / (t * fracH * FILL), radius / (t * aspect * fracW * FILL)));

        long now = Util.getMillis();
        if (owner != preview || needsReset) {
            boolean first = owner != preview;
            owner = preview;
            needsReset = false;
            zoom = RESET_ZOOM;
            faceImage(c, center, player);
            if (first) {
                target.set(center);
                fitDistance = fit;
            }
        } else {
            // Kamera płynnie podąża za obrazem (przesuwanie, skalowanie, obroty) – obraz zostaje na środku okienka.
            double dt = Mth.clamp((now - lastFrameMs) / 1000.0, 0.0, 0.25);
            float k = (float) (1.0 - Math.exp(-dt / FOLLOW_TIME));
            target.lerp(center, k);
            fitDistance += (fit - fitDistance) * k;
            // Rosnący obraz: kamera odsuwa się od razu, a nie dopiero po chwili.
            fitDistance = Math.max(fitDistance, fit * MIN_FIT_RATIO);
            // Przy bardzo szybkim przesuwaniu kamera zostaje w tyle najwyżej o mały kawałek okienka.
            double maxLag = MAX_LAG * (fitDistance / zoom) * t * Math.min(fracH, aspect * fracW);
            Vector3f lag = new Vector3f(target).sub(center);
            if (lag.length() > maxLag) target.set(center).add(lag.normalize((float) maxLag));
        }
        lastFrameMs = now;

        // Kierunek patrzenia kamery jak w grze (Camera.setRotation).
        Quaternionf rot = new Quaternionf().rotationYXZ(-yaw * Mth.DEG_TO_RAD, pitch * Mth.DEG_TO_RAD, 0f);
        Vector3f fwd = rot.transform(new Vector3f(0f, 0f, 1f));
        double distance = fitDistance / zoom;

        // Kamera stoi dokładnie na wprost obrazu, a środek perspektywy jest przesunięty na środek okienka podglądu
        // (przesunięcie obiektywu w macierzy rzutowania, applyProjection). Dzięki temu blok i obraz widać z tego
        // samego kąta – wcześniej kamera była przesunięta w bok, więc bliższe obiekty wyglądały jak oglądane z ukosa.
        double cx = preview.left() + preview.width() / 2.0, cy = preview.top() + preview.height() / 2.0;
        lensX = (float) ((cx - screenW / 2.0) / (screenW / 2.0));
        lensY = (float) ((screenH / 2.0 - cy) / (screenH / 2.0));
        // Kamera swobodnie przechodzi przez bloki – oddalanie działa także, gdy za nią jest ściana.
        Vec3 eyePos = new Vec3(target.x - fwd.x * distance, target.y - fwd.y * distance, target.z - fwd.z * distance);
        float viewYaw = yaw;
        float viewPitch = pitch;

        nearClip = cutawayDistance(mc, player, eyePos, fwd, center, corners);
        if (!cullOverride) { // kamera bywa w środku bloków – bez pomijania „zasłoniętych” sekcji świata
            cullOverride = true;
            savedSmartCull = mc.smartCull;
            mc.levelRenderer.needsUpdate();
        }
        mc.smartCull = false;

        if (camera == null || camera.level() != mc.level) camera = new CameraEntity(mc.level);
        CameraEntity cam = camera;
        double y = eyePos.y - cam.getEyeHeight();
        cam.setPos(eyePos.x, y, eyePos.z);
        cam.xo = cam.xOld = eyePos.x;
        cam.yo = cam.yOld = y;
        cam.zo = cam.zOld = eyePos.z;
        cam.setYRot(viewYaw);
        cam.setXRot(viewPitch);
        cam.yRotO = viewYaw;
        cam.xRotO = viewPitch;

        savedType = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.cameraEntity = cam;
        active = true;
    }

    /**
     * Gdy między obrazem a kamerą są bloki (np. podłoga pod obrazem na suficie albo ściana za kamerą),
     * bliska płaszczyzna obcinania przesuwa się tuż za ostatnią przeszkodę – wszystko bliżej kamery znika.
     * Promienie biegną od środka i od narożników obrazu do kamery.
     *
     * @return odległość bliskiej płaszczyzny albo 0, gdy nic nie zasłania obrazu
     */
    private static float cutawayDistance(Minecraft mc, LocalPlayer player, Vec3 eye, Vector3f fwd, Vector3f center, Vector3f[] corners) {
        if (mc.level == null) return 0f;
        double minDepth = Double.MAX_VALUE;
        for (Vector3f p : corners) minDepth = Math.min(minDepth, depth(p.x, p.y, p.z, eye, fwd));
        minDepth = Math.min(minDepth, depth(center.x, center.y, center.z, eye, fwd));
        double hitDepth = -1;
        for (int i = -1; i < corners.length; i++) {
            // Narożniki lekko ściągnięte do środka – krawędź obrazu przy ścianie nie zaczyna promienia w bloku.
            Vector3f p = i < 0 ? new Vector3f(center) : new Vector3f(corners[i]).lerp(center, 0.15f);
            BlockHitResult hit = mc.level.clip(new ClipContext(new Vec3(p.x, p.y, p.z), eye,
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || hit.isInside()) continue;
            Vec3 h = hit.getLocation();
            hitDepth = Math.max(hitDepth, depth(h.x, h.y, h.z, eye, fwd));
        }
        if (hitDepth < 0) return 0f;
        double near = Math.min(hitDepth + 0.3, minDepth - 0.05);
        return near > 0.1 ? (float) near : 0f;
    }

    private static double depth(double x, double y, double z, Vec3 eye, Vector3f fwd) {
        return (x - eye.x) * fwd.x + (y - eye.y) * fwd.y + (z - eye.z) * fwd.z;
    }

    /**
     * Wywoływane po narysowaniu nieba: przesuwa środek perspektywy na środek okienka podglądu i bliską płaszczyznę
     * obcinania (gdy obraz jest zasłonięty) w macierzy rzutowania świata (bloki, byty, chmury, osie).
     * Niebo zostaje bez zmian – jest jednolite w poziomie, a przesunięcie w pionie jest niewielkie.
     */
    public static void applyProjection(Matrix4f projection) {
        if (!active) return;
        if (lensX != 0f || lensY != 0f) {
            projection.set(new Matrix4f().translation(lensX, lensY, 0f).mul(projection));
        }
        applyNearClip(projection);
        RenderSystem.setProjectionMatrix(new Matrix4f(projection), VertexSorting.DISTANCE_TO_ORIGIN);
    }

    private static void applyNearClip(Matrix4f projection) {
        if (nearClip <= 0f) return;
        float m22 = projection.m22(), m32 = projection.m32();
        if (Math.abs(m22 - 1f) < 1e-6f || Math.abs(m22 + 1f) < 1e-6f) return;
        float near = m32 / (m22 - 1f), far = m32 / (m22 + 1f);
        if (!(far > near) || far <= 0f) return;
        float n = Math.min(nearClip, far * 0.5f);
        if (!(n > near)) return;
        projection.m22((far + n) / (n - far));
        projection.m32(2f * far * n / (n - far));
    }

    /**
     * Widok na wprost obrazu: kamera przed przodem obrazu (przy obrazie dwustronnym – po stronie postaci),
     * góra obrazu u góry ekranu także dla obrazów leżących płasko.
     */
    private static void faceImage(MediaConfig c, Vector3f center, LocalPlayer player) {
        float yawRad = c.baseYaw * Mth.DEG_TO_RAD;
        Vector3f normal = EditorMath.rotation(c).transform(new Vector3f(0, 0, 1)).rotateY(yawRad);
        Vector3f up = EditorMath.rotation(c).transform(new Vector3f(0, 1, 0)).rotateY(yawRad);
        Vec3 eye = player.getEyePosition();
        if (c.doubleSided && normal.dot((float) (eye.x - center.x), (float) (eye.y - center.y), (float) (eye.z - center.z)) < 0f) {
            normal.negate();
        }
        Vector3f look = new Vector3f(normal).negate(); // kamera przed obrazem patrzy w jego stronę
        pitch = Mth.clamp((float) Math.toDegrees(Math.asin(Mth.clamp(-look.y, -1f, 1f))), -89f, 89f);
        if (Math.abs(look.y) > 0.99f) { // obraz płasko – kierunek „do przodu” na ekranie to góra obrazu
            float dir = look.y < 0 ? 1f : -1f;
            yaw = (float) Math.toDegrees(Math.atan2(-up.x * dir, up.z * dir));
        } else {
            yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        }
    }

    /** Klatka robienia zdjęcia tła (jeszcze bez kamery edytora). */
    public static boolean capturing() {
        return capturing;
    }

    /**
     * Wywoływane na początku rysowania edytora: w klatce zdjęcia kopiuje widok postaci (świat bez HUD-u,
     * jeszcze bez okna edytora) do tekstury tła.
     */
    public static void captureBackdrop() {
        if (!capturing || backdropReady) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (backdrop == null) {
            backdrop = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        } else if (backdrop.width != main.width || backdrop.height != main.height) {
            backdrop.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, backdrop.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, backdrop.width, backdrop.height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        main.bindWrite(true);
        backdropReady = true;
    }

    /**
     * Nieruchome tło (widok postaci) dookoła okienka podglądu – świat za oknem edytora nie jeździ razem z kamerą.
     *
     * @return false, gdy tła nie ma (wtedy widać świat z kamery edytora)
     */
    public static boolean drawBackdrop(GuiGraphics g, int screenW, int screenH, int hx0, int hy0, int hx1, int hy1) {
        if (!active || !backdropReady || backdrop == null || screenW <= 0 || screenH <= 0) return false;
        g.flush();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, backdrop.getColorTextureId());
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        backdropQuad(b, m, 0, 0, screenW, hy0, screenW, screenH);
        backdropQuad(b, m, 0, hy1, screenW, screenH, screenW, screenH);
        backdropQuad(b, m, 0, hy0, hx0, hy1, screenW, screenH);
        backdropQuad(b, m, hx1, hy0, screenW, hy1, screenW, screenH);
        BufferUploader.drawWithShader(b.end());
        return true;
    }

    /** Fragment ekranu z tekstury tła (tekstura bufora ramki ma oś V odwróconą). */
    private static void backdropQuad(BufferBuilder b, Matrix4f m, float x0, float y0, float x1, float y1, float sw, float sh) {
        if (x1 <= x0 || y1 <= y0) {
            x1 = x0; // pusty prostokąt – zdegenerowany czworokąt niczego nie rysuje
            y1 = y0;
        }
        float u0 = x0 / sw, u1 = x1 / sw;
        float v0 = 1f - y0 / sh, v1 = 1f - y1 / sh;
        b.vertex(m, x0, y0, 0f).uv(u0, v0).endVertex();
        b.vertex(m, x0, y1, 0f).uv(u0, v1).endVertex();
        b.vertex(m, x1, y1, 0f).uv(u1, v1).endVertex();
        b.vertex(m, x1, y0, 0f).uv(u1, v0).endVertex();
    }

    /** Koniec klatki: postać wraca jako kamera (ticki, celowanie i ruch działają jak zwykle). */
    public static void endFrame() {
        Minecraft mc = Minecraft.getInstance();
        if (capturing) {
            capturing = false;
            mc.options.hideGui = savedHideGui;
            if (!backdropReady) backdropOwner = null; // edytor nie zdążył się narysować – zdjęcie w następnej klatce
        }
        if (!active) return;
        active = false;
        nearClip = 0f;
        mc.smartCull = savedSmartCull;
        if (mc.cameraEntity == camera) mc.cameraEntity = mc.player;
        if (savedType != null) mc.options.setCameraType(savedType);
        savedType = null;
    }

    /** Wyjście ze świata – kamera należała do starego poziomu. */
    public static void clear() {
        endFrame();
        cullOverride = false;
        camera = null;
        owner = null;
        backdropOwner = null;
        backdropReady = false;
        if (backdrop != null) {
            backdrop.destroyBuffers();
            backdrop = null;
        }
    }

    /** Niewidzialna kamera spoza świata – nigdy nie trafia do poziomu ani do sieci. */
    private static final class CameraEntity extends Entity {
        CameraEntity(Level level) {
            super(EntityType.MARKER, level);
            noPhysics = true;
        }

        /** Wysokość oczu jak u postaci – kamera gry nie „opada” po zamknięciu edytora. */
        @Override
        protected float getEyeHeight(Pose pose, EntityDimensions dimensions) {
            LocalPlayer player = Minecraft.getInstance().player;
            return player != null ? player.getEyeHeight() : 1.62f;
        }

        @Override
        protected void defineSynchedData() {
        }

        @Override
        protected void readAdditionalSaveData(CompoundTag tag) {
        }

        @Override
        protected void addAdditionalSaveData(CompoundTag tag) {
        }

        @Override
        public Packet<ClientGamePacketListener> getAddEntityPacket() {
            return new ClientboundAddEntityPacket(this);
        }
    }
}
