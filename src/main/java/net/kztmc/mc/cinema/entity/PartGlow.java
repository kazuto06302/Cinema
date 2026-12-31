package net.kztmc.mc.cinema.entity;

// Which part is outlined and gets the axes
public final class PartGlow {
    private PartGlow() {}

    // Stands for the whole NPC
    public static final String BODY = "@body";
    private static volatile boolean bodyActive;   // The basic tab is open
    private static volatile String path;
    private static volatile boolean active;  // The parts tab is open

    public static void select(String p) {
        path = p;
    }
    public static String selected() {
        return path;
    }
    public static void setActive(boolean value) {
        active = value;
    }

    // Can also be a held item. Null if there is none
    public static String target() {
        String p = path;
        return active ? p : null;
    }

    // Model parts only, not held items
    public static String current() {
        String p = path;
        return active && p != null && !p.startsWith("@") ? p : null;
    }

    public static void setBodyActive(boolean value) {
        bodyActive = value;
    }

    // The part or item, or the whole body (BODY) while the basic tab is open
    public static String axisTarget() {
        String t = target();
        return t != null ? t : bodyActive ? BODY : null;
    }
}