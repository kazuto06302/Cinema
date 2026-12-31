package net.kztmc.mc.cinema.ui.panel;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * 背景ぼかし(被写界深度、DoF)。定点カメラの映像(プレビュー・撮影)だけにかける。本画面には、かけない。
 * 手を描く前に深度が消されるので、レベルを描き終えた所で深度を控えておき(keepDepth)、
 * 映像ができたあとで、ピントから外れた所をぼかす(apply)。
 * 深度の向きは、シェーダーpackの使用中も、バニラと同じ(手前が 1)。
 * cut のNPCだけの撮影では、NPCの形(型)も同じようにぼかして、縁がなめらかに透けるようにする。
 */
public final class DofPass {
    private DofPass() {}

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/dof"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/dof"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("SourceSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("MaskSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("DofInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))   // 合成せず、色だけ書き換える
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static TextureTarget color;   // ぼかす前の色
    private static TextureTarget softMask;   // cut: ぼかしたNPCの型(白いほど不透明)
    private static TextureTarget depth;   // レベルを描き終えた所の深度
    private static boolean depthReady;
    private static MappableRingBuffer ubo;
    private static boolean trimEdge;   // cut: 型の縁の1画素を削るか
    private static boolean failed;
    private static java.lang.reflect.Method depthVersion;   // Iris の、深度バッファの番号を読むメソッド

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    /** 描画先を手放す(次に使うとき、作り直す) */
    static void release() {
        for (TextureTarget t : new TextureTarget[] {color, softMask, depth}) if (t != null) t.destroyBuffers();
        color = softMask = depth = null;
        depthReady = false;
    }

    // このカメラの映像に、かけるか
    private static boolean wanted(NpcData d) {
        return !failed && d != null && CameraNpc.dof(d);
    }

    /**
     * 撮影のレベル描画の前に呼ぶ。シェーダー使用中の Iris は、描画先の「深度バッファの番号」が前回と違うときだけ、
     * 深度の書き込み先を付け替える。番号は描画先ごとの数え方なので、本画面と同じ番号だと、撮影の深度が本画面の側に書かれてしまう。
     * 同じときは、target を作り直して番号をずらし、深度が target に書かれるようにする。
     */
    public static void beforeRender(NpcData d, RenderTarget main, RenderTarget target) {
        // 単色の空(SkyKey)も、撮影の深度を読むので、同じ扱いにする
        // cut の地形だけの撮影(TerrainMask)も
        if (!(wanted(d) || CameraPreview.cuttingTerrain() || net.kztmc.mc.cinema.ui.panel.world.SkyKey.active())
                || !net.kztmc.mc.cinema.compat.ShaderControl.inUse()) return;
        try {
            if (depthVersion == null) {
                depthVersion = Class.forName("net.irisshaders.iris.targets.Blaze3dRenderTargetExt")
                        .getMethod("iris$getDepthBufferVersion");
            }
            if (depthVersion.invoke(main).equals(depthVersion.invoke(target))) {
                target.resize(target.width, target.height);   // 作り直すたびに、番号が1つ進む
            }
        } catch (ReflectiveOperationException e) {
            fail(new IllegalStateException("could not read the Iris depth buffer version", e));
        }
    }

    /** レベルを描き終えた所(深度が残っているうち)で呼ぶ。カメラの撮影中でなければ、何もしない */
    public static void keepDepth(RenderTarget main) {
        if (!wanted(CameraPreview.capturing()) || main == null || !main.hasDepth()) return;
        try {
            if (depth == null) {
                depth = new TextureTarget("Cinema DoF depth", main.width, main.height, GpuFormat.RGBA8_UNORM,
                        main.getDepthTexture().getFormat());
            } else if (depth.width != main.width || depth.height != main.height) {
                depth.resize(main.width, main.height);
            }
            depth.copyDepthFrom(main);
            depthReady = true;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /**
     * 撮った映像 target を、カメラ d の設定でぼかす。view は、カメラの比率の大きさ { 横, 縦 }。
     * シェーダー使用中のプレビューは、target に縦横に伸びて入っているので、ぼけの円は view の大きさで測る。
     */
    public static void apply(RenderTarget target, NpcData d, int[] view) {
        if (!ready(target, d)) return;
        try {
            copyColor(target);
            pass(target, target, d, view, 0, color);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /**
     * cut のNPCだけの撮影用。mask は、NPCの形(NPCのある画素が白)。target には「型の中の色だけ」をぼかしたもの
     * (色に不透明度がかかった状態)を書き、同じようにぼかした型を返す。かけないときは、何も変えずに null。
     * trim は、型の縁の1画素を削るか(地形では、草や葉のような細い物が消えるので、削らない)
     */
    public static RenderTarget applyCut(RenderTarget target, NpcData d, int[] view, RenderTarget mask, boolean trim) {
        if (!ready(target, d) || mask == null || mask.width != target.width || mask.height != target.height) return null;
        try {
            copyColor(target);
            if (softMask == null) {
                softMask = new TextureTarget("Cinema DoF mask", target.width, target.height, GpuFormat.RGBA8_UNORM, null);
            } else if (softMask.width != target.width || softMask.height != target.height) {
                softMask.resize(target.width, target.height);
            }
            trimEdge = trim;
            pass(softMask, target, d, view, 2, mask);
            pass(target, target, d, view, 1, mask);
            return softMask;
        } catch (RuntimeException e) {
            fail(e);
            return null;
        }
    }

    private static boolean ready(RenderTarget target, NpcData d) {
        boolean kept = depthReady;
        depthReady = false;
        return kept && wanted(d) && depth.width == target.width && depth.height == target.height;
    }

    private static void fail(RuntimeException e) {
        failed = true;   // 毎フレーム出続けないように、止める
        Cinema.LOGGER.error("[Cinema] the depth of field failed and was turned off", e);
    }

    private static void copyColor(RenderTarget target) {
        if (color == null) {
            color = new TextureTarget("Cinema DoF color", target.width, target.height, target.getColorTexture().getFormat(), null);
        } else if (color.width != target.width || color.height != target.height) {
            color.resize(target.width, target.height);
        }
        color.copyColorFrom(target);
    }

    // out に書く。mode: 0 = ふつう、1 = 型の中の色だけ、2 = 型そのもの
    private static void pass(RenderTarget out, RenderTarget target, NpcData d, int[] size, int mode, RenderTarget mask) {
        if (ubo == null) {
            ubo = new MappableRingBuffer(() -> "Cinema DoF", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 48);
        }
        float far = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.depthFar;
        // ぼけの半径は、映像の高さに対する割合(プレビューと撮影で、同じ見た目になる)。100% で高さの 2.5%
        float radius = CameraNpc.dofBlur(d) / 100f * 0.025f * size[1];
        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder.intoBuffer(view.data())
                    .putVec4(CameraNpc.dofFocus(d), CameraNpc.dofRange(d), radius, far)
                    .putVec4(1f / size[0], 1f / size[1], net.minecraft.client.Camera.PROJECTION_Z_NEAR, mode)
                    .putVec4(CameraPreview.shooting() ? 96f : 40f, trimEdge ? 1f : 0f, 0f, 0f);   // 色を拾う数。プレビューは小さいので、少なくて足りる
        }
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema DoF", out.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DofInfo", ubo.currentBuffer());
            pass.setUniform("SourceSampler", color.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("DepthSampler", depth.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("MaskSampler", mask.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
        ubo.rotate();
    }
}
