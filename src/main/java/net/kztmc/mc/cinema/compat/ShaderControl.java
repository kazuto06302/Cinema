package net.kztmc.mc.cinema.compat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;

/**
 * Iris のシェーダーパックを、切り替える。Iris に依存しないよう、すべてリフレクションで呼ぶ
 * (公開 API(IrisApi)にはパックを選ぶ機能がないので、内部の Iris / IrisConfig も使う)。
 * 呼べなかったときは、false を返して、何も変えない。
 */
public final class ShaderControl {
    private ShaderControl() {}

    /** 「シェーダーなし」を表す名前 */
    public static final String OFF = "\u0000off";

    private static boolean checked;
    private static boolean loaded;
    private static Object api;               // IrisApi
    private static Method apiInUse;          // isShaderPackInUse()
    private static Method apiConfig;         // getConfig()
    private static Class<?> irisClass;       // net.irisshaders.iris.Iris

    private static void init() {
        if (checked) return;
        checked = true;
        loaded = FabricLoader.getInstance().isModLoaded("iris");
        if (!loaded) return;
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            api = apiClass.getMethod("getInstance").invoke(null);
            apiInUse = apiClass.getMethod("isShaderPackInUse");
            apiConfig = apiClass.getMethod("getConfig");
            irisClass = Class.forName("net.irisshaders.iris.Iris");
        } catch (ReflectiveOperationException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not query Iris; shader switching is unavailable", ex);
            loaded = false;
        }
    }

    /** Iris があり、切り替えられるか */
    public static boolean available() {
        init();
        return loaded;
    }

    /** いま、シェーダーパックを使っているか */
    public static boolean inUse() {
        init();
        if (!loaded) return false;
        try {
            return (boolean) apiInUse.invoke(api);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    /**
     * Iris が「いま描いているのは何か」として持っている段階(WorldRenderingPhase)を控える。パックを使っていなければ null。
     * 地形(executeSolid)を、もう一度描くと、Iris がこの段階を地形に書き換えて、戻さない。戻さないと、そのあとの手や GUI が、
     * パックに、地形として描かれてしまう。描く前に控えて、描いたあとに restorePhase で戻す。
     */
    public static Object[] savePhase() {
        init();
        if (!loaded || !inUse()) return null;
        try {
            Object manager = irisClass.getMethod("getPipelineManager").invoke(null);
            Object pipeline = manager.getClass().getMethod("getPipelineNullable").invoke(manager);
            if (pipeline == null) return null;
            Object phase = pipeline.getClass().getMethod("getPhase").invoke(pipeline);
            return new Object[] {pipeline, phase};
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /** savePhase で控えた段階に戻す */
    public static void restorePhase(Object[] saved) {
        if (saved == null) return;
        try {
            Object pipeline = saved[0];
            for (Method m : pipeline.getClass().getMethods()) {
                if (m.getName().equals("setPhase") && m.getParameterCount() == 1) {
                    m.invoke(pipeline, saved[1]);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // 戻せなかったときは、そのまま
        }
    }

    /** いま使っているパックの名前。使っていなければ OFF、分からなければ null */
    public static String current() {
        init();
        if (!loaded) return OFF;
        if (!inUse()) return OFF;
        try {
            Object name = irisClass.getMethod("getCurrentPackName").invoke(null);
            if (name instanceof String s && !s.isBlank()) return s;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 次の方法へ
        }
        try {
            Object config = irisClass.getMethod("getIrisConfig").invoke(null);
            Object name = config.getClass().getMethod("getShaderPackName").invoke(config);
            if (name instanceof Optional<?> o && o.isPresent()) return String.valueOf(o.get());
            if (name instanceof String s) return s;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 分からない
        }
        return null;
    }

    /** name(OFF なら、シェーダーなし)に、いまなっているか */
    public static boolean matches(String name) {
        if (!available()) return OFF.equals(name);
        if (OFF.equals(name)) return !inUse();
        return inUse() && name.equals(current());
    }

    /** shaderpacks フォルダにある、パックの名前(zip とフォルダ)。名前順 */
    public static List<String> packs() {
        List<String> list = new ArrayList<>();
        Path dir = packsDir();
        if (dir == null || !Files.isDirectory(dir)) return list;
        try (Stream<Path> s = Files.list(dir)) {
            s.forEach(p -> {
                String n = p.getFileName().toString();
                if (Files.isDirectory(p) || n.toLowerCase(Locale.ROOT).endsWith(".zip")) list.add(n);
            });
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list the shader packs", ex);
        }
        list.sort(String.CASE_INSENSITIVE_ORDER);
        return list;
    }

    private static Path packsDir() {
        init();
        if (loaded) {
            try {
                Object dir = irisClass.getMethod("getShaderpacksDirectory").invoke(null);
                if (dir instanceof Path p) return p;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 既定の場所へ
            }
        }
        return FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
    }

    /**
     * name のパックに切り替える(OFF なら、シェーダーを切る)。呼べたら true。
     * 切り替えの完了(再コンパイル)は、すぐには終わらない。完了は matches() で見る。
     */
    public static boolean apply(String name) {
        init();
        if (!loaded) return OFF.equals(name);
        try {
            Object config = apiConfig.invoke(api);   // IrisApiConfig
            Method setEnabled = config.getClass().getMethod("setShadersEnabledAndApply", boolean.class);
            if (OFF.equals(name)) {
                if (inUse()) setEnabled.invoke(config, false);
                return true;
            }
            Object irisConfig = irisClass.getMethod("getIrisConfig").invoke(null);
            irisConfig.getClass().getMethod("setShaderPackName", String.class).invoke(irisConfig, name);
            if (inUse()) {
                irisClass.getMethod("reload").invoke(null);   // 使用中は、再読み込みで、新しいパックに替わる
            } else {
                setEnabled.invoke(config, true);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not switch the shader pack to {}", name, ex);
            return false;
        }
    }
}
