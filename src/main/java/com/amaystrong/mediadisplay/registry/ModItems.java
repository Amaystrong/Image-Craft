package com.amaystrong.mediadisplay.registry;

import com.amaystrong.mediadisplay.MediaDisplay;
import com.amaystrong.mediadisplay.item.MediaItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MediaDisplay.MOD_ID);

    public static final RegistryObject<MediaItem> MEDIA_ITEM = ITEMS.register("media_item", MediaItem::new);

    private ModItems() {}
}
