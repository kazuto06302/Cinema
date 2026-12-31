package net.kztmc.mc.cinema.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Gives the camera preview its own Sodium render lists and draw batches.
 * They are separate from the main ones, so the two do not invalidate each other on every capture.
 * Only sections visible from the camera are drawn. Visibility is computed on Sodium's own thread and reused while nothing
 * changes.
 * Uses reflection on Sodium internals. If anything is missing, SodiumIsolation draws every section in the frustum instead, as it
 * does for screenshots.
 */
public final class PreviewTerrain {
    private PreviewTerrain() {}

    /** Added to Sodium's RenderRegion by PreviewSodiumRegionMixin */
    public interface Region {
        /** Clears the preview batches, called when the geometry was moved */
        void cinema$clearPreview();
    }

    private static final String CHUNK = "net.caffeinemc.mods.sodium.client.render.chunk.";
    private static final long REFRESH_NANOS = 250_000_000L;   // How often visibility is recomputed while the terrain keeps changing

    private static boolean failed;
    private static boolean resolved;
    private static boolean listHook, batchHook, finalHook;   // Set once the mixins are seen to run

    private static boolean active;      // Capturing a preview with our own lists
    private static boolean building;

    private static Constructor<?> newTask, newCollector, newList;
    private static Method submit, result, treeLocal, treeRegular, treeWide, validFor, traverse, createLists;
    private static Method searchDistance, renderDistance, outOfGraph, chunkCoord, visibleCount;
    private static Method newBatch, clearBatch, deleteBatch, shadowActive;
    private static Field culler, executor, level, regions, renderLists, renderTree;
    private static int batchCapacity;

    private static Object owner;                 // The RenderSectionManager the results belong to. It changes with the world or the settings
    private static Object local, regular, wide;  // Valid for this exact view, within the same section, and up to the next section
    private static final View localView = new View();
    private static final View lastView = new View();
    private static int changes;
    private static int computedChanges;
    private static long computedAt;
    private static int listFrame;
    private static int loggedBefore = -1;
    private static boolean logged;

    private static final class View {
        private boolean set;
        private double x, y, z;
        private final Quaternionf rotation = new Quaternionf();
        private final Matrix4f matrix = new Matrix4f();

        void copy(Camera camera, Matrix4f cull) {
            Vec3 p = camera.position();
            x = p.x();
            y = p.y();
            z = p.z();
            rotation.set(camera.rotation());
            if (cull != null) matrix.set(cull);
            set = true;
        }

        boolean same(Camera camera, Matrix4f cull) {
            Vec3 p = camera.position();
            return set && p.x() == x && p.y() == y && p.z() == z && rotation.equals(camera.rotation(), 1.0e-5f)
                    && (cull == null || matrix.equals(cull, 1.0e-5f));
        }
    }

    static boolean start(boolean shot) {
        active = !shot && !failed && resolved && listHook && batchHook && finalHook;
        return active;
    }

    static void stop() {
        active = false;
        building = false;
    }

    public static void forget() {
        if (owner == null) return;
        owner = null;
        local = regular = wide = null;
        localView.set = false;
        lastView.set = false;
    }

    public static void terrainChanged() {
        changes++;
    }

    /** Called where Sodium builds its render lists. Returns true if our own list was built and Sodium should skip it. */
    public static boolean buildLists(Object manager, Camera camera, Object viewport, Object fog) {
        if (inShadowPass()) return false;   // The Iris shadow pass uses the Iris lists
        finalHook = true;
        if (!resolved && !failed) resolve(manager.getClass());
        if (!active) return false;
        try {
            if (build(manager, camera, viewport, fog)) return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
        }
        stop();
        SodiumIsolation.fallBack();
        return false;
    }

    /** Remembers the section count once, for the log */
    public static void builtByOldWay(Object manager) {
        if (loggedBefore >= 0 || failed || !resolved || inShadowPass()) return;
        try {
            loggedBefore = (int) visibleCount.invoke(manager);
        } catch (ReflectiveOperationException | RuntimeException e) {
            loggedBefore = 0;
        }
    }

    public static boolean ownList() {
        if (!listHook) listHook = CameraPreview.capturing() != null;
        return building;
    }

