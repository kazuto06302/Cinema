package net.kztmc.mc.cinema.npc;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * Wraps a SubmitNodeCollector to change what is submitted.
 * Short default methods are expanded to the full ones first, so the handler only sees those.
 */
public final class SubmitWrapper {
    private SubmitWrapper() {}

    @FunctionalInterface
    public interface Handler {
        /** args can be changed. Return true if it was handled or should be dropped */
        boolean handle(OrderedSubmitNodeCollector base, String name, Object[] args);
    }

    public static SubmitNodeCollector wrap(SubmitNodeCollector base, Handler handler) {
        return (SubmitNodeCollector) proxy(base, SubmitNodeCollector.class, handler);
    }

    private static Object proxy(OrderedSubmitNodeCollector base, Class<?> type, Handler handler) {
        return Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(), new Class<?>[] {type}, (proxy, m, args) -> {
            if (m.isDefault() && m.getDeclaringClass() == OrderedSubmitNodeCollector.class) {
                return InvocationHandler.invokeDefault(proxy, m, args);   // It comes back here in its full form
            }
            if (args != null && m.getName().startsWith("submit") && handler.handle(base, m.getName(), args)) return null;
            try {
                Object result = m.invoke(base, args);
                // Wrap the ordered collector as well, which armor and others use
                return m.getName().equals("order") ? proxy((OrderedSubmitNodeCollector) result, OrderedSubmitNodeCollector.class, handler) : result;
            } catch (InvocationTargetException ex) {
                throw ex.getCause();
            }
        });
    }

    /** Sets the outline color, which the block renderers do not have */
    static SubmitNodeCollector outlined(SubmitNodeCollector base, int color) {
        return wrap(base, (to, name, args) -> {
            int i = outlineIndex(name, args);
            if (i >= 0) args[i] = color;
            return false;
        });
    }

    /** Index of the outline color argument, or -1 */
    static int outlineIndex(String name, Object[] args) {
        return switch (name) {
            case "submitModel", "submitBlockModel", "submitMovingBlock" -> args.length - 1;
            case "submitItem" -> 4;
            default -> -1;
        };
    }
}
