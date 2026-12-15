package net.kztmc.mc.cinema.ui.widget;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** 左側に並べる、正方形のボタン。背景は描かず(パネルの背景の上に載る)、押せる場所を、ホバーで見せる */
public class DockButton extends AbstractWidget {
    private final String tooltip;
    // パーツ(人型のシルエット: 頭・腕・体・脚)
    public static final Icon PARTS = (g, x, y, s, c) -> {
        int u = Math.max(1, s / 10);
        int cx = x + s / 2;
        int top = y + (s - u * 8) / 2;
        Theme.fill(g, cx - u, top, cx + u, top + u * 2, c);                                   // 頭
        Theme.fill(g, cx - u * 3, top + u * 2 + 1, cx + u * 3, top + u * 3 + 1, c);           // 腕
        Theme.fill(g, cx - u, top + u * 2 + 1, cx + u, top + u * 5 + 1, c);                   // 体
        Theme.fill(g, cx - u, top + u * 5 + 1, cx, top + u * 7 + 1, c);                       // 左脚
        Theme.fill(g, cx + 1, top + u * 5 + 1, cx + u, top + u * 7 + 1, c);                   // 右脚
    };

    /** アイコンの描き方(x, y は左上、size は一辺) */
    @FunctionalInterface
    public interface Icon {
        void paint(GuiGraphicsExtractor g, int x, int y, int size, int color);
    }

    /** ≡ (メニュー) */
    public static final Icon MENU = (g, x, y, s, c) -> {
        int w = s / 2;
        int h = Math.max(2, s / 12);
        int gap = Math.max(2, s / 6);
        int bx = x + (s - w) / 2;
        int by = y + (s - (h * 3 + gap * 2)) / 2;
        for (int i = 0; i < 3; i++) Theme.fill(g, bx, by + i * (h + gap), bx + w, by + i * (h + gap) + h, c);
    };

    /** — (小さくする) */
    public static final Icon MINIMIZE = (g, x, y, s, c) -> {
        int w = s / 2;
        int h = Math.max(2, s / 10);
        Theme.fill(g, x + (s - w) / 2, y + (s - h) / 2, x + (s + w) / 2, y + (s + h) / 2, c);
    };

    /** 歯車(設定) */
    public static final Icon SETTINGS = (g, x, y, s, c) -> {
        float cx = x + s / 2f;
        float cy = y + s / 2f;
        float rTip = s * 0.30f;    // 歯の先
        float rBody = s * 0.22f;   // 本体
        float rHole = s * 0.10f;   // 中の穴
        int x0 = (int) Math.floor(cx - rTip) - 1;
        int x1 = (int) Math.ceil(cx + rTip) + 1;
        int y0 = (int) Math.floor(cy - rTip) - 1;
        int y1 = (int) Math.ceil(cy + rTip) + 1;

        for (int py = y0; py <= y1; py++) {
            int runStart = Integer.MIN_VALUE;
            for (int px = x0; px <= x1 + 1; px++) {
                boolean on = px <= x1 && gear(px + 0.5f - cx, py + 0.5f - cy, rTip, rBody, rHole);
                if (on && runStart == Integer.MIN_VALUE) {
                    runStart = px;
                } else if (!on && runStart != Integer.MIN_VALUE) {
                    Theme.fill(g, runStart, py, px, py + 1, c);   // 連なった部分を、まとめて1回で描く
                    runStart = Integer.MIN_VALUE;
                }
            }
        }
    };

    private static boolean gear(float dx, float dy, float rTip, float rBody, float rHole) {
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < rHole || d > rTip) return false;
        float angle = (float) Math.atan2(dy, dx);
        float sector = (float) (Math.PI * 2.0 / 8.0);
        // 1歯分の角度を -0.5 ～ 0.5 に正規化
        float t = angle / sector;
        t -= Math.floor(t + 0.5f);
        float a = Math.abs(t);
        // 歯の台形形状
        float toothWidth = 0.29f;
        if (a < toothWidth) return d <= rTip;
        return d <= rBody;
    }

    /** ビデオカメラ(カメラの視点) */
    public static final Icon CAMERA = (g, x, y, s, c) -> {
        int u = Math.max(1, s / 10);
        int cx = x + s / 2;
        int cy = y + s / 2;
        Theme.fill(g, cx - u * 3, cy - u * 2, cx + u, cy + u * 2, c);              // 本体
        Theme.fill(g, cx + u, cy - u / 2 - 1, cx + u * 2, cy + u / 2 + 1, c);      // レンズの根元
        Theme.fill(g, cx + u * 2, cy - u * 3 / 2, cx + u * 3, cy + u * 3 / 2, c);  // レンズ
    };

    private final Icon icon;
    private final Runnable onPress;
    private float hover;

    public DockButton(int x, int y, int size, Icon icon, String tooltip, Runnable onPress) {
        super(x, y, size, size, Component.literal(tooltip));
        this.icon = icon;
        this.onPress = onPress;
        this.tooltip = tooltip;
    }

    /** 地球(ワールド設定): 丸い輪郭と、赤道・子午線 */
    public static final Icon WORLD = (g, x, y, s, c) -> {
        int r = Math.clamp((s - 2) / 2, 1, Math.max(3, s / 4) + 1);
        int cx = x + s / 2;
        int cy = y + s / 2;

        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.round(Math.sqrt((double) r * r - (double) dy * dy));
            int row = cy + dy;

            // Circular outline and the central meridian.
            Theme.fill(g, cx - half, row, cx - half + 1, row + 1, c);
            Theme.fill(g, cx + half, row, cx + half + 1, row + 1, c);
            Theme.fill(g, cx, row, cx + 1, row + 1, c);

            // Equator.
            if (dy == 0) Theme.fill(g, cx - half, row, cx + half + 1, row + 1, c);
        }

        // Shallow curved latitude lines, matching the globe shape in the reference.
        int latitudeWidth = Math.max(2, Math.round(r * 0.78f));
        for (int dx = -latitudeWidth; dx <= latitudeWidth; dx++) {
            float position = dx / (float) latitudeWidth;
            int latitudeOffset = Math.round(r * (0.32f + 0.30f * position * position));
            Theme.fill(g, cx + dx, cy - latitudeOffset, cx + dx + 1, cy - latitudeOffset + 1, c);
            Theme.fill(g, cx + dx, cy + latitudeOffset, cx + dx + 1, cy + latitudeOffset + 1, c);
        }
    };

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean hov = active && isMouseOver(mx, my);
        if (hov) Tooltips.request(this, tooltip);
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        if (hover > 0.02f) {
            Theme.roundRect(g, getX() + 1, getY() + 1, getWidth() - 2, getHeight() - 2,
                    Theme.lerp(Theme.GHOST_HOVER, Theme.SURFACE_HOVER, hover));
        }
        icon.paint(g, getX(), getY(), getWidth(), Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        onPress.run();
        UiSounds.click();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}