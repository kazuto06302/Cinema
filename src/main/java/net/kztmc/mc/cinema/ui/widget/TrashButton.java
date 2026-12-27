package net.kztmc.mc.cinema.ui.widget;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** ゴミ箱のボタン(削除)。ホバーで赤くなる。押せないとき(ロック中)は、薄くする */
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
        int bw = Math.max(5, s * 9 / 20) | 1;    // 本体の幅(中央に線を置けるように、奇数)
        int bh = Math.max(5, s * 9 / 20);
        int bx = getX() + (getWidth() - bw) / 2;
        int by = getY() + (getHeight() - (bh + 3)) / 2 + 3;   // 取っ手・ふた(本体の上の3px)も含めて、中央にする
        Theme.fill(g, bx - 1, by - 2, bx + bw + 1, by - 1, color);               // ふた
        Theme.fill(g, bx + bw / 2 - 1, by - 3, bx + bw / 2 + 2, by - 2, color);  // 取っ手
        Theme.outline(g, bx, by, bw, bh, color);                                 // 本体
        Theme.fill(g, bx + bw / 2, by + 2, bx + bw / 2 + 1, by + bh - 2, color); // 中の線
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
