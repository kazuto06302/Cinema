package net.kztmc.mc.cinema.ui.core;

import net.kztmc.mc.cinema.ui.panel.left.ContextMenu;
import net.kztmc.mc.cinema.ui.widget.ModernDropdown;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;
import java.util.UUID;

/** What the panels need from CinemaScreen */
public interface PanelHost {
    <T extends AbstractWidget> T add(T widget);

    /** Rebuilds the screen before the next frame, since doing it while a widget handles a click is unsafe */
    void refresh();

    /** Like refresh, but waits while something is pressed, being typed or has open choices */
    void refreshWhenIdle();

    void closeRightPanel();
    void closeWorldPanel();
    void closeGroupPanel();

    void confirmDelete(UUID id);
    void confirmDeleteGroup(UUID id);

    /** For confirmations other than deleting. The button has the theme color */
    void confirm(String message, String confirmLabel, Runnable action);

    Font font();
    Screen screen();

    void onDropdownOpen(ModernDropdown dropdown);
    void openContextMenu(int x, int y, List<ContextMenu.Entry> entries);

    void focus(GuiEventListener widget);

    // Adds a widget for input only. The caller draws it
    <T extends AbstractWidget> T addChild(T widget);
}
