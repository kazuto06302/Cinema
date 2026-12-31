package net.kztmc.mc.cinema.ui.widget;

import java.util.function.Consumer;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** 選ぶ一覧の1行。左にチェック、その右に名前、右端に補足。選んでいる行は、行ごと色を付ける。どこを押しても切り替わる */
public class SelectRow extends AbstractWidget {
    private final String label;
    private final String info;
    private final Consumer<Boolean> onChange;
    private boolean checked;
    private float hover;

    public SelectRow(int x, int y, int w, int h, String label, String info, boolean checked, Consumer<Boolean> onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.info = info;
        this.checked = checked;
        this.onChange = onChange;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean over = isMouseOver(mx, my);
        hover += ((over ? 1f : 0f) - hover) * 0.35f;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        int on = 0x40000000 | (Theme.ACCENT & 0xFFFFFF);
        Theme.roundRect(g, x, y, w, h, Theme.lerp(checked ? on : 0x0CFFFFFF, checked ? on + 0x20000000 : 0x24FFFFFF, hover));

        int pad = Theme.u(6);
        int box = Math.max(6, Math.min(h - Theme.u(6), Theme.u(10)));
        int by = y + (h - box) / 2;
        if (checked) {
            Theme.fill(g, x + pad, by, x + pad + box, by + box, Theme.ACCENT);
            int in = Math.max(2, box * 3 / 10);
            Theme.fill(g, x + pad + in, by + in, x + pad + box - in, by + box - in, 0xFFFFFFFF);
        } else {
            Theme.outline(g, x + pad, by, box, box, Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover));
        }

        int ty = y + (h - Theme.textH()) / 2;
        int right = x + w - pad;
        int tx = x + pad + box + pad;
        int infoW = Theme.textWidth(font, info);
        // 狭いときは、補足より名前を優先する
        if (infoW > 0 && right - infoW - pad - tx >= Math.min(Theme.textWidth(font, label), Theme.u(70))) {
            Theme.textRight(g, font, info, right, ty, Theme.TEXT_DIM);
            right -= infoW + pad;
        }
        String shown = Theme.fit(font, label, right - tx);
        Theme.text(g, font, shown, tx, ty, checked ? Theme.TEXT_TITLE : Theme.TEXT_LABEL);
        if (over && !shown.equals(label)) Tooltips.request(this, info.isEmpty() ? label : label + "\n" + info);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        checked = !checked;
        UiSounds.click();
        onChange.accept(checked);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
