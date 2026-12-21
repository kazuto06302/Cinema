package net.kztmc.mc.cinema.ui.core;

import net.kztmc.mc.cinema.ui.panel.Theme;

/**
 * 画面の寸法(init のたびに作る)。すべて Theme.u() 経由で、文字サイズ(Theme.FONT_PX)に連動して縮む。
 * 左右のパネルと下のパネルが、同じ寸法を使う。
 */
public record Layout(int m, int pad, int gap, int btnH, int sliderH, int th,
                     int panelW, int leftW, int mainW, int leftX, int rightX, int panelY, int panelH) {

    public static Layout of(int screenW, int screenH) {
        int th = Theme.textH();
        int m = Theme.u(6);
        int pad = Math.max(Theme.u(6), Theme.cardPad() + 3);
        int gap = Theme.rowGap(4);   // 行間: 設定の倍率つき
        int btnH = Math.max(th + 3, Theme.u(14));
        int sliderH = th + Theme.u(11);

        // 左右パネルの間には、右パネルの「←」ボタン(幅 u(26) + 隙間)と、左パネルとの余白 m を空ける
        int backReserve = Theme.u(26) + gap;
        int avail = screenW - m * 3 - backReserve;

        int leftW = Theme.u(210);
        int panelW = Theme.u(280);
        if (leftW + panelW > avail) {
            // 収まらないときは、同じ割合で縮める
            float k = Math.max(0.1f, (float) avail / (leftW + panelW));
            leftW = Math.max(1, Math.round(leftW * k));
            panelW = Math.max(1, avail - leftW);
        }

        // メインの左パネル: コンパクトのときは、アイコンが一列に並ぶだけの細さ
        int mainW = CinemaState.npcCompact ? Math.min(leftW, pad * 2 + Theme.u(32)) : leftW;

        return new Layout(m, pad, gap, btnH, sliderH, th, panelW, leftW, mainW, m, screenW - panelW - m, m, screenH - m * 2);
    }
}