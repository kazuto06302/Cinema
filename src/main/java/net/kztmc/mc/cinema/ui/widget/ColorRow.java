package net.kztmc.mc.cinema.ui.widget;

import java.util.function.IntSupplier;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A row for choosing a color. Looks like ModernCheckbox, with the current color in the square. Clicking calls onPress. */
public class ColorRow extends AbstractWidget {
    private final String label;
    private final IntSupplier rgb;
    private final Runnable onPress;
    private float hover;

    public ColorRow(int x, int y, int w, int h, String label, IntSupplier rgb, Runnable onPress) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.rgb = rgb;
        this.onPress = onPress;
    }

    /** Same square as in the checkbox. The palette opens next to it */
    public int swatchSize() {
        return Math.max(6, Math.min(getHeight() - Theme.u(6), Theme.u(12)));
    }

    public int swatchX() {
        return getX() + getWidth() - Theme.u(7) - swatchSize();
    }

    public int swatchY() {
        return getY() + (getHeight() - swatchSize()) / 2;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = active && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));

        int pad = Theme.u(7);
        int size = swatchSize();
        Theme.labelWithIcon(g, font, label, getX() + pad, getY() + (getHeight() - Theme.textH()) / 2,
                Theme.TEXT_LABEL, getWidth() - pad * 3 - size);

        int bx = swatchX();
        int by = swatchY();
        Theme.fill(g, bx, by, bx + size, by + size, 0xFF000000 | rgb.getAsInt());
        Theme.outline(g, bx, by, size, size, Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover));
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
