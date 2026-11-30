package com.amaystrong.mediadisplay.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/** Własne typy renderowania moda. */
public final class MediaRenderTypes extends RenderType {
    private static final Map<ResourceLocation, RenderType> GLOW = new HashMap<>();

    private MediaRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling,
                             boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    /**
     * Poświata ramki: jak {@link RenderType#text}, ale bez zapisu głębi – półprzezroczysta poświata nie zasłania
     * w buforze głębi niczego, co leży za nią (świata ani innych obrazów).
     */
    public static RenderType glow(ResourceLocation texture) {
        return GLOW.computeIfAbsent(texture, t -> create("mediadisplay_glow", DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                VertexFormat.Mode.QUADS, 256, false, true,
                CompositeState.builder()
                        .setShaderState(RENDERTYPE_TEXT_SHADER)
                        .setTextureState(new TextureStateShard(t, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setLightmapState(LIGHTMAP)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }
}
