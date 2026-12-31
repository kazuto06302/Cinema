package net.kztmc.mc.cinema;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.mcp.Mcp;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;

/** Dev mode: writes details to latest.log. Turned on with a command in the settings, and always off after a restart. */
public final class Dev {
    private Dev() {}

    private static final long PERIOD = 5_000_000_000L;
    private static volatile boolean on;
    private static long periodStart, lastFrame, worstFrame, npcNanos;
    private static int frames, npcTicks;

    public static boolean on() {
        return on;
    }

    /** Uses {} for the arguments. An exception as the last argument is logged with its stack trace */
    public static void log(String area, String message, Object... args) {
        if (on) Cinema.LOGGER.info("[Cinema][Dev][" + area + "] " + message, args);
    }

    /** Milliseconds since a System.nanoTime value */
    public static String ms(long start) {
        return String.format(Locale.ROOT, "%.1f", (System.nanoTime() - start) / 1.0e6);
    }

    public static void toggle() {
        if (on) {
            log("Mode", "off");
            on = false;
            return;
        }
        on = true;
        periodStart = 0;
        summary();
    }

    private static void summary() {
        Minecraft mc = Minecraft.getInstance();
        log("Mode", "on. Cinema {}, Minecraft {}, Java {}, {}", CinemaLinks.VERSION, version("minecraft"),
                System.getProperty("java.version"), System.getProperty("os.name"));
        log("Mode", "Sodium {}, Sodium Extra {}, Iris {}, Fabric API {}", version("sodium"), version("sodium-extra"),
                version("iris"), version("fabric-api"));
        String shader = ShaderControl.current();
        log("Mode", "shader {}, window {}x{} at GUI scale {}, preview fps {}, MCP {}",
                ShaderControl.OFF.equals(shader) ? "off" : shader, mc.getWindow().getWidth(), mc.getWindow().getHeight(),
                mc.getWindow().getGuiScale(), CameraPreview.rate == 0 ? "auto" : CameraPreview.rate, Mcp.running() ? "running" : "off");
        Map<String, Integer> kinds = new TreeMap<>();
        for (NpcData d : NpcManager.defs()) kinds.merge(d.kind(), 1, Integer::sum);
        log("Mode", "in a world {}, entries {}, groups {}", mc.level != null, kinds, NpcGroups.groups().size());
        EntityReflect.logMatched();
    }

    private static String version(String mod) {
        return FabricLoader.getInstance().getModContainer(mod)
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("not installed");
    }

    public static void npcTick(long nanos) {
        npcNanos += nanos;
        npcTicks++;
    }

    /** Called every frame. Logs the performance every 5 seconds */
    public static void frame() {
        if (!on) return;
        long now = System.nanoTime();
        if (periodStart == 0) {
            restart(now);
            return;
        }
        frames++;
        worstFrame = Math.max(worstFrame, now - lastFrame);
        lastFrame = now;
        if (now - periodStart < PERIOD) return;
        if (Minecraft.getInstance().level != null) {
            Runtime memory = Runtime.getRuntime();
            log("Perf", String.format(Locale.ROOT, "frame %.1f ms (worst %.1f), NPC tick %.2f ms, %d entries, memory %d / %d MB",
                    (now - periodStart) / 1.0e6 / frames, worstFrame / 1.0e6, npcNanos / 1.0e6 / Math.max(1, npcTicks),
                    NpcManager.defs().size(), (memory.totalMemory() - memory.freeMemory()) >> 20, memory.maxMemory() >> 20));
        }
        restart(now);
    }

    private static void restart(long now) {
        periodStart = now;
        lastFrame = now;
        worstFrame = 0;
        npcNanos = 0;
        frames = 0;
        npcTicks = 0;
    }
}