    public static boolean ownBatches() {
        if (!batchHook) batchHook = CameraPreview.capturing() != null;
        return active && !inShadowPass();
    }

    public static Object createList(Object region) {
        try {
            return newList.newInstance(region);
        } catch (ReflectiveOperationException e) {
            throw fail(e);
        }
    }

    public static Map<Object, Object> createBatchMap() {
        return new IdentityHashMap<>();
    }

    public static Object createBatch() {
        try {
            return newBatch.invoke(null, batchCapacity);
        } catch (ReflectiveOperationException e) {
            throw fail(e);
        }
    }

    public static void clearBatch(Object batch) {
        try {
            clearBatch.invoke(batch);
        } catch (ReflectiveOperationException e) {
            throw fail(e);
        }
    }

    public static void deleteBatch(Object batch) {
        try {
            deleteBatch.invoke(batch);
        } catch (ReflectiveOperationException e) {
            throw fail(e);
        }
    }

    private static boolean build(Object manager, Camera camera, Object viewport, Object fog) throws ReflectiveOperationException {
        if ((boolean) outOfGraph.invoke(manager, chunkCoord.invoke(viewport))) return false;   // The section of the camera is not loaded
        if (owner != manager) {
            forget();
            owner = manager;
        }
        float near = (float) searchDistance.invoke(manager, fog);
        float full = (float) renderDistance.invoke(manager);
        Matrix4f cull = SodiumIsolation.cullMatrix();
        boolean still = lastView.same(camera, cull);
        lastView.copy(camera, cull);

        long now = System.nanoTime();
        Object tree = pick(camera, cull, viewport, near, full);
        boolean waited = now - computedAt >= REFRESH_NANOS;
        // While moving, use a wider result. Once it stops, compute for the exact view
        if (tree == null || waited && (computedChanges != changes || still && tree != local)) {
            compute(manager, viewport, near, full);
            localView.copy(camera, cull);
            tree = pick(camera, cull, viewport, near, full);
            if (tree == null) return false;
        }

        Object collector = newCollector.newInstance(regions.get(manager), ++listFrame);
        Object lists;
        building = true;
        try {
            traverse.invoke(tree, collector, viewport, near);
            lists = createLists.invoke(collector, viewport);
        } finally {
            building = false;
        }
        renderLists.set(manager, lists);   // SodiumIsolation restores it after the capture
        renderTree.set(manager, tree);
        if (Dev.on() && !logged && still) {
            logged = true;
            Dev.log("Preview", "own terrain list in use: {} sections (was {})", visibleCount.invoke(manager), loggedBefore);
        }
        return true;
    }

    private static Object pick(Camera camera, Matrix4f cull, Object viewport, float near, float full) throws ReflectiveOperationException {
        if (local != null && localView.same(camera, cull) && (boolean) validFor.invoke(local, viewport, near)) return local;
        if (regular != null && (boolean) validFor.invoke(regular, viewport, full)) return regular;
        if (wide != null && (boolean) validFor.invoke(wide, viewport, full)) return wide;
        return null;
    }

    // Sodium has a single cull thread, so this runs after the main computation and never alongside it.
    // The render thread waits here, so the section table cannot change meanwhile.
    private static void compute(Object manager, Object viewport, float near, float full) throws ReflectiveOperationException {
        boolean occlusion = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.smartCull;
        int seen = changes;
        Object task = newTask.newInstance(viewport, full, near, listFrame, culler.get(manager), occlusion, level.get(manager));
        submit.invoke(task, executor.get(manager));
        Object done = result.invoke(task);
        local = treeLocal.invoke(done);
        regular = treeRegular.invoke(done);
        wide = treeWide.invoke(done);
        computedChanges = seen;
        computedAt = System.nanoTime();
    }

