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

/** チェックボックス。左にラベル(先頭の絵文字は、別に描く)、右に四角。オンのときは、四角の中に、塗りつぶした小さい四角が入る。 */
public class ModernCheckbox extends AbstractWidget {
    private final String label;
    private final Consumer<Boolean> onChange;
    private boolean checked;
    private float hover;
    private float checkAnim;   // チェックの度合い 0..1(なめらかに移る)
    private boolean checkInit;
    private long popAt;        // 切り替えた時刻(ミリ秒)
    private static final long POP_MS = 220;

    public ModernCheckbox(int x, int y, int w, int h, String label, boolean checked, Consumer<Boolean> onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.checked = checked;
        this.onChange = onChange;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = active && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;

        // チェックの出入りは、なめらかに(作り直されたときは、その状態から始める)
        float target = checked ? 1f : 0f;
        if (!Theme.animations || !checkInit) {
            checkAnim = target;
            checkInit = true;
        } else {
            checkAnim += (target - checkAnim) * 0.3f;
            if (Math.abs(target - checkAnim) < 0.01f) checkAnim = target;
        }

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));

        int pad = Theme.u(7);
        int size = Math.max(6, Math.min(getHeight() - Theme.u(6), Theme.u(12)));

        // ラベル: 四角と重ならない幅まで(絵文字は別に描くので、文字の位置が、そろう)
        int labelRoom = getWidth() - pad * 3 - size;
        Theme.labelWithIcon(g, font, label, getX() + pad, getY() + (getHeight() - Theme.textH()) / 2,
                Theme.TEXT_LABEL, labelRoom);

        // 右の四角: 外側の枠 + 中の塗りつぶし(中心から広がる)。切り替えた瞬間は、四角がぽんと跳ねる
        int bx = getX() + getWidth() - pad - size;
        int by = getY() + (getHeight() - size) / 2;
        float pop = 1f;
        long since = System.currentTimeMillis() - popAt;
        if (Theme.animations && since >= 0 && since < POP_MS) {
            pop += 0.25f * (float) Math.sin(Math.PI * since / (float) POP_MS);
        }
        boolean popping = pop != 1f;
        if (popping) {
            float cx = bx + size / 2f, cy = by + size / 2f;
            g.pose().pushMatrix();
            g.pose().translate(cx, cy);
            g.pose().scale(pop, pop);
            g.pose().translate(-cx, -cy);
        }
        int off = Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover);
        Theme.outline(g, bx, by, size, size, Theme.lerp(off, Theme.ACCENT, checkAnim));
        int full = Math.max(2, size / 4);                 // 塗りつぶしが完全なときの、内側の余白
        int inset = Math.round(size / 2f - (size / 2f - full) * checkAnim);   // 0 のとき、中心の点
        if (checkAnim > 0.02f && size - inset * 2 >= 1) {
            Theme.fill(g, bx + inset, by + inset, bx + size - inset, by + size - inset, Theme.ACCENT);
        }
        if (popping) g.pose().popMatrix();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        checked = !checked;
        popAt = System.currentTimeMillis();
        UiSounds.click();
        onChange.accept(checked);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}

    /** 外から状態を合わせる(コールバックは呼ばない) */
    public ModernCheckbox setChecked(boolean checked) {
        this.checked = checked;
        return this;
    }
}