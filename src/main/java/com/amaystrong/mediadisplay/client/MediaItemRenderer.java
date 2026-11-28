package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.client.texture.MediaTextureManager;
import com.amaystrong.mediadisplay.item.MediaItem;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * Media Item jest widoczny w pierwszej osobie, w ekwipunku i na ziemi,
 * ale niewidoczny w rękach postaci (widok innych graczy / trzecia osoba).
 * W ekwipunku i na pasku szybkiego wyboru ikona pokazuje miniaturę przypisanego obrazu.
 */
public class MediaItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation ICON_MODEL = MediaDisplay.id("item/media_item_icon");
    private static MediaItemRenderer instance;

    private MediaItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static MediaItemRenderer get() {
        if (instance == null) instance = new MediaItemRenderer();
        return instance;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || ctx == ItemDisplayContext.HEAD) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BakedModel model = mc.getModelManager().getModel(ICON_MODEL);
        pose.pushPose();
        pose.translate(0.5F, 0.5F, 0.5F);
        boolean leftHand = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        mc.getItemRenderer().render(stack, ctx, leftHand, pose, buffers, light, overlay, model);
        pose.popPose();
        if (ctx == ItemDisplayContext.GUI) renderThumbnail(stack, pose, buffers);
    }

    /** Miniatura obrazu na ikonie (w ramce 1 px), proporcje zachowane. Brak pliku – zwykła ikona. */
    private static void renderThumbnail(ItemStack stack, PoseStack pose, MultiBufferSource buffers) {
        String id = MediaItem.getConfig(stack).mediaId;
        if (id.isEmpty()) return;
        ResourceLocation tex = MediaTextureManager.getThumbnail(id);
        if (tex == null) return;
        MediaEntry entry = ClientCatalog.get(id);
        float aspect = entry != null && entry.width() > 0 && entry.height() > 0 ? (float) entry.width() / entry.height() : 1f;
        float max = 14f / 16f;
        float w = aspect >= 1f ? max : max * aspect;
        float h = aspect >= 1f ? max / aspect : max;
        float x0 = 0.5f - w / 2f, x1 = 0.5f + w / 2f;
        float y0 = 0.5f - h / 2f, y1 = 0.5f + h / 2f;
        float z = 0.6f; // przed płaską ikoną (ok. 0,53)
        Matrix4f m = pose.last().pose();
        VertexConsumer frame = buffers.getBuffer(RenderType.gui());
        float b = 1f / 16f;
        frame.vertex(m, x0 - b, y0 - b, z - 0.01f).color(0x20, 0x24, 0x29, 0xFF).endVertex();
        frame.vertex(m, x1 + b, y0 - b, z - 0.01f).color(0x20, 0x24, 0x29, 0xFF).endVertex();
        frame.vertex(m, x1 + b, y1 + b, z - 0.01f).color(0x20, 0x24, 0x29, 0xFF).endVertex();
        frame.vertex(m, x0 - b, y1 + b, z - 0.01f).color(0x20, 0x24, 0x29, 0xFF).endVertex();
        VertexConsumer vc = buffers.getBuffer(RenderType.text(tex));
        quad(vc, m, x0, y0, x1, y1, z, 0xFFFFFFFF);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float y0, float x1, float y1, float z, int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, bl = argb & 0xFF;
        vc.vertex(m, x0, y0, z).color(r, g, bl, a).uv(0f, 1f).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vc.vertex(m, x1, y0, z).color(r, g, bl, a).uv(1f, 1f).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vc.vertex(m, x1, y1, z).color(r, g, bl, a).uv(1f, 0f).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vc.vertex(m, x0, y1, z).color(r, g, bl, a).uv(0f, 0f).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }
}
