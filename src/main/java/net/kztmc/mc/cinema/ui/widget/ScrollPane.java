package net.kztmc.mc.cinema.ui.widget;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

import net.kztmc.mc.cinema.ui.core.Draggable;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * 縦にスクロールする入れ物。中のウィジェットは、このクラスが持つ(画面の children には入れない)。
 * 切り取り(enableScissor)は、ModernList などと同じく、自分の描画の中で行う。
 * 範囲の外のクリックは、中のウィジェットに届かない。
 */
public class ScrollPane extends AbstractWidget implements Draggable {
    private final ScrollFade fade = new ScrollFade();
    /** スクロールに合わせて動く背景(セクションの枠・ラベルなど)。切り取りの中で、部品より先に描く */
    @FunctionalInterface
    public interface Painter {
        void paint(GuiGraphicsExtractor g, int scroll);
    }

    private static final class Item {
        final AbstractWidget widget;
        final int baseY;
        boolean hidden;

        Item(AbstractWidget widget, int baseY) {
            this.widget = widget;
            this.baseY = baseY;
        }
    }

    private enum Drag { NONE, CONTENT, BAR }

    private static final long WHEEL_LOCK_MS = 400;

    private final List<Item> items = new ArrayList<>();
    private Painter background;
    private IntConsumer onScroll = v -> {};
    private int barX;
    private int barW;
    private int maxScroll;
    private int scroll;
    private long wheelLockUntil;
    private Drag drag = Drag.NONE;
    private Draggable pressedChild;
    private AbstractWidget innerFocus;   // 中の文字入力欄(キー入力の届け先)
    private boolean locked;
    private Predicate<AbstractWidget> lockExempt = w -> false;

    public ScrollPane(int x, int y, int w, int h) {
        super(x, y, w, h, Component.empty());
        this.barW = Theme.u(5);
        this.barX = x + w - barW;
    }

    // ================= 設定 =================

    public ScrollPane setScrollbar(int x, int w) {
        this.barX = x;
        this.barW = w;
        return this;
    }

    public ScrollPane setBackground(Painter painter) {
        this.background = painter;
        return this;
    }

    public ScrollPane setOnScroll(IntConsumer onScroll) {
        this.onScroll = onScroll == null ? v -> {} : onScroll;
        return this;
    }

    /** 部品を足す。いまの y を、スクロール 0 のときの位置として覚える */
    public <T extends AbstractWidget> T add(T widget) {
        items.add(new Item(widget, widget.getY()));
        return widget;
    }

    public int count() {
        return items.size();
    }

    public AbstractWidget widget(int index) {
        return items.get(index).widget;
    }

    public void setHidden(int index, boolean hidden) {
        items.get(index).hidden = hidden;
    }

    /** 中身の下端(スクロール前の y)を決める。全部足し終わったあとに呼ぶ */
    public void setContentEnd(int end) {
        this.maxScroll = Math.max(0, end - (getY() + getHeight()));
        this.scroll = Mth.clamp(scroll, 0, maxScroll);
        layout();
    }

    public int scroll() {
        return scroll;
    }

    public void setScroll(int value) {
        scroll = Mth.clamp(value, 0, maxScroll);
        layout();
        onScroll.accept(scroll);
    }

    /** いま文字を入力している数値欄(なければ null) */
    public ModernNumberField editingField() {
        for (Item it : items) {
            if (it.widget instanceof ModernNumberField f && f.isEditing()) return f;
            if (it.widget instanceof ModernSlider s && s.editingField() != null) return s.editingField();
        }
        return null;
    }

    /** キー入力を受けている、中の入力欄(なければ null) */
    public AbstractWidget focusedChild() {
        return innerFocus;
    }

    /** true の間は、中の部品(lockExempt 以外)に、クリック・ホイール・キーを渡さない。スクロールだけできる */
    public ScrollPane setLocked(boolean locked) {
        this.locked = locked;
        if (locked && innerFocus != null) {
            innerFocus.setFocused(false);
            innerFocus = null;
        }
        return this;
    }

    /** ロック中でも、触れる部品(セクションの開閉など) */
    public ScrollPane setLockExempt(java.util.function.Predicate<AbstractWidget> exempt) {
        this.lockExempt = exempt == null ? w -> false : exempt;
        return this;
    }

    // ================= Tab での移動 =================

    /** いまの欄を確定して、次(back なら前)の入力欄へ移る。移った欄の番号を返す(欄がなければ -1) */
    public int moveInput(boolean back) {
        if (locked) return -1;
        List<Item> inputs = inputs();
        if (inputs.isEmpty()) return -1;
        int current = -1;
        for (int i = 0; i < inputs.size(); i++) {
            if (InputCycle.isCurrent(inputs.get(i).widget, innerFocus)) current = i;
        }
        int next = InputCycle.step(current, inputs.size(), back);
        focusInput(next);
        return next;
    }

    /** 番号の入力欄で、入力を始める。見えていなければ、見える所までスクロールする */
    public void focusInput(int index) {
        List<Item> inputs = inputs();
        if (locked || index < 0 || index >= inputs.size()) return;
        if (innerFocus != null) innerFocus.setFocused(false);   // 確定
        Item it = inputs.get(index);
        int margin = Theme.u(12);
        int top = it.baseY - getY() - margin;
        int bottom = it.baseY + it.widget.getHeight() - getY() - getHeight() + margin;
        if (scroll > top) setScroll(top);
        else if (scroll < bottom) setScroll(bottom);
        innerFocus = InputCycle.begin(it.widget);
    }

