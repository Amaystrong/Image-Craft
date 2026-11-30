package com.amaystrong.mediadisplay.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/** Kwadracik koloru (paleta, podgląd koloru ramki); kliknięcie wybiera. */
public class ColorSwatch extends AbstractWidget {
    private final IntSupplier rgb;
    private final Runnable onPick;
    private final BooleanSupplier selected;

    public ColorSwatch(int x, int y, int w, int h, IntSupplier rgb, Runnable onPick, BooleanSupplier selected) {
        super(x, y, w, h, Component.empty());
        this.rgb = rgb;
        this.onPick = onPick;
        this.selected = selected;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        boolean sel = selected.getAsBoolean();
        int border = sel ? 0xFFFFFFFF : isHovered() ? 0xFFB8C2CF : 0xFF3B4250;
        g.fill(x, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF000000 | rgb.getAsInt());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(mouseX, mouseY)) return false;
        onPick.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
    }
}
