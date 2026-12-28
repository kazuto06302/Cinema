package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/**
 * 空を、自分の画像に差し替える(ワールドパネルの「空」)。
 * バニラの空(空色・日の出日の入り・太陽・月・星・奈落の黒い面。Endの空も)は、描かずに、画像1枚を、画面に平行な板として置く。
 * 大きさは画面の幅に対する割合(%)、位置は画面の中心からのずれ(%)で決める。画像の透明な部分からは、地平線の色が見える。
 * オーバーワールド・エンドに加えて、空を描かないディメンション(ネザー)でも、画像を出す(forced: 空の描画パスを、画像のために動かす)。
 *
 * 描画は、バニラの End の空と同じパイプライン(RenderPipelines.END_SKY)で、バニラの空の描画パスの中に出す。
 * 独自のシェーダーや GL の呼び出しは使わない。
 *
 * Iris のシェーダーパックを使っている間は、バニラ(シェーダー)の空は止めずに、空の描画の最後に画像を重ねるだけにする(見た目を崩さないため)。
 * ネザーなど、もともと空のない所では、重ねる先がないので、画像だけを出す。
 */
public final class CustomSky {
    private CustomSky() {}

    /** 画像の板までの距離(End の空の箱と同じくらい)。大きさは、この距離での角度の幅で決める */
    private static final float DISTANCE = 64f;
    public static final int MIN_SIZE = 5;
    public static final int MAX_SIZE = 120;   // 板が、描画の奥行きの範囲(遠くの面)を越えないように
    private static final long RECHECK_MS = 2000;

    private static String loadedFile;       // 読んだ(読もうとした)ファイル名
    private static long loadedModified = -1;
    private static long lastCheck;
    private static Identifier textureId;
    private static DynamicTexture texture;  // 読めたときだけ
    private static int imageW = 1, imageH = 1;
    private static int counter;

    private static GpuBuffer vertices;
    private static float builtHalfW = Float.NaN, builtHalfH = Float.NaN;

    /** 差し替えが有効か(オンで、画像が読めている) */
    public static boolean active() {
        return (ClientOverrides.skyOn || ClientOverrides.skySolid) && texture != null;
    }

    /** バニラの空を止めて、丸ごと置き換えるか。シェーダー使用中は false(シェーダーの空はそのまま残し、画像を上に重ねるだけ) */
    public static boolean replacing() {
        return active() && !shadersActive();
    }

    // 空のないディメンションで、画像のために空の描画パスを動かしているか(毎フレーム、extractRenderState で決める)
    private static boolean forced;

    public static boolean forced() {
        return forced;
    }

    public static void setForced(boolean value) {
        forced = value;
    }

    /** シェーダー使用中の、重ねるだけのモードか */
    public static boolean overlaying() {
        return active() && shadersActive();
    }

    // ---- Iris(シェーダー)との共存 ----
    private static boolean irisChecked;
    private static boolean irisLoaded;
    private static java.lang.reflect.Method irisInUse;   // IrisApi#isShaderPackInUse
    private static Object irisApi;

    /**
     * Iris のシェーダーパックを使っているか。Iris がなければ false。
     * Iris に依存しないよう、リフレクションで聞く。Iris があるのに聞けなかったときは、安全のため true(何も触らない)。
     */
    public static boolean shadersActive() {
        long now = System.nanoTime();
        if (now - shadersAt < 500_000_000L) return shadersCached;   // 描画のたびに聞かない(0.5秒に1回)
        shadersAt = now;
        shadersCached = queryShaders();
        return shadersCached;
    }

    private static long shadersAt = Long.MIN_VALUE / 2;
    private static boolean shadersCached;

    private static boolean queryShaders() {
        if (!irisChecked) {
            irisChecked = true;
            irisLoaded = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris");
            if (irisLoaded) {
                try {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    irisApi = api.getMethod("getInstance").invoke(null);
                    irisInUse = api.getMethod("isShaderPackInUse");
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                    Cinema.LOGGER.warn("[Cinema] could not query Iris; treating shaders as active (the custom sky is only overlaid)", ex);
                    irisInUse = null;
                }
            }
        }
        if (!irisLoaded) return false;
        if (irisInUse == null) return true;
        try {
            return (boolean) irisInUse.invoke(irisApi);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return true;
        }
    }

