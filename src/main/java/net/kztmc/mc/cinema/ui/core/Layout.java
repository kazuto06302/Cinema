package net.kztmc.mc.cinema.ui.core;

import net.kztmc.mc.cinema.ui.panel.Theme;

/** Sizes of the screen, created on every init. Everything goes through Theme.u(), so it scales with the font size. */
public record Layout(int m, int pad, int gap, int btnH, int sliderH, int th,
                     int panelW, int leftW, int mainW, int leftX, int rightX, int panelY, int panelH) {

    public static Layout of(int screenW, int screenH) {
        int th = Theme.textH();
        int m = Theme.u(6);
        int pad = Math.max(Theme.u(6), Theme.cardPad() + 3);
        int gap = Theme.rowGap(4);   // Includes the row spacing setting
        int btnH = Math.max(th + 3, Theme.u(14));
        int sliderH = th + Theme.u(11);

        // Leave room between the side panels for the back button of the right panel and a margin
        int backReserve = Theme.u(26) + gap;
        int avail = screenW - m * 3 - backReserve;

        int leftW = Theme.u(210);
        int panelW = Theme.u(280);
        if (leftW + panelW > avail) {
            // Shrink both by the same ratio if they do not fit
            float k = Math.max(0.1f, (float) avail / (leftW + panelW));
            leftW = Math.max(1, Math.round(leftW * k));
            panelW = Math.max(1, avail - leftW);
        }

        // In compact mode it is just wide enough for one column of icons
        int mainW = CinemaState.npcCompact ? Math.min(leftW, pad * 2 + Theme.u(32)) : leftW;

        return new Layout(m, pad, gap, btnH, sliderH, th, panelW, leftW, mainW, m, screenW - panelW - m, m, screenH - m * 2);
    }
}