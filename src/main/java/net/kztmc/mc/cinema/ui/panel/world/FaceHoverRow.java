package net.kztmc.mc.cinema.ui.panel.world;

import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Shows the direction of the face below the cursor with a color and text. Only while faces are being selected */
final class FaceHoverRow extends AbstractWidget {
    FaceHoverRow(int x, int y, int w, int h) {
        super(x, y, w, h, Component.empty());
        this.active = false;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        float[] n = FaceOverlay.hoverNormal();
        int match = FaceOverlay.hoverRule();
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), match >= 0 ? Theme.SELECTED : Theme.CARD);
        int pad = Math.max(2, Theme.u(2));
        int sw = Math.max(4, getHeight() - pad * 2);
        String text;
        if (n == null) {
            Theme.roundRect(g, getX() + pad, getY() + pad, sw, sw, Theme.TEXT_DIM);
            text = Tr.get("cinema.ui.render.face.hover.none");
        } else {
            FaceRules.Rule r = new FaceRules.Rule(n[0], n[1], n[2], 0f);
            Theme.roundRect(g, getX() + pad, getY() + pad, sw, sw, r.color());
            String dir = FaceRules.directionKey(r);
            String name = dir != null ? Tr.get("cinema.ui.render.face.name." + dir)
                    : Tr.get("cinema.ui.render.face.rule.custom", String.format("%.1f", n[0]), String.format("%.1f", n[1]), String.format("%.1f", n[2]));
            text = match >= 0 ? Tr.get("cinema.ui.render.face.hover.rule", name, match + 1)
                    : FaceRules.all().size() >= FaceRules.MAX ? Tr.get("cinema.ui.render.face.hover.full", name)
                    : Tr.get("cinema.ui.render.face.hover.new", name);
        }
        var font = Minecraft.getInstance().font;
        int tx = getX() + pad * 2 + sw;
        Theme.text(g, font, Theme.fit(font, text, getWidth() - (tx - getX()) - pad), tx,
                getY() + (getHeight() - font.lineHeight) / 2, match >= 0 ? Theme.CHANGED : Theme.TEXT);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
