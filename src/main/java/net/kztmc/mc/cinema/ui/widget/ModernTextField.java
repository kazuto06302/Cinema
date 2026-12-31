package net.kztmc.mc.cinema.ui.widget;

import java.util.function.Consumer;
import java.util.function.IntPredicate;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Single-line text field with a blinking cursor, horizontal scrolling, selection and clipboard shortcuts.
 * Tells SDL to enable text input while it has the focus.
 */
public class ModernTextField extends AbstractWidget {
    private static final int GRAY_BORDER = 0xFF7A7A7A;


    private static final float TEXT_SCALE = 0.9f;

    private String value = "";
    private String hint = "";
    private int maxLength = 64;

    private int cursor;

    /** The fixed end of the selection. Nothing is selected if it equals cursor */
    private int selectionAnchor;

    /** Horizontal scroll in pixels */
    private double scrollPx;

    private Consumer<String> onChange = s -> {};
    private Consumer<String> onEnter = s -> {};
    private Consumer<String> onCommit;    // Called on Enter and when the focus is lost, but only if the text changed
    private String committed = "";        // The last committed text
    private IntPredicate charFilter = cp -> true;

    public ModernTextField(int x, int y, int w, int h) {
        super(x, y, w, h, Component.empty());
    }

    public ModernTextField setHint(String hint) {
        this.hint = hint == null ? "" : hint;
        return this;
    }

    public ModernTextField setMaxLength(int maxLength) {
        this.maxLength = Math.max(0, maxLength);

        if (value.length() > this.maxLength) {
            value = truncate(value, this.maxLength);
            cursor = Math.min(cursor, value.length());
            selectionAnchor = Math.min(selectionAnchor, value.length());
            onChange.accept(value);
        }

        return this;
    }

    /** Does not call onChange */
    public ModernTextField setValue(String value) {
        String text = value == null ? "" : value;

        this.value = truncate(text, maxLength);
        this.cursor = this.value.length();
        this.selectionAnchor = this.cursor;
        this.scrollPx = 0;
        this.committed = this.value;

        return this;
    }

    /** The next typed character replaces it */
    public void selectAll() {
        selectionAnchor = 0;
        cursor = value.length();
    }

    public String getValue() {
        return value;
    }

    public ModernTextField setOnChange(Consumer<String> onChange) {
        this.onChange = onChange == null ? s -> {} : onChange;
        return this;
    }

    public ModernTextField setOnEnter(Consumer<String> onEnter) {
        this.onEnter = onEnter == null ? s -> {} : onEnter;
        return this;
    }

    /** Only when the text is committed, not for every character */
    public ModernTextField setOnCommit(Consumer<String> onCommit) {
        this.onCommit = onCommit;
        return this;
    }

    /** Does nothing if it did not change */
    public void commit() {
        if (onCommit == null || value.equals(committed)) return;
        committed = value;
        onCommit.accept(value);
    }

    public ModernTextField setCharFilter(IntPredicate charFilter) {
        this.charFilter = charFilter == null ? cp -> true : charFilter;
        return this;
    }

