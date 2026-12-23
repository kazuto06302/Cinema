package net.kztmc.mc.cinema.ui.panel.world;

import java.util.function.DoubleConsumer;
import net.kztmc.mc.cinema.ui.core.Draggable;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * 面のルール用の、左右に動くスライダー(-100 〜 100、刻み 5)。
 * 左端が黒(丸が黒)、まん中が0(そのまま。丸の印)、右端が明るく(丸が白)。つまみは、まん中から離れた分だけ、色が付く。
 * 「変更された」黄色は付けない。Shift+クリックで 0 に戻す。
 */
final class FaceLevelSlider extends AbstractWidget implements Draggable {
    private static final int MIN = -100, MAX = 100, STEP = 5;

    private final String label;
    private final DoubleConsumer onChange;
    private int value;
    private boolean dragging;
    private double dragMouseX;

    FaceLevelSlider(int x, int y, int w, int h, String label, int value, DoubleConsumer onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.value = snap(value);
        this.onChange = onChange;
    }

    private static int snap(double v) {
        return (int) Mth.clamp(Math.round(v / STEP) * STEP, MIN, MAX);
    }

    private String valueText() {
        if (value < 0) return Tr.get("cinema.ui.render.face.level.black", String.valueOf(-value));
        if (value > 0) return Tr.get("cinema.ui.render.face.level.bright", String.valueOf(value));
        return "0%";
    }

    private int side() {
        return Theme.u(7);
    }

    private int trackL() {
        return getX() + side();
    }

    private int trackR() {
        return getX() + getWidth() - side();
    }

    private int trackY() {
        return getY() + getHeight() - Theme.u(6);
    }

    private int xOf(int v) {
        return trackL() + (int) Math.round((trackR() - trackL()) * (v - MIN) / (double) (MAX - MIN));
    }

    private void set(int v) {
        if (v == value) return;
        value = v;
        onChange.accept(value);
        UiSounds.drag();
    }

    private void setFromMouse(double mouseX) {
        double t = Mth.clamp((mouseX - trackL()) / (double) (trackR() - trackL()), 0.0, 1.0);
        set(snap(MIN + (MAX - MIN) * t));
    }

    /** 中心 (cx, cy)、半径 r の塗りつぶした円 */
    private static void disc(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.round(Math.sqrt(Math.max(0.0, r * r + r * 0.4 - dy * dy)));
            Theme.fill(g, cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    /** 輪郭つきの円 */
    private static void ringDisc(GuiGraphicsExtractor g, int cx, int cy, int r, int fill, int ring) {
        disc(g, cx, cy, r, ring);
        disc(g, cx, cy, Math.max(1, r - 1), fill);
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = isMouseOver(mx, my);
        int side = side();
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), hov || dragging ? Theme.SURFACE_HOVER : Theme.SURFACE);
        Theme.text(g, font, label, getX() + side, getY() + Theme.u(3), Theme.TEXT_LABEL);
        Theme.textRight(g, font, valueText(), getX() + getWidth() - side, getY() + Theme.u(3), Theme.TEXT);

        int tt = Math.max(1, Theme.u(2));
        int cy = trackY() + tt / 2;
        int L = trackL(), R = trackR();
        int mid = xOf(0);
        int thumb = xOf(value);
        int endR = Math.max(3, Theme.u(3));      // 両端の丸
        int midR = Math.max(2, Theme.u(2));      // まん中の丸
        int thumbR = Math.max(3, Theme.u(3)) + 1;

        Theme.fill(g, L, trackY(), R, trackY() + tt, Theme.BORDER);
        // まん中から、つまみまでを塗る(黒の側は暗く、明るさの側は白っぽく)
        int fillColor = value < 0 ? 0xFF000000 : 0xFFE8EAF0;
        if (value < 0) {
            Theme.fill(g, thumb, trackY() - 1, mid, trackY() + tt + 1, 0xFFAAAAAA);   // 黒は、暗い背景で見えないので、縁をつける
            Theme.fill(g, thumb, trackY(), mid, trackY() + tt, fillColor);
        } else if (value > 0) {
            Theme.fill(g, mid, trackY(), thumb, trackY() + tt, fillColor);
        }

        ringDisc(g, L, cy, endR, 0xFF000000, 0xFFAAAAAA);          // 左端: 黒
        ringDisc(g, R, cy, endR, 0xFFFFFFFF, 0xFFAAAAAA);          // 右端: 明るく
        ringDisc(g, mid, cy, midR, Theme.SURFACE, 0xFFAAAAAA);     // まん中: そのまま

        int thumbFill = value < 0 ? 0xFF000000 : value > 0 ? 0xFFFFFFFF : Theme.ACCENT;
        ringDisc(g, thumb, cy, thumbR, thumbFill, hov || dragging ? Theme.ACCENT : 0xFFD0D4DC);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        if (Modifiers.shift()) {
            if (value != 0) {
                value = 0;
                onChange.accept(0.0);
            }
            UiSounds.click();
            return true;
        }
        dragging = true;
        dragMouseX = event.x();
        UiSounds.click();
        setFromMouse(event.x());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return false;
        setFromMouse(event.x());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!dragging) return false;
        dragging = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (!active || !visible || !isMouseOver(mx, my) || scrollY == 0) return false;
        int top = trackY() - Theme.u(4), bottom = trackY() + Theme.u(6);
        if (my < top || my >= bottom) return false;
        set((int) Mth.clamp(value + Math.signum(scrollY) * STEP, MIN, MAX));
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (!dragging) return;
        dragMouseX += dx;
        setFromMouse(dragMouseX);
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        dragging = false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
