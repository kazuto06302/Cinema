package net.kztmc.mc.cinema.ui.widget;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The delete button. Red while hovered, faded while disabled. */
public class TrashButton extends AbstractWidget {
    private final String tooltip;
    private final Runnable onPress;
    private float hover;

    public TrashButton(int x, int y, int size, String tooltip, Runnable onPress) {
        super(x, y, size, size, Component.literal(tooltip));
        this.tooltip = tooltip;
        this.onPress = onPress;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean hov = active && isMouseOver(mx, my);
        if (hov) Tooltips.request(this, tooltip);
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.DANGER_DIM, hover));
        int color = active ? Theme.lerp(0xFFE06A70, 0xFFFFFFFF, hover) : (Theme.TEXT_DIM & 0x00FFFFFF) | 0x59000000;

        int s = Math.min(getWidth(), getHeight());
        int bw = Math.max(5, s * 9 / 20) | 1;    // An odd width, so the line can be centered
        int bh = Math.max(5, s * 9 / 20);
        int bx = getX() + (getWidth() - bw) / 2;
        int by = getY() + (getHeight() - (bh + 3)) / 2 + 3;   // Center it together with the lid and the handle, which are 3 px above the body
        Theme.fill(g, bx - 1, by - 2, bx + bw + 1, by - 1, color);
        Theme.fill(g, bx + bw / 2 - 1, by - 3, bx + bw / 2 + 2, by - 2, color);
        Theme.outline(g, bx, by, bw, bh, color);
        Theme.fill(g, bx + bw / 2, by + 2, bx + bw / 2 + 1, by + bh - 2, color);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        UiSounds.click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
