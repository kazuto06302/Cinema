package net.kztmc.mc.cinema.ui.widget;

import java.util.function.BooleanSupplier;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** The eye button. Crossed out and yellow while hidden. */
public class HideButton extends AbstractWidget {
    private final BooleanSupplier hidden;
    private final Runnable onToggle;
    private float hover;

    private static final Identifier SHOWN = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/icon/shown.png");
    private static final Identifier HIDDEN = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/icon/hidden.png");
    private long checkedAt;
    private boolean present;
    private String showTip = "cinema.ui.right.show";
    private String hideTip = "cinema.ui.right.hide";

    public HideButton(int x, int y, int size, BooleanSupplier hidden, Runnable onToggle) {
        super(x, y, size, size, Component.empty());
        this.hidden = hidden;
        this.onToggle = onToggle;
    }

    /** Translation keys. show: tooltip while hidden, hide: tooltip while visible */
    public HideButton tooltips(String show, String hide) {
        this.showTip = show;
        this.hideTip = hide;
        return this;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean on = hidden.getAsBoolean();
        boolean hov = active && isMouseOver(mx, my);
        if (hov) Tooltips.request(this, Tr.get(on ? showTip : hideTip));
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));

        int color = on ? Theme.CHANGED : Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover);
        int s = Math.min(getWidth(), getHeight());

        long now = System.currentTimeMillis();
        if (now - checkedAt > 1000) {
            checkedAt = now;
            var rm = Minecraft.getInstance().getResourceManager();
            present = rm.getResource(SHOWN).isPresent() && rm.getResource(HIDDEN).isPresent();
        }
        int size = Math.min(s, 10);
        int ix = getX() + (getWidth() - size) / 2;
        int iy = getY() + (getHeight() - size) / 2;
        if (present) {
            g.blit(RenderPipelines.GUI_TEXTURED, on ? HIDDEN : SHOWN, ix, iy, 0f, 0f,
                    size, size, 16, 16, 16, 16, Theme.faded(color));
            return;
        }
        // Drawn if the image is missing
        int ew = Math.max(6, s * 12 / 20);
        int eh = Math.max(4, s * 7 / 20);
        int ex = getX() + (getWidth() - ew) / 2;
        int ey = getY() + (getHeight() - eh) / 2;
        Theme.outline(g, ex, ey, ew, eh, color);
        Theme.fill(g, ex + ew / 2 - 1, ey + eh / 2 - 1, ex + ew / 2 + 1, ey + eh / 2 + 1, color);
        if (on) {
            for (int i = 0; i < ew; i++) {
                int yy = ey - 1 + i * (eh + 2) / ew;
                Theme.fill(g, ex + i, yy, ex + i + 1, yy + 1, color);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        UiSounds.click();
        onToggle.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