    private static String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }

        int end = maxLength;

        // Do not split a UTF-16 surrogate pair
        if (end > 0
                && end < text.length()
                && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }

        return text.substring(0, end);
    }

    private int clampPosition(int position) {
        return Math.max(0, Math.min(position, value.length()));
    }

    private void setCursor(int position, boolean extendSelection) {
        cursor = clampPosition(position);

        if (!extendSelection) {
            selectionAnchor = cursor;
        }
    }

    private int selectionStart() {
        return Math.min(cursor, selectionAnchor);
    }

    private int selectionEnd() {
        return Math.max(cursor, selectionAnchor);
    }

    private boolean hasSelection() {
        return cursor != selectionAnchor;
    }

    private void deleteSelection() {
        if (!hasSelection()) {
            return;
        }

        int start = selectionStart();
        int end = selectionEnd();

        value = value.substring(0, start) + value.substring(end);

        cursor = start;
        selectionAnchor = start;
    }

    private void notifyChanged() {
        onChange.accept(value);
    }

    private float scale() {
        return Theme.fontScale() * TEXT_SCALE;
    }

    private int widthOf(String text) {
        return Math.round(
                Minecraft.getInstance().font.width(text) * scale()
        );
    }

    private int textH() {
        return Math.max(3, Math.round(8 * scale()));
    }

    private int textIndexAt(int position, int direction) {
        position = clampPosition(position);

        if (direction < 0 && position > 0) {
            return value.offsetByCodePoints(position, -1);
        }

        if (direction > 0 && position < value.length()) {
            return value.offsetByCodePoints(position, 1);
        }

        return position;
    }

    @Override
    protected void extractWidgetRenderState(
            GuiGraphicsExtractor g,
            int mx,
            int my,
            float delta
    ) {
        Font font = Minecraft.getInstance().font;

        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();

        boolean focused = isFocused();

        Theme.roundRect(g, x, y, w, h, Theme.SURFACE);

        if (focused) {
            Theme.outline(g, x, y, w, h, Theme.ACCENT);
        } else {
            Theme.outline(g, x, y, w, h, GRAY_BORDER);   // The gray frame shows that it is an input
        }

        int pad = Theme.u(5);
        int innerL = x + pad;
        int innerW = Math.max(1, w - pad * 2);

        cursor = clampPosition(cursor);
        selectionAnchor = clampPosition(selectionAnchor);

        // Scroll the cursor into view
        int cursorPx = widthOf(value.substring(0, cursor));

        if (cursorPx - scrollPx > innerW - 1) {
            scrollPx = cursorPx - innerW + 1;
        }

        if (cursorPx - scrollPx < 0) {
            scrollPx = cursorPx;
        }

        scrollPx = Math.max(0, scrollPx);

        int ty = y + (h - textH()) / 2;
        int textX = innerL - (int) scrollPx;

        g.enableScissor(
                innerL,
                y + 1,
                innerL + innerW,
                y + h - 1
        );

        if (value.isEmpty()) {
            Theme.text(
                    g,
                    font,
                    hint,
                    innerL,
                    ty,
                    Theme.TEXT_NOTE,
                    scale()
            );
        } else {
            if (focused && hasSelection()) {
                int startX = textX
                        + widthOf(value.substring(0, selectionStart()));

                int endX = textX
                        + widthOf(value.substring(0, selectionEnd()));

                Theme.fill(g, 
                        startX,
                        ty - 1,
                        Math.max(startX + 1, endX),
                        ty + textH() + 1,
                        Theme.ACCENT
                );
            }

            Theme.text(
                    g,
                    font,
                    value,
                    textX,
                    ty,
                    Theme.TEXT,
                    scale()
            );
        }

        if (focused && !hasSelection()
                && (System.currentTimeMillis() / 500) % 2 == 0) {

            int cx = innerL + cursorPx - (int) scrollPx;

            Theme.fill(g, 
                    cx,
                    ty - 1,
                    cx + Math.max(1, Theme.u(1)),
                    ty + textH() + 1,
                    Theme.TEXT
            );
        }

        g.disableScissor();
    }

    private void insert(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }

        StringBuilder accepted = new StringBuilder();

        text.codePoints()
                .filter(charFilter)
                .forEach(accepted::appendCodePoint);

        if (accepted.isEmpty() && !hasSelection()) {
            return;
        }

        int start = selectionStart();
        int end = selectionEnd();

        int available = maxLength - (value.length() - (end - start));

        if (available < 0) {
            return;
        }

        String insertion = truncate(accepted.toString(), available);

        value = value.substring(0, start)
                + insertion
                + value.substring(end);

        cursor = start + insertion.length();
        selectionAnchor = cursor;

        notifyChanged();
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (!isActive() || !isFocused()) {
            return false;
        }

        if (!event.isAllowedChatCharacter()) {
            return false;
        }

        insert(event.codepointAsString());

        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!isActive() || !isFocused()) {
            return false;
        }

        /* The numbers below are SDL key codes */
        int key = event.shortcutKey();
        boolean shift = event.hasShiftDown();

        // Backspace
        if (key == 8) {
            if (hasSelection()) {
                deleteSelection();
                notifyChanged();
            } else if (cursor > 0) {
                int previous = textIndexAt(cursor, -1);

                value = value.substring(0, previous)
                        + value.substring(cursor);

                cursor = previous;
                selectionAnchor = cursor;

                notifyChanged();
            }

            return true;
        }

        // Delete
        if (key == 127) {
            if (hasSelection()) {
                deleteSelection();
                notifyChanged();
            } else if (cursor < value.length()) {
                int next = textIndexAt(cursor, 1);

                value = value.substring(0, cursor)
                        + value.substring(next);

                selectionAnchor = cursor;

                notifyChanged();
            }

            return true;
        }

        // Home
        if (key == 1073741898) {
            setCursor(0, shift);
            return true;
        }

        // End
        if (key == 1073741901) {
            setCursor(value.length(), shift);
            return true;
        }

        // Right
        if (key == 1073741903) {
            if (!shift && hasSelection()) {
                setCursor(selectionEnd(), false);
            } else {
                setCursor(textIndexAt(cursor, 1), shift);
            }

            return true;
        }

        // Left
        if (key == 1073741904) {
            if (!shift && hasSelection()) {
                setCursor(selectionStart(), false);
            } else {
                setCursor(textIndexAt(cursor, -1), shift);
            }

            return true;
        }

        if (event.isSelectAll()) {
            selectionAnchor = 0;
            cursor = value.length();
            return true;
        }

        if (event.isCopy()) {
            if (hasSelection()) {
                Minecraft.getInstance().keyboardHandler.setClipboard(
                        value.substring(selectionStart(), selectionEnd())
                );
            }

            return true;
        }

        if (event.isPaste()) {
            insert(Minecraft.getInstance().keyboardHandler.getClipboard());
            return true;
        }

        if (event.isCut()) {
            if (hasSelection()) {
                Minecraft.getInstance().keyboardHandler.setClipboard(
                        value.substring(selectionStart(), selectionEnd())
                );

                deleteSelection();
                notifyChanged();
            }

            return true;
        }

        // Enter and keypad Enter
        if (key == 13 || key == 1073741912) {
            onEnter.accept(value);
            if (onCommit != null) setFocused(false);
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseClicked(
            MouseButtonEvent event,
            boolean doubleClick
    ) {
        if (!isActive()
                || !visible
                || !Theme.isClick(event.button())
                || !isMouseOver(event.x(), event.y())) {
            return false;
        }

        double rel = event.x()
                - (getX() + Theme.u(5))
                + scrollPx;

        int best = value.length();

        for (int i = 0; i <= value.length();) {
            int currentWidth = widthOf(value.substring(0, i));

            if (currentWidth >= rel) {
                if (i > 0) {
                    int previous = textIndexAt(i, -1);
                    int previousWidth = widthOf(value.substring(0, previous));

                    best = rel - previousWidth < currentWidth - rel
                            ? previous
                            : i;
                } else {
                    best = 0;
                }

                break;
            }

            if (i == value.length()) {
                best = value.length();
                break;
            }

            i = textIndexAt(i, 1);
        }

        setCursor(best, false);

        return true;
    }

    @Override
    public void setFocused(boolean focused) {
        if (isFocused() == focused) {
            return;
        }

        super.setFocused(focused);

        Minecraft.getInstance().onTextInputFocusChange(this, focused);
        if (!focused) commit();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
    }
}