package net.kztmc.mc.cinema.compat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;

/** Switches Iris shader packs. IrisApi cannot select a pack, so this also uses Iris internals, all through reflection. */
public final class ShaderControl {
    private ShaderControl() {}

    /** Stands for "no shader pack" */
    public static final String OFF = "\u0000off";

    private static boolean checked;
    private static boolean loaded;
    private static Object api;
    private static Method apiInUse;
    private static Method apiConfig;
    private static Class<?> irisClass;

    private static void init() {
        if (checked) return;
        checked = true;
        loaded = LinkedMods.IRIS;
        if (!loaded) return;
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            api = apiClass.getMethod("getInstance").invoke(null);
            apiInUse = apiClass.getMethod("isShaderPackInUse");
            apiConfig = apiClass.getMethod("getConfig");
            irisClass = Class.forName("net.irisshaders.iris.Iris");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Cinema.LOGGER.warn("[Cinema] could not query Iris; shader switching is unavailable", ex);
            loaded = false;
        }
    }

    public static boolean available() {
        init();
        return loaded;
    }

    public static boolean inUse() {
        init();
        if (!loaded) return false;
        try {
            return (boolean) apiInUse.invoke(api);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    /** OFF without a pack, null if unknown */
    public static String current() {
        init();
        if (!loaded) return OFF;
        if (!inUse()) return OFF;
        try {
            Object name = irisClass.getMethod("getCurrentPackName").invoke(null);
            if (name instanceof String s && !s.isBlank()) return s;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Try the next way
        }
        try {
            Object config = irisClass.getMethod("getIrisConfig").invoke(null);
            Object name = config.getClass().getMethod("getShaderPackName").invoke(config);
            if (name instanceof Optional<?> o && o.isPresent()) return String.valueOf(o.get());
            if (name instanceof String s) return s;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Unknown
        }
        return null;
    }

    public static boolean matches(String name) {
        if (!available()) return OFF.equals(name);
        if (OFF.equals(name)) return !inUse();
        return inUse() && name.equals(current());
    }

    public static List<String> packs() {
        List<String> list = new ArrayList<>();
        Path dir = packsDir();
        if (dir == null || !Files.isDirectory(dir)) return list;
        try (Stream<Path> s = Files.list(dir)) {
            s.forEach(p -> {
                String n = p.getFileName().toString();
                if (Files.isDirectory(p) || n.toLowerCase(Locale.ROOT).endsWith(".zip")) list.add(n);
            });
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list the shader packs", ex);
        }
        list.sort(String.CASE_INSENSITIVE_ORDER);
        return list;
    }

    private static Path packsDir() {
        init();
        if (loaded) {
            try {
                Object dir = irisClass.getMethod("getShaderpacksDirectory").invoke(null);
                if (dir instanceof Path p) return p;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Use the default folder
            }
        }
        return FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
    }

    /** Returns whether the call succeeded. The pack is recompiled later, so check matches() for completion. */
    public static boolean apply(String name) {
        init();
        if (!loaded) return OFF.equals(name);
        Dev.log("Shader", "switching to {}", OFF.equals(name) ? "no pack" : name);
        try {
            Object config = apiConfig.invoke(api);
            Method setEnabled = config.getClass().getMethod("setShadersEnabledAndApply", boolean.class);
            if (OFF.equals(name)) {
                if (inUse()) setEnabled.invoke(config, false);
                return true;
            }
            Object irisConfig = irisClass.getMethod("getIrisConfig").invoke(null);
            irisConfig.getClass().getMethod("setShaderPackName", String.class).invoke(irisConfig, name);
            if (inUse()) {
                irisClass.getMethod("reload").invoke(null);   // Reloading switches to the new pack
            } else {
                setEnabled.invoke(config, true);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not switch the shader pack to {}", name, ex);
            return false;
        }
    }
}
