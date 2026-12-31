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

    private static Snapshot current;   // 撮影中の控え

    /** 控えた状態 */
    public static final class Snapshot {
        Object renderer, manager, timing;
        Object lastCameraPos, lastCameraPitch, lastCameraYaw, lastFog;
        Matrix4f cullMatrix;
        Object renderTree, renderLists, taskLists;
        Object cameraChanged, needsRenderListUpdate, cameraStableSince;
        Object previousPosition, syncRendering;
        boolean rebuild;   // 撮影で、本来の画面の一覧が書き換わるので、撮影のあとで作り直させる
    }

    /** 撮影の前に呼ぶ。Sodium が無い・形が違うときは null。shot は、書き出し用の撮影か */
    public static Snapshot begin(Minecraft mc, boolean shot) {
        if (failed || !LinkedMods.SODIUM) return null;   // Sodium がなければ、バニラの地形(PreviewOcclusionMixin)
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
            // Sodium の区画ごとの一覧は、「フレーム番号」が同じだと作り直さずに、足し続ける。撮影中は番号が進まない
            // (prepareRender を止めている)ので、ここで1つ進める(戻さない)。進めないと、影の一覧が、本来の画面の
            // 影と同じ番号で二重に足されて、あふれる(Render list is full)
            if (s.manager != null && get(s.manager, "frame") instanceof Integer fr) set(s.manager, "frame", fr + 1);
            // 専用の一覧を使えるときは、本来の画面の一覧には触らない。使えないときは、今までの方式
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

    /**
     * 今までの方式: Sodium に、向きに入る区画を全部集めた一覧を作らせる。本来の画面の一覧も、書き換わる
     * (専用の一覧(PreviewTerrain)を使えないときと、書き出し用の撮影)
     */
    static void fallBack() {
        Snapshot s = current;
        if (s == null || s.manager == null || s.rebuild) return;
        s.rebuild = true;
        // 前回の位置が無いと「同期で描く」になる。撮影用の一覧は、毎回、同じ作り方(木を使わない)にして、点滅を防ぐ
        if (s.timing != null) set(s.timing, "previousPosition", null);
        // 撮影用の視点でも、見える区画の一覧を、必ず作らせる
        set(s.manager, "needsRenderListUpdate", true);
    }

    /** 撮影中の、見える範囲の行列(投影と向き)。分からなければ null */
    static Matrix4f cullMatrix() {
        return current != null && get(current.renderer, "cullMatrix") instanceof Matrix4f m ? m : null;
    }

    /** 撮影のあとに呼ぶ。控えた状態に戻す。本来の視点の一覧が書き換わったときは、次のフレームで作り直させる */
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
                // needsGraphUpdate は戻さない(撮影中にチャンクが増減した合図を、消してしまわないように)
                set(s.manager, "cameraStableSince", s.cameraStableSince);
                set(s.manager, "needsRenderListUpdate", s.rebuild ? true : s.needsRenderListUpdate);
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
