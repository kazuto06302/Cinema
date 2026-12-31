package net.kztmc.mc.cinema.ui.widget;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.components.AbstractWidget;

/**
 * Remembers running animations of widgets.
 * A change rebuilds all widgets, which would restart animations stored inside them. A widget with the same type, name and
 * position continues where the old one was.
 */
final class AnimMemory {
    private AnimMemory() {}

    static final class State {
        float value;   // 0 to 1, for checked or selected
        long at;       // When it was pressed or switched, in ms
        long seen;     // When it was last drawn, in ms
    }

    private static final long ALIVE_MS = 400;   // If it was not drawn for longer than this, it counts as another widget
    private static final Map<String, State> MAP = new HashMap<>();

    static String key(AbstractWidget w, String label) {
        return w.getClass().getSimpleName() + "|" + label + "|" + w.getX() + "|" + w.getY();
    }

    /** The state of the same widget if it was just drawn, or null */
    static State recall(String key) {
        State s = MAP.get(key);
        return s != null && System.currentTimeMillis() - s.seen < ALIVE_MS ? s : null;
    }

    static State state(String key) {
        long now = System.currentTimeMillis();
        if (MAP.size() > 512) MAP.values().removeIf(s -> now - s.seen > 10_000);
        return MAP.computeIfAbsent(key, k -> new State());
    }
}
