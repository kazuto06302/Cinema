package net.kztmc.mc.cinema.compat;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;

/**
 * キーを押している間だけ、Iris の描画を、NMS(法線マップのシェーダー)のものに切り替える(実験)。
 * Iris に依存しないよう、すべてリフレクションで触る。
 * Iris は、パイプライン(パックの描画の一式)を、ディメンションごとにメモリへ持っていて、描画のたびに、いまのディメンションのものを選ぶ。
 * その表の、いまのディメンションの所を、NMS のパイプラインに差し替えれば、パックの読み込み直しなしに、切り替わる。
 * NMS のパイプラインは、最初に押したときに、1回だけ作る(そのときだけ、止まる)。
 * 世界の設定(ブロックの番号など。Iris の WorldRenderingSettings)は、パックごとに違うことがあるので、切り替えのたびに、パックのものへ戻す。
 * 違いがあるときは、地形を組み直す(短く止まる)。
 * 何かがうまくいかなかったときは、元に戻して、以後は何もしない(ログに出す)。
 */
public final class NmsSwitch {
    private NmsSwitch() {}

    private static boolean failed;
    private static boolean warnedNoPack;
    private static boolean active;               // いま、NMS を出している
    private static Object dimension;             // 差し替えている、ディメンションの識別(NamespacedId)
    private static Object originalPipeline;      // 差し替える前の、普段のパイプライン
    private static Map<String, Object> mainSettings;   // 普段のパックの、世界の設定
    private static final Map<Object, Object> nmsPipelines = new HashMap<>();       // ディメンション → NMS のパイプライン
    private static final Map<Object, Map<String, Object>> nmsSettings = new HashMap<>();   // ディメンション → そのときの世界の設定
    private static FileSystem zipFileSystem;     // NMS が zip のとき、開いたまま持つ

    // Iris の、リフレクションの入り口
    private static boolean initialized;
    private static Class<?> irisClass;
    private static Class<?> idClass;
    private static Method getPipelineManager;
    private static Method getCurrentDimension;
    private static Method createPipeline;
    private static Field currentPackField;
    private static Field pipelineField;
    private static Field pipelinesPerDimensionField;
    private static Object settingsInstance;
    private static Field versionCounterField;   // Sodium の地形のシェーダーを作り直させる番号(あれば)
    private static int checkTicks;              // 切り替えた後、何 tick か、状態をログに出す

    private static void log(String message, Object... args) {
        Cinema.LOGGER.info("[Cinema][NMS] " + message, args);
    }

    /** Sodium が地形のシェーダーを持ち直すきっかけとして、番号を進める */
    private static void bumpSodiumVersion(Object manager) throws ReflectiveOperationException {
        if (versionCounterField == null) {
            log("no versionCounterForSodiumShaderReload field");
            return;
        }
        int before = versionCounterField.getInt(manager);
        versionCounterField.setInt(manager, before + 1);
        log("sodium shader version {} -> {}", before, before + 1);
    }

