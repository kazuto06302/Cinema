package net.kztmc.mc.cinema.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import net.kztmc.mc.cinema.Cinema;

/**
 * シェーダー(Iris)を使っているとき、カメラのプレビュー専用に、シェーダーの処理一式(描画先・影・前のフレームの記憶)を持つ。
 * Iris の処理一式は、描画先の大きさに合わせて作られ、大きさが変わるたびに作り直される。本来の画面と同じものを使うと、
 * 小さなプレビューも、本来の画面と同じ大きさで描くしかない。別に持てば、プレビューの大きさで描ける。
 * Iris は、ディメンションごとに処理一式を分けて持つので、撮影中だけ、別のディメンションのふりをさせる。
 * Iris の内部に触れるので、リフレクションで行う。できないときは、今までの方式(本来の画面と同じ大きさで描く)に戻る。
 */
public final class IrisPreview {
    private IrisPreview() {}

    /** 専用の処理一式を使うか(設定画面で変える。UiSettings に保存される) */
    public static boolean enabled = true;
    /** 影を間引くか(設定画面で変える。UiSettings に保存される) */
    public static boolean thinShadows;
    private static final int SHADOW_EVERY = 3;   // 間引くとき、何回の撮影に1回、影を描き直すか

    private static boolean failed;
    private static boolean resolved;
    private static boolean hooked;     // Mixin が効いているか(今までの方式の撮影中に、呼ばれるかで確かめる)
    private static boolean active;     // 専用の処理一式で、撮影している
    private static boolean entering;   // 専用のものを、Iris に用意させている最中
    private static Object manager;     // 撮影中の、Iris の PipelineManager と、本来の画面の処理一式
    private static Object mainPipeline;

    // 影の間引き。影の絵は、専用の処理一式の中に残るので、カメラが同じ間は、前のものを使える
    private static boolean clearHook, drawHook;   // Mixin が効いているか(影を描き直す撮影中に、呼ばれるかで確かめる)
    private static boolean keepShadows;           // いまの撮影では、影を描き直さない
    private static Object shadowOwner;            // 影を描いてある処理一式
    private static int sinceShadows;              // 影を描き直してからの、撮影の回数
    private static final org.joml.Matrix4f shadowRotation = new org.joml.Matrix4f();
    private static final org.joml.Matrix4f shadowProjection = new org.joml.Matrix4f();
    private static net.minecraft.world.phys.Vec3 shadowPos;
    private static Object clearPasses;            // 影の色を消す処理の控え(間引く回は、空にしておく)
    private static Field clearPassesField;

    private static Method prepare, currentPack, dimensionMap, bufferObjects, idNamespace, idName;
    private static Constructor<?> newId;
    private static Field pipelineField, pipelinesField, blockIdsField, fallbackField;

    /** 撮影の前に呼ぶ。シェーダーを使っていて、専用の処理一式で撮れるなら true(プレビューの大きさで描いてよい) */
    public static boolean start(boolean shot) {
        active = enabled && !shot && !failed && resolved && hooked && ShaderControl.inUse() && packAllows();
        return active;
    }

    /** いまの撮影が、専用の処理一式か */
    public static boolean active() {
        return active;
    }

    /** 撮影のあとに呼ぶ。本来の画面の処理一式に戻す */
    public static void end() {
        active = false;
        entering = false;
        if (keepShadows) {
            keepShadows = false;
            try {
                if (clearPasses != null) clearPassesField.set(shadowOwner, clearPasses);
            } catch (IllegalAccessException | RuntimeException e) {
                fail(e);
            }
            clearPasses = null;
        }
        if (manager == null) return;
        try {
            pipelineField.set(manager, mainPipeline);
        } catch (IllegalAccessException | RuntimeException e) {
            fail(e);
        }
        manager = null;
        mainPipeline = null;
    }

    /**
     * Iris が、レベルを描く前に、ディメンションの処理一式を用意する所(IrisPipelineMixin)。撮影中なら、専用のものを返す。
     * null なら、Iris に任せる。
     */
    public static Object pipelineFor(Object pipelineManager, Object dimension) {
        if (entering) return null;
        hooked = true;
        if (!resolved && !failed) resolve(pipelineManager, dimension);
        if (!active) return null;
        entering = true;
        try {
            Object main = pipelineField.get(pipelineManager);
            Object id = newId.newInstance("cinema", "preview_" + idNamespace.invoke(dimension) + "_" + idName.invoke(dimension));
            boolean created = !((Map<?, ?>) pipelinesField.get(pipelineManager)).containsKey(id);
            if (created) useSamePrograms(dimension, id);
            manager = pipelineManager;
            mainPipeline = main;
            Object own = prepare.invoke(pipelineManager, id);
            if (own == null || main == null || own.getClass() != main.getClass()) {
                // 専用のものを作れなかった。Iris は、作れないとシェーダーを切るので、その印も戻す
                ((Map<?, ?>) pipelinesField.get(pipelineManager)).remove(id);
                if (fallbackField != null) fallbackField.setBoolean(null, false);
                throw new IllegalStateException("Iris could not create the preview pipeline");
            }
            if (created) {
                // ブロックの番号の表は、本来の画面のものと同じ。もう一度入れると、地形が全部作り直しになる
                blockIdsField.setBoolean(own, true);
                Cinema.LOGGER.info("[Cinema][Preview] created an own shader pipeline for the preview");
            }
            planShadows(own);
            return own;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            end();
            return null;
        } finally {
            entering = false;
        }
    }

