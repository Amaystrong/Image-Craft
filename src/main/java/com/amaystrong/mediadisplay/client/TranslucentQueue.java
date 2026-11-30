package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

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
    private record Entry(Matrix4f pose, Matrix3f normal, MediaConfig config, boolean bothSides, float distance) {}

    private static final List<Entry> QUEUE = new ArrayList<>();
    private static MultiBufferSource.BufferSource buffers;

    private TranslucentQueue() {}

    /** Odłóż obraz; {@code pose} jak w rendererze bloku (początek w narożniku bloku mocującego). */
    public static void add(PoseStack pose, MediaConfig config, boolean bothSides) {
        PoseStack.Pose last = pose.last();
        Matrix4f m = new Matrix4f(last.pose());
        float distance = m.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f)).length();
        QUEUE.add(new Entry(m, new Matrix3f(last.normal()), config, bothSides, distance));
    }

    /** Czy obraz trzeba sortować z innymi (ma przezroczyste elementy). */
    public static boolean needed(MediaConfig c, boolean editing) {
        if (editing || c.opacity < 1f || c.fadeAmount > 0f) return true;
        return c.frameOn && (c.frameOpacity < 1f || c.frameGlow > 0f || c.frameStyle == MediaConfig.FRAME_NEON);
    }

    /** Rysuje odłożone obrazy od najdalszego. Wywoływane po blokach z danymi. */
    public static void flush() {
        if (QUEUE.isEmpty()) return;
        // Najpierw wszystko, co już czeka w buforach gry (np. nieprzezroczyste obrazy) – one też są „za” nami w głębi.
        Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
        if (buffers == null) buffers = MultiBufferSource.immediate(new BufferBuilder(1 << 16));
        QUEUE.sort(Comparator.comparingDouble(Entry::distance).reversed());
        PoseStack ps = new PoseStack();
        for (Entry e : QUEUE) {
            ps.last().pose().set(e.pose());
            ps.last().normal().set(e.normal());
            MediaMountRenderer.drawImage(ps, buffers, e.config(), 1f, e.bothSides());
            buffers.endBatch(); // każdy obraz osobno – zachowana kolejność od tyłu
        }
        QUEUE.clear();
    }

    /** Odrzuć niewyrysowane (np. klatka bez zdarzenia etapu). */
    public static void clear() {
        QUEUE.clear();
    }
}