    private static boolean overridesShaders(Object pipeline) {
        try {
            return (boolean) pipeline.getClass().getMethod("shouldOverrideShaders").invoke(pipeline);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    /** NMS を出しているか */
    public static boolean isActive() {
        return active;
    }

    /** 毎 tick、キーが押されているかどうかを渡す。世界の外では、状態を片づける */
    public static void update(Minecraft mc, boolean held) {
        if (failed) return;
        if (mc.level == null) {
            reset();
            return;
        }
        if (!ShaderControl.available()) return;
        try {
            if (held && !active) activate(mc);
            else if (!held && active) deactivate(mc);
            if (active && checkTicks > 0) {
                checkTicks--;
                logCurrent();
            }
        } catch (ReflectiveOperationException | IOException | RuntimeException ex) {
            Cinema.LOGGER.error("[Cinema] NMS switching failed and was turned off", ex);
            failed = true;
            try {
                if (active) deactivate(mc);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 戻せなかった
            }
        }
    }

    /** 切り替えの直後、Iris が実際に使っているパイプラインを、ログに出す */
    @SuppressWarnings("unchecked")
    private static void logCurrent() throws ReflectiveOperationException {
        Object manager = getPipelineManager.invoke(null);
        Object now = pipelineField.get(manager);
        Map<Object, Object> map = (Map<Object, Object>) pipelinesPerDimensionField.get(manager);
        log("in use: manager.pipeline is nms: {}, map entry is nms: {}, class {}",
                now == nmsPipelines.get(dimension), map.get(dimension) == nmsPipelines.get(dimension),
                now == null ? "null" : now.getClass().getSimpleName());
    }

    private static void init() throws ReflectiveOperationException {
        if (initialized) return;
        irisClass = Class.forName("net.irisshaders.iris.Iris");
        idClass = Class.forName("net.irisshaders.iris.shaderpack.materialmap.NamespacedId");
        getPipelineManager = irisClass.getMethod("getPipelineManager");
        getCurrentDimension = irisClass.getMethod("getCurrentDimension");
        createPipeline = irisClass.getDeclaredMethod("createPipeline", idClass);
        createPipeline.setAccessible(true);
        currentPackField = irisClass.getDeclaredField("currentPack");
        currentPackField.setAccessible(true);
        Class<?> manager = Class.forName("net.irisshaders.iris.pipeline.PipelineManager");
        pipelineField = manager.getDeclaredField("pipeline");
        pipelineField.setAccessible(true);
        pipelinesPerDimensionField = manager.getDeclaredField("pipelinesPerDimension");
        pipelinesPerDimensionField.setAccessible(true);
        Class<?> settings = Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings");
        settingsInstance = settings.getField("INSTANCE").get(null);
        try {
            versionCounterField = manager.getDeclaredField("versionCounterForSodiumShaderReload");
            versionCounterField.setAccessible(true);
        } catch (NoSuchFieldException ex) {
            versionCounterField = null;
        }
        initialized = true;
    }

    @SuppressWarnings("unchecked")
    private static void activate(Minecraft mc) throws ReflectiveOperationException, IOException {
        init();
        Object manager = getPipelineManager.invoke(null);
        Object dim = getCurrentDimension.invoke(null);
        Map<Object, Object> map = (Map<Object, Object>) pipelinesPerDimensionField.get(manager);
        Object current = map.get(dim);
        if (current == null) return;   // まだ、普段のパイプラインが作られていない(世界に入った直後など)

        Map<String, Object> main = snapshot(settingsInstance);
        Object nms = nmsPipelines.get(dim);
        if (nms == null) {
            nms = createNmsPipeline(dim);
            if (nms == null) return;
            nmsPipelines.put(dim, nms);
            nmsSettings.put(dim, snapshot(settingsInstance));
            restore(mc, settingsInstance, main, false);   // 作るときに書き換わった設定を、普段のものへ戻す(まだ切り替えていない)
        }

        dimension = dim;
        originalPipeline = current;
        mainSettings = main;
        map.put(dim, nms);
        pipelineField.set(manager, nms);
        log("activate: main={} (overrides shaders: {}), nms={} (overrides shaders: {})",
                current.getClass().getSimpleName(), overridesShaders(current),
                nms.getClass().getSimpleName(), overridesShaders(nms));
        restore(mc, settingsInstance, nmsSettings.get(dim), true);
        bumpSodiumVersion(manager);
        active = true;
        checkTicks = 3;
    }

    @SuppressWarnings("unchecked")
    private static void deactivate(Minecraft mc) throws ReflectiveOperationException {
        init();
        Object manager = getPipelineManager.invoke(null);
        Map<Object, Object> map = (Map<Object, Object>) pipelinesPerDimensionField.get(manager);
        if (dimension != null && originalPipeline != null) {
            map.put(dimension, originalPipeline);
            pipelineField.set(manager, originalPipeline);
            log("deactivate: back to {}", originalPipeline.getClass().getSimpleName());
            restore(mc, settingsInstance, mainSettings, true);
            bumpSodiumVersion(manager);
        }
        active = false;
        dimension = null;
        originalPipeline = null;
        mainSettings = null;
    }

    /** 世界から出たとき・失敗したとき: NMS のパイプラインを捨てる */
    private static void reset() {
        if (nmsPipelines.isEmpty() && !active) return;
        active = false;
        dimension = null;
        originalPipeline = null;
        mainSettings = null;
        for (Object p : nmsPipelines.values()) {
            try {
                p.getClass().getMethod("destroy").invoke(p);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 捨てられなかった
            }
        }
        nmsPipelines.clear();
        nmsSettings.clear();
        if (zipFileSystem != null) {
            try {
                zipFileSystem.close();
            } catch (IOException ignored) {
                // 閉じられなかった
            }
            zipFileSystem = null;
        }
    }

    // ================= NMS のパイプラインを作る =================

    private static Object createNmsPipeline(Object dim) throws ReflectiveOperationException, IOException {
        Path pack = findNmsPack();
        if (pack == null) {
            if (!warnedNoPack) {
                warnedNoPack = true;
                Cinema.LOGGER.warn("[Cinema] no shader pack with \"NMS\" in its name was found in the shaderpacks folder");
            }
            return null;
        }
        Path root = openPackRoot(pack);
        Class<?> packClass = Class.forName("net.irisshaders.iris.shaderpack.ShaderPack");
        Class<?> immutableList = Class.forName("com.google.common.collect.ImmutableList");
        Constructor<?> ctor = packClass.getConstructor(Path.class, Map.class, immutableList, boolean.class);
        Object defines = Class.forName("net.irisshaders.iris.gl.shader.StandardMacros")
                .getMethod("createStandardEnvironmentDefines").invoke(null);
        Object nmsPack = ctor.newInstance(root, Map.of(), defines, !Files.isDirectory(pack));

        log("creating the NMS pipeline from {} (zip: {})", pack.getFileName(), !Files.isDirectory(pack));
        Object saved = currentPackField.get(null);
        currentPackField.set(null, nmsPack);   // パイプラインは、いまのパックから作られる。作る間だけ、NMS にする
        try {
            Object created = createPipeline.invoke(null, dim);
            log("created: {}", created == null ? "null" : created.getClass().getSimpleName());
            return created;
        } catch (InvocationTargetException ex) {
            throw ex;
        } finally {
            currentPackField.set(null, saved);
        }
    }

    /** shaderpacks フォルダで、名前に NMS を含む、最初のパック(zip かフォルダ) */
    private static Path findNmsPack() {
        Path dir = ShaderControl.packsDirectory();
        if (dir == null) return null;
        List<String> names = ShaderControl.packs();
        for (String n : names) {
            if (n.toUpperCase(Locale.ROOT).contains("NMS")) return dir.resolve(n);
        }
        return null;
    }

    /** パックの、shaders フォルダがある場所(zip なら、zip の中)を返す */
    private static Path openPackRoot(Path pack) throws IOException {
        Path root = pack;
        if (!Files.isDirectory(pack)) {
            if (zipFileSystem != null) zipFileSystem.close();
            zipFileSystem = FileSystems.newFileSystem(pack, NmsSwitch.class.getClassLoader());
            root = zipFileSystem.getRootDirectories().iterator().next();
        }
        if (Files.isDirectory(root.resolve("shaders"))) return root;
        try (Stream<Path> s = Files.walk(root, 3)) {
            return s.filter(p -> p.getFileName() != null && "shaders".equals(p.getFileName().toString()) && Files.isDirectory(p))
                    .map(Path::getParent)
                    .findFirst()
                    .orElseThrow(() -> new IOException("no shaders folder in " + pack));
        }
    }

    // ================= Iris の世界の設定(パックごとに違う) =================

    private static Map<String, Object> snapshot(Object settings) throws ReflectiveOperationException {
        Map<String, Object> values = new HashMap<>();
        for (Field f : settings.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || "reloadRequired".equals(f.getName())) continue;
            f.setAccessible(true);
            values.put(f.getName(), f.get(settings));
        }
        return values;
    }

    /** 設定を、values に戻す。変わった所があって、組み直しが要るなら、地形を組み直す */
    private static void restore(Minecraft mc, Object settings, Map<String, Object> values, boolean rebuildIfChanged)
            throws ReflectiveOperationException {
        boolean changed = false;
        StringBuilder names = new StringBuilder();
        for (Field f : settings.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || "reloadRequired".equals(f.getName())) continue;
            f.setAccessible(true);
            if (!values.containsKey(f.getName())) continue;
            Object now = f.get(settings);
            Object want = values.get(f.getName());
            if (now != want && !Objects.equals(now, want)) {
                changed = true;
                names.append(f.getName()).append(' ');
            }
            f.set(settings, want);
        }
        try {
            settings.getClass().getMethod("clearReloadRequired").invoke(settings);
        } catch (NoSuchMethodException ignored) {
            // なければ、そのまま
        }
        log("world settings changed: [{}] (rebuild: {})", names.toString().trim(), changed && rebuildIfChanged);
        if (changed && rebuildIfChanged && mc.levelExtractor != null) mc.levelExtractor.allChanged();
    }
}
