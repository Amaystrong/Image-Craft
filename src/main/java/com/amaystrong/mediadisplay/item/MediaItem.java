package com.amaystrong.mediadisplay.item;

import com.amaystrong.mediadisplay.data.MediaConfig;
import com.amaystrong.mediadisplay.media.ClientCatalog;
import com.amaystrong.mediadisplay.media.MediaEntry;
import com.amaystrong.mediadisplay.server.MediaLibrary;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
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
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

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

    /** Czy przedmiot wskazuje materiał trwale usunięty z biblioteki serwera. */
    public static boolean refersToDeleted(ItemStack stack) {
        if (!(stack.getItem() instanceof MediaItem) || !hasConfig(stack)) return false;
        MediaLibrary lib = MediaLibrary.get();
        return lib != null && lib.isDeleted(getConfig(stack).mediaId);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        // Kopie usuniętych materiałów (np. wyjęte ze skrzyni) czyszczone po stronie serwera.
        if (!level.isClientSide && level.getGameTime() % 20 == 0 && refersToDeleted(stack)) clearMedia(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        MediaConfig c = getConfig(stack);
        if (!c.hasMedia()) {
            tooltip.add(Component.translatable("tooltip.mediadisplay.empty").withStyle(ChatFormatting.GRAY));
        } else {
            MediaEntry entry = ClientCatalog.get(c.mediaId);
            if (entry != null) {
                tooltip.add(Component.literal(entry.name()).withStyle(ChatFormatting.WHITE));
                tooltip.add(Component.translatable("tooltip.mediadisplay.format", entry.format().displayName, entry.resolution())
                        .withStyle(ChatFormatting.GRAY));
            } else {
                tooltip.add(Component.translatable("tooltip.mediadisplay.media", c.mediaId.substring(0, Math.min(12, c.mediaId.length())))
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        String preset = presetName(stack);
        if (preset != null) tooltip.add(Component.translatable("tooltip.mediadisplay.preset", preset).withStyle(ChatFormatting.AQUA));
        if (hasConfig(stack)) {
            tooltip.add(Component.translatable("tooltip.mediadisplay.size", fmt(c.scaleX), fmt(c.scaleY)).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.mediadisplay.range", c.renderRange).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable(c.doubleSided ? "tooltip.mediadisplay.sides.two" : "tooltip.mediadisplay.sides.one")
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.mediadisplay.opacity", Math.round(c.opacity * 100)).withStyle(ChatFormatting.GRAY));
            if (c.hasEffects()) tooltip.add(Component.translatable("tooltip.mediadisplay.effects", effectNames(c)).withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("tooltip.mediadisplay.fullbright").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static String fmt(float v) {
        return String.format(Locale.ROOT, "%.2f", v);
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

    private static Component effectNames(MediaConfig c) {
        MutableComponent out = Component.empty();
        boolean[] on = {c.spinSpeed != 0f, c.bobHeight > 0f, c.shakeStrength > 0f, c.swingAngle > 0f, c.pulseAmount > 0f, c.fadeAmount > 0f};
        String[] keys = {"spin", "bob", "shake", "swing", "pulse", "fade"};
        boolean first = true;
        for (int i = 0; i < keys.length; i++) {
            if (!on[i]) continue;
            if (!first) out.append(", ");
            out.append(Component.translatable("gui.mediadisplay.fx." + keys[i]));
            first = false;
        }
        return out;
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
