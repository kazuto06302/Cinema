package net.kztmc.mc.cinema.ui.panel.world;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;

/**
 * Freezes animated block textures (fire, water, lava, portals) at a tick from 0 to 20.
 * TextureAtlas advances and uploads a list of states every tick. The list can be immutable, so the field itself is replaced.
 * Freeze: set the frame of every state and mark it dirty, restore the list, call uploadAnimationFrames() once and empty the list
 * again.
 * Release: restore the list, which continues from the frozen frame.
 * What is found out about each state is cached.
 */
public final class TextureAnimations {
    private TextureAnimations() {}

    private static final String LIST_FIELD = "animatedTexturesStates";
    private static final List<String> FRAME_FIELDS = List.of("frame", "currentFrame", "frameIndex");
    private static final List<String> SUB_FRAME_FIELDS = List.of("subFrame", "frameTicks", "ticks", "elapsed");

    private static final Identifier BLOCK_ATLAS = Identifier.withDefaultNamespace("textures/atlas/blocks.png");

    private record Cached(List<Integer> times, Object frameOwner, Object subOwner) {}

    private static final Map<Object, Cached> CACHE = new IdentityHashMap<>();
    private static Method uploadMethod;

    private static Object atlasKey;                     // The frozen atlas. Another one after a resource reload means starting over
    private static List<Object> original = List.of();   // The states before freezing
    private static boolean fixed;
    private static int fixedTick;

    public static boolean isFixed() {
        return fixed;
    }

    public static int fixedTick() {
        return fixedTick;
    }

    private static TextureAtlas blockAtlas() {
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(BLOCK_ATLAS);
        return texture instanceof TextureAtlas atlas ? atlas : null;
    }

    /** Replaces the whole field */
    private static void setList(TextureAtlas atlas, List<?> value) {
        try {
            Field f = TextureAtlas.class.getDeclaredField(LIST_FIELD);
            f.setAccessible(true);
            f.set(atlas, value);
        } catch (Throwable t) {
            Cinema.LOGGER.warn("[Cinema] could not set {}", LIST_FIELD, t);
        }
    }

    private static Cached analyze(Object state) {
        List<Integer> times = frameTimes(state);
        Object frameOwner = findOwner(state, FRAME_FIELDS, 0, Collections.newSetFromMap(new IdentityHashMap<>()));
        Object subOwner = findOwner(state, SUB_FRAME_FIELDS, 0, Collections.newSetFromMap(new IdentityHashMap<>()));
        return new Cached(times, frameOwner, subOwner);
    }

    private static boolean writeTo(Object owner, List<String> names, int value) {
        if (owner == null) return false;
        for (String name : names) {
            if (EntityReflect.setIntQuiet(owner, name, value)) return true;
        }
        return false;
    }

    /** Can be called again to move to another tick. Returns true if it worked */
    public static boolean fix(int tick) {
        TextureAtlas atlas = blockAtlas();
        if (atlas == null) return false;
        if (atlasKey != atlas) {   // A resource reload created another atlas
            atlasKey = atlas;
            original = List.of();
            fixed = false;
            CACHE.clear();
        }
        if (!fixed) {
            if (!(EntityReflect.getObjectQuiet(atlas, LIST_FIELD) instanceof List<?> liveList)) {
                Cinema.LOGGER.warn("[Cinema] texture atlas has no '{}' list. Run /cinema atlas and send the log", LIST_FIELD);
                return false;
            }
            original = new ArrayList<Object>(liveList);   // The list is empty while frozen, so only read it before
        }
        if (original.isEmpty()) {
            Cinema.LOGGER.warn("[Cinema] no animation states found");
            return false;
        }

        // Move every state to its position and mark it to be drawn again
        int done = 0;
        for (Object state : original) {
            Cached c = CACHE.computeIfAbsent(state, TextureAnimations::analyze);
            if (c.times().isEmpty()) continue;
            int[] at = positionAt(c.times(), tick);
            if (writeTo(c.frameOwner(), FRAME_FIELDS, at[0]) & writeTo(c.subOwner(), SUB_FRAME_FIELDS, at[1])) {
                EntityReflect.setBooleanFirst(state, true, "isDirty");
                done++;
            }
        }
        if (done == 0) {
            Cinema.LOGGER.warn("[Cinema] could not set any animation state ({} found)", original.size());
            return false;
        }

        // Restore the list, upload once and empty it again
        setList(atlas, new ArrayList<>(original));
        try {
            if (uploadMethod == null) {
                uploadMethod = TextureAtlas.class.getDeclaredMethod("uploadAnimationFrames");
                uploadMethod.setAccessible(true);
            }
            uploadMethod.invoke(atlas);
        } catch (Throwable t) {
            Cinema.LOGGER.warn("[Cinema] uploadAnimationFrames failed", t);
        } finally {
            setList(atlas, List.of());
        }

        if (!fixed) Dev.log("Texture", "texture animation fixed at tick {}: {} of {} states", tick, done, original.size());
        fixed = true;
        fixedTick = tick;
        return true;
    }

