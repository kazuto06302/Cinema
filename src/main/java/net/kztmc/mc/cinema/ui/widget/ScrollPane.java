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
 * A vertical scroll container. It holds its widgets itself, so they are not children of the screen.
 * It clips them while drawing, and clicks outside of its area do not reach them.
 */
public class ScrollPane extends AbstractWidget implements Draggable {
    private final ScrollFade fade = new ScrollFade();
    /** Draws the background that scrolls along, inside the clip and before the widgets */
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
    private AbstractWidget innerFocus;   // The input inside that gets the keys
    private boolean locked;
    private Predicate<AbstractWidget> lockExempt = w -> false;

    public ScrollPane(int x, int y, int w, int h) {
        super(x, y, w, h, Component.empty());
        this.barW = Theme.u(5);
        this.barX = x + w - barW;
    }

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

    /** Its current y is the position at scroll 0 */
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

    /** Bottom of the content, unscrolled. Call it after adding everything */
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

    /** Null if nothing is being typed */
    public ModernNumberField editingField() {
        for (Item it : items) {
            if (it.widget instanceof ModernNumberField f && f.isEditing()) return f;
            if (it.widget instanceof ModernSlider s && s.editingField() != null) return s.editingField();
        }
        return null;
    }

    /** The input that gets the keys, or null */
    public AbstractWidget focusedChild() {
        return innerFocus;
    }

    /** While locked, widgets get no input except those in lockExempt, but scrolling works */
    public ScrollPane setLocked(boolean locked) {
        this.locked = locked;
        if (locked && innerFocus != null) {
            innerFocus.setFocused(false);
            innerFocus = null;
        }
        return this;
    }

    /** Widgets that work while locked, such as section headings */
    public ScrollPane setLockExempt(Predicate<AbstractWidget> exempt) {
        this.lockExempt = exempt == null ? w -> false : exempt;
        return this;
    }

    /** Commits the current input and moves to the next or previous one. Returns its index, or -1 if there is none */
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

    /** Starts typing in an input and scrolls it into view */
    public void focusInput(int index) {
        List<Item> inputs = inputs();
        if (locked || index < 0 || index >= inputs.size()) return;
        if (innerFocus != null) innerFocus.setFocused(false);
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

    private void layout() {
        int top = getY();
        int bottom = getY() + getHeight();
        for (Item it : items) {
            AbstractWidget w = it.widget;
            w.setY(it.baseY - scroll);
            // Visible if any part is inside. The rest is clipped while drawing
            boolean overlaps = w.getY() + w.getHeight() > top && w.getY() < bottom;
            boolean show = !it.hidden && overlaps;
            w.visible = show;
            w.active = show;
        }
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        // No hover while the cursor is outside
        int hoverY = my >= y && my < y + h ? my : -10000;

        g.enableScissor(x, y, x + w, y + h);
        if (background != null) background.paint(g, scroll);
        if (!locked) {
            for (Item it : items) {
                if (it.widget.visible) it.widget.extractRenderState(g, mx, hoverY, delta);
            }
        } else {
            for (Item it : items) {
                if (it.widget.visible && !lockExempt.test(it.widget)) it.widget.extractRenderState(g, -1, -10000, delta);
            }
            Theme.fill(g, x, y, x + w, y + h, 0x70101319);
            for (Item it : items) {   // Section headings are not darkened
                if (it.widget.visible && lockExempt.test(it.widget)) it.widget.extractRenderState(g, mx, hoverY, delta);
            }
        }
        g.disableScissor();

        float barAlpha = fade.alpha(scroll);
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

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !isMouseOver(event.x(), event.y())) return false;
        boolean click = Theme.isClick(event.button());

        if (click && maxScroll > 0 && event.x() >= barX) {
            drag = Drag.BAR;
            return true;
        }

        for (Item it : items) {
            AbstractWidget w = it.widget;
            if (locked && !lockExempt.test(w)) continue;
            if (!w.visible || !w.active) continue;
            if (!w.mouseClicked(event, doubleClick)) continue;

            // The widget that gets the text. For a slider it is its field, and only if the value was clicked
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

        // Dragging an empty spot scrolls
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

    /** Right after scrolling started, this gets the wheel before sliders and number fields */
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

    /** When the focus moves away, release the input inside, which commits number fields */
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