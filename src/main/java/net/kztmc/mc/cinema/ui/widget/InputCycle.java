package net.kztmc.mc.cinema.ui.widget;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.AbstractWidget;

/** Tab / Shift+Tab で、次・前の入力欄へ移るための共通部分。対象は、文字の欄・数値の欄・数値を入力できるスライダー */
public final class InputCycle {
    private InputCycle() {}

    /** 入力できる部品か */
    static boolean isInput(AbstractWidget w) {
        if (w instanceof ModernTextField) return true;
        if (w instanceof ModernNumberField f) return !f.isDisabled();
        return w instanceof ModernSlider s && s.canType();
    }

    /** いま入力している部品か。focused は、文字の届け先になっている欄 */
    static boolean isCurrent(AbstractWidget w, AbstractWidget focused) {
        return w == focused || w instanceof ModernSlider s && s.editingField() != null;
    }

    /** 入力を始める(中身は全選択)。文字の届け先になる欄を返す */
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

    /** 画面に直接置いた部品の中で、次の欄。current は、いま入力している部品(スライダーの欄なら、スライダー) */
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
        return Math.floorMod(current + (back ? -1 : 1), size);   // 端まで行ったら、反対の端へ
    }

    /** next で見つけた欄の入力を始める */
    public static AbstractWidget start(AbstractWidget w) {
        return begin(w);
    }
}
