package net.kztmc.mc.cinema.ui.core;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * State of Shift and Ctrl, which wheel and drag events do not carry.
 * The methods are in Screen or Minecraft depending on the version, so they are looked up by name. If missing, the keys count as
 * not pressed.
 */
public final class Modifiers {
    private Modifiers() {}

    private static final Method SHIFT = find("hasShiftDown");
    private static final Method CTRL = find("hasControlDown");

    private static Method find(String name) {
        try {
            return Screen.class.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            // Try the next one
        }
        try {
            return Minecraft.class.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static boolean call(Method m) {
        if (m == null) return false;
        try {
            Object target = Modifier.isStatic(m.getModifiers()) ? null : Minecraft.getInstance();
            return Boolean.TRUE.equals(m.invoke(target));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    public static boolean shift() {
        return call(SHIFT);
    }

    public static boolean ctrl() {
        return call(CTRL);
    }

    /** Step factor: 1, 10 with Shift, 100 with Ctrl */
    public static double factor() {
        return ctrl() ? 100.0 : shift() ? 10.0 : 1.0;
    }
}