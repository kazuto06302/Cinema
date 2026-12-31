package net.kztmc.mc.cinema.ui.widget;

import java.util.Locale;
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
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Number field, for example for X, Y and Z.
 * Click to type (Enter commits, Esc cancels, clicking elsewhere commits), drag sideways or use the wheel to change the value,
 * with Shift for x10 and Ctrl for x100.
 * Ctrl+A/C/V/X, Shift+arrows and up/down work while typing.
 * With SDL, charTyped only arrives while text input is enabled, so it is switched together with the focus. CinemaScreen passes
 * keys straight to the active field.
 */
public class ModernNumberField extends AbstractWidget implements Draggable {
    private static final double DRAG_PER_PIXEL = 0.05;
    private static final double STEP = 0.1;
    private static final int MAX_LENGTH = 16;
    /** Up to this distance in pixels it counts as a click */
    private static final double CLICK_SLOP = 3.0;

    private static final String ALLOWED = "0123456789.,-";

    private boolean dirty;            // The text was changed. If not, committing writes nothing
    private boolean externalChanged;  // The value was changed from outside while typing
    /**
     * If the value was changed from outside while typing: true keeps the typed value, since typing came last, false keeps the
     * outside value
     */
    private static final boolean TYPED_VALUE_WINS = true;

    // SDL key codes, the same as in ModernTextField. Read with KeyEvent#shortcutKey()
    private static final int K_BACKSPACE = 8;
    private static final int K_RETURN = 13;
    private static final int K_ESCAPE = 27;
    private static final int K_DELETE = 127;
    private static final int K_KP_ENTER = 1073741912;
    private static final int K_RIGHT = 1073741903;
    private static final int K_LEFT = 1073741904;
    private static final int K_DOWN = 1073741905;
    private static final int K_UP = 1073741906;
    private static final int K_HOME = 1073741898;
    private static final int K_END = 1073741901;
    private static final int K_KP_1 = 1073741913;   // Keypad 1 to 9
    private static final int K_KP_0 = 1073741922;
    private static final int K_KP_MINUS = 1073741910;
    private static final int K_KP_PERIOD = 1073741923;

    private final String label;
    private final int labelColor;
    private final DoubleConsumer onChange;
    private double value;

    private boolean editing;
    private String text = "";
    private int cursor;
    private int anchor;   // The fixed end of the selection. Nothing is selected if it equals cursor

    private boolean charEvents;       // Whether charTyped arrives in this environment
    private int pendingKeyChar = -1;  // A character added by a key event. An equal charTyped right after it is ignored

    private boolean pressing;
    private double moved;
    private float hover;
    private boolean framed;
    private Double defaultValue;
    private boolean disabled;
    private double dragPerPixel = DRAG_PER_PIXEL;
    private double wheelStep = STEP;

    private boolean integer;
    private double min = -Double.MAX_VALUE;
    private double max = Double.MAX_VALUE;
    private double step;     // If not 0, values snap to multiples of it
    private double raw;      // The value before snapping, so small movements add up during a drag

    public ModernNumberField(int x, int y, int w, int h, String label, int labelColor, double value, DoubleConsumer onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.labelColor = labelColor;
        this.value = value;
        this.raw = value;
        this.onChange = onChange;
    }

    public double getValue() {
        return value;
    }

    public boolean isEditing() {
        return editing;
    }

    /** Starts typing with everything selected. Call setFocused(true) first */
    public void beginEditing() {
        startEditing();
    }

    /** Called by the screen when something else is clicked */
    public void commitEditing() {
        commit();
    }

    /** As the value field of a slider: starts typing, or moves the cursor if already typing */
    public void tap(double mouseX) {
        if (editing) setCursor(indexAt(mouseX), false);
        else startEditing();
    }

    private String format(double v) {
        return integer ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.2f", v);
    }

    private void change(double v) {
        double c = Math.max(min, Math.min(max, v));
        raw = c;
        if (step > 0) c = Math.max(min, Math.min(max, Math.round(c / step) * step));
        value = Math.round(c * 10000.0) / 10000.0;
        onChange.accept(integer ? (double) Math.round(value) : value);
    }

