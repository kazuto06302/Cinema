package net.kztmc.mc.cinema.ui.panel;

import net.kztmc.mc.cinema.entity.PartGlow;

// The selected part, shared by the list on the left and the settings on the right
public final class PartSelection {
    private PartSelection() {}

    private static String selected;

    public static String selected() {
        return selected;
    }

    // The selected part glows on the NPC. Null deselects
    public static void select(String path) {
        selected = path;
        PartGlow.select(path);
    }
}