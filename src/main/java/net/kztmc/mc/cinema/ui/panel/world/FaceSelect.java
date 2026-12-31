package net.kztmc.mc.cinema.ui.panel.world;

/** Highlights all faces with the same direction as the one below the cursor. Not saved, so it is off after a restart. */
public final class FaceSelect {
    private FaceSelect() {}

    public static boolean active;

    /**
     * Draws the terrain and entities again (NormalBuffer) to get the true direction of the polygons. Costs some performance while
     * selecting or if there are rules.
     */
    public static final boolean exact = true;   // Always on

    /** In degrees */
    public static final float tolerance = 1f;

    /** Width of the soft edge outside of the tolerance, in degrees */
    public static final float SOFT = 4f;

    /** Directions this close to an axis snap to it, in degrees. Same as 8.0 in the shader */
    public static final float SNAP = 8f;
}
