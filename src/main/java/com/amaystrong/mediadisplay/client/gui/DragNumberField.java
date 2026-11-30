package com.amaystrong.mediadisplay.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/**
 * Wspólne pole liczbowe edytora (specyfikacja, rozdz. 04):
 * <ul>
 *     <li>LPM + ruch w lewo/prawo – zmiana wartości; kursor stoi w miejscu (ruch względny myszy),</li>
 *     <li>ALT – precyzyjnie 0,1×, SHIFT – szybko 10× (można zmieniać w trakcie ruchu); w polach z przyciąganiem
 *         (obroty) SHIFT zamiast przyspieszać przyciąga wartość do wielokrotności kroku, np. 15°,</li>
 *     <li>strzałki ‹ › – −1 / +1 jednostka, dwuklik – ręczny wpis, MMB – reset,</li>
 *     <li>ESC w trakcie ruchu – powrót do stanu sprzed przeciągania bez zamykania GUI,</li>
 *     <li>puszczenie LPM – zatwierdzenie; utrata fokusu zawsze zwalnia kursor.</li>
 * </ul>
 */
public class DragNumberField extends AbstractWidget {
    private static final int ARROW_W = 10;
    private static final long DOUBLE_CLICK_MS = 300;

    public interface Listener {
        /** Początek operacji (przeciągnięcie, strzałka, wpis, reset) – migawka do historii. */
        void begin(DragNumberField field);

        /** Wartość zmieniona w trakcie (podgląd na żywo). */
        void live(DragNumberField field);

        /** Operacja zakończona – jedna pozycja historii. */
        void commit(DragNumberField field);

        /** Anulowano (ESC) – przywróć migawkę. */
        void cancel(DragNumberField field);
    }

    private final Component label;
    private final int labelColor;
    private final DoubleSupplier getter;
    private final DoubleConsumer setter;
    private final double sensitivity; // jednostek na piksel ruchu myszy
    private final double step;        // strzałki
    private final double min;
    private final double max;
    private final DoubleSupplier resetValue;
    private final boolean wrapDegrees;
    private final String format;
    private final String unit;
    private final Listener listener;
    private final int labelWidth;

    /** Krok przyciągania z SHIFT (0 – SHIFT przyspiesza 10×). */
    private double shiftSnap;
    private boolean lastSnap;

    private boolean dragging;
    private double dragStartValue;
    private double anchorX;
    private double anchorY;
    private double accum;
    private long lastClick;
    private EditBox textEntry;

    public DragNumberField(int x, int y, int width, int height, Component label, int labelColor, int labelWidth,
                           DoubleSupplier getter, DoubleConsumer setter, double sensitivity, double step,
                           double min, double max, DoubleSupplier resetValue, boolean wrapDegrees, String format, String unit,
                           Listener listener) {
        super(x, y, width, height, label);
        this.label = label;
        this.labelColor = labelColor;
        this.labelWidth = labelWidth;
        this.getter = getter;
        this.setter = setter;
        this.sensitivity = sensitivity;
        this.step = step;
        this.min = min;
        this.max = max;
        this.resetValue = resetValue;
        this.wrapDegrees = wrapDegrees;
        this.format = format;
        this.unit = unit;
        this.listener = listener;
    }

    /** SHIFT przyciąga wartość do wielokrotności {@code step} (zamiast szybkiej zmiany 10×). */
    public DragNumberField shiftSnap(double step) {
        this.shiftSnap = step;
        return this;
    }

    private boolean snapping() {
        return shiftSnap > 0 && Screen.hasShiftDown() && !Screen.hasAltDown();
    }

    /** Mnożnik ruchu: ALT 0,1×, SHIFT 10× (bez przyspieszania w polach z przyciąganiem). */
    private double factor() {
        if (Screen.hasAltDown()) return 0.1;
        if (Screen.hasShiftDown() && shiftSnap <= 0) return 10.0;
        return 1.0;
    }

    public boolean isDragging() {
        return dragging;
    }

    public boolean isTextEntryActive() {
        return textEntry != null;
    }

    public double value() {
        return getter.getAsDouble();
    }

    private void apply(double v) {
        if (wrapDegrees) v = Mth.wrapDegrees(v);
        setter.accept(Mth.clamp(v, min, max));
    }

    private int valueLeft() {
        return getX() + labelWidth;
    }

