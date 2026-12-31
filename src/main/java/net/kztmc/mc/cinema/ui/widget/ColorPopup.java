package net.kztmc.mc.cinema.ui.widget;

import java.util.function.IntConsumer;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * A palette that opens on top of everything when a color square is clicked. CinemaScreen passes input and drawing. Only one can
 * be open.
 */
public final class ColorPopup {
    private ColorPopup() {}

    private static ColorPicker picker;
    private static int popX, popY, popW, popH;
    private static int anchorX, anchorY, anchorW, anchorH;   // The square it was opened from, to detect clicks that close it
    private static Object owner;

    public static boolean isOpen() {
        return picker != null;
    }

    /** Closes it if it is already open for the same owner */
    public static void toggle(Object who, int ax, int ay, int aw, int ah, int screenW, int screenH,
                              int rgb, int[] presets, IntConsumer onChange) {
        if (isOpen() && owner == who) {
            close();
            return;
        }
        open(who, ax, ay, aw, ah, screenW, screenH, rgb, presets, onChange);
    }

    public static void open(Object who, int ax, int ay, int aw, int ah, int screenW, int screenH,
                            int rgb, int[] presets, IntConsumer onChange) {
        owner = who;
        anchorX = ax;
        anchorY = ay;
        anchorW = aw;
        anchorH = ah;
        int gap = Math.max(2, Theme.u(4));
        int pad = Math.max(3, Theme.u(6));
        int pickerW = Math.min(Theme.u(170), Math.max(Theme.u(100), screenW - pad * 2 - 4));
        int pickerH = Theme.u(80) + gap + Theme.u(14);
        popW = pickerW + pad * 2;
        popH = pickerH + pad * 2;
        popX = Math.max(2, Math.min(ax + aw - popW, screenW - popW - 2));   // Aligned to the right edge of the square
        popY = ay + ah + gap;
        if (popY + popH > screenH - 2) popY = Math.max(2, ay - gap - popH);
        picker = new ColorPicker(popX + pad, popY + pad, pickerW, pickerH, rgb, presets, onChange);
    }

    public static void close() {
        picker = null;
        owner = null;
    }

    public static boolean contains(double mx, double my) {
        return isOpen() && mx >= popX && mx < popX + popW && my >= popY && my < popY + popH;
    }

    /** Clicks outside only close it and reach nothing else */
    public static boolean mouseClicked(MouseButtonEvent event) {
        if (!isOpen()) return false;
        if (contains(event.x(), event.y())) {
            picker.mouseClicked(event, false);
        } else {
            close();
        }
        return true;
    }

    public static boolean dragging() {
        return isOpen() && picker.dragging();
    }

    public static void drag(double mx, double my) {
        if (isOpen()) picker.drag(mx, my);
    }

    public static void release() {
        if (isOpen()) picker.release();
    }

    public static void extract(GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (!isOpen()) return;
        g.nextStratum();
        Theme.roundRect(g, popX - 1, popY - 1, popW + 2, popH + 2, Theme.ACCENT);
        Theme.roundRect(g, popX, popY, popW, popH, Theme.POPUP);
        picker.extractRenderState(g, mx, my, delta);
    }
}
