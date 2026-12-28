package net.kztmc.mc.cinema.compat;

import java.lang.reflect.Field;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.GameRenderer;

/**
 * カメラの撮影が、描画の途中の例外で止まったときの後片付け。
 * 片付けないと、Minecraft の描画の準備(PreparedFrame)が「使用中」のまま残り、次のフレームで落ちる
 * (PreparedFrame already in use)。Iris の「影を描いている最中」の印も、残ったままになる。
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
        try {
            Class.forName("net.irisshaders.iris.shadows.ShadowRenderer").getField("ACTIVE").setBoolean(null, false);
        } catch (ClassNotFoundException ignored) {
            // Iris が入っていない
        } catch (ReflectiveOperationException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not reset the Iris shadow state", e);
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
