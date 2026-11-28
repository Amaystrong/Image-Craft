package com.amaystrong.mediadisplay.client.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Tekstura trzymana tylko w pamięci karty graficznej: obraz jest wysyłany raz, a kopia w RAM od razu zwalniana
 * (DynamicTexture trzyma drugą kopię, co przy klatkach GIF-a podwaja zużycie pamięci). Wątek renderowania.
 */
final class GpuTexture extends AbstractTexture {

    GpuTexture(NativeImage image) {
        TextureUtil.prepareImage(getId(), image.getWidth(), image.getHeight());
        // poziom 0, bez przesunięć, filtrowanie liniowe, bez zawijania krawędzi, bez mipmap; NativeImage zamykany po wysłaniu
        image.upload(0, 0, 0, 0, 0, image.getWidth(), image.getHeight(), true, true, false, true);
    }

    @Override
    public void load(ResourceManager manager) {
        // Zawartość pochodzi z cache MediaDisplay, nie z zasobów gry.
    }

    @Override
    public void close() {
        releaseId();
    }
}
