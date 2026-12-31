package net.kztmc.mc.cinema.ui.panel.left;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Draws a small icon in front of the text of a list row. */
@FunctionalInterface
public interface RowIcon<T> {
    void paint(GuiGraphicsExtractor g, T item, int x, int y, int size);
}