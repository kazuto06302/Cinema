package net.kztmc.mc.cinema.ui.panel.world;

import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.widget.Tooltips;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Shows how to select faces, at the top of the screen while selecting */
public final class FaceHint {
    private FaceHint() {}

    public static void draw(GuiGraphicsExtractor g, Font font, int screenWidth) {
        if (!FaceSelect.active) return;
        String text = Tr.get(FaceLines.drawMode
                ? (FaceLines.waitingForEnd() ? "cinema.ui.render.line.hint.end" : "cinema.ui.render.line.hint.start")
                : "cinema.ui.render.face.hint");   // {rmb} is the right-click icon
        int padX = Theme.u(6), padY = Theme.u(4);
        int lineH = Math.max(Tooltips.iconSize(), Theme.textH()) + Theme.u(2);
        int textW = Tooltips.lineWidth(font, text);
        int h = lineH + padY * 2;
        int w = padX * 2 + textW;
        int x = (screenWidth - w) / 2;
        int y = Theme.u(4);

        Theme.roundRect(g, x, y, w, h, Theme.TOOLTIP_BG);
        Tooltips.drawLine(g, font, text, x + padX, y + padY, lineH);
    }
}
