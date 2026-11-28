package com.amaystrong.mediadisplay.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Płaski przycisk w stylu ciemnego GUI edytora; etykieta może się zmieniać (np. „Proporcje: ON”). */
public class FlatButton extends AbstractButton {
    private final Supplier<Component> label;
    private final Runnable action;
    private final BooleanSupplier highlighted;

    public FlatButton(int x, int y, int width, int height, Supplier<Component> label, Runnable action) {
        this(x, y, width, height, label, action, () -> false);
    }

    public FlatButton(int x, int y, int width, int height, Supplier<Component> label, Runnable action, BooleanSupplier highlighted) {
        super(x, y, width, height, label.get());
        this.label = label;
        this.action = action;
        this.highlighted = highlighted;
    }

    @Override
    public void onPress() {
        action.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Component text = label.get();
        setMessage(text);
        Font font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        boolean on = highlighted.getAsBoolean();
        int bg = !active ? 0xFF1E222A : isHoveredOrFocused() ? 0xFF35404F : on ? 0xFF24402A : 0xFF2A303B;
        int border = !active ? 0xFF2A2F38 : on ? 0xFF4CAF50 : 0xFF3B4250;
        g.fill(x, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        int color = active ? 0xFFFFFFFF : 0xFF6B7380;
        String s = font.plainSubstrByWidth(text.getString(), w - 4);
        g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 8) / 2 + 1, color, false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        defaultButtonNarrationText(out);
    }
}
