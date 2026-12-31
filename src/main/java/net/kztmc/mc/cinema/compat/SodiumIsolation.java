package net.kztmc.mc.cinema.compat;

import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Saves and restores Sodium's state (view, render lists, camera timing) around a camera capture.
 * Sodium expects one view per frame. Without this it would see the camera jump back and forth, keep recomputing the terrain and
 * make the main screen flicker.
 * Uses reflection on Sodium internals and does nothing if they cannot be found.
 */
public final class SodiumIsolation {
    private static boolean failed;
    private static Method getWorldRenderer;

    private SodiumIsolation() {
    }

    private static Snapshot current;

    public static final class Snapshot {
        Object renderer, manager, timing;
        Object lastCameraPos, lastCameraPitch, lastCameraYaw, lastFog;
        Matrix4f cullMatrix;
        Object renderTree, renderLists, taskLists;
        Object cameraChanged, needsRenderListUpdate, cameraStableSince;
        Object previousPosition, syncRendering;
        boolean rebuild;   // The main lists were overwritten and must be rebuilt after the capture
    }

    /** Returns null without Sodium. shot: a screenshot, not the preview */
    public static Snapshot begin(Minecraft mc, boolean shot) {
        if (failed || !LinkedMods.SODIUM) return null;   // Vanilla terrain is handled by PreviewOcclusionMixin
        try {
            if (getWorldRenderer == null) getWorldRenderer = mc.levelRenderer.getClass().getMethod("sodium$getWorldRenderer");
            Object renderer = getWorldRenderer.invoke(mc.levelRenderer);
            if (renderer == null) return null;
            Snapshot s = new Snapshot();
            s.renderer = renderer;
            s.manager = get(renderer, "renderSectionManager");
            s.lastCameraPos = get(renderer, "lastCameraPos");
            s.lastCameraPitch = get(renderer, "lastCameraPitch");
            s.lastCameraYaw = get(renderer, "lastCameraYaw");
            s.lastFog = get(renderer, "lastFogParameters");
            if (get(renderer, "cullMatrix") instanceof Matrix4f m) s.cullMatrix = new Matrix4f(m);
            if (s.manager != null) {
                s.renderTree = get(s.manager, "renderTree");
                s.renderLists = get(s.manager, "renderLists");
                s.taskLists = get(s.manager, "taskLists");
                s.cameraChanged = get(s.manager, "cameraChanged");
                s.needsRenderListUpdate = get(s.manager, "needsRenderListUpdate");
                s.cameraStableSince = get(s.manager, "cameraStableSince");
                s.timing = get(s.manager, "cameraTimingControl");
                if (s.timing != null) {
                    s.previousPosition = get(s.timing, "previousPosition");
                    s.syncRendering = get(s.timing, "isSyncRendering");
                }
            }
            current = s;
            // Sodium keeps appending to a list with the same frame number, and the number does not advance here because
            // prepareRender is skipped.
            // Without this, shadows are added twice and the list overflows (Render list is full).
            if (s.manager != null && get(s.manager, "frame") instanceof Integer fr) set(s.manager, "frame", fr + 1);
            if (!PreviewTerrain.start(shot)) fallBack();
            return s;
        } catch (Throwable t) {
            failed = true;
            current = null;
            PreviewTerrain.stop();
            Cinema.LOGGER.warn("[Cinema] could not work with this version of Sodium; the terrain may flicker while the camera preview is open", t);
            return null;
        }
    }

    /** Makes Sodium collect every section in the frustum. This overwrites the main lists. */
    static void fallBack() {
        Snapshot s = current;
        if (s == null || s.manager == null || s.rebuild) return;
        s.rebuild = true;
        // Without a previous position Sodium renders synchronously, which builds the list the same way every time and avoids
        // flicker
        if (s.timing != null) set(s.timing, "previousPosition", null);
        set(s.manager, "needsRenderListUpdate", true);
    }

    static Matrix4f cullMatrix() {
        return current != null && get(current.renderer, "cullMatrix") instanceof Matrix4f m ? m : null;
    }

    public static void end(Snapshot s) {
        PreviewTerrain.stop();
        current = null;
        if (s == null) return;
        try {
            set(s.renderer, "lastCameraPos", s.lastCameraPos);
            set(s.renderer, "lastCameraPitch", s.lastCameraPitch);
            set(s.renderer, "lastCameraYaw", s.lastCameraYaw);
            set(s.renderer, "lastFogParameters", s.lastFog);
            if (s.cullMatrix != null && get(s.renderer, "cullMatrix") instanceof Matrix4f m) m.set(s.cullMatrix);
            if (s.manager != null) {
                set(s.manager, "renderTree", s.renderTree);
                set(s.manager, "renderLists", s.renderLists);
                set(s.manager, "taskLists", s.taskLists);
                set(s.manager, "cameraChanged", s.cameraChanged);
                // needsGraphUpdate is not restored, so chunk changes during the capture are not lost
                set(s.manager, "cameraStableSince", s.cameraStableSince);
                set(s.manager, "needsRenderListUpdate", s.rebuild ? true : s.needsRenderListUpdate);
                if (s.timing != null) {
                    set(s.timing, "previousPosition", s.previousPosition);
                    set(s.timing, "isSyncRendering", s.syncRendering);
                }
            }
        } catch (Throwable t) {
            failed = true;
            Dev.log("Preview", "Sodium isolation restore failed: {}", t.toString());
        }
    }

    // Looked up dozens of times per capture. Missing fields are remembered too
    private static final Map<Class<?>, Map<String, Optional<Field>>> FIELDS = new HashMap<>();

    private static Field field(Class<?> type, String name) {
        return FIELDS.computeIfAbsent(type, t -> new HashMap<>())
                .computeIfAbsent(name, n -> Optional.ofNullable(findField(type, n))).orElse(null);
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Object get(Object owner, String name) {
        try {
            Field f = field(owner.getClass(), name);
            return f == null ? null : f.get(owner);
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    private static void set(Object owner, String name, Object value) {
        if (owner == null) return;
        try {
            Field f = field(owner.getClass(), name);
            if (f == null || Modifier.isFinal(f.getModifiers())) return;
            // A missing primitive value was never saved
            if (value == null && f.getType().isPrimitive()) return;
            f.set(owner, value);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            // The type differs in this version, so leave it
        }
    }
}
