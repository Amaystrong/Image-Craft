package com.amaystrong.mediadisplay.client;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Media Item jest widoczny w pierwszej osobie, w ekwipunku i na ziemi,
 * ale niewidoczny w rękach postaci (widok innych graczy / trzecia osoba).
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
    }
}
