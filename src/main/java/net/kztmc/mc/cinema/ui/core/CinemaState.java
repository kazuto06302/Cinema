package net.kztmc.mc.cinema.ui.core;

/** UI state that survives closing the screen */
public final class CinemaState {
    private CinemaState() {}


    /** Give the focus back to the search field after dev mode was toggled */
    public static boolean focusSearch;


    /** Icons only in the NPC list. Saved in UiSettings */
    public static boolean npcCompact;

    /** Use the workarounds for vanilla bugs (mixin/bugfix). Saved in UiSettings */
    public static boolean bugfix = true;

    /** Show outlines, frames and axes. Toggled by the eye button and not saved */
    public static boolean outlines = true;

    public static boolean leftOpen = false;

    public enum LeftView { NONE, MAIN, PARTS }

    public static LeftView leftView = LeftView.NONE;

    // Whether to go back to the main panel when the parts panel closes
    public static boolean mainWasOpen;

    // Requested by the right panel, handled by the screen on the next frame
    public static LeftView leftRequest;

    /** Selecting an NPC closes it */
    public static boolean worldOpen;
}