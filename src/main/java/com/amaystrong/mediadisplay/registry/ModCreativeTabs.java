package com.amaystrong.mediadisplay.registry;

import com.amaystrong.mediadisplay.MediaDisplay;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/** Media Item jest dostępny wyłącznie z ekwipunku trybu kreatywnego (bez receptury). */
public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MediaDisplay.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.mediadisplay"))
            .icon(() -> new ItemStack(ModItems.MEDIA_ITEM.get()))
            .displayItems((params, output) -> output.accept(ModItems.MEDIA_ITEM.get()))
            .build());

    private ModCreativeTabs() {}
}
