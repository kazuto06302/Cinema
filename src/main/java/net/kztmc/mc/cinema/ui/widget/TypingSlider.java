package net.kztmc.mc.cinema.ui.widget;

/** 値の所を押して、数値を入力できるスライダー。入力中の欄を、画面(キーの届け先)に教える */
public interface TypingSlider {
    /** いま数値を入力している欄(入力中でなければ null) */
    ModernNumberField editingField();
}
