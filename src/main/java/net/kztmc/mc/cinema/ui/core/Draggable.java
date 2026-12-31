package net.kztmc.mc.cinema.ui.core;

/**
 * A widget that is operated by dragging.
 * The vanilla drag handling only accepts button 0, which can differ from the left button here, so CinemaScreen passes drags
 * straight to the pressed widget.
 */
public interface Draggable {
    void dragBy(double dx, double dy);

    /** Counts as a click if the mouse hardly moved */
    void dragEnd(double mouseX, double mouseY);
}