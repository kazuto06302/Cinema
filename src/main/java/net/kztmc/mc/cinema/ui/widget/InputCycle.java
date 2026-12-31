package net.kztmc.mc.cinema.ui.widget;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.AbstractWidget;

/** Shared code for moving between inputs with Tab and Shift+Tab: text fields, number fields and sliders that accept typing */
public final class InputCycle {
    private InputCycle() {}

    static boolean isInput(AbstractWidget w) {
        if (w instanceof ModernTextField) return true;
        if (w instanceof ModernNumberField f) return !f.isDisabled();
        return w instanceof ModernSlider s && s.canType();
    }

    /** focused: the field that gets the typed text */
    static boolean isCurrent(AbstractWidget w, AbstractWidget focused) {
        return w == focused || w instanceof ModernSlider s && s.editingField() != null;
    }

    /** Starts typing with everything selected. Returns the field that gets the text */
    static AbstractWidget begin(AbstractWidget w) {
        if (w instanceof ModernTextField t) {
            t.setFocused(true);
            t.selectAll();
            return t;
        }
        ModernNumberField field = w instanceof ModernSlider s ? s.typingField() : (ModernNumberField) w;
        field.setFocused(true);
        field.beginEditing();
        return field;
    }

    /** The next input among widgets placed directly on a screen. For the field of a slider, the current one is the slider */
    public static AbstractWidget next(List<AbstractWidget> widgets, AbstractWidget focused, boolean back) {
        List<AbstractWidget> inputs = new ArrayList<>();
        int current = -1;
        for (AbstractWidget w : widgets) {
            if (!w.visible || !w.active || !isInput(w)) continue;
            if (isCurrent(w, focused)) current = inputs.size();
            inputs.add(w);
        }
        if (inputs.isEmpty()) return null;
        return inputs.get(step(current, inputs.size(), back));
    }

    static int step(int current, int size, boolean back) {
        if (current < 0) return back ? size - 1 : 0;
        return Math.floorMod(current + (back ? -1 : 1), size);
    }

    /** Starts typing in the input found by next */
    public static AbstractWidget start(AbstractWidget w) {
        return begin(w);
    }
}
