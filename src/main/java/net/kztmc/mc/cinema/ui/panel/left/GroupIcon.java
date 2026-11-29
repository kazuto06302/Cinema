package net.kztmc.mc.cinema.ui.panel.left;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** グループのアイコン(フォルダ)。閉じている形と、開いている形がある。16×16 の格子を、size に拡大して描く。 */
public final class GroupIcon {
    private GroupIcon() {}

    /** (x, y) から size 四方に、フォルダを描く */
    public static void paint(GuiGraphicsExtractor g, int x, int y, int size, int color, boolean open) {
        int dark = Theme.lerp(color, 0xFF000000, 0.30f);    // 奥の板
        int light = Theme.lerp(color, 0xFFFFFFFF, 0.25f);   // 手前の板

        // 奥の板(耳つき)
        g.fill(x + r(size, 1), y + r(size, 3), x + r(size, 7), y + r(size, 5) + 1, dark);     // 耳
        g.fill(x + r(size, 1), y + r(size, 5), x + r(size, 15), y + r(size, 14), dark);       // 奥の板

        if (!open) {
            // 閉じている: 手前の板が、下の大部分を覆う
            g.fill(x + r(size, 1), y + r(size, 7), x + r(size, 15), y + r(size, 14), light);
            g.fill(x + r(size, 1), y + r(size, 7), x + r(size, 15), y + r(size, 7) + Math.max(1, r(size, 1)), color);   // 上の縁
            return;
        }

        // 開いている: 手前の板が、上は右へ、下は左へずれた平行四辺形
        int top = y + r(size, 7);
        int rows = Math.max(2, r(size, 7));
        for (int t = 0; t < rows; t++) {
            float f = t / (float) (rows - 1);
            int left = x + Math.round(lerp(r(size, 4), r(size, 1), f));
            int right = x + Math.round(lerp(r(size, 16), r(size, 13), f));
            g.fill(left, top + t, right, top + t + 1, t == 0 ? color : light);   // 一番上の行だけ、縁の色
        }
    }

    /** 16 分の n を、size に拡大した長さ */
    private static int r(int size, int n) {
        return Math.round(n * size / 16f);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}