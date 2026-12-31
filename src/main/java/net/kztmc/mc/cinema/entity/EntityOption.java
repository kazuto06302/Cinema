package net.kztmc.mc.cinema.entity;

import java.util.List;

/** An integer option of an entity type, shown in the right panel. Names, if given, replace the numbers. Checkboxes use 0 and 1. */
public record EntityOption(String key, String label, int min, int max, int def, List<String> names, Kind kind) {
    public enum Kind { SLIDER, DROPDOWN, CHECKBOX }

    public EntityOption(String key, String label, int min, int max, int def, List<String> names) {
        this(key, label, min, max, def, names, Kind.SLIDER);
    }

    public EntityOption(String key, String label, int min, int max, int def) {
        this(key, label, min, max, def, List.of(), Kind.SLIDER);
    }

    public boolean dropdown() {
        return kind == Kind.DROPDOWN;
    }
}