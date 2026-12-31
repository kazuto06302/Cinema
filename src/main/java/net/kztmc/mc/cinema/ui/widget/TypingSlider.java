package net.kztmc.mc.cinema.ui.widget;

/** A slider whose value can be typed after clicking it. Tells the screen which field gets the keys. */
public interface TypingSlider {
    /** Null if nothing is being typed */
    ModernNumberField editingField();
}