    /**
     * 画像を、読んでおく(描画パスの外で呼ぶ。SkyRenderer の extractRenderState から)。
     * 選び直した・ファイルが書き換わったときは、読み直す。
     */
    public static void prepare() {
        if (ClientOverrides.skySolid) {
            prepareSolid();
            return;
        }
        if (!ClientOverrides.skyOn) {   // オフの間は、画像を持ち続けない(オンに戻したら、読み直す)
            if (texture != null || loadedFile != null) {
                release();
                loadedFile = null;
                loadedModified = -1;
            }
            return;
        }
        String file = ClientOverrides.skyFile;
        if (file == null || file.isBlank()) {
            release();
            return;
        }
        long now = System.currentTimeMillis();
        boolean same = file.equals(loadedFile);
        if (same && now - lastCheck < RECHECK_MS) return;
        lastCheck = now;

        Path path = ImageNpc.directory().resolve(file);
        long modified;
        try {
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException ex) {
            release();
            loadedFile = file;
            loadedModified = -1;
            return;
        }
        if (same && modified == loadedModified) return;   // 読めた(または、読めなかった)ままで、変わっていない

        release();
        loadedFile = file;
        loadedModified = modified;
        try {
            NativeImage image = ImageNpc.readImage(path);
            sampleHorizon(image);
            imageW = Math.max(1, image.getWidth());
            imageH = Math.max(1, image.getHeight());
            DynamicTexture created = new DynamicTexture(() -> "cinema_sky_" + file, image);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/sky_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, created);
            texture = created;
            textureId = id;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the sky image {}", file, ex);
        }
    }

    /** 単色の空: その色の、1x1 の画像を作る(色が変わったときだけ)。霧の色も、同じ色にする */
    private static void prepareSolid() {
        int color = ClientOverrides.skyColor & 0xFFFFFF;
        String key = "#" + color;
        if (texture != null && key.equals(loadedFile)) return;
        release();
        loadedFile = key;
        loadedModified = -1;
        NativeImage image = new NativeImage(1, 1, false);
        image.setPixel(0, 0, 0xFF000000 | color);
        imageW = 1;
        imageH = 1;
        horizonR = ((color >> 16) & 0xFF) / 255f;
        horizonG = ((color >> 8) & 0xFF) / 255f;
        horizonB = (color & 0xFF) / 255f;
        horizonKnown = true;
        DynamicTexture created = new DynamicTexture(() -> "cinema_sky_color", image);
        Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/sky_" + (counter++));
        Minecraft.getInstance().getTextureManager().register(id, created);
        texture = created;
        textureId = id;
    }

    /** 画像と、頂点のバッファを手放す(ワールドを出入りするときなど) */
    public static void reset() {
        forced = false;
        release();
        loadedFile = null;
        loadedModified = -1;
        closeVertices();
    }

    private static void release() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(textureId);
        texture = null;
        textureId = null;
    }

    private static void closeVertices() {
        if (vertices != null) vertices.close();
        vertices = null;
        builtHalfW = Float.NaN;
        builtHalfH = Float.NaN;
    }

    // ---- SkyKey(シェーダー使用中の描き直し)用 ----

    static com.mojang.renderpearl.api.textures.GpuTextureView textureView() {
        return texture.getTextureView();
    }

    static com.mojang.renderpearl.api.textures.GpuSampler sampler() {
        return texture.getSampler();
    }

    /** 画像の板の、画面上の位置。{ 中心x, 中心y, 半分の幅, 半分の高さ }(画面を -1..1 とした座標)。draw と同じ配置 */
    static float[] screenRect() {
        if (ClientOverrides.skySolid) return new float[] {0f, 0f, 1.2f, 1.2f};
        Minecraft mc = Minecraft.getInstance();
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        float halfW = Math.clamp(ClientOverrides.skySize, MIN_SIZE, MAX_SIZE) / 100f;
        float halfH = halfW * aspect * imageH / imageW;
        return new float[] {ClientOverrides.skyYaw / 100f, ClientOverrides.skyPitch / 100f, halfW, halfH};
    }

    static float light() {
        return !ClientOverrides.skySolid && ClientOverrides.skyBright ? worldBrightness(Minecraft.getInstance()) : 1f;
    }

    /** 空の描画パスに、画像の板を1枚出す(バニラの End の空と同じ、パイプラインと、座標の空間) */
    public static void draw(RenderPass pass) {
        if (texture == null) return;
        buildVertices(1f, 1f);   // 板は、±1 の大きさで1度だけ作り、大きさは行列(scale)で変える
        if (vertices == null) return;

        // 画面に平面で貼る: 大きさは、画面の幅に対する割合(%)。左右・上下は、画面の中心からのずれ(%)
        Minecraft mc = Minecraft.getInstance();
        float fov = Math.clamp(mc.gameRenderer.mainCamera().getFov(), 1f, 170f);   // 縦の視野角
        float screenHalfH = (float) (DISTANCE * Math.tan(Math.toRadians(fov) / 2.0));
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        float screenHalfW = screenHalfH * aspect;
        float halfW = screenHalfW * Math.clamp(ClientOverrides.skySize, MIN_SIZE, MAX_SIZE) / 100f;
        float halfH = halfW * imageH / imageW;
        float offX = ClientOverrides.skyYaw / 100f * screenHalfW;
        float offY = ClientOverrides.skyPitch / 100f * screenHalfH;
        boolean solid = ClientOverrides.skySolid;
        if (solid) {   // 単色は、画面全体を覆う(大きさ・位置の設定は使わない。揺れで端が出ないように、少し大きく)
            halfW = screenHalfW * 1.2f;
            halfH = screenHalfH * 1.2f;
            offX = 0f;
            offY = 0f;
        }

        // カメラの回転を使わず(単位行列から)、カメラの前(-Z)に、画面と平行に貼る
        Matrix4f model = new Matrix4f().translate(offX, offY, 0f).rotateY((float) Math.PI).scale(halfW, halfH, 1f);
        float light = !solid && ClientOverrides.skyBright ? worldBrightness(mc) : 1f;   // 単色は、昼夜で暗くしない
        GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTransform(model, new org.joml.Vector4f(light, light, light, 1f));
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer indexBuffer = indices.getBuffer(6);

        pass.pushDebugGroup(() -> "cinema_custom_sky");
        pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.END_SKY));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transform);
        pass.setUniform("Sampler0", texture.getTextureView(), texture.getSampler());
        pass.setVertexBuffer(0, vertices.slice());
        pass.setIndexBuffer(indexBuffer, indices.type());
        pass.drawIndexed(6, 1, 0, 0, 0);
        pass.popDebugGroup();
    }

    // ---- 霧の色: 遠くの地形は、霧の色に溶ける。空の画像と合わせないと、描画距離の端が、バニラの空色(白っぽい)に浮く ----
    private static float horizonR, horizonG, horizonB;
    private static boolean horizonKnown;
    private static final org.joml.Vector4f FOG = new org.joml.Vector4f(0f, 0f, 0f, 1f);

    /** 画像の下半分(地平線に近い側)の平均の色。透明な所は数えない。ほぼ透明な画像なら、バニラの霧のまま */
    private static void sampleHorizon(NativeImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int stepX = Math.max(1, w / 48), stepY = Math.max(1, h / 48);
        double r = 0, g = 0, b = 0, weight = 0;
        for (int y = h / 2; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int argb = image.getPixel(x, y);
                double a = net.minecraft.util.ARGB.alpha(argb) / 255.0;
                r += net.minecraft.util.ARGB.red(argb) * a;
                g += net.minecraft.util.ARGB.green(argb) * a;
                b += net.minecraft.util.ARGB.blue(argb) * a;
                weight += a;
            }
        }
        horizonKnown = weight > 1.0;
        if (horizonKnown) {
            horizonR = (float) (r / weight / 255.0);
            horizonG = (float) (g / weight / 255.0);
            horizonB = (float) (b / weight / 255.0);
        }
    }

    /** 差し替え中の、空気中の霧の色(FogOverrideMixin が使う)。差し替えていない・シェーダー使用中は null */
    public static org.joml.Vector4f fogColor() {
        if (!horizonKnown || !(replacing() || forced)) return null;
        float light = !ClientOverrides.skySolid && ClientOverrides.skyBright ? worldBrightness(Minecraft.getInstance()) : 1f;
        return FOG.set(horizonR * light, horizonG * light, horizonB * light, 1f);
    }

    /** ワールドの明るさ(昼 1.0 〜 夜 0.24 ほど。天気も含む)。カメラの位置の、空の明るさの属性から取る */
    public static float worldBrightness(Minecraft mc) {
        if (mc.level == null) return 1f;
        try {
            // バニラの空も使う、カメラの「プローブ」から取る(毎ティック更新・なめらかに補間された値。位置つきの属性の取得は重い)
            Float f = mc.gameRenderer.mainCamera().attributeProbe().getValue(
                    net.minecraft.world.attribute.EnvironmentAttributes.SKY_LIGHT_FACTOR, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            return f == null ? 1f : Math.clamp(f, 0f, 1f);
        } catch (RuntimeException ex) {
            return 1f;
        }
    }

    /**
     * 板の頂点(大きさか、画像の縦横の比が変わったときだけ、作り直す)。
     * 原点から +Z の向きに見たとき、手前向きの面になる順(左上から時計回り。+X は、見て左側)。画像が左右反対にならないよう、u は反対に振る。
     */
    private static void buildVertices(float halfW, float halfH) {
        if (vertices != null && halfW == builtHalfW && halfH == builtHalfH) return;
        closeVertices();
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            vertex(builder, -halfW, halfH, 1f, 0f);
            vertex(builder, halfW, halfH, 0f, 0f);
            vertex(builder, halfW, -halfH, 0f, 1f);
            vertex(builder, -halfW, -halfH, 1f, 1f);
            try (MeshData mesh = builder.buildOrThrow()) {
                vertices = RenderSystem.getDevice().createBuffer(() -> "cinema_custom_sky", 40, mesh.vertexBuffer());
            }
        }
        builtHalfW = halfW;
        builtHalfH = halfH;
    }

    private static void vertex(BufferBuilder builder, float x, float y, float u, float v) {
        builder.addVertex(x, y, DISTANCE).setUv(u, v).setColor(0xFFFFFFFF);
    }
}
