package com.amaystrong.mediadisplay.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** Selektor punktu zakotwiczenia 3 × 3 (zielone pole aktywne). */
public class AnchorSelector extends AbstractWidget {
    public static final int CELL = 10;
    public static final int GAP = 2;
    public static final int SIZE = CELL * 3 + GAP * 2;

    private final IntSupplier current;
    private final IntConsumer onPick;

    public AnchorSelector(int x, int y, IntSupplier current, IntConsumer onPick) {
        super(x, y, SIZE, SIZE, Component.translatable("gui.mediadisplay.anchor"));
        this.current = current;
        this.onPick = onPick;
    }

    private int cellAt(double mouseX, double mouseY) {
        int cx = (int) Math.floor((mouseX - getX()) / (CELL + GAP));
        int cy = (int) Math.floor((mouseY - getY()) / (CELL + GAP));
        if (cx < 0 || cx > 2 || cy < 0 || cy > 2) return -1;
        return cy * 3 + cx;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int active = current.getAsInt();
        int hover = isHovered() ? cellAt(mouseX, mouseY) : -1;
        for (int i = 0; i < 9; i++) {
            int x = getX() + (i % 3) * (CELL + GAP);
            int y = getY() + (i / 3) * (CELL + GAP);
            int border = i == active ? 0xFF7CD67F : i == hover ? 0xFF8E98A6 : 0xFF3B4250;
            int fill = i == active ? 0xFF4CAF50 : i == hover ? 0xFF35404F : 0xFF232831;
            g.fill(x, y, x + CELL, y + CELL, border);
            g.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, fill);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(mouseX, mouseY)) return false;
        int cell = cellAt(mouseX, mouseY);
        if (cell < 0) return false;
        onPick.accept(cell);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, getMessage());
    }
}
