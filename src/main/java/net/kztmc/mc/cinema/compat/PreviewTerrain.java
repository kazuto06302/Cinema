package net.kztmc.mc.cinema.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Sodium を入れているとき、カメラのプレビュー専用に、「描く地形の一覧」と「描画命令の控え」を持つ。
 * <ul>
 * <li>本来の画面のものと分けるので、撮影のたびに、互いの一覧と控えを消し合わない。</li>
 * <li>定点カメラから本当に見える区画だけを描く(壁の裏・地下の洞窟は描かない)。見える区画の計算は、Sodium の
 *     計算用のスレッドに頼み、カメラも地形も変わらない間は、結果を使い回す。</li>
 * </ul>
 * Sodium の内部に触れるので、リフレクションで行う。1つでも見つからない・失敗したときは、今までの方式
 * (SodiumIsolation。向きに入る区画を、全部描く)に戻る。書き出し用の撮影も、今までの方式のまま。
 */
public final class PreviewTerrain {
    private PreviewTerrain() {}

    /** Sodium の RenderRegion(8×4×8 区画のまとまり)に足す、プレビュー用の一覧と控え(PreviewSodiumRegionMixin) */
    public interface Region {
        /** プレビュー用の描画命令の控えを、空にする(形のデータの置き場所が変わったとき) */
        void cinema$clearPreview();
    }

    private static final String CHUNK = "net.caffeinemc.mods.sodium.client.render.chunk.";
    private static final long REFRESH_NANOS = 250_000_000L;   // 地形が変わり続けている間、見える区画を計算し直す間隔

    private static boolean failed;
    private static boolean resolved;
    private static boolean listHook, batchHook, finalHook;   // Mixin が効いているか(今までの方式の撮影中に、呼ばれるかで確かめる)

    private static boolean active;      // プレビューの撮影中で、専用の一覧を使っている
    private static boolean building;    // 専用の一覧を作っている最中

    // Sodium の部品
    private static Constructor<?> newTask, newCollector, newList;
    private static Method submit, result, treeLocal, treeRegular, treeWide, validFor, traverse, createLists;
    private static Method searchDistance, renderDistance, outOfGraph, chunkCoord, visibleCount;
    private static Method newBatch, clearBatch, deleteBatch, shadowActive;
    private static Field culler, executor, level, regions, renderLists, renderTree;
    private static int batchCapacity;

    // 計算済みの、見える区画
    private static Object owner;                 // 計算したときの RenderSectionManager(ワールドや設定が変わると、別物になる)
    private static Object local, regular, wide;  // その視点ちょうど / 同じ区画の中 / 隣の区画まで、で使えるもの
    private static final View localView = new View();
    private static final View lastView = new View();
    private static int changes;                  // 地形の見え方が変わった回数
    private static int computedChanges;
    private static long computedAt;
    private static int listFrame;                // 一覧の番号(作るたびに進める)
    private static int loggedBefore = -1;
    private static boolean logged;

    /** 視点(位置・向き・画角)。同じかどうかを比べる */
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

    // ---- 撮影の前後(SodiumIsolation から) ----

    /** これから撮るプレビューで、専用の一覧を使えるか。使えるなら、使い始める */
    static boolean start(boolean shot) {
        active = !shot && !failed && resolved && listHook && batchHook && finalHook;
        return active;
    }

    static void stop() {
        active = false;
        building = false;
    }

    /** ワールドを出た・プレビューを閉じたとき。計算した結果を手放す */
    public static void forget() {
        if (owner == null) return;
        owner = null;
        local = regular = wide = null;
        localView.set = false;
        lastView.set = false;
    }

    // ---- Mixin から ----

    /** 地形の見え方が変わった(区画の増減・作り直し) */
    public static void terrainChanged() {
        changes++;
    }

    /**
     * 撮影中に、Sodium が「見える区画の一覧」を作る所。専用の一覧を作れたら true(Sodium の処理は飛ばす)。
     * false なら、今までの方式で作らせる。
     */
    public static boolean buildLists(Object manager, Camera camera, Object viewport, Object fog) {
        if (inShadowPass()) return false;   // Iris の影の描画は、Iris の一覧を使う
        finalHook = true;
        if (!resolved && !failed) resolve(manager.getClass());
        if (!active) return false;
        try {
            if (build(manager, camera, viewport, fog)) return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
        }
        stop();
        SodiumIsolation.fallBack();   // この回は、今までの方式で描く
        return false;
    }