    private List<Item> inputs() {
        List<Item> out = new ArrayList<>();
        for (Item it : items) {
            if (!it.hidden && InputCycle.isInput(it.widget)) out.add(it);
        }
        return out;
    }

    // ================= 配置 =================

    private void layout() {
        int top = getY();
        int bottom = getY() + getHeight();
        for (Item it : items) {
            AbstractWidget w = it.widget;
            w.setY(it.baseY - scroll);
            // 範囲に少しでも掛かっていれば表示する(はみ出しは、描くときに切り取る)
            boolean overlaps = w.getY() + w.getHeight() > top && w.getY() < bottom;
            boolean show = !it.hidden && overlaps;
            w.visible = show;
            w.active = show;
        }
    }

    // ================= 描画 =================

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        // 範囲の外にカーソルがあるときは、ホバーの表示を出さない
        int hoverY = my >= y && my < y + h ? my : -10000;

        g.enableScissor(x, y, x + w, y + h);
        if (background != null) background.paint(g, scroll);
        if (!locked) {
            for (Item it : items) {
                if (it.widget.visible) it.widget.extractRenderState(g, mx, hoverY, delta);
            }
        } else {
            for (Item it : items) {   // ロック中: ホバーを出さず、暗くする
                if (it.widget.visible && !lockExempt.test(it.widget)) it.widget.extractRenderState(g, -1, -10000, delta);
            }
            Theme.fill(g, x, y, x + w, y + h, 0x70101319);
            for (Item it : items) {   // 開閉の見出しは、暗くしない
                if (it.widget.visible && lockExempt.test(it.widget)) it.widget.extractRenderState(g, mx, hoverY, delta);
            }
        }
        g.disableScissor();

        float barAlpha = fade.alpha(scroll);   // 動かしていないときは、消す
        if (maxScroll > 0 && barAlpha > 0f) {
            Theme.fill(g, barX, y, barX + barW, y + h, ScrollFade.scale(0x22FFFFFF, barAlpha));
            Theme.fill(g, barX, thumbY(), barX + barW, thumbY() + thumbH(), ScrollFade.scale(0x88FFFFFF, barAlpha));
        }
    }

    private int thumbH() {
        int view = getHeight();
        int total = view + maxScroll;
        return Math.max(Theme.u(16), getHeight() * view / Math.max(1, total));
    }

    private int thumbY() {
        int free = getHeight() - thumbH();
        return getY() + (maxScroll == 0 ? 0 : free * scroll / maxScroll);
    }

    // ================= マウス =================

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !isMouseOver(event.x(), event.y())) return false;
        boolean click = Theme.isClick(event.button());

        // スクロールバー
        if (click && maxScroll > 0 && event.x() >= barX) {
            drag = Drag.BAR;
            return true;
        }

        // 中の部品
        for (Item it : items) {
            AbstractWidget w = it.widget;
            if (locked && !lockExempt.test(w)) continue;
            if (!w.visible || !w.active) continue;
            if (!w.mouseClicked(event, doubleClick)) continue;

            // 文字を受け取る部品。スライダーは、値を押したときだけ、中の入力欄
            AbstractWidget text = w instanceof ModernTextField || w instanceof ModernNumberField ? w
                    : w instanceof ModernSlider s ? s.pressedField() : null;
            if (innerFocus != null && innerFocus != text) {
                innerFocus.setFocused(false);
                innerFocus = null;
            }
            if (text != null) {
                text.setFocused(true);
                innerFocus = text;
            }
            pressedChild = w instanceof Draggable d ? d : null;
            return true;
        }

        // 部品のない所: ここからのドラッグで、スクロールする
        if (!click) return false;
        if (innerFocus != null) {
            innerFocus.setFocused(false);
            innerFocus = null;
        }
        drag = Drag.CONTENT;
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (pressedChild != null) {
            pressedChild.dragBy(dx, dy);
            return;
        }
        if (drag == Drag.BAR) {
            int free = getHeight() - thumbH();
            if (free > 0) setScroll(scroll + (int) Math.round(dy * maxScroll / free));
        } else if (drag == Drag.CONTENT) {
            setScroll(scroll - (int) Math.round(dy));
            wheelLockUntil = System.currentTimeMillis() + WHEEL_LOCK_MS;
        }
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        Draggable child = pressedChild;
        pressedChild = null;
        drag = Drag.NONE;
        if (child != null) child.dragEnd(mouseX, mouseY);
    }

    /** ホイール: スクロールしはじめた直後は、中の部品(スライダー・数値欄)より、こちらが先に受ける */
    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (!active || !visible || !isMouseOver(mx, my)) return false;
        if (!locked && System.currentTimeMillis() >= wheelLockUntil) {
            for (Item it : items) {
                if (it.widget.visible && it.widget.active && it.widget.mouseScrolled(mx, my, scrollX, scrollY)) return true;
            }
        }
        if (maxScroll <= 0 || scrollY == 0) return false;
        setScroll(scroll - (int) Math.round(scrollY * Theme.u(24)));
        wheelLockUntil = System.currentTimeMillis() + WHEEL_LOCK_MS;
        return true;
    }

    // ================= キー・フォーカス =================

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (locked) return false;
        return innerFocus != null && innerFocus.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (locked) return false;
        return innerFocus != null && innerFocus.charTyped(event);
    }

    /** 画面のフォーカスがほかへ移ったら、中の入力欄も外す(数値欄は、ここで確定される) */
    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused && innerFocus != null) {
            innerFocus.setFocused(false);
            innerFocus = null;
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}