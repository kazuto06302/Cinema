package net.kztmc.mc.cinema.ui.panel.left;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The folder icon of groups, open or closed. Drawn on a 16x16 grid scaled to size. */
public final class GroupIcon {
    private GroupIcon() {}

    public static void paint(GuiGraphicsExtractor g, int x, int y, int size, int color, boolean open) {
        if (open) {
            paintOpen(g, x, y, size, color);
            return;
        }

        int dark = Theme.lerp(color, 0xFF000000, 0.30f);
        int light = Theme.lerp(color, 0xFFFFFFFF, 0.25f);

        // Back with its tab
        Theme.fill(g, x + r(size, 1), y + r(size, 3), x + r(size, 7), y + r(size, 5) + 1, dark);
        Theme.fill(g, x + r(size, 1), y + r(size, 5), x + r(size, 15), y + r(size, 14), dark);

        // Closed: the front covers most of it
        Theme.fill(g, x + r(size, 1), y + r(size, 7), x + r(size, 15), y + r(size, 14), light);
        Theme.fill(g, x + r(size, 1), y + r(size, 7), x + r(size, 15), y + r(size, 7) + Math.max(1, r(size, 1)), color);
    }

    /** Open: lid and front are both narrower at the top. Three shades (lid, inside, front) give depth. */
    private static void paintOpen(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        int lid = Theme.lerp(color, 0xFF000000, 0.45f);
        int light = Theme.lerp(color, 0xFFFFFFFF, 0.25f);
        int inner = Theme.lerp(lid, light, 0.45f);

        Theme.fill(g, x + r(size, 2), y + r(size, 2), x + r(size, 7), y + r(size, 4) + 1, lid);

        // y0, y1, top left, top right, bottom left, bottom right
        trapezoid(g, x, y, size, 4, 11, 2f, 14f, 1f, 15f, lid);              // Lid
        trapezoid(g, x, y, size, 6, 9, 2.6f, 13.4f, 2.2f, 13.8f, inner);     // Inside, between lid and front
        trapezoid(g, x, y, size, 9, 14, 3f, 13f, 1f, 15f, light);            // Front
        trapezoid(g, x, y, size, 9, 10, 3f, 13f, 2.8f, 13.2f, color);        // Upper edge of the front
    }

    /** Fills a trapezoid row by row, moving both sides from their top to their bottom position. Units are 1/16 of size. */
    private static void trapezoid(GuiGraphicsExtractor g, int x, int y, int size,
                                  float y0, float y1, float l0, float r0, float l1, float r1, int color) {
        int top = y + Math.round(y0 * size / 16f);
        int bottom = y + Math.round(y1 * size / 16f);
        int rows = Math.max(1, bottom - top);
        for (int i = 0; i < rows; i++) {
            float f = rows == 1 ? 0f : i / (float) (rows - 1);
            int left = x + Math.round(lerp(l0, l1, f) * size / 16f);
            int right = x + Math.round(lerp(r0, r1, f) * size / 16f);
            if (right > left) Theme.fill(g, left, top + i, right, top + i + 1, color);
        }
    }

    /** n/16 of size */
    private static int r(int size, int n) {
        return Math.round(n * size / 16f);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}