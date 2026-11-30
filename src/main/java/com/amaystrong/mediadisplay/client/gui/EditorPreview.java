package com.amaystrong.mediadisplay.client.gui;

import com.amaystrong.mediadisplay.client.EditorCamera;
import com.amaystrong.mediadisplay.client.MediaMountRenderer;
import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.Locale;

/**
 * Podgląd w lewej części edytora, w dwóch widokach:
 * <ul>
 *   <li><b>Świat</b> (domyślny) – okienko na prawdziwy świat: kamera gry krąży wokół obrazu ({@link EditorCamera}),
 *       więc widać dokładnie, gdzie i jak stoi obraz;</li>
 *   <li><b>Schemat</b> – obraz z pełną transformacją, blok mocujący, siatka, podłoże i osie na ciemnym tle.</li>
 * </ul>
 * Kamerę obraca się przeciągnięciem LPM i przybliża kółkiem – bez zmiany samego obrazu; MMB resetuje widok.
 * Z SHIFT: przeciągnięcie LPM przesuwa obraz w płaszczyźnie ekranu, kółko skaluje obraz.
 */
public class EditorPreview {
    private static final float DEFAULT_YAW = -30f;
    private static final float DEFAULT_PITCH = 20f;
    /** Głębokość środka sceny w przestrzeni GUI (bezpiecznie wewnątrz zakresu rzutu GUI). */
    private static final float Z_CENTER = 1000f;
    private static final Locale PL = Locale.forLanguageTag("pl-PL");

    /** Wybrany widok – pamiętany do końca sesji gry. */
    private static boolean worldView = true;

    private float yaw = DEFAULT_YAW;
    private float pitch = DEFAULT_PITCH;
    /** Domyślne nachylenie kamery – dla obrazu leżącego płasko patrzymy z góry (z dołu pod sufitem). */
    private float defaultPitch = DEFAULT_PITCH;
    private boolean cameraInit;
    private float zoom = 1f;
    private boolean showGrid = true;
    private boolean rotating;
    private boolean moving;
    /** Pikseli GUI na blok w widoku „Schemat” (ostatnia klatka). */
    private float lastPixelsPerBlock = 32f;
    private float lastBaseYaw;
    private int mouseX = Integer.MIN_VALUE, mouseY = Integer.MIN_VALUE;
    @Nullable
    private Edits edits;

    /** Zmiany obrazu myszką w podglądzie (SHIFT) – wykonuje edytor (historia, limity, wysyłka). */
    public interface Edits {
        void beginMove();

        /** Przesunięcie w układzie bazowym obrazu (bloki). */
        void move(Vector3f delta);

        void endMove();

        void scaleBy(double factor);
    }

    public void setEdits(Edits edits) {
        this.edits = edits;
    }

    /** Pozycja kursora (podpowiedzi sterowania nad podglądem). */
    public void hover(int mx, int my) {
        mouseX = mx;
        mouseY = my;
    }

    /** Trwa przesuwanie obrazu myszką. */
    public boolean moving() {
        return moving;
    }

    private float fit = -1f;
    private final Vector3f center = new Vector3f();

    private int x, y, w, h;

