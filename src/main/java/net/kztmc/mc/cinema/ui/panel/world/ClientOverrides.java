package net.kztmc.mc.cinema.ui.panel.world;

/** Time and weather on the client only. The server and game rules are not touched */
public final class ClientOverrides {
    private ClientOverrides() {}

    public static boolean timeOn;
    public static int timeTicks;       // Time of day from 0 to 23999, 0 = 6:00
    public static boolean weatherOn;
    public static int weather;         // 0 = clear, 1 = rain, 2 = thunder
    public static boolean moonOn;
    public static int moonPhase;       // 0 = full, 1 to 3 = waning, 4 = new, 5 to 7 = waxing

    // Replaces the sky with an image (CustomSky)
    public static boolean skyOn;
    public static boolean skySolid;            // One solid color, for example as a green screen. Cannot be combined with an image
    public static int skyColor = 0x00FF00;     // 0xRRGGBB
    public static String skyFile = "";   // File name in config/cinema/images/
    public static float skyYaw;           // Horizontal position from -100 to 100, in % of the screen width
    public static float skyPitch;          // Vertical position from -90 to 90, in % of the screen height, + = up
    public static boolean skyBright = true;   // Darkens the image with the time and weather of the world
    public static boolean biomeOn;
    public static boolean biomeParticles = true;   // Biome particles such as ash and spores
    public static String biomeId = "minecraft:plains";   // The biome whose look is used
    public static int skySize = 100;      // In % of the screen width, from CustomSky.MIN_SIZE to MAX_SIZE

    /** The real time, updated by the mixin for display */
    public static long realTime;

    public static float rain() {
        return weather >= 1 ? 1f : 0f;
    }

    public static float thunder() {
        return weather >= 2 ? 1f : 0f;
    }
}