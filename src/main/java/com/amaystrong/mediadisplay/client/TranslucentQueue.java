package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Obrazy z przezroczystością (krycie poniżej 100%, półprzezroczysta ramka, poświata, miganie) nie są rysowane
 * od razu w rendererze bloku, tylko odkładane i rysowane po wszystkich blokach z danymi – od najdalszego do
 * najbliższego. Dzięki temu półprzezroczysty obraz z przodu nie „wycina” w buforze głębi obrazu ani świata,
 * które leżą za nim, tylko się z nimi miesza. Wątek renderowania.
 */
public final class TranslucentQueue {
    private record Entry(Matrix4f pose, Matrix3f normal, MediaConfig config, boolean bothSides, boolean onTop, float distance) {}

    private static final List<Entry> QUEUE = new ArrayList<>();
    private static MultiBufferSource.BufferSource buffers;
    /**
     * Górna granica głębi obrazu „na wierzchu”. Świat ma głębię bliską 1 (1 − near/odległość), więc wszystko
     * dalej niż ~0,1 bloku od kamery jest za obrazem, a obraz zachowuje pełną precyzję połowy bufora.
     */
    private static final double ON_TOP_DEPTH = 0.5;

    private TranslucentQueue() {}

    /** Odłóż obraz; {@code pose} jak w rendererze bloku (początek w narożniku bloku mocującego). */
    public static void add(PoseStack pose, MediaConfig config, boolean bothSides) {
        add(pose, config, bothSides, false);
    }

    /**
     * {@code onTop} – obraz edytowany w podglądzie „Świat”: rysowany na końcu i w ściśniętym zakresie głębi
     * (bliżej niż cały świat), więc żaden blok, byt ani woda go nie zasłoni, nawet gdy tunel w blokach
     * jeszcze się nie przebudował. Własna głębia obrazu (boki wytłoczenia, ramka) dalej działa.
     */
    public static void add(PoseStack pose, MediaConfig config, boolean bothSides, boolean onTop) {
        PoseStack.Pose last = pose.last();
        Matrix4f m = new Matrix4f(last.pose());
        float distance = m.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f)).length();
        QUEUE.add(new Entry(m, new Matrix3f(last.normal()), config, bothSides, onTop, distance));
    }

    /** Czy obraz trzeba sortować z innymi (ma przezroczyste elementy). */
    public static boolean needed(MediaConfig c, boolean editing) {
        if (editing || c.opacity < 1f || c.fadeAmount > 0f || SlideShow.fading(c)) return true;
        return c.frameOn && (c.frameOpacity < 1f || c.frameGlow > 0f || c.frameStyle == MediaConfig.FRAME_NEON);
    }

    /** Rysuje odłożone obrazy od najdalszego. Wywoływane po blokach z danymi. */
    public static void flush() {
        if (QUEUE.isEmpty()) return;
        // Najpierw wszystko, co już czeka w buforach gry (np. nieprzezroczyste obrazy) – one też są „za” nami w głębi.
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        if (buffers == null) buffers = MultiBufferSource.immediate(new BufferBuilder(1 << 16));
        QUEUE.sort(Comparator.comparing(Entry::onTop).thenComparing(Comparator.comparingDouble(Entry::distance).reversed()));
        PoseStack ps = new PoseStack();
        for (Entry e : QUEUE) {
            ps.last().pose().set(e.pose());
            ps.last().normal().set(e.normal());
            if (e.onTop()) GL11.glDepthRange(0.0, ON_TOP_DEPTH);
            MediaMountRenderer.drawImage(ps, buffers, e.config(), 1f, e.bothSides());
            buffers.endBatch(); // każdy obraz osobno – zachowana kolejność od tyłu
            if (e.onTop()) GL11.glDepthRange(0.0, 1.0);
        }
        QUEUE.clear();
    }

    /** Odrzuć niewyrysowane (np. klatka bez zdarzenia etapu). */
    public static void clear() {
        QUEUE.clear();
    }
}