    public void setBounds(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    public boolean isInside(double mx, double my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public boolean worldView() {
        return worldView;
    }

    public int left() {
        return x;
    }

    public int top() {
        return y;
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    /** Przełącznik widoku w nagłówku: {x „Świat”, szerokość, x „Schemat”, szerokość}. */
    private int[] modeRects(Font font) {
        int sw = font.width(Component.translatable("gui.mediadisplay.view_schema"));
        int ww = font.width(Component.translatable("gui.mediadisplay.view_world"));
        int sx = x + w - 5 - sw;
        int wx = sx - 8 - ww;
        return new int[]{wx, ww, sx, sw};
    }

    /** 1 – „Świat”, 2 – „Schemat”, 0 – poza przełącznikiem. */
    private int overModeToggle(double mx, double my) {
        if (my < y + 1 || my >= y + 15) return 0;
        int[] r = modeRects(Minecraft.getInstance().font);
        if (mx >= r[0] - 3 && mx < r[0] + r[1] + 3) return 1;
        if (mx >= r[2] - 3 && mx < r[2] + r[3] + 3) return 2;
        return 0;
    }

    private void drawHeader(GuiGraphics g, Font font) {
        int[] r = modeRects(font);
        Component title = Component.translatable("gui.mediadisplay.preview");
        if (x + 5 + font.width(title) + 6 <= r[0]) g.drawString(font, title, x + 5, y + 5, 0xFF8E98A6, false);
        drawMode(g, font, r[0], r[1], "gui.mediadisplay.view_world", worldView);
        drawMode(g, font, r[2], r[3], "gui.mediadisplay.view_schema", !worldView);
    }

    private void drawMode(GuiGraphics g, Font font, int tx, int tw, String key, boolean on) {
        g.drawString(font, Component.translatable(key), tx, y + 5, on ? 0xFFE6EAF0 : 0xFF6B7586, false);
        if (on) g.fill(tx, y + 14, tx + tw, y + 15, 0xFF4CAF50);
    }

    private boolean overGridToggle(double mx, double my) {
        Font font = Minecraft.getInstance().font;
        int tw = font.width(Component.translatable("gui.mediadisplay.grid"));
        return mx >= x + w - tw - 6 && mx < x + w && my >= y + h - 12 && my < y + h;
    }

    public boolean mouseClicked(double mx, double my, int button) {
        if (!isInside(mx, my)) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int mode = overModeToggle(mx, my);
            if (mode != 0) {
                worldView = mode == 1;
            } else if (!worldView && overGridToggle(mx, my)) {
                showGrid = !showGrid;
            } else if (Screen.hasShiftDown() && edits != null) {
                moving = true;
                edits.beginMove();
            } else {
                rotating = true;
            }
        } else if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            if (worldView) {
                EditorCamera.resetView();
            } else {
                yaw = DEFAULT_YAW;
                pitch = defaultPitch;
                zoom = 1f;
            }
        }
        return true;
    }

    public boolean mouseDragged(double dx, double dy) {
        if (moving && edits != null) {
            edits.move(screenToBase(dx, dy));
            return true;
        }
        if (!rotating) return false;
        if (worldView) {
            EditorCamera.rotate(dx, dy);
            return true;
        }
        yaw = Mth.wrapDegrees(yaw + (float) dx * 0.8f);
        pitch = Mth.clamp(pitch + (float) dy * 0.8f, -89f, 89f);
        return true;
    }

    public boolean mouseReleased() {
        if (moving) {
            moving = false;
            if (edits != null) edits.endMove();
            return true;
        }
        boolean was = rotating;
        rotating = false;
        return was;
    }

    /** Przesunięcie kursora (piksele GUI) → przesunięcie w płaszczyźnie ekranu, w układzie bazowym obrazu. */
    private Vector3f screenToBase(double dx, double dy) {
        if (worldView) {
            return EditorCamera.screenDelta(dx, dy).rotateY(-lastBaseYaw * Mth.DEG_TO_RAD);
        }
        float s = Math.max(1e-3f, lastPixelsPerBlock);
        return new Vector3f((float) dx / s, (float) -dy / s, 0f)
                .rotateX(-pitch * Mth.DEG_TO_RAD)
                .rotateY(-yaw * Mth.DEG_TO_RAD);
    }

    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!isInside(mx, my)) return false;
        if (Screen.hasShiftDown() && edits != null) {
            edits.scaleBy(Math.pow(1.05, delta));
            return true;
        }
        if (worldView) {
            EditorCamera.zoom(delta);
            return true;
        }
        zoom = Mth.clamp(zoom * (float) Math.pow(1.15, delta), 0.25f, 6f);
        return true;
    }

    // ------------------------------------------------------------------ rysowanie

    /**
     * @param freeze nie dopasowuj kadru (w trakcie przeciągania widać, że obraz rośnie, a nie siatka maleje)
     */
    public void render(GuiGraphics g, Font font, MediaConfig c, @Nullable EditorMath.AxisKind active, boolean freeze) {
        if (!cameraInit) {
            cameraInit = true;
            defaultPitch = !c.flat() ? DEFAULT_PITCH : c.attach == MediaConfig.ATTACH_CEILING ? -55f : 55f;
            pitch = defaultPitch;
        }
        lastBaseYaw = c.baseYaw;
        if (worldView) {
            renderWorldFrame(g, font, c);
            drawHints(g, font);
            return;
        }
        g.fill(x, y, x + w, y + h, 0xFF101318);
        g.fill(x, y, x + w, y + 1, 0xFF2E3440);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF2E3440);
        g.fill(x, y, x + 1, y + h, 0xFF2E3440);
        g.fill(x + w - 1, y, x + w, y + h, 0xFF2E3440);

        // Kadr: obraz + blok mocujący (gdy obraz jest daleko – sam obraz).
        Vector3f[] corners = {
                EditorMath.imagePoint(c, 0, 0), EditorMath.imagePoint(c, 1, 0),
                EditorMath.imagePoint(c, 1, 1), EditorMath.imagePoint(c, 0, 1)};
        Vector3f imgCenter = EditorMath.imagePoint(c, 0.5f, 0.5f);
        float halfDiag = (float) Math.sqrt(c.scaleX * c.scaleX + c.scaleY * c.scaleY) * 0.5f;
        float blockY0 = c.attach == MediaConfig.ATTACH_CEILING ? -1f : 0f;
        boolean includeBlock = imgCenter.length() < halfDiag * 3f + 6f;
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        for (Vector3f p : corners) {
            min.min(p);
            max.max(p);
        }
        if (includeBlock) {
            min.min(new Vector3f(-0.5f, blockY0, -0.5f));
            max.max(new Vector3f(0.5f, blockY0 + 1f, 0.5f));
        }
        Vector3f targetCenter = new Vector3f(min).add(max).mul(0.5f);
        float radius = Math.max(0.75f, new Vector3f(max).sub(min).length() * 0.5f);
        float targetFit = Math.min(w, h) * 0.45f / radius;
        if (fit < 0f) {
            fit = targetFit;
            center.set(targetCenter);
        } else if (!freeze) {
            fit += (targetFit - fit) * 0.15f;
            center.lerp(targetCenter, 0.15f);
        }

        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);

        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x + w / 2f, y + h / 2f, Z_CENTER);
        float s = fit * zoom;
        lastPixelsPerBlock = s;
        ps.scale(s, -s, s); // oś Y świata w górę ekranu, Z do widza
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        ps.translate(-center.x, -center.y, -center.z);
        Matrix4f m = new Matrix4f(ps.last().pose());
        ps.popPose();

        MultiBufferSource.BufferSource buffers = g.bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.debugQuads());

        // Siatka podłoża (granice bloków) i podłoże, na którym postawiono obraz.
        if (showGrid) {
            int n = Mth.clamp((int) Math.ceil(Math.max(Math.abs(center.x), Math.abs(center.z)) + radius) + 1, 2, 16);
            for (int i = -n; i <= n - 1; i++) {
                float k = i + 0.5f;
                line(lines, m, new Vector3f(k, 0, -n + 0.5f), new Vector3f(k, 0, n - 0.5f), 0x33FFFFFF, 1f, 0f);
                line(lines, m, new Vector3f(-n + 0.5f, 0, k), new Vector3f(n - 0.5f, 0, k), 0x33FFFFFF, 1f, 0f);
            }
        }
        if (showGrid) { // blok, do którego przymocowano obraz (podłoga, ściana, sufit) – chowany razem z siatką
            switch (c.attach) {
                case MediaConfig.ATTACH_FLOOR -> box(lines, m, -0.5f, -1f, -0.5f, 0.5f, 0f, 0.5f, 0x80A0A0A0);
                case MediaConfig.ATTACH_CEILING -> box(lines, m, -0.5f, 0f, -0.5f, 0.5f, 1f, 0.5f, 0x80A0A0A0);
                case MediaConfig.ATTACH_WALL -> box(lines, m, -0.5f, 0f, -1.5f, 0.5f, 1f, -0.5f, 0x80A0A0A0);
                default -> {
                }
            }
        }
        // Blok mocujący.
        box(lines, m, -0.5f, blockY0, -0.5f, 0.5f, blockY0 + 1f, 0.5f, 0x5559CCFF);

        // Osie przez punkt zakotwiczenia – rysowane na końcu, na wierzchu (AxisOverlay).
        Vector3f anchor = EditorMath.anchorPoint(c);
        Vector3f[] axisTips = AxisOverlay.tips(c, anchor, active);

        // Wytłoczenie (Scale Z): przód obrazu odsunięty wzdłuż normalnej; w schemacie bryła jako prostopadłościan.
        boolean extruded = c.scaleZ > 0f;
        Vector3f[] face = corners;
        if (extruded) {
            Vector3f ext = EditorMath.rotation(c).transform(new Vector3f(0, 0, c.scaleZ));
            face = new Vector3f[4];
            for (int i = 0; i < 4; i++) face[i] = new Vector3f(corners[i]).add(ext);
            for (int i = 0; i < 4; i++) {
                line(lines, m, corners[i], corners[(i + 1) % 4], 0x40FFFFFF, 1f, 0.6f);
                line(lines, m, corners[i], face[i], 0x40FFFFFF, 1f, 0.6f);
            }
        }
        // Obrys obrazu (widoczny także przy kryciu 0% i od tyłu przy jednej stronie).
        for (int i = 0; i < 4; i++) {
            line(lines, m, face[i], face[(i + 1) % 4], 0x40FFFFFF, 1f, 0.6f);
        }
        point(lines, m, anchor, 0xFF4CAF50, 4f);

        // Sam obraz – ten sam typ renderowania co w świecie (pełna jasność).
        Vector3f normalTip = new Vector3f(EditorMath.rotation(c).transform(new Vector3f(0, 0, 1))).add(anchor);
        boolean front = transform(m, normalTip).z > transform(m, anchor).z;
        int alpha = Math.round(c.opacity * 255f);
        if (alpha > 0 && (front || c.doubleSided || extruded)) {
            ResourceLocation tex = MediaMountRenderer.textureFor(c);
            VertexConsumer vc = buffers.getBuffer(RenderType.text(tex));
            Vector3f[] q = front ? face : corners; // tył bryły leży w płaszczyźnie obrazu
            Vector4f p00 = transform(m, q[0]), p10 = transform(m, q[1]);
            Vector4f p11 = transform(m, q[2]), p01 = transform(m, q[3]);
            if (front) {
                quadVertex(vc, p00, 0f, 1f, alpha);
                quadVertex(vc, p10, 1f, 1f, alpha);
                quadVertex(vc, p11, 1f, 0f, alpha);
                quadVertex(vc, p01, 0f, 0f, alpha);
            } else { // tył czytelny (odwrócone U) albo – z „Tył: lustrzany” – prawdziwe odbicie
                float uL = c.mirrorBack || !c.doubleSided ? 0f : 1f, uR = 1f - uL;
                quadVertex(vc, p01, uL, 0f, alpha);
                quadVertex(vc, p11, uR, 0f, alpha);
                quadVertex(vc, p10, uR, 1f, alpha);
                quadVertex(vc, p00, uL, 1f, alpha);
            }
        }

        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        // Osie X/Y/Z z literami w ramkach (bez testu głębi).
        Vector4f pa = transform(m, anchor);
        float[][] tips2d = new float[3][];
        for (int i = 0; i < 3; i++) {
            Vector4f q = transform(m, axisTips[i]);
            tips2d[i] = new float[]{q.x, q.y};
        }
        float[] tail2d = null;
        if (axisTips[3] != null) {
            Vector4f q = transform(m, axisTips[3]);
            tail2d = new float[]{q.x, q.y};
        }
        AxisOverlay.draw(g, font, pa.x, pa.y, tips2d, tail2d, active == null ? -1 : active.slot());
        g.disableScissor();

        // Nagłówek i stopka podglądu.
        drawHeader(g, font);
        String size = Component.translatable("gui.mediadisplay.size",
                String.format(PL, "%.2f", c.scaleX), String.format(PL, "%.2f", c.scaleY)).getString();
        g.drawString(font, size, x + 5, y + h - 11, 0xFFE6EAF0, false);
        Component grid = Component.translatable("gui.mediadisplay.grid");
        g.drawString(font, grid, x + w - font.width(grid) - 5, y + h - 11, showGrid ? 0xFFE6EAF0 : 0xFF5B6576, false);
        if (!front && !c.doubleSided && !extruded) {
            Component back = Component.translatable("gui.mediadisplay.back_hidden");
            g.drawCenteredString(font, back, x + w / 2, y + 17, 0xFF8E98A6);
        }
        drawHints(g, font);
    }

    /** Skala podpowiedzi sterowania – drobny tekst, który nie zasłania podglądu. */
    private static final float HINT_SCALE = 0.6f;

    /** Podpowiedzi sterowania, gdy kursor jest nad podglądem: małe i jednakowo półprzezroczyste. */
    private void drawHints(GuiGraphics g, Font font) {
        if (!isInside(mouseX, mouseY) || rotating || moving || mouseY < y + 16) return;
        String[] keys = {"rotate", "zoom", "move", "scale", "reset"};
        int lineH = 10;
        int maxW = 0;
        Component[] lines = new Component[keys.length];
        for (int i = 0; i < keys.length; i++) {
            lines[i] = Component.translatable("gui.mediadisplay.hint." + keys[i]);
            maxW = Math.max(maxW, font.width(lines[i]));
        }
        // Wymiary w jednostkach przed skalowaniem; na ekranie zajmują HINT_SCALE tego.
        int boxW = maxW + 6, boxH = keys.length * lineH + 3;
        float bx = x + 4, by = y + 19;
        if (bx + boxW * HINT_SCALE > x + w - 2 || by + boxH * HINT_SCALE > y + h - 16) return; // za mały podgląd
        g.pose().pushPose();
        g.pose().translate(bx, by, 400f);
        g.pose().scale(HINT_SCALE, HINT_SCALE, 1f);
        g.fill(0, 0, boxW, boxH, 0x50101318);
        for (int i = 0; i < keys.length; i++) {
            g.drawString(font, lines[i], 3, 2 + i * lineH, 0x99E6EAF0, false);
        }
        g.pose().popPose();
    }

    /** Widok „Świat”: samo obramowanie okienka i opisy – w środku widać grę z kamery edytora. */
    private void renderWorldFrame(GuiGraphics g, Font font, MediaConfig c) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) { // osie z rzutu klatki świata, przycięte do okienka
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            AxisOverlay.drawCaptured(g, font, mc.screen.width, mc.screen.height);
            g.disableScissor();
        }
        int border = 0xFF2E3440;
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + h - 1, x + w, y + h, border);
        g.fill(x, y, x + 1, y + h, border);
        g.fill(x + w - 1, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + 16, 0xA0101318);
        g.fill(x + 1, y + h - 14, x + w - 1, y + h - 1, 0xA0101318);
        drawHeader(g, font);
        String size = Component.translatable("gui.mediadisplay.size",
                String.format(PL, "%.2f", c.scaleX), String.format(PL, "%.2f", c.scaleY)).getString();
        g.drawString(font, size, x + 5, y + h - 11, 0xFFE6EAF0, false);
    }

    private static Vector4f transform(Matrix4f m, Vector3f p) {
        return m.transform(new Vector4f(p.x, p.y, p.z, 1f));
    }

    private static void quadVertex(VertexConsumer vc, Vector4f p, float u, float v, int alpha) {
        vc.vertex(p.x, p.y, p.z).color(255, 255, 255, alpha).uv(u, v).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }

    /** Linia jako cienki prostokąt w przestrzeni ekranu (grubość w pikselach GUI). */
    private static void line(VertexConsumer vc, Matrix4f m, Vector3f a, Vector3f b, int argb, float thickness, float zBias) {
        Vector4f pa = transform(m, a);
        Vector4f pb = transform(m, b);
        float dx = pb.x - pa.x, dy = pb.y - pa.y;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float half = thickness * 0.5f;
        float nx, ny;
        if (len < 1e-4f) {
            nx = half;
            ny = 0f;
        } else {
            nx = -dy / len * half;
            ny = dx / len * half;
        }
        int al = argb >>> 24, r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, bl = argb & 0xFF;
        vc.vertex(pa.x + nx, pa.y + ny, pa.z + zBias).color(r, gr, bl, al).endVertex();
        vc.vertex(pa.x - nx, pa.y - ny, pa.z + zBias).color(r, gr, bl, al).endVertex();
        vc.vertex(pb.x - nx, pb.y - ny, pb.z + zBias).color(r, gr, bl, al).endVertex();
        vc.vertex(pb.x + nx, pb.y + ny, pb.z + zBias).color(r, gr, bl, al).endVertex();
    }

    private static void point(VertexConsumer vc, Matrix4f m, Vector3f p, int argb, float size) {
        Vector4f q = transform(m, p);
        float h = size * 0.5f;
        int al = argb >>> 24, r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, bl = argb & 0xFF;
        vc.vertex(q.x - h, q.y - h, q.z + 2f).color(r, gr, bl, al).endVertex();
        vc.vertex(q.x - h, q.y + h, q.z + 2f).color(r, gr, bl, al).endVertex();
        vc.vertex(q.x + h, q.y + h, q.z + 2f).color(r, gr, bl, al).endVertex();
        vc.vertex(q.x + h, q.y - h, q.z + 2f).color(r, gr, bl, al).endVertex();
    }

    private static void box(VertexConsumer vc, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
        Vector3f[] p = {
                new Vector3f(x0, y0, z0), new Vector3f(x1, y0, z0), new Vector3f(x1, y0, z1), new Vector3f(x0, y0, z1),
                new Vector3f(x0, y1, z0), new Vector3f(x1, y1, z0), new Vector3f(x1, y1, z1), new Vector3f(x0, y1, z1)};
        for (int i = 0; i < 4; i++) {
            line(vc, m, p[i], p[(i + 1) % 4], argb, 1f, 0.2f);
            line(vc, m, p[i + 4], p[(i + 1) % 4 + 4], argb, 1f, 0.2f);
            line(vc, m, p[i], p[i + 4], argb, 1f, 0.2f);
        }
    }
}
