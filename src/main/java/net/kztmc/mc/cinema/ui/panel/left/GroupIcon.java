package net.kztmc.mc.cinema.ui.panel.left;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** グループのアイコン(フォルダ)。閉じている形と、開いている形がある。16×16 の格子を、size に拡大して描く。 */
public final class GroupIcon {
    private GroupIcon() {}

    /** (x, y) から size 四方に、フォルダを描く */
    public static void paint(GuiGraphicsExtractor g, int x, int y, int size, int color, boolean open) {
        if (open) {
            paintOpen(g, x, y, size, color);
            return;
        }

        int dark = Theme.lerp(color, 0xFF000000, 0.30f);    // 奥の板
        int light = Theme.lerp(color, 0xFFFFFFFF, 0.25f);   // 手前の板

        // 奥の板(耳つき)
        Theme.fill(g, x + r(size, 1), y + r(size, 3), x + r(size, 7), y + r(size, 5) + 1, dark);     // 耳
        Theme.fill(g, x + r(size, 1), y + r(size, 5), x + r(size, 15), y + r(size, 14), dark);       // 奥の板

        // 閉じている: 手前の板が、下の大部分を覆う
        Theme.fill(g, x + r(size, 1), y + r(size, 7), x + r(size, 15), y + r(size, 14), light);
        Theme.fill(g, x + r(size, 1), y + r(size, 7), x + r(size, 15), y + r(size, 7) + Math.max(1, r(size, 1)), color);   // 上の縁
    }

    /**
     * 開いている形。フタ(奥の板)が奥へ倒れて、上が狭い台形に見える。手前の板も、上が狭い台形。
     * 暗い(フタ)→ 中間(中の見える部分)→ 明るい(手前の板)の3段で、奥行きを出す。
     */
    private static void paintOpen(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        int lid = Theme.lerp(color, 0xFF000000, 0.45f);     // 奥の板(フタ): いちばん暗い
        int light = Theme.lerp(color, 0xFFFFFFFF, 0.25f);   // 手前の板: いちばん明るい
        int inner = Theme.lerp(lid, light, 0.45f);          // 中の見える部分: その中間

        // 耳(フタの左上)
        Theme.fill(g, x + r(size, 2), y + r(size, 2), x + r(size, 7), y + r(size, 4) + 1, lid);

        //                    y0   y1   上の左 上の右 下の左 下の右
        trapezoid(g, x, y, size, 4, 11, 2f, 14f, 1f, 15f, lid);              // フタ(上が狭い)
        trapezoid(g, x, y, size, 6, 9, 2.6f, 13.4f, 2.2f, 13.8f, inner);     // フタと手前の板の間の、中の見える部分
        trapezoid(g, x, y, size, 9, 14, 3f, 13f, 1f, 15f, light);            // 手前の板(上が狭い台形)
        trapezoid(g, x, y, size, 9, 10, 3f, 13f, 2.8f, 13.2f, color);        // 手前の板の、上の縁
    }

    /**
     * 台形を、1行ずつ塗る。座標は 16 分の n(小数可)。
     * y0〜y1 の間で、左右の端を、上の値から下の値へ、なめらかに動かす。
     */
    private static void trapezoid(GuiGraphicsExtractor g, int x, int y, int size,
                                  float y0, float y1, float l0, float r0, float l1, float r1, int color) {
        int top = y + Math.round(y0 * size / 16f);
        int bottom = y + Math.round(y1 * size / 16f);
        int rows = Math.max(1, bottom - top);
        for (int i = 0; i < rows; i++) {
            float f = rows == 1 ? 0f : i / (float) (rows - 1);
            int left = x + Math.round(lerp(l0, l1, f) * size / 16f);
            int right = x + Math.round(lerp(r0, r1, f) * size / 16f);
            if (right > left) Theme.fill(g, left, top + i, right, top + i + 1, color);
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