    /** 今までの方式で作り終えたあと。比べるために、描く区画の数を1回だけ控える */
    public static void builtByOldWay(Object manager) {
        if (loggedBefore >= 0 || failed || !resolved || inShadowPass()) return;
        try {
            loggedBefore = (int) visibleCount.invoke(manager);
        } catch (ReflectiveOperationException | RuntimeException e) {
            loggedBefore = 0;
        }
    }

    /** RenderRegion#getRenderList: 専用の一覧を作っている最中は、専用のものを使う */
    public static boolean ownList() {
        if (!listHook) listHook = net.kztmc.mc.cinema.ui.panel.CameraPreview.capturing() != null;
        return building;
    }

    /** RenderRegion の描画命令の控え: 専用のものを使うか(Iris の影の描画では使わない) */
    public static boolean ownBatches() {
        if (!batchHook) batchHook = net.kztmc.mc.cinema.ui.panel.CameraPreview.capturing() != null;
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

    // ---- 見える区画の計算 ----

    private static boolean build(Object manager, Camera camera, Object viewport, Object fog) throws ReflectiveOperationException {
        if ((boolean) outOfGraph.invoke(manager, chunkCoord.invoke(viewport))) return false;   // カメラのある区画が、読み込まれていない
        if (owner != manager) {
            forget();
            owner = manager;
        }
        float near = (float) searchDistance.invoke(manager, fog);
        float full = (float) renderDistance.invoke(manager);
        Matrix4f cull = SodiumIsolation.cullMatrix();
        boolean still = lastView.same(camera, cull);   // 前の撮影から、動いていない
        lastView.copy(camera, cull);

        long now = System.nanoTime();
        Object tree = pick(camera, cull, viewport, near, full);
        boolean waited = now - computedAt >= REFRESH_NANOS;
        // 動かしている間は、広めの結果(同じ区画の中なら使える)で描き、止まったら、その視点ちょうどで計算する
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
        renderLists.set(manager, lists);   // 撮影のあとで、SodiumIsolation が元に戻す
        renderTree.set(manager, tree);
        if (!logged && still) {
            logged = true;
            Cinema.LOGGER.info("[Cinema][Preview] own terrain list in use: {} sections (was {})", visibleCount.invoke(manager), loggedBefore);
        }
        return true;
    }

    private static Object pick(Camera camera, Matrix4f cull, Object viewport, float near, float full) throws ReflectiveOperationException {
        if (local != null && localView.same(camera, cull) && (boolean) validFor.invoke(local, viewport, near)) return local;
        if (regular != null && (boolean) validFor.invoke(regular, viewport, full)) return regular;
        if (wide != null && (boolean) validFor.invoke(wide, viewport, full)) return wide;
        return null;
    }

    // Sodium の計算用のスレッドは1本で、本来の画面の計算と順番に行われる(同時に走ると、区画の印を壊し合う)。
    // 待っている間は、描画スレッドが止まっているので、区画の表が途中で変わることもない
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

    // ---- 準備 ----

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
                    net.minecraft.world.level.Level.class);
            newCollector = collector.getConstructor(regionManager, int.class);
            newList = list.getConstructor(region);
            submit = task.getMethod("submitTo", java.util.concurrent.ExecutorService.class);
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

            // 控えを古いまま使うと、地形の絵が壊れる。控えを消す合図の所が、1つでも無ければ、使わない
            if (!Region.class.isAssignableFrom(region)) throw new NoSuchMethodException("RenderRegion mixin");
            need(region, "getRenderList", "getCachedBatch", "clearAllCachedBatches", "clearCachedBatchFor", "delete", "update",
                    "removeSection", "onGeometryBufferChange", "onIndexBufferChange", "onGeometrySegmentChange", "onIndexSegmentChange");
            need(manager, "markGraphDirty", "updateSectionInfo");
            boolean upload = false;
            for (Method m : regionManager.getDeclaredMethods()) {
                upload |= m.getName().equals("uploadResults") && m.getParameterCount() == 3 && m.getParameterTypes()[0] == region;
            }
            if (!upload) throw new NoSuchMethodException("uploadResults");

            if (FabricLoader.getInstance().isModLoaded("iris")) {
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
