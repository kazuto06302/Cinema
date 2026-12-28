package net.kztmc.mc.cinema.compat;

import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Sodium が地形を描いているとき、カメラのプレビューの撮影(別の視点で、もう一度、地形の準備をする)で、
 * 本来の画面の側の状態(視点・見える区画の一覧・カメラの動きの判定)が書き換わらないように、撮影の前後で控えて戻す。
 * Sodium は、1フレームに1つの視点しか想定していないので、そのままだと、毎フレーム、視点が行き来したことになり、
 * 地形の計算のやり直し・半透明の並べ直しが続いて、本来の画面の地形がちらつく。
 * Sodium の内部に触れるので、リフレクションで行い、見つからなければ何もしない(バージョンが違っても、落ちない)。
 */
public final class SodiumIsolation {
    private static boolean failed;
    private static Method getWorldRenderer;

    private SodiumIsolation() {
    }

    /** 控えた状態 */
    public static final class Snapshot {
        Object renderer, manager, timing;
        Object lastCameraPos, lastCameraPitch, lastCameraYaw, lastFog;
        Matrix4f cullMatrix;
        Object renderTree, renderLists, taskLists;
        Object cameraChanged, needsGraphUpdate, cameraStableSince;
        Object previousPosition, syncRendering;
    }

    /** 撮影の前に呼ぶ。Sodium が無い・形が違うときは null */
    public static Snapshot begin(Minecraft mc) {
        if (failed) return null;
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
                s.needsGraphUpdate = get(s.manager, "needsGraphUpdate");
                s.cameraStableSince = get(s.manager, "cameraStableSince");
                s.timing = get(s.manager, "cameraTimingControl");
                if (s.timing != null) {
                    s.previousPosition = get(s.timing, "previousPosition");
                    s.syncRendering = get(s.timing, "isSyncRendering");
                    // 前回の位置が無いと「同期で描く」になる。撮影用の一覧は、毎回、同じ作り方(木を使わない)にして、点滅を防ぐ
                    set(s.timing, "previousPosition", null);
                }
                // 区画ごとの一覧は、同じ「フレーム番号」だと作り直されず、本来の画面の一覧に混ざる。撮影用に番号を1つ進める(戻さない)
                if (get(s.manager, "frame") instanceof Integer fr) set(s.manager, "frame", fr + 1);
                // 撮影用の視点でも、見える区画の一覧を、必ず作らせる
                set(s.manager, "needsRenderListUpdate", true);
            }
            return s;
        } catch (Throwable t) {
            failed = true;
            Cinema.LOGGER.debug("[Cinema] Sodium isolation unavailable: {}", t.toString());
            return null;
        }
    }

    /** 撮影のあとに呼ぶ。控えた状態に戻し、次のフレームで、本来の視点の一覧を作り直させる */
    public static void end(Snapshot s) {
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
                set(s.manager, "needsGraphUpdate", s.needsGraphUpdate);
                set(s.manager, "cameraStableSince", s.cameraStableSince);
                set(s.manager, "needsRenderListUpdate", true);   // 撮影用の一覧が入っているので、次は作り直す
                if (s.timing != null) {
                    set(s.timing, "previousPosition", s.previousPosition);
                    set(s.timing, "isSyncRendering", s.syncRendering);
                }
            }
        } catch (Throwable t) {
            failed = true;
            Cinema.LOGGER.debug("[Cinema] Sodium isolation restore failed: {}", t.toString());
        }
    }

    // 撮影のたびに何十回も探すので、見つけた欄(ないことも)を覚えておく
    private static final java.util.Map<Class<?>, java.util.Map<String, java.util.Optional<Field>>> FIELDS = new java.util.HashMap<>();

    private static Field field(Class<?> type, String name) {
        return FIELDS.computeIfAbsent(type, t -> new java.util.HashMap<>())
                .computeIfAbsent(name, n -> java.util.Optional.ofNullable(findField(type, n))).orElse(null);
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
            if (f == null || java.lang.reflect.Modifier.isFinal(f.getModifiers())) return;
            // 基本型の欄は、控えた値(ない場合は触らない)だけを戻す
            if (value == null && f.getType().isPrimitive()) return;
            f.set(owner, value);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            // 形が違うものは、触らない
        }
    }
}