    private static boolean inShadowPass() {
        if (shadowActive == null) return false;
        try {
            return (boolean) shadowActive.invoke(null);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static void resolve(Class<?> manager) {
        try {
            ClassLoader loader = manager.getClassLoader();
            Class<?> viewport = Class.forName("net.caffeinemc.mods.sodium.client.render.viewport.Viewport", true, loader);
            Class<?> region = Class.forName(CHUNK + "region.RenderRegion", true, loader);
            Class<?> regionManager = Class.forName(CHUNK + "region.RenderRegionManager", true, loader);
            Class<?> list = Class.forName(CHUNK + "lists.ChunkRenderList", true, loader);
            Class<?> collector = Class.forName(CHUNK + "lists.VisibleChunkCollector", true, loader);
            Class<?> tree = Class.forName(CHUNK + "occlusion.SectionTree", true, loader);
            Class<?> task = Class.forName(CHUNK + "async.CullTask", true, loader);
            Class<?> cullResult = Class.forName(CHUNK + "async.CullResult", true, loader);
            Class<?> batch = Class.forName("net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch", true, loader);
            Class<?> facing = Class.forName("net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing", true, loader);

            culler = field(manager, "occlusionCuller");
            executor = field(manager, "asyncCullExecutor");
            level = field(manager, "level");
            regions = field(manager, "regions");
            renderLists = field(manager, "renderLists");
            renderTree = field(manager, "renderTree");
            newTask = task.getConstructor(viewport, float.class, float.class, int.class, culler.getType(), boolean.class,
                    Level.class);
            newCollector = collector.getConstructor(regionManager, int.class);
            newList = list.getConstructor(region);
            submit = task.getMethod("submitTo", ExecutorService.class);
            result = task.getMethod("getResult");
            treeLocal = open(cullResult.getMethod("getCullTreeLocal"));
            treeRegular = open(cullResult.getMethod("getCullTreeRegular"));
            treeWide = open(cullResult.getMethod("getCullTreeWide"));
            validFor = tree.getMethod("isValidFor", viewport, float.class);
            traverse = tree.getMethod("traverse", collector, viewport, float.class);
            createLists = collector.getMethod("createRenderLists", viewport);
            renderDistance = open(manager.getDeclaredMethod("getRenderDistance"));
            outOfGraph = open(manager.getDeclaredMethod("isOutOfGraph", SectionPos.class));
            chunkCoord = viewport.getMethod("getChunkCoord");
            visibleCount = manager.getMethod("getVisibleChunkCount");
            for (Method m : manager.getDeclaredMethods()) {
                if (m.getName().equals("getSearchDistance") && m.getParameterCount() == 1) searchDistance = open(m);
            }
            if (searchDistance == null) throw new NoSuchMethodException("getSearchDistance");
            newBatch = batch.getMethod("newBatch", int.class);
            clearBatch = batch.getMethod("clear");
            deleteBatch = open(batch.getMethod("delete"));
            batchCapacity = facing.getField("COUNT").getInt(null) * region.getField("REGION_SIZE").getInt(null) + 1;

            // Stale batches would corrupt the terrain, so give up if any of the invalidation hooks is missing
            if (!Region.class.isAssignableFrom(region)) throw new NoSuchMethodException("RenderRegion mixin");
            need(region, "getRenderList", "getCachedBatch", "clearAllCachedBatches", "clearCachedBatchFor", "delete", "update",
                    "removeSection", "onGeometryBufferChange", "onIndexBufferChange", "onGeometrySegmentChange", "onIndexSegmentChange");
            need(manager, "markGraphDirty", "updateSectionInfo");
            boolean upload = false;
            for (Method m : regionManager.getDeclaredMethods()) {
                upload |= m.getName().equals("uploadResults") && m.getParameterCount() == 3 && m.getParameterTypes()[0] == region;
            }
            if (!upload) throw new NoSuchMethodException("uploadResults");

            if (LinkedMods.IRIS) {
                shadowActive = Class.forName("net.irisshaders.iris.shadows.ShadowRenderingState", true, loader)
                        .getMethod("areShadowsCurrentlyBeingRendered");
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

    private static Method open(Method m) {
        m.setAccessible(true);
        return m;
    }

    private static void need(Class<?> type, String... names) throws NoSuchMethodException {
        for (String name : names) {
            boolean found = false;
            for (Method m : type.getDeclaredMethods()) found |= m.getName().equals(name);
            if (!found) throw new NoSuchMethodException(type.getSimpleName() + "#" + name);
        }
    }

    private static IllegalStateException fail(Throwable e) {
        Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
        if (!failed) Cinema.LOGGER.warn("[Cinema][Preview] the own terrain list is off, using the old way", cause);
        failed = true;
        forget();
        return new IllegalStateException(cause);
    }
}
