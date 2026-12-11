package net.kztmc.mc.cinema.ui.widget;

import java.util.function.BooleanSupplier;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** 鍵のボタン(ロック中は、鍵が閉じて、黄色になる)。押すたびに、onToggle が呼ばれる */
public class LockButton extends AbstractWidget {
    private final BooleanSupplier locked;
    private final Runnable onToggle;
    private float hover;

    public LockButton(int x, int y, int size, BooleanSupplier locked, Runnable onToggle) {
        super(x, y, size, size, Component.empty());
        this.locked = locked;
        this.onToggle = onToggle;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean on = locked.getAsBoolean();
        boolean hov = active && isMouseOver(mx, my);
        if (hov) Tooltips.request(this, Tr.get(on ? "cinema.ui.right.unlock" : "cinema.ui.right.lock"));
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));

        int color = on ? Theme.CHANGED : Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover);
        int s = Math.min(getWidth(), getHeight());
        int bw = Math.max(5, s * 11 / 20);       // 本体
        int bh = Math.max(4, s * 8 / 20);
        int bx = getX() + (getWidth() - bw) / 2;
        int by = getY() + getHeight() / 2 - bh / 5;
        int sw = Math.max(3, bw * 3 / 5);        // つる
        int sh = Math.max(3, s * 6 / 20);
        int sx = getX() + (getWidth() - sw) / 2;
        int sy = by - sh + (on ? 0 : -Math.max(2, s / 8));   // 解除中は、つるが持ち上がる

        Theme.fill(g, bx, by, bx + bw, by + bh, color);
        Theme.outline(g, sx, sy, sw, sh + (on ? 1 : 0), color);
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