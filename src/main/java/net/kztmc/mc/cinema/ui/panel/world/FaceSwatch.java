package net.kztmc.mc.cinema.ui.panel.world;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A colored strip to the left of the slider that shows the direction */
final class FaceSwatch extends AbstractWidget {
    private final int color;
    private final int index;

    FaceSwatch(int x, int y, int w, int h, int color, int index) {
        super(x, y, w, h, Component.empty());
        this.color = color;
        this.index = index;
        this.active = false;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (index >= 0 && FaceOverlay.hoverRule() == index) {   // The face below the cursor matches this rule
            int pad = Math.max(2, Theme.u(1));
            Theme.roundRect(g, getX() - pad, getY() - pad, getWidth() + pad * 2, getHeight() + pad * 2, Theme.CHANGED);
        }
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), color);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
