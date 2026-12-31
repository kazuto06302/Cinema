package net.kztmc.mc.cinema.compat;

import java.lang.reflect.Field;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.GameRenderer;

/**
 * Cleans up after a capture that failed in the middle of rendering.
 * Otherwise PreparedFrame stays in use and the next frame crashes, and Iris keeps thinking it is drawing shadows.
 */
public final class CaptureRecovery {
    private CaptureRecovery() {}

    public static void afterFailure(GameRenderer renderer) {
        try {
            Object dispatcher = renderer.featureRenderDispatcher();
            Object frame = field(dispatcher.getClass(), "preparedFrame").get(dispatcher);
            if (field(frame.getClass(), "context").get(frame) != null) ((AutoCloseable) frame).close();
        } catch (Exception e) {
            Cinema.LOGGER.warn("[Cinema] could not release the prepared frame", e);
        }
        if (!LinkedMods.IRIS) return;
        try {
            Class.forName("net.irisshaders.iris.shadows.ShadowRenderer").getField("ACTIVE").setBoolean(null, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Cinema.LOGGER.warn("[Cinema] could not reset the Iris shadow state", e);
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
