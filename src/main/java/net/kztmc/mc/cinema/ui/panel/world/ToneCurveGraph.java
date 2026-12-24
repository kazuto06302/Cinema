package net.kztmc.mc.cinema.ui.panel.world;

import java.util.List;
import net.kztmc.mc.cinema.ui.core.Draggable;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.Tooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * トーンカーブのグラフ(RGB / R / G / B の切り替え付き)。
 * 何もないところを左クリック=点を足す(そのままドラッグ)、点をドラッグ=動かす、点を右クリック=消す、
 * Shift+チャンネルをクリック=そのチャンネルをまっすぐに戻す。
 */
final class ToneCurveGraph extends AbstractWidget implements Draggable {
    private static final String[] NAMES = {"RGB", "R", "G", "B"};
    private static final int[] COLORS = {0xFFE6E6E6, 0xFFE05555, 0xFF55C855, 0xFF5588F0};

    /** 選んでいるチャンネル(パネルを作り直しても、そのまま) */
    private static int channel;

    private final Runnable onChange;
    private int dragIndex = -1;
    private int hoverIndex = -1;
    private double dragX, dragY;

    ToneCurveGraph(int x, int y, int w, int h, Runnable onChange) {
        super(x, y, w, h, Component.literal("Tone curve"));
        this.onChange = onChange;
    }

    /** グラフ全体の高さ(幅 w のとき) */
    static int heightFor(int w) {
        return tabH() + pad() + (w - pad() * 2) + pad();
    }

    private static int pad() {
        return Theme.u(4);
    }

    private static int tabH() {
        return Theme.textH() + Theme.u(4);
    }

    private int plotL() {
        return getX() + pad();
    }

    private int plotT() {
        return getY() + tabH() + pad();
    }

    private int plotW() {
        return getWidth() - pad() * 2;
    }

    private int plotH() {
        return plotW();
    }

    private int sx(float x) {
        return plotL() + Math.round(x * (plotW() - 1));
    }

    private int sy(float y) {
        return plotT() + Math.round((1f - y) * (plotH() - 1));
    }

    private float fx(double mx) {
        return (float) Mth.clamp((mx - plotL()) / (double) (plotW() - 1), 0.0, 1.0);
    }

    private float fy(double my) {
        return (float) Mth.clamp(1.0 - (my - plotT()) / (double) (plotH() - 1), 0.0, 1.0);
    }

    private int hit() {
        return Math.max(5, Theme.u(4));
    }

