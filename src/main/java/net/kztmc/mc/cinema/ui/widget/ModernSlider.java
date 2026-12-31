package net.kztmc.mc.cinema.ui.widget;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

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

/** A slider with the label and value above the track. The step can be set (1 by default). */
public class ModernSlider extends AbstractWidget implements Draggable, TypingSlider {
    private final String label;
    private final String unit;
    private final double min;
    private final double max;
    private final double step;
    private final int decimals;
    private final DoubleConsumer onChange;
    private double value;
    private boolean dragging;
    private DoubleFunction<String> formatter;
    private Double defaultValue;
    private double dragMouseX;

    // ---- Typing the value, only for sliders that called typable() ----
    private static final double CLICK_SLOP = 3.0;   // Up to this distance it counts as a click
    private ModernNumberField field;   // The field on top of the value, only drawn while typing
    private boolean valuePressed;      // The value itself is pressed
    private double valueMoved;

    // Whole numbers
    public ModernSlider(int x, int y, int w, int h, String label, String unit,
                        double min, double max, double value, DoubleConsumer onChange) {
        this(x, y, w, h, label, unit, min, max, 1.0, value, onChange);
    }

    /** step: 0.1 shows one decimal */
    public ModernSlider(int x, int y, int w, int h, String label, String unit,
                        double min, double max, double step, double value, DoubleConsumer onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.unit = unit;
        this.min = min;
        this.max = max;
        this.step = step;
        this.decimals = Math.max(0, (int) Math.ceil(-Math.log10(step) - 1e-9));
        this.onChange = onChange;
        this.value = precise(value);
    }

    /** Clicking the value lets the player type a number. It is only rounded to the shown decimals, not to the step */
    public ModernSlider typable() {
        if (field != null) return this;
        field = new ModernNumberField(getX(), getY(), 1, 1, "", Theme.TEXT, value, v -> {
            double next = precise(v);
            if (next == value) return;
            value = next;
            onChange.accept(value);
        }).range(min, max).dragSpeed(step, step).framed();
        if (decimals == 0) field.integer();
        return this;
    }

    /** Null if nothing is being typed */
    @Override
    public ModernNumberField editingField() {
        return field != null && field.isEditing() ? field : null;
    }

    /** Not for sliders that show names, such as colors */
    boolean canType() {
        return field != null && formatter == null;
    }

    /** The field with the current value, before typing starts */
    ModernNumberField typingField() {
        field.setValueSilently(value);
        return field;
    }

    /** The field that gets the text if the value was clicked, or null */
    ModernNumberField pressedField() {
        return valuePressed ? field : null;
    }

    /** Left edge of the value text */
    private int valueLeft(Font font) {
        return getX() + getWidth() - Theme.u(7) - Theme.textWidth(font, valueText());
    }

    /** Height of the text above the track */
    private int valueH() {
        return Theme.textH() + Theme.u(3);
    }

    private int fieldW() {
        return Math.min(getWidth() / 2, Theme.u(64));
    }

    private boolean overValue(double mx, double my) {
        if (field == null || formatter != null) return false;   // Sliders that show names cannot be typed into
        int right = getX() + getWidth();
        int left = field.isEditing() ? right - fieldW()
                : Math.min(valueLeft(Minecraft.getInstance().font) - Theme.u(3), right - Theme.u(28));
        return mx >= left && mx < right && my >= getY() && my < getY() + valueH();
    }

    /** Rounds to the shown decimals, not to the step */
    private double precise(double v) {
        double p = Math.pow(10, decimals);
        return Mth.clamp(Math.round(v * p) / p, min, max);
    }

    private double snap(double v) {
        double snapped = Math.round((v - min) / step) * step + min;
        return Mth.clamp(snapped, min, max);
    }

    private String valueText() {
        if (formatter != null) return formatter.apply(value);
        return String.format(Locale.ROOT, "%." + decimals + "f", value) + unit;
    }

    private void setFromMouse(double mouseX) {
        int side = Theme.u(7);
        double t = (mouseX - (getX() + side)) / (double) (getWidth() - side * 2);
        t = Mth.clamp(t, 0.0, 1.0);
        double newValue = snap(min + (max - min) * t);

        if (newValue != value) {
            value = newValue;
            onChange.accept(value);
            UiSounds.drag();
        }
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        int side = Theme.u(7);

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), hov || dragging ? Theme.SURFACE_HOVER : Theme.SURFACE);
        boolean changed = isChanged();
        boolean typing = editingField() != null;
        int valueX = typing ? getX() + getWidth() - fieldW() : valueLeft(font);
        String shown = Theme.fit(font, label, Math.max(0, valueX - Theme.u(5) - getX() - side));   // Shorten long names, so they do not overlap the value
        Theme.text(g, font, shown, getX() + side, getY() + Theme.u(3), changed ? Theme.CHANGED : Theme.TEXT_LABEL);
        if (typing) {
            field.setX(valueX);
            field.setY(getY());
            field.setWidth(fieldW());
            field.setHeight(valueH());
            field.extractRenderState(g, mx, my, delta);
        } else {
            if (!dragging && overValue(mx, my)) {
                int left = valueX - Theme.u(3);
                Theme.outline(g, left, getY(), getX() + getWidth() - left, valueH(), Theme.TEXT_DIM);
            }
            Theme.textRight(g, font, valueText(), getX() + getWidth() - side, getY() + Theme.u(3),
                    changed ? Theme.CHANGED : Theme.TEXT);
        }
        if (field != null && hov && !dragging && !typing) {   // The full name if it was cut, and how to reset a changed value
            String tip = shown.equals(label) ? "" : label;
            if (changed) tip += (tip.isEmpty() ? "" : "\n") + Tr.get("cinema.ui.tip.reset");
            Tooltips.request(this, tip);
        }

        int tt = trackThickness();
        int tw = thumbHalf();
        int trackY = trackY();
        int trackL = getX() + side;
        int trackR = getX() + getWidth() - side;
        double t = (value - min) / (max - min);
        int thumbX = trackL + (int) Math.round((trackR - trackL) * t);

        Theme.fill(g, trackL, trackY, trackR, trackY + tt, Theme.BORDER);
        Theme.fill(g, trackL, trackY, thumbX, trackY + tt, Theme.ACCENT);
        int thumbColor = (hov || dragging) ? 0xFFFFFFFF : Theme.ACCENT;
        Theme.fill(g, thumbX - tw, trackY - tw, thumbX + tw, trackY + tt + tw, thumbColor);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        if (Modifiers.shift() && defaultValue != null) {   // Shift+click resets it without moving the handle
            resetToDefault();
            return true;
        }
        valuePressed = overValue(event.x(), event.y());
        if (valuePressed) {   // Start typing on release, unless it was dragged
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

    private int trackThickness() {
        return Math.max(1, Theme.u(2));
    }

    private int thumbHalf() {
        return Math.max(1, Theme.u(2));
    }

    private int trackY() {
        return getY() + getHeight() - Theme.u(6);
    }

    /** Leave the wheel to the panel, or scrolling past a slider would change it */
    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        return false;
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

    public ModernSlider setValueFormatter(DoubleFunction<String> formatter) {
        this.formatter = formatter;
        return this;
    }

    public ModernSlider setDefault(double v) {
        this.defaultValue = v;
        return this;
    }

    private boolean isChanged() {
        return defaultValue != null && Math.abs(value - precise(defaultValue)) > Math.pow(10, -decimals) / 2;
    }

    private void resetToDefault() {
        double d = precise(defaultValue);
        if (d != value) {
            value = d;
            onChange.accept(value);
        }
        UiSounds.click();
    }
}