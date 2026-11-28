package com.amaystrong.mediadisplay.item;

import net.minecraft.world.inventory.tooltip.TooltipComponent;

/** Powiększony podgląd obrazu w dymku Media Item (rysuje go klient: MediaTooltipRenderer). */
public record MediaTooltip(String mediaId) implements TooltipComponent {}