    /** The animation continues from the frozen frame */
    public static void release() {
        TextureAtlas atlas = blockAtlas();
        if (atlas != null && atlas == atlasKey && fixed) {
            setList(atlas, new ArrayList<>(original));
        }
        fixed = false;
    }

    /** {frame, ticks within the frame} */
    private static int[] positionAt(List<Integer> times, int tick) {
        int total = times.stream().mapToInt(Integer::intValue).sum();
        int t = Math.floorMod(tick, total);
        int acc = 0;
        for (int i = 0; i < times.size(); i++) {
            if (t < acc + times.get(i)) return new int[] {i, t - acc};
            acc += times.get(i);
        }
        return new int[] {0, 0};
    }

    // ================= Looking into a state, once per state =================

    private static Object findOwner(Object o, List<String> names, int depth, Set<Object> seen) {
        if (o == null || depth > 3 || !seen.add(o)) return null;
        for (String name : names) {
            if (hasIntField(o, name)) return o;
        }
        for (Object child : children(o)) {
            Object found = findOwner(child, names, depth + 1, seen);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean hasIntField(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(name) && f.getType() == int.class && !Modifier.isStatic(f.getModifiers())) return true;
            }
        }
        return false;
    }

    /** Inner objects such as the animation. Skips sprites and textures */
    private static List<Object> children(Object o) {
        List<Object> out = new ArrayList<>();
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                String type = f.getType().getName();
                if (type.startsWith("java.") || type.endsWith("TextureAtlasSprite") || type.endsWith("SpriteContents")
                        || type.endsWith("NativeImage") || type.endsWith("TextureAtlas") || type.contains("Gpu")) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    Object value = f.get(o);
                    if (value != null) out.add(value);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Try the next field
                }
            }
        }
        return out;
    }

    /** Finds the frames of a state and returns their times. Empty if there are none */
    private static List<Integer> frameTimes(Object state) {
        return findFrames(state, 0, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static List<Integer> findFrames(Object o, int depth, Set<Object> seen) {
        if (o == null || depth > 3 || !seen.add(o)) return List.of();
        if (EntityReflect.getObjectQuiet(o, "frames") instanceof List<?> frames && !frames.isEmpty()) {
            List<Integer> times = new ArrayList<>();
            for (Object frame : frames) {
                int time = frameTime(frame);
                if (time <= 0) {
                    times.clear();
                    break;
                }
                times.add(time);
            }
            if (!times.isEmpty()) return times;
        }
        for (Object child : children(o)) {
            List<Integer> found = findFrames(child, depth + 1, seen);
            if (!found.isEmpty()) return found;
        }
        return List.of();
    }

    private static int frameTime(Object frame) {
        if (EntityReflect.call(frame, "time") instanceof Number n) return n.intValue();
        if (EntityReflect.getObjectQuiet(frame, "time") instanceof Number n) return n.intValue();
        return -1;
    }
}