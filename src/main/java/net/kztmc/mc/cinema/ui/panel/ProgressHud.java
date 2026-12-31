package net.kztmc.mc.cinema.ui.panel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Small progress panel at the bottom right for exports and skins: title with %, two lines and a bar */
public final class ProgressHud {
    private ProgressHud() {}

    public static int margin() {
        return Math.max(4, Theme.u(8));
    }

    public static int height() {
        return pad() * 2 + Theme.textH() * 3 + gap() * 3 + barH();
    }

    private static int pad() {
        return Math.max(3, Theme.u(6));
    }

    private static int gap() {
        return Math.max(2, Theme.u(3));
    }

    private static int barH() {
        return Math.max(3, Theme.u(4));
    }

    /** right, bottom: edges of the panel */
    public static void draw(GuiGraphicsExtractor g, int right, int bottom, String title, String line,
                            String note, int noteColor, int done, int total) {
        var font = Minecraft.getInstance().font;
        int pad = pad();
        int gap = gap();
        int barH = barH();
        int th = Theme.textH();
        int w = Math.min(g.guiWidth() / 2, Theme.u(190));
        int h = height();
        int x = right - w;
        int y = bottom - h;
        int inner = w - pad * 2;
        float part = Math.clamp(done / (float) Math.max(1, total), 0f, 1f);
        String percent = Math.round(part * 100f) + "%";
        Theme.panel(g, x, y, w, h);
        int ty = y + pad;
        Theme.text(g, font, Theme.fit(font, title, inner - Theme.textWidth(font, percent) - gap), x + pad, ty, Theme.ACCENT);
        Theme.textRight(g, font, percent, x + w - pad, ty, Theme.TEXT);
        ty += th + gap;
        Theme.text(g, font, Theme.fit(font, line, inner), x + pad, ty, Theme.TEXT);
        ty += th + gap;
        Theme.text(g, font, Theme.fit(font, note, inner), x + pad, ty, noteColor);
        ty += th + gap;
        Theme.roundRect(g, x + pad, ty, inner, barH, Theme.SLOT);
        int fill = Math.round(inner * part);
        if (fill > 0) Theme.roundRect(g, x + pad, ty, Math.max(fill, barH), barH, Theme.ACCENT);
    }
}