    private int pointAt(double mx, double my) {
        List<float[]> l = ToneCurve.points(channel);
        int best = -1;
        double bestD = hit() * (double) hit();
        for (int i = 0; i < l.size(); i++) {
            double dx = sx(l.get(i)[0]) - mx, dy = sy(l.get(i)[1]) - my;
            double d = dx * dx + dy * dy;
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private boolean inPlot(double mx, double my) {
        return mx >= plotL() - hit() / 2.0 && mx < plotL() + plotW() + hit() / 2.0
                && my >= plotT() - hit() / 2.0 && my < plotT() + plotH() + hit() / 2.0;
    }

    private static int alpha(int color, int a) {
        return (a << 24) | (color & 0xFFFFFF);
    }

    private void curve(GuiGraphicsExtractor g, int c, int color, int thick) {
        int w = plotW();
        int prev = sy(ToneCurve.eval(c, 0f));
        for (int px = 0; px < w; px++) {
            int cur = sy(ToneCurve.eval(c, px / (float) (w - 1)));
            int y0 = Math.min(prev, cur), y1 = Math.max(prev, cur);
            Theme.fill(g, plotL() + px, y0, plotL() + px + 1, y1 + thick, color);
            prev = cur;
        }
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), Theme.SURFACE);
        hoverIndex = isMouseOver(mx, my) && inPlot(mx, my) ? pointAt(mx, my) : -1;

        // チャンネルの切り替え
        int cellW = (getWidth() - pad() * 2) / NAMES.length;
        for (int c = 0; c < NAMES.length; c++) {
            int cx = getX() + pad() + c * cellW;
            boolean sel = c == channel;
            if (sel) Theme.fill(g, cx, getY() + Theme.u(2), cx + cellW, getY() + tabH(), Theme.SELECTED);
            Theme.textCentered(g, font, NAMES[c], cx + cellW / 2, getY() + Theme.u(2) + Theme.u(1) + 1,
                    sel ? COLORS[c] : alpha(COLORS[c], 0x99));
            if (!ToneCurve.isDefault(c)) {   // 変えているチャンネルの印
                int d = Math.max(1, Theme.u(1));
                Theme.fill(g, cx + cellW - d - 2, getY() + Theme.u(2) + 2, cx + cellW - 2, getY() + Theme.u(2) + 2 + d, COLORS[c]);
            }
        }

        // チャンネルの上では、Shift+クリックの使い方を、ツールチップで知らせる
        if (isMouseOver(mx, my) && my < getY() + tabH()) Tooltips.request(this, Tr.get("cinema.ui.render.curve.tab.tip"));

        // グラフ
        int L = plotL(), T = plotT(), W = plotW(), H = plotH();
        Theme.fill(g, L, T, L + W, T + H, 0xFF101010);
        for (int k = 1; k < 4; k++) {   // 4等分の線
            int gx = L + (W - 1) * k / 4, gy = T + (H - 1) * k / 4;
            Theme.fill(g, gx, T, gx + 1, T + H, Theme.BORDER);
            Theme.fill(g, L, gy, L + W, gy + 1, Theme.BORDER);
        }
        Theme.outline(g, L - 1, T - 1, W + 2, H + 2, Theme.PANEL_BORDER);
        for (int px = 0; px < W; px++) {   // 何も変えない線(斜め)
            int py = sy(px / (float) (W - 1));
            Theme.fill(g, L + px, py, L + px + 1, py + 1, alpha(0xFFFFFF, 0x40));
        }
        int thick = Math.max(1, Theme.u(1));
        for (int c = 0; c < ToneCurve.CHANNELS; c++) {   // 選んでいないチャンネルは、薄く
            if (c != channel && !ToneCurve.isDefault(c)) curve(g, c, alpha(COLORS[c], 0x55), thick);
        }
        curve(g, channel, COLORS[channel], thick);

        List<float[]> l = ToneCurve.points(channel);
        int hs = Math.max(2, Theme.u(2));
        for (int i = 0; i < l.size(); i++) {
            int px = sx(l.get(i)[0]), py = sy(l.get(i)[1]);
            boolean on = i == dragIndex || (dragIndex < 0 && i == hoverIndex);
            Theme.fill(g, px - hs - 1, py - hs - 1, px + hs + 2, py + hs + 2, 0xFF000000);
            Theme.fill(g, px - hs, py - hs, px + hs + 1, py + hs + 1, on ? 0xFFFFFFFF : COLORS[channel]);
        }

        // 触っている点の、入力 → 出力(0..255)
        int shown = dragIndex >= 0 ? dragIndex : hoverIndex;
        if (shown >= 0 && shown < l.size()) {
            String t = Math.round(l.get(shown)[0] * 255) + " \u2192 " + Math.round(l.get(shown)[1] * 255);
            Theme.text(g, font, t, L + Theme.u(2), T + Theme.u(2), Theme.TEXT);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !isMouseOver(event.x(), event.y())) return false;
        double mx = event.x(), my = event.y();
        if (my < getY() + tabH()) {   // チャンネルの切り替え
            if (!Theme.isClick(event.button())) return false;
            int cellW = (getWidth() - pad() * 2) / NAMES.length;
            int c = (int) Math.floor((mx - (getX() + pad())) / cellW);
            if (c < 0 || c >= NAMES.length) return false;
            if (Modifiers.shift()) {
                if (!ToneCurve.isDefault(c)) {
                    ToneCurve.reset(c);
                    onChange.run();
                }
            }
            channel = c;
            UiSounds.click();
            return true;
        }
        if (!inPlot(mx, my)) return false;
        int hit = pointAt(mx, my);
        if (Theme.isRightClick(event.button())) {
            if (hit >= 0 && ToneCurve.remove(channel, hit)) {
                hoverIndex = -1;
                UiSounds.click();
                onChange.run();
            }
            return true;
        }
        if (!Theme.isClick(event.button())) return false;
        if (hit < 0) {
            hit = ToneCurve.add(channel, fx(mx), fy(my));
            if (hit < 0) {
                UiSounds.deny();
                return true;
            }
            onChange.run();
        }
        dragIndex = hit;
        dragX = mx;
        dragY = my;
        UiSounds.click();
        return true;
    }

    private void dragTo(double mx, double my) {
        if (dragIndex < 0 || dragIndex >= ToneCurve.points(channel).size()) return;
        ToneCurve.move(channel, dragIndex, fx(mx), fy(my));
        onChange.run();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragIndex < 0) return false;
        dragX = event.x();
        dragY = event.y();
        dragTo(dragX, dragY);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragIndex < 0) return false;
        dragIndex = -1;
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (dragIndex < 0) return;
        dragX += dx;
        dragY += dy;
        dragTo(dragX, dragY);
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        dragIndex = -1;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
