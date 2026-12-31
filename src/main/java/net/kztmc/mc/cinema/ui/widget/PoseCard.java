package net.kztmc.mc.cinema.ui.widget;

import java.util.function.BiConsumer;
import net.kztmc.mc.cinema.entity.PosePresets;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

/** The card of a pose preset, with a gray body above the name. The image is computed from the angles (PosePreview). */
public class PoseCard extends AbstractWidget {
    private static final float LABEL_SCALE = 0.65f;
    private static final int IMAGE_W = 128;   // Ratio of the image
    private static final int IMAGE_H = 160;

    private final PosePresets.Preset preset;
    private final String label;
    private final Runnable onPress;
    private BiConsumer<Integer, Integer> onMenu;   // Right-click, with its position
    private float hover;

    public PoseCard(int x, int y, int w, int h, PosePresets.Preset preset, String label, Runnable onPress) {
        super(x, y, w, h, Component.literal(label));
        this.preset = preset;
        this.label = label;
        this.onPress = onPress;
    }

    public PoseCard setOnMenu(BiConsumer<Integer, Integer> onMenu) {
        this.onMenu = onMenu;
        return this;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = active && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));
        Theme.outline(g, getX(), getY(), getWidth(), getHeight(), Theme.lerp(Theme.BORDER, Theme.ACCENT, hover));

        int textH = Math.round(Theme.textH() * LABEL_SCALE);
        int pad = Math.max(2, Theme.u(3));
        int h = Math.max(1, getHeight() - textH - pad * 3);
        int w = Math.min(getWidth() - pad * 2, Math.round(h * (float) IMAGE_W / IMAGE_H));
        h = Math.round(w * (float) IMAGE_H / IMAGE_W);
        // Created in real pixels to stay sharp
        double gui = Minecraft.getInstance().getWindow().getGuiScale();
        int tw = Math.max(1, (int) Math.round(w * gui));
        int th = Math.max(1, (int) Math.round(h * gui));
        g.blit(RenderPipelines.GUI_TEXTURED, PosePreview.of(preset, tw, th), getX() + (getWidth() - w) / 2, getY() + pad,
                0f, 0f, w, h, tw, th, tw, th, Theme.faded(0xFFFFFFFF));
        String shown = Theme.fit(font, label, getWidth() - Theme.u(4), LABEL_SCALE);
        Theme.textCentered(g, font, shown, getX() + getWidth() / 2, getY() + getHeight() - textH - pad,
                Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover), LABEL_SCALE);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (onMenu != null && active && visible && Theme.isRightClick(event.button()) && isMouseOver(event.x(), event.y())) {
            UiSounds.tab();
            onMenu.accept((int) event.x(), (int) event.y());
            return true;
        }
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        UiSounds.click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
