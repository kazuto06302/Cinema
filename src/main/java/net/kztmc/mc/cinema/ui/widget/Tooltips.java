package net.kztmc.mc.cinema.ui.widget;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

// Tooltips as a plain rectangle with a frame. Widgets call request(), and the screen draws at most one with draw() at the end.
public final class Tooltips {
    private Tooltips() {}
    private static final long DELAY_MS = 250;                // Delay before it appears

    private static Object owner;
    private static long since;
    private static String text;
    private static boolean requested;

    // {lmb} {rmb} {shift} {wheel} are drawn as 16x16 images (textures/gui/click/*.png)
    private static final Pattern ICON = Pattern.compile("\\{(lmb|rmb|shift|wheel)\\}");

    public static int iconSize() {
        return Theme.u(12);   // Shrink the image (16) to the text height
    }

    public static int lineWidth(Font font, String line) {
        Matcher m = ICON.matcher(line);
        int w = 0;
        int last = 0;
        while (m.find()) {
            w += Theme.textWidth(font, line.substring(last, m.start())) + iconSize() + Theme.u(1);
            last = m.end();
        }
        return w + Theme.textWidth(font, line.substring(last));
    }

    public static void drawLine(GuiGraphicsExtractor g, Font font, String line, int x, int y, int lineH) {
        Matcher m = ICON.matcher(line);
        int last = 0;
        int ty = y + (lineH - Theme.textH()) / 2;
        int size = iconSize();
        while (m.find()) {
            String before = line.substring(last, m.start());
            Theme.text(g, font, before, x, ty, Theme.TEXT);
            x += Theme.textWidth(font, before);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/click/" + m.group(1) + ".png");
            g.blit(RenderPipelines.GUI_TEXTURED, id, x, y + (lineH - size) / 2, 0f, 0f, size, size, 16, 16, 16, 16,
                    Theme.faded(0xFFFFFFFF));
            x += size + Theme.u(1);
            last = m.end();
        }
        Theme.text(g, font, line.substring(last), x, ty, Theme.TEXT);
    }

    // Called by a widget on every frame while hovered
    public static void request(Object source, String tip) {
        if (tip == null || tip.isEmpty()) return;
        if (owner != source) {
            owner = source;
            since = System.currentTimeMillis();
        }
        text = tip;
        requested = true;
    }

    // Called by the screen at the very end. \n starts a new line
    public static void draw(GuiGraphicsExtractor g, Font font, int mx, int my, int screenW, int screenH) {
        if (!requested) owner = null;   // Start counting again the next time
        boolean show = requested && System.currentTimeMillis() - since >= DELAY_MS;
        String tip = text;
        requested = false;
        if (!show || tip == null) return;

        String[] lines = tip.split("\n");
        int pad = Theme.u(5);
        int lineH = Theme.textH() + Theme.u(2);
        if (ICON.matcher(tip).find()) lineH = Math.max(lineH, iconSize() + Theme.u(2));   // Lines with images are a little higher
        int width = 0;
        for (String line : lines) width = Math.max(width, lineWidth(font, line));
        int w = width + pad * 2;
        int h = lines.length * lineH - Theme.u(2) + pad * 2;

        int x = mx + Theme.u(10);
        int y = my + Theme.u(10);
        if (x + w > screenW - 2) x = Math.max(2, mx - w - Theme.u(4));   // To the left of the cursor if it does not fit on the right
        if (y + h > screenH - 2) y = Math.max(2, screenH - h - 2);

        g.nextStratum();   // Above the other widgets
        Theme.fill(g, x, y, x + w, y + h, Theme.TOOLTIP_BG);
        Theme.outline(g, x, y, w, h, Theme.TOOLTIP_BORDER);
        for (int i = 0; i < lines.length; i++) {
            drawLine(g, font, lines[i], x + pad, y + pad + i * lineH, lineH);
        }
    }
}