    // ------------------------------------------------------------------ rysowanie

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (dragging) pollDrag();
        Font font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), h = getHeight();
        g.drawString(font, label, x, y + (h - 8) / 2, labelColor, false);

        int vx = valueLeft();
        int vw = getWidth() - labelWidth;
        boolean hover = isHovered() || dragging;
        g.fill(vx, y, vx + vw, y + h, dragging ? 0xFF3A4A5E : hover ? 0xFF2C3340 : 0xFF232831);
        g.fill(vx, y + h - 1, vx + vw, y + h, dragging ? labelColor | 0xFF000000 : 0xFF3B4250);

        if (textEntry != null) {
            textEntry.render(g, mouseX, mouseY, partialTick);
            return;
        }
        g.drawString(font, "‹", vx + 3, y + (h - 8) / 2, 0xFF9AA4B2, false);
        g.drawString(font, "›", vx + vw - 7, y + (h - 8) / 2, 0xFF9AA4B2, false);
        String text = String.format(Locale.ROOT, format, value()) + unit;
        g.drawCenteredString(font, text, vx + vw / 2, y + (h - 8) / 2, 0xFFFFFFFF);
    }

    /** Ruch względny: mierzymy przesunięcie fizycznej myszy i odstawiamy kursor na miejsce. */
    private void pollDrag() {
        long window = Minecraft.getInstance().getWindow().getWindow();
        if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == 0) { // utrata fokusu zwalnia kursor
            endDrag(true);
            return;
        }
        double[] cx = new double[1], cy = new double[1];
        GLFW.glfwGetCursorPos(window, cx, cy);
        double dx = cx[0] - anchorX;
        if (dx != 0 || cy[0] != anchorY) GLFW.glfwSetCursorPos(window, anchorX, anchorY);
        boolean snap = snapping();
        if (dx == 0 && snap == lastSnap) return; // samo wciśnięcie/puszczenie SHIFT też od razu zmienia wartość
        lastSnap = snap;
        accum += dx * sensitivity * factor();
        double v = dragStartValue + accum;
        if (snap) v = Math.round(v / shiftSnap) * shiftSnap;
        apply(v);
        listener.live(this);
    }

    private void endDrag(boolean commit) {
        if (!dragging) return;
        dragging = false;
        // Kursor wraca widoczny w miejscu, w którym zaczęło się przeciąganie.
        long window = Minecraft.getInstance().getWindow().getWindow();
        GLFW.glfwSetCursorPos(window, anchorX, anchorY);
        GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        if (commit) {
            listener.commit(this);
        } else {
            apply(dragStartValue);
            listener.cancel(this);
        }
    }

    // ------------------------------------------------------------------ wejście

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible) return false;
        if (textEntry != null) {
            if (textEntry.isMouseOver(mouseX, mouseY)) return textEntry.mouseClicked(mouseX, mouseY, button);
            finishTextEntry(true);
            return false;
        }
        if (!isMouseOver(mouseX, mouseY) || mouseX < valueLeft()) return false;
        int vx = valueLeft();
        int vw = getWidth() - labelWidth;

        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) { // reset pola
            listener.begin(this);
            apply(resetValue.getAsDouble());
            listener.commit(this);
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;

        if (mouseX < vx + ARROW_W || mouseX >= vx + vw - ARROW_W) {
            listener.begin(this);
            boolean left = mouseX < vx + ARROW_W;
            if (snapping()) { // SHIFT – do sąsiedniej wielokrotności kroku przyciągania (np. 11,3° → 15° albo 0°)
                double k = value() / shiftSnap;
                apply((left ? Math.ceil(k - 1e-6) - 1 : Math.floor(k + 1e-6) + 1) * shiftSnap);
            } else {
                apply(value() + (left ? -step : step) * factor());
            }
            listener.commit(this);
            return true;
        }
        long now = System.currentTimeMillis();
        if (now - lastClick < DOUBLE_CLICK_MS) {
            lastClick = 0;
            startTextEntry();
            return true;
        }
        lastClick = now;
        long window = Minecraft.getInstance().getWindow().getWindow();
        double[] cx = new double[1], cy = new double[1];
        GLFW.glfwGetCursorPos(window, cx, cy);
        anchorX = cx[0];
        anchorY = cy[0];
        accum = 0;
        lastSnap = false;
        dragStartValue = value();
        dragging = true;
        // W trakcie przeciągania kursor jest ukryty: odstawianie go na miejsce co klatkę nie jest widoczne jako drżenie.
        GLFW.glfwSetInputMode(window, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
        listener.begin(this);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            endDrag(true);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        return dragging; // ruch liczony w pollDrag (ruch względny), zdarzenia przeciągania ignorujemy
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (dragging && keyCode == InputConstants.KEY_ESCAPE) {
            endDrag(false); // anulowanie bez zamykania GUI
            return true;
        }
        if (textEntry != null) {
            if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) {
                finishTextEntry(true);
                return true;
            }
            if (keyCode == InputConstants.KEY_ESCAPE) {
                finishTextEntry(false);
                return true;
            }
            return textEntry.keyPressed(keyCode, scanCode, modifiers);
        }
        return false;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return textEntry != null && textEntry.charTyped(c, modifiers);
    }

    /** Zamknięcie edytora / zmiana zakładki w trakcie ruchu: zatwierdź i zwolnij kursor. */
    public void releaseIfDragging() {
        endDrag(true);
        if (textEntry != null) finishTextEntry(true);
    }

    private void startTextEntry() {
        Font font = Minecraft.getInstance().font;
        int vx = valueLeft();
        textEntry = new EditBox(font, vx + 2, getY() + 1, getWidth() - labelWidth - 4, getHeight() - 2, label);
        textEntry.setBordered(false);
        textEntry.setMaxLength(16);
        textEntry.setValue(String.format(Locale.ROOT, format, value()).trim());
        textEntry.setFilter(s -> s.matches("[-+0-9.,]*"));
        textEntry.setFocused(true);
        textEntry.moveCursorToEnd();
        textEntry.setHighlightPos(0);
    }

    private void finishTextEntry(boolean accept) {
        EditBox box = textEntry;
        textEntry = null;
        if (!accept || box == null) return;
        try {
            double v = Double.parseDouble(box.getValue().replace(',', '.'));
            listener.begin(this);
            apply(v);
            listener.commit(this);
        } catch (NumberFormatException ignored) {
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, Component.literal(label.getString() + " " + String.format(Locale.ROOT, format, value())));
    }
}
