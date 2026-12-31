package net.kztmc.mc.cinema.ui.core;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** What CinemaScreen needs from the panels on the right */
public interface ScrollPanel {
    boolean contains(double mx, double my);

    boolean mouseScrolled(double mx, double my, double scrollY);

    boolean wheelLocked(double mx, double my);

    boolean beginDragScroll(double mx, double my);

    boolean isDragScrolling();

    void dragScrollBy(double dy);

    void endDragScroll();

    void extractScrollItems(GuiGraphicsExtractor g, int mx, int my, float delta);

    /** Inside the panel but outside of the part that scrolls */
    boolean outsideScrollBand(double mx, double my);

    void setScrollItemsActive(boolean on);
}