    private boolean hasSelection() {
        return cursor != anchor;
    }

    private int selStart() {
        return Math.min(cursor, anchor);
    }

    private int selEnd() {
        return Math.max(cursor, anchor);
    }

    private void setCursor(int position, boolean extend) {
        cursor = Math.max(0, Math.min(position, text.length()));
        if (!extend) anchor = cursor;
    }

    private void deleteSelection() {
        if (!hasSelection()) return;
        int start = selStart();
        text = text.substring(0, start) + text.substring(selEnd());
        cursor = start;
        anchor = start;
        dirty = true;
    }

    /** Replaces the selection, or inserts at the cursor */
    private void insert(String raw) {
        StringBuilder accepted = new StringBuilder();
        for (char c : raw.toCharArray()) {
            if (ALLOWED.indexOf(c) >= 0) accepted.append(c == ',' ? '.' : c);
        }
        if (accepted.isEmpty()) return;

        int start = selStart();
        int end = selEnd();
        int room = MAX_LENGTH - (text.length() - (end - start));
        if (room <= 0) return;
        String add = accepted.length() > room ? accepted.substring(0, room) : accepted.toString();

        text = text.substring(0, start) + add + text.substring(end);
        cursor = start + add.length();
        anchor = cursor;
        dirty = true;
    }

    /** Shows no decimals, but keeps them internally while dragging */
    public ModernNumberField integer() {
        this.integer = true;
        return this;
    }

    /** Snaps to multiples of step, whether typed, dragged or scrolled */
    public ModernNumberField step(double step) {
        this.step = step;
        return this;
    }

    public ModernNumberField range(double min, double max) {
        this.min = min;
        this.max = max;
        return this;
    }

    public ModernNumberField framed() {
        this.framed = true;
        return this;
    }

    // perPixel: for dragging, wheel: per notch
    public ModernNumberField dragSpeed(double perPixel, double wheel) {
        this.dragPerPixel = perPixel;
        this.wheelStep = wheel;
        return this;
    }

    /** Other values are yellow and Shift+click resets them */
    public ModernNumberField setDefault(double v) {
        this.defaultValue = v;
        return this;
    }

    /** Grays it out and ignores input */
    public ModernNumberField setDisabled(boolean disabled) {
        this.disabled = disabled;
        if (disabled) {
            cancelEditing();
            pressing = false;
        }
        return this;
    }

    public boolean isDisabled() {
        return disabled;
    }

    private boolean isChanged() {
        return defaultValue != null && Math.abs(value - defaultValue) > 1e-4;
    }

    private void resetToDefault() {
        cancelEditing();
        if (Math.abs(value - defaultValue) > 1e-9) change(defaultValue);
        UiSounds.click();
    }

    private int tx(Font font, String shown) {
        return getX() + getWidth() - Theme.u(7) - Theme.textWidth(font, shown);
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = active && !disabled && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov || editing ? 1f : 0f) - hover) * 0.35f;

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                disabled ? Theme.SURFACE : Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));
        if (editing) {
            Theme.outline(g, getX(), getY(), getWidth(), getHeight(), Theme.ACCENT);
        } else if (framed) {
            Theme.outline(g, getX(), getY(), getWidth(), getHeight(), disabled ? Theme.BORDER : Theme.lerp(Theme.BORDER, Theme.TEXT_DIM, hover));
        }

        boolean changed = isChanged() && !disabled;
        if (hov && changed && !editing && !pressing) Tooltips.request(this, Tr.get("cinema.ui.tip.reset"));   // Only explain resetting for changed fields
        int labelCol = disabled ? Theme.DISABLED : changed ? Theme.CHANGED : labelColor;
        int valueCol = disabled ? Theme.DISABLED : changed ? Theme.CHANGED : Theme.TEXT;

        int ty = getY() + (getHeight() - Theme.textH()) / 2;
        if (!label.isEmpty()) Theme.text(g, font, label, getX() + Theme.u(7), ty, labelCol);

        String shown = editing ? text : format(value);
        int textX = tx(font, shown);

        if (editing && hasSelection()) {
            int sx = textX + Theme.textWidth(font, text.substring(0, selStart()));
            int ex = textX + Theme.textWidth(font, text.substring(0, selEnd()));
            Theme.fill(g, sx, ty - 1, Math.max(sx + 1, ex), ty + Theme.textH() + 1, Theme.ACCENT);
        }
        Theme.text(g, font, shown, textX, ty, valueCol);

        if (editing && !hasSelection() && (System.currentTimeMillis() / 500) % 2 == 0) {
            int cx = textX + Theme.textWidth(font, text.substring(0, Math.min(cursor, text.length())));
            Theme.fill(g, cx, ty - 1, cx + Math.max(1, Theme.u(1)), ty + Theme.textH() + 1, Theme.TEXT);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (disabled) return false;
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        if (Modifiers.shift() && defaultValue != null) {   // Shift+click resets it and does not count as a press
            resetToDefault();
            return true;
        }
        pressing = true;
        moved = 0;
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (disabled || !pressing) return;
        moved += Math.abs(dx);
        if (moved <= CLICK_SLOP) return;
        cancelEditing();
        double oldValue = value;
        change((step > 0 ? raw : value) + dx * dragPerPixel * Modifiers.factor());

        if (value != oldValue) {
            UiSounds.drag();
        }
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        if (pressing && moved <= CLICK_SLOP) {
            if (editing) {
                setCursor(indexAt(mouseX), false);
            } else {
                startEditing();
            }
            UiSounds.click();
        } else if (pressing) {
            UiSounds.click();
        }
        pressing = false;
    }

    /** The character boundary closest to x */
    private int indexAt(double mouseX) {
        Font font = Minecraft.getInstance().font;
        int start = tx(font, text);
        int best = text.length();
        for (int i = 0; i <= text.length(); i++) {
            int px = start + Theme.textWidth(font, text.substring(0, i));
            if (px >= mouseX) {
                if (i > 0) {
                    int prev = start + Theme.textWidth(font, text.substring(0, i - 1));
                    best = mouseX - prev < px - mouseX ? i - 1 : i;
                } else {
                    best = 0;
                }
                break;
            }
        }
        return best;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (disabled) return false;
        if (!active || !visible || !isMouseOver(mouseX, mouseY) || scrollY == 0) return false;
        cancelEditing();
        double oldValue = value;
        change(value + Math.signum(scrollY) * wheelStep * Modifiers.factor());

        if (value != oldValue) {
            UiSounds.drag();
        }

        return true;
    }

    private void startEditing() {
        if (disabled) return;
        Screen screen = Minecraft.getInstance().gui.screen();
        if (screen != null && !isFocused()) screen.setFocused(this);
        editing = true;
        dirty = false;
        externalChanged = false;
        text = format(value);
        anchor = 0;
        cursor = text.length();
        pendingKeyChar = -1;
    }

    private void commit() {
        if (!editing) return;
        editing = false;
        boolean write = dirty && (!externalChanged || TYPED_VALUE_WINS);
        dirty = false;
        externalChanged = false;
        if (!write) return;   // Nothing was typed, or the outside value wins

        double oldValue = value;
        try {
            change(Double.parseDouble(text.replace(',', '.')));
        } catch (NumberFormatException ignored) {
            // Not a number, so keep the old value
        }
        if (value != oldValue) {
            UiSounds.click();
        }
    }

    /** With SDL, charTyped only arrives while text input is enabled */
    @Override
    public void setFocused(boolean focused) {
        if (isFocused() == focused) return;
        if (!focused) commit();   // Clicking elsewhere commits
        super.setFocused(focused);
        Minecraft.getInstance().onTextInputFocusChange(this, focused);
    }

    /** Fallback if charTyped does not arrive: the character for a key code, or -1 */
    private static int charOfKey(int key) {
        if (key >= '0' && key <= '9') return key;
        if (key >= K_KP_1 && key <= K_KP_1 + 8) return '1' + (key - K_KP_1);
        return switch (key) {
            case K_KP_0 -> '0';
            case '.', ',', K_KP_PERIOD -> '.';
            case '-', K_KP_MINUS -> '-';
            default -> -1;
        };
    }

    private double currentValue() {
        try {
            return Double.parseDouble(text.replace(',', '.'));
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    /** Does not call the callback. Keeps the text if the player is typing */
    public void setValueSilently(double v) {
        double rounded = Math.round(v * 10000.0) / 10000.0;
        if (rounded == value) return;
        value = rounded;
        raw = rounded;
        if (!editing) return;

        if (!dirty) {
            // Nothing typed yet, so show the new value and keep everything selected
            text = format(value);
            anchor = 0;
            cursor = text.length();
        } else {
            externalChanged = true;   // Keep the typed text. TYPED_VALUE_WINS decides on commit
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!editing) return false;

        int key = event.shortcutKey();
        boolean shift = event.hasShiftDown();

        if (event.isSelectAll()) {
            anchor = 0;
            cursor = text.length();
            return true;
        }
        if (event.isCopy()) {
            if (hasSelection()) Minecraft.getInstance().keyboardHandler.setClipboard(text.substring(selStart(), selEnd()));
            return true;
        }
        if (event.isPaste()) {
            insert(Minecraft.getInstance().keyboardHandler.getClipboard());
            return true;
        }
        if (event.isCut()) {
            if (hasSelection()) {
                Minecraft.getInstance().keyboardHandler.setClipboard(text.substring(selStart(), selEnd()));
                deleteSelection();
            }
            return true;
        }

        switch (key) {
            case K_RETURN, K_KP_ENTER -> commit();
            case K_ESCAPE -> cancelEditing();
            case K_BACKSPACE -> {
                if (hasSelection()) {
                    deleteSelection();
                } else if (cursor > 0) {
                    text = text.substring(0, cursor - 1) + text.substring(cursor);
                    cursor--;
                    anchor = cursor;
                    dirty = true;
                }
            }
            case K_DELETE -> {
                if (hasSelection()) {
                    deleteSelection();
                } else if (cursor < text.length()) {
                    text = text.substring(0, cursor) + text.substring(cursor + 1);
                    anchor = cursor;
                    dirty = true;
                }
            }
            case K_LEFT -> {
                if (!shift && hasSelection()) setCursor(selStart(), false);
                else setCursor(cursor - 1, shift);
            }
            case K_RIGHT -> {
                if (!shift && hasSelection()) setCursor(selEnd(), false);
                else setCursor(cursor + 1, shift);
            }
            case K_HOME -> setCursor(0, shift);
            case K_END -> setCursor(text.length(), shift);
            case K_UP, K_DOWN -> {
                double factor = event.hasControlDown() ? 100.0 : shift ? 10.0 : 1.0;
                double next = currentValue() + (key == K_UP ? 1 : -1) * wheelStep * factor;
                change(next);
                text = format(value);
                cursor = text.length();
                anchor = cursor;
                dirty = false;
                externalChanged = false;
            }
            default -> {
                // Only use keys if charTyped does not arrive
                int typed = charOfKey(key);
                if (typed >= 0 && !charEvents) {
                    insert(String.valueOf((char) typed));
                    pendingKeyChar = typed;
                }
            }
        }
        return true;   // Other parts of the screen must not get keys while typing
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!editing) return false;
        charEvents = true;
        if (!event.isAllowedChatCharacter()) return true;

        int c = event.codepoint();
        if (c == pendingKeyChar) {   // Already added by the key event
            pendingKeyChar = -1;
            return true;
        }
        insert(event.codepointAsString());
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}

    private void cancelEditing() {
        editing = false;
        dirty = false;
        externalChanged = false;
    }
}