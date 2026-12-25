package com.amaystrong.mediadisplay.item;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Jeden przedmiot do stawiania, edycji, niszczenia i kopiowania multimediów.
 * Interakcje obsługuje klient (InputEvents) przez pakiety; tutaj tylko wyłączamy zachowania vanilla.
 */
public class MediaItem extends Item {
    private static final String TAG = "Media";
    private static final String PRESET_TAG = "Preset";

    public MediaItem() {
        super(new Item.Properties().stacksTo(1));
    }

    public static MediaConfig getConfig(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG)) return new MediaConfig();
        return MediaConfig.fromTag(tag.getCompound(TAG));
    }

    public static ItemStack withConfig(ItemStack stack, MediaConfig config) {
        stack.getOrCreateTag().put(TAG, config.save(new CompoundTag()));
        return stack;
    }

    public static boolean hasConfig(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(TAG);
    }

    /** Nazwa presetu, z którego pochodzi konfiguracja (preset zapamiętuje obroty przy stawianiu). */
    @Nullable
    public static String presetName(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(PRESET_TAG) ? tag.getString(PRESET_TAG) : null;
    }

    public static ItemStack withPreset(ItemStack stack, MediaConfig config, String presetName) {
        withConfig(stack, config);
        stack.getOrCreateTag().putString(PRESET_TAG, presetName);
        return stack;
    }

    public static void clearPreset(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag != null) tag.remove(PRESET_TAG);
    }

    /** Materiał usunięty z biblioteki: kopia zamienia się w pusty Media Item. */
    public static void clearMedia(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) return;
        tag.remove(TAG);
        tag.remove(PRESET_TAG);
        if (tag.isEmpty()) stack.setTag(null);
    }

    /**
     * Usuwa z przedmiotu wskazane materiały: z pokazu slajdów znikają pojedyncze slajdy, a gdy nie zostaje żaden obraz,
     * przedmiot staje się pustym Media Item.
     *
     * @return czy przedmiot się zmienił
     */
    public static boolean dropMedia(ItemStack stack, Predicate<String> gone) {
        if (!(stack.getItem() instanceof MediaItem) || !hasConfig(stack)) return false;
        MediaLibrary lib = MediaLibrary.get();
        MediaConfig c = getConfig(stack);
        if (lib == null || !c.removeMedia(gone, lib::aspect)) return false;
        if (c.hasMedia()) withConfig(stack, c);
        else clearMedia(stack);
        return true;
    }

    /** Usuwa z przedmiotu materiały trwale usunięte z biblioteki serwera. */
    public static boolean dropDeleted(ItemStack stack) {
        MediaLibrary lib = MediaLibrary.get();
        return lib != null && dropMedia(stack, lib::isDeleted);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        // Kopie usuniętych materiałów (np. wyjęte ze skrzyni) czyszczone po stronie serwera.
        if (!level.isClientSide && level.getGameTime() % 20 == 0) dropDeleted(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        // Dymek: obraz z nazwą pliku pod spodem (MediaTooltip, nazwa przycięta do szerokości obrazu) – bez listy ustawień.
        if (!getConfig(stack).hasMedia()) {
            tooltip.add(Component.translatable("tooltip.mediadisplay.empty").withStyle(ChatFormatting.GRAY));
        }
    }

    // --- Brak efektów i brak niszczenia zwykłych bloków ---

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    @Override
    public boolean onEntitySwing(ItemStack stack, LivingEntity entity) {
        return true; // brak animacji machnięcia ręką
    }

    @Override
    public boolean onBlockStartBreak(ItemStack stack, BlockPos pos, Player player) {
        return true; // nie niszczy zwykłych bloków
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged && !(newStack.getItem() instanceof MediaItem);
    }

    /** Powiększony podgląd prawdziwego obrazu (GIF animowany) po najechaniu kursorem. */
    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        MediaConfig c = getConfig(stack);
        return c.hasMedia() ? Optional.of(new MediaTooltip(c.mediaId)) : Optional.empty();
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return com.amaystrong.mediadisplay.client.MediaItemRenderer.get();
            }
        });
    }
}
