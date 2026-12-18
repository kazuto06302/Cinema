package net.kztmc.mc.cinema.ui.widget;

import java.util.function.IntConsumer;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * 色の四角を押すと、手前に重なって開く、カラーパレットの小画面(設定画面と同じ見た目)。
 * 画面(CinemaScreen)が、開いている間の入力と描画を受け持つ。1つだけ開ける。
 */
public final class ColorPopup {
    private ColorPopup() {}

    private static ColorPicker picker;
    private static int popX, popY, popW, popH;
    private static int anchorX, anchorY, anchorW, anchorH;   // 開いた元の四角(押して閉じるときの判定に使う)
    private static Object owner;

    public static boolean isOpen() {
        return picker != null;
    }

    /** 同じ owner で開いていれば閉じる(四角を押すたびに、開閉する) */
    public static void toggle(Object who, int ax, int ay, int aw, int ah, int screenW, int screenH,
                              int rgb, int[] presets, IntConsumer onChange) {
        if (isOpen() && owner == who) {
            close();
            return;
        }
        open(who, ax, ay, aw, ah, screenW, screenH, rgb, presets, onChange);
    }

    public static void open(Object who, int ax, int ay, int aw, int ah, int screenW, int screenH,
                            int rgb, int[] presets, IntConsumer onChange) {
        owner = who;
        anchorX = ax;
        anchorY = ay;
        anchorW = aw;
        anchorH = ah;
        int gap = Math.max(2, Theme.u(4));
        int pad = Math.max(3, Theme.u(6));
        int pickerW = Math.min(Theme.u(170), Math.max(Theme.u(100), screenW - pad * 2 - 4));
        int pickerH = Theme.u(80) + gap + Theme.u(14);
        popW = pickerW + pad * 2;
        popH = pickerH + pad * 2;
        popX = Math.max(2, Math.min(ax + aw - popW, screenW - popW - 2));   // 四角の右端にそろえる(右パネルなので)
        popY = ay + ah + gap;
        if (popY + popH > screenH - 2) popY = Math.max(2, ay - gap - popH);
        picker = new ColorPicker(popX + pad, popY + pad, pickerW, pickerH, rgb, presets, onChange);
    }

    public static void close() {
        picker = null;
        owner = null;
    }

    public static boolean contains(double mx, double my) {
        return isOpen() && mx >= popX && mx < popX + popW && my >= popY && my < popY + popH;
    }

    /** 開いている間のクリック。小画面の中は、パレットへ。外は、閉じる(閉じるだけ。ほかへは渡さない) */
    public static boolean mouseClicked(MouseButtonEvent event) {
        if (!isOpen()) return false;
        if (contains(event.x(), event.y())) {
            picker.mouseClicked(event, false);
        } else {
            close();
        }
        return true;
    }

    public static boolean dragging() {
        return isOpen() && picker.dragging();
    }

    public static void drag(double mx, double my) {
        if (isOpen()) picker.drag(mx, my);
    }

    public static void release() {
        if (isOpen()) picker.release();
    }

    /** 最前面に描く */
    public static void extract(GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (!isOpen()) return;
        g.nextStratum();
        Theme.roundRect(g, popX - 1, popY - 1, popW + 2, popH + 2, Theme.ACCENT);
        Theme.roundRect(g, popX, popY, popW, popH, Theme.POPUP);
        picker.extractRenderState(g, mx, my, delta);
    }
}
