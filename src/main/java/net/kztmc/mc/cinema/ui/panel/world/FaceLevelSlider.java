package net.kztmc.mc.cinema.ui.panel.world;

import java.util.function.DoubleConsumer;
import net.kztmc.mc.cinema.ui.core.Draggable;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernNumberField;
import net.kztmc.mc.cinema.ui.widget.TypingSlider;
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
final class FaceLevelSlider extends AbstractWidget implements Draggable, TypingSlider {
    private static final int MIN = -100, MAX = 100, STEP = 5;

    private final String label;
    private final DoubleConsumer onChange;
    private int value;
    private boolean dragging;
    private double dragMouseX;

    // 値を押して、数値を入力する(ModernSlider と同じ)
    private static final double CLICK_SLOP = 3.0;
    private final ModernNumberField field;
    private boolean valuePressed;
    private double valueMoved;

    FaceLevelSlider(int x, int y, int w, int h, String label, int value, DoubleConsumer onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.value = snap(value);
        this.onChange = onChange;
        this.field = new ModernNumberField(x, y, 1, 1, "", Theme.TEXT, this.value, v -> {
            int n = (int) Mth.clamp(Math.round(v), MIN, MAX);
            if (n == this.value) return;
            this.value = n;
            this.onChange.accept(n);
        }).range(MIN, MAX).dragSpeed(1, 1).framed().integer();
    }

    @Override
    public ModernNumberField editingField() {
        return field.isEditing() ? field : null;
    }

    private int valueH() {
        return Theme.textH() + Theme.u(3);
    }

    private int fieldW() {
        return Math.min(getWidth() / 2, Theme.u(64));
    }

    private boolean overValue(double mx, double my) {
        int right = getX() + getWidth();
        int textLeft = right - side() - Theme.textWidth(Minecraft.getInstance().font, valueText());
        int left = field.isEditing() ? right - fieldW() : Math.min(textLeft - Theme.u(3), right - Theme.u(28));
        return mx >= left && mx < right && my >= getY() && my < getY() + valueH();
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

    /** 両端の丸と、つまみが、はみ出さないように、トラックの端を、その分だけ内側にする */
    private int edge() {
        return Math.max(1, Theme.u(2)) + 1;   // つまみの半幅(ModernSlider と同じ)の分
    }

    private int trackL() {
        return getX() + side() + edge();
    }

    private int trackR() {
        return getX() + getWidth() - side() - edge();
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
        if (field.isEditing()) {
            field.setX(getX() + getWidth() - fieldW());
            field.setY(getY());
            field.setWidth(fieldW());
            field.setHeight(valueH());
            field.extractRenderState(g, mx, my, delta);
        } else {
            if (!dragging && overValue(mx, my)) {   // 押せることが分かるように、枠を出す
                int left = getX() + getWidth() - side - Theme.textWidth(font, valueText()) - Theme.u(3);
                Theme.outline(g, left, getY(), getX() + getWidth() - left, valueH(), Theme.TEXT_DIM);
            }
            Theme.textRight(g, font, valueText(), getX() + getWidth() - side, getY() + Theme.u(3), Theme.TEXT);
        }

        int tt = Math.max(1, Theme.u(2));        // トラックの太さ(ModernSlider と同じ)
        int tw = Math.max(1, Theme.u(2));        // つまみの半幅(ModernSlider と同じ)
        int cy = trackY() + tt / 2;
        int L = trackL(), R = trackR();
        int mid = xOf(0);
        int thumb = xOf(value);
        int endR = Math.max(1, Theme.u(1));      // 両端とまん中の丸
        int line = 0xFFAAAAAA;                   // 端の丸の縁の色(まん中の丸の色にも使う)

        Theme.fill(g, L, trackY(), R, trackY() + tt, Theme.BORDER);
        // まん中から、つまみまでを塗る
        Theme.fill(g, Math.min(mid, thumb), trackY(), Math.max(mid, thumb), trackY() + tt, Theme.ACCENT);

        ringDisc(g, L, cy, endR, 0xFF000000, line);   // 左端: 黒
        ringDisc(g, R, cy, endR, 0xFFFFFFFF, line);   // 右端: 明るく
        disc(g, mid, cy, endR, line);                 // まん中: そのまま

        // 現在の値(ModernSlider と同じ四角いつまみ)
        Theme.fill(g, thumb - tw, trackY() - tw, thumb + tw, trackY() + tt + tw, hov || dragging ? 0xFFFFFFFF : Theme.ACCENT);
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
        valuePressed = overValue(event.x(), event.y());
        if (valuePressed) {   // 離したときに、入力を始める(動かしたら、ふつうのドラッグにする)
            valueMoved = 0;
            dragMouseX = event.x();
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
        if (field.isEditing()) field.commitEditing();
        int top = trackY() - Theme.u(4), bottom = trackY() + Theme.u(6);
        if (my < top || my >= bottom) return false;
        set((int) Mth.clamp(value + Math.signum(scrollY) * STEP, MIN, MAX));
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (valuePressed) {
            if (field.isEditing()) return;
            dragMouseX += dx;
            valueMoved += Math.abs(dx);
            if (valueMoved <= CLICK_SLOP) return;
            valuePressed = false;
            field.setFocused(false);
            dragging = true;
            UiSounds.click();
            setFromMouse(dragMouseX);
            return;
        }
        if (!dragging) return;
        dragMouseX += dx;
        setFromMouse(dragMouseX);
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        if (valuePressed) {
            valuePressed = false;
            field.setValueSilently(value);
            field.tap(mouseX);
            UiSounds.click();
        }
        dragging = false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
