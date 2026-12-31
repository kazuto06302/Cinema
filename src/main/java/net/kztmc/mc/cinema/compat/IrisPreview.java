package net.kztmc.mc.cinema.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import com.google.common.collect.ImmutableList;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Gives the camera preview its own Iris pipeline (render targets, shadows, history).
 * Iris rebuilds a pipeline whenever its size changes, so sharing the main one would force the preview to render at full size.
 * Iris keeps one pipeline per dimension, so the preview pretends to be another dimension while capturing.
 * Uses reflection on Iris internals. If that fails, the preview renders at the size of the main screen.
 */
public final class IrisPreview {
    private IrisPreview() {}

    public static boolean enabled = true;
    public static boolean thinShadows;
    private static final int SHADOW_EVERY = 3;   // When thinning, shadows are redrawn once every this many captures

    private static boolean failed;
    private static boolean resolved;
    private static boolean hooked;     // Set once the mixin is seen to run
    private static boolean active;
    private static boolean entering;   // Iris is preparing our pipeline right now
    private static Object manager;     // Iris PipelineManager during a capture
    private static Object mainPipeline;

    // Shadow maps stay in our own pipeline, so they can be reused while the camera does not move
    private static boolean clearHook, drawHook;   // Set once the mixins are seen to run
    private static boolean keepShadows;
    private static Object shadowOwner;            // Pipeline that holds the drawn shadows
    private static int sinceShadows;
    private static final Matrix4f shadowRotation = new Matrix4f();
    private static final Matrix4f shadowProjection = new Matrix4f();
    private static Vec3 shadowPos;
    private static Object clearPasses;            // Shadow clear passes, taken out while shadows are reused
    private static Field clearPassesField;

    private static Method prepare, currentPack, dimensionMap, bufferObjects, idNamespace, idName;
    private static Constructor<?> newId;
    private static Field pipelineField, pipelinesField, blockIdsField, fallbackField;

    /** Returns true if the capture can use its own pipeline, and so render at the preview size */
    public static boolean start(boolean shot) {
        active = enabled && !shot && !failed && resolved && hooked && ShaderControl.inUse() && packAllows();
        return active;
    }

    public static boolean active() {
        return active;
    }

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

    /** Called where Iris prepares the pipeline of a dimension (IrisPipelineMixin). Returns null to leave it to Iris. */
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
                // Iris turns shaders off when it cannot create a pipeline, so undo that as well
                ((Map<?, ?>) pipelinesField.get(pipelineManager)).remove(id);
                if (fallbackField != null) fallbackField.setBoolean(null, false);
                throw new IllegalStateException("Iris could not create the preview pipeline");
            }
            if (created) {
                // The block id table is the same as the main one. Setting it again would rebuild all terrain
                blockIdsField.setBoolean(own, true);
                Dev.log("Preview", "created an own shader pipeline for the preview");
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

    public static boolean keepShadowDepth() {
        if (active) clearHook = true;
        return active && keepShadows;
    }

    public static boolean skipShadows() {
        if (active) drawHook = true;
        return active && keepShadows;
    }

    // Redraw whenever the camera changed, since the shadow range depends on what it sees
    private static void planShadows(Object own) throws IllegalAccessException {
        var camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        boolean same = own == shadowOwner && camera.pos.equals(shadowPos)
                && shadowRotation.equals(camera.viewRotationMatrix, 1.0e-6f)
                && shadowProjection.equals(camera.projectionMatrix, 1.0e-6f);
        if (thinShadows && same && clearHook && drawHook && clearPassesField != null && ++sinceShadows < SHADOW_EVERY) {
            clearPasses = clearPassesField.get(own);
            clearPassesField.set(own, ImmutableList.of());
            keepShadows = true;
            return;
        }
        shadowOwner = own;
        shadowPos = camera.pos;
        shadowRotation.set(camera.viewRotationMatrix);
        shadowProjection.set(camera.projectionMatrix);
        sinceShadows = 0;
    }

    // Packs can differ per dimension, so give the fake dimension the same programs
    @SuppressWarnings("unchecked")
    private static void useSamePrograms(Object dimension, Object id) throws ReflectiveOperationException {
        Object pack = ((Optional<?>) currentPack.invoke(null)).orElse(null);
        if (pack == null) return;
        Map<Object, Object> map = (Map<Object, Object>) dimensionMap.invoke(pack);
        Object folder = map.get(dimension);
        if (folder != null) map.put(id, folder);
    }

    // A second pipeline would break the main one for packs with SSBOs, which are shared globally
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
                clearPassesField = f.getType() == ImmutableList.class ? f : null;
            } catch (NoSuchFieldException e) {
                clearPassesField = null;   // Only shadow thinning is unavailable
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