    /** 撮影の影の深度を、消さずに残すか(IrisShadowMixin) */
    public static boolean keepShadowDepth() {
        if (active) clearHook = true;
        return active && keepShadows;
    }

    /** 影を描かずに、前のものを使うか(IrisShadowMixin) */
    public static boolean skipShadows() {
        if (active) drawHook = true;
        return active && keepShadows;
    }

    // 今回の撮影で、影を描き直すかを決める。カメラの位置・向き・画角が変わったときは、必ず描き直す
    // (影に入れる範囲は、カメラから見える所に合わせて決まるため)
    private static void planShadows(Object own) throws IllegalAccessException {
        var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        boolean same = own == shadowOwner && camera.pos.equals(shadowPos)
                && shadowRotation.equals(camera.viewRotationMatrix, 1.0e-6f)
                && shadowProjection.equals(camera.projectionMatrix, 1.0e-6f);
        if (thinShadows && same && clearHook && drawHook && clearPassesField != null && ++sinceShadows < SHADOW_EVERY) {
            clearPasses = clearPassesField.get(own);
            clearPassesField.set(own, com.google.common.collect.ImmutableList.of());
            keepShadows = true;
            return;
        }
        shadowOwner = own;
        shadowPos = camera.pos;
        shadowRotation.set(camera.viewRotationMatrix);
        shadowProjection.set(camera.projectionMatrix);
        sinceShadows = 0;
    }

    // シェーダーパックは、ディメンションごとに中身が違うことがある。ふりをするディメンションにも、同じ中身を割り当てる
    @SuppressWarnings("unchecked")
    private static void useSamePrograms(Object dimension, Object id) throws ReflectiveOperationException {
        Object pack = ((Optional<?>) currentPack.invoke(null)).orElse(null);
        if (pack == null) return;
        Map<Object, Object> map = (Map<Object, Object>) dimensionMap.invoke(pack);
        Object folder = map.get(dimension);
        if (folder != null) map.put(id, folder);
    }

    // 全体で1つの記憶領域(SSBO)を使うパックは、2つ目を作ると、本来の画面の側が壊れるので、使わない
    private static boolean packAllows() {
        try {
            Object pack = ((Optional<?>) currentPack.invoke(null)).orElse(null);
            return pack != null && ((Map<?, ?>) bufferObjects.invoke(pack)).isEmpty();
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return false;
        }
    }

    private static void resolve(Object pipelineManager, Object dimension) {
        try {
            Class<?> type = pipelineManager.getClass();
            ClassLoader loader = type.getClassLoader();
            Class<?> id = dimension.getClass();
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris", true, loader);
            Class<?> pack = Class.forName("net.irisshaders.iris.shaderpack.ShaderPack", true, loader);
            Class<?> pipeline = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline", true, loader);
            prepare = type.getMethod("preparePipeline", id);
            pipelineField = field(type, "pipeline");
            pipelinesField = field(type, "pipelinesPerDimension");
            blockIdsField = field(pipeline, "initializedBlockIds");
            newId = id.getConstructor(String.class, String.class);
            idNamespace = id.getMethod("getNamespace");
            idName = id.getMethod("getName");
            currentPack = iris.getMethod("getCurrentPack");
            dimensionMap = pack.getMethod("getDimensionMap");
            bufferObjects = pack.getMethod("getBufferObjects");
            try {
                fallbackField = field(iris, "fallback");
            } catch (NoSuchFieldException e) {
                fallbackField = null;
            }
            try {
                Field f = field(pipeline, "shadowClearPasses");
                clearPassesField = f.getType() == com.google.common.collect.ImmutableList.class ? f : null;
            } catch (NoSuchFieldException e) {
                clearPassesField = null;   // 影の間引きだけ、使わない
            }
            resolved = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void fail(Throwable e) {
        Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
        if (!failed) Cinema.LOGGER.warn("[Cinema][Preview] the own shader pipeline is off, using the old way", cause);
        failed = true;
    }
}
