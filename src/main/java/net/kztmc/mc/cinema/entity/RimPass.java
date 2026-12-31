package net.kztmc.mc.cinema.entity;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.framegraph.FramePass;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.CutCollector;
import net.kztmc.mc.cinema.npc.GuiNpc;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.kztmc.mc.cinema.npc.ModelNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.npc.SelectionOutline;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

/**
 * NPCのリムライト(縁を白く光らせる)。選択中の輪郭と同じ仕組みで、NPCの形(装備・持ち物も含む)を、
 * 設定の色で専用の描画先に塗り、その縁だけを白くして、メインの画面に重ねる。
 * 画面の後処理なので、シェーダーパックが入っていても同じに見える。
 */
public final class RimPass {
    private RimPass() {}

    public static final Identifier CHAIN_ID = Identifier.fromNamespaceAndPath("cinema", "rim_edge");
    public static final Identifier TARGET_ID = Identifier.fromNamespaceAndPath("cinema", "rim_edge");

    // 本画面用と、カメラのプレビュー用(大きさが違うので、別に持つ。毎回作り直さないため)
    private static RenderTarget mainTarget;
    private static RenderTarget previewTarget;
    private static RenderTarget target;   // いまの描画に使っているほう
    // リムライトを塗ったときの、NPCの深度の控え(縁を出す後処理に、深度を上書きされないように、前にコピーしておく)
    private static RenderTarget mainDepthKeep;
    private static RenderTarget previewDepthKeep;
    private static RenderTarget depthKeep;
    // 地形などを描いた直後のメインの深度の控え(バニラは、手を描くときに、メインの深度を消してしまうので、その前に取っておく)
    private static RenderTarget sceneDepth;
    private static RenderTarget mainSceneDepth;
    private static RenderTarget previewSceneDepth;
    private static boolean layering;   // cut の撮影で、NPCだけの色と透け具合を塗る描画を、集めている最中か
    /** cut の型を塗っているあいだだけ true。輪郭用のパイプラインを、色と透け具合を出す版に差し替える(NormalPipelineMixin) */
    public static volatile boolean paintingLayer;
    private static final java.util.Map<net.kztmc.mc.cinema.compat.VariantKey, com.mojang.renderpearl.api.pipeline.RenderPipeline> LAYER_VARIANTS =
            new java.util.HashMap<>();
    private static SubmitNodeStorage storage;   // 生き物・ブロック・モデル(バニラの輪郭の描画に出す。モデルは、縁取りの描画の種類なので、輪郭の段に入る)
    private static boolean warned;
    private static boolean active;
    private static boolean maskReady;   // cut の撮影で、NPCの形(白)が、maskOnly に塗れている
    private static RenderTarget maskOnly;   // cut の撮影用: NPCの形だけ(リムライトとは別に持つ)
    /** リムライトのNPCを塗っているあいだだけ true。このあいだは、深度を書かないパイプラインを、深度を書く版に差し替える(RimPipelineSwap) */
    public static volatile boolean painting;
    private static int swapCalls;       // 診断: 塗っているあいだに、パイプラインを求められた回数
    private static int paintsLogged;    // 診断: ログに出した回数(最初の数回だけ)
    private static final java.util.Map<net.kztmc.mc.cinema.compat.VariantKey, com.mojang.renderpearl.api.pipeline.RenderPipeline> DEPTH_VARIANTS =
            new java.util.HashMap<>();
    private static final java.util.Set<com.mojang.renderpearl.api.pipeline.RenderPipeline> DEPTH_OWN =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static SubmitNodeStorage maskStorage;
    // リムライトの色: NPCの形を、設定の色で塗ったもの(白以外の色があるときだけ塗る。縁の色に使う)
    private static SubmitNodeStorage colorStorage;
    private static RenderTarget colorTarget;   // いまの描画に使っているほう
    private static RenderTarget mainColor;
    private static RenderTarget previewColor;
    private static boolean colorReady;
    // 光の広がり: NPCの形を、広がりの設定を詰めた色で塗ったもの(使うNPCがいるときだけ塗る)
    private static SubmitNodeStorage glowStorage;
    private static RenderTarget glowTarget;
    private static RenderTarget mainGlow;
    private static RenderTarget previewGlow;
    private static boolean glowReady;
    private static boolean previewing;   // いまの描画が、カメラの撮影(プレビュー・書き出し)か
    private static boolean coarse;       // いまの描画が、プレビューか(画素を落として、軽くする)

    /**
     * cut の撮影で塗った、NPCだけの色(アルファを掛けた値)と、アルファ(透け具合。NPCのない画素は 0)。塗れていなければ null。
     * シェーダーに関係なく、NPCの形そのものなので、背景を透明にする正確な型になる
     */
    public static RenderTarget maskTarget() {
        return maskReady ? maskOnly : null;
    }

    /** リムライトを付けたNPCを、塗り用の描画に出す(レベルのエンティティを集める段で呼ぶ) */
    public static void submit(LevelRenderer renderer, EntityRenderDispatcher dispatcher, LevelRenderState levelRenderState,
                              PoseStack poseStack, boolean improvedTransparency) {
        storage = null;
        Vec3 cam = levelRenderState.cameraRenderState.pos;
        java.util.function.BiConsumer<NpcData, Integer> body = (d, tint) -> {
            if (storage == null) {
                storage = new SubmitNodeStorage();
                storage.setUseImprovedTransparency(improvedTransparency);
            }
            SubmitNodeCollector out = layering ? CutCollector.of(storage) : storage;
            switch (d.kind()) {
                case NpcData.MODEL -> ModelNpc.submitRim(poseStack, levelRenderState, out, d, layering ? CutCollector.CUTOUT : tint);
                case NpcData.IMAGE -> ImageNpc.submitMask(poseStack, levelRenderState, out, d, tint);   // 画像・GUIは、cut の型だけ
                case NpcData.GUI -> GuiNpc.submitMask(poseStack, levelRenderState, out, d, tint);
                case NpcData.PARTICLE -> ParticleNpc.submitLayer(poseStack, out, d);
                case NpcData.BLOCK -> {
                    if (!NpcFill.isHiddenBlock(d.id())) BlockProps.submitOutline(renderer, poseStack, levelRenderState, out, d.id(), tint);
                    for (java.util.UUID clone : NpcFill.cloneBlocks(d.id())) {   // Fill の複製も
                        BlockProps.submitOutline(renderer, poseStack, levelRenderState, out, clone, tint);
                    }
                }
                default -> {   // 生き物。防具・持ち物も、体と一緒に塗られる
                    submitEntity(dispatcher, levelRenderState, poseStack, cam, NpcManager.entityOf(d.id()), tint, out);
                    for (Entity clone : NpcFill.cloneEntities(d.id())) {
                        submitEntity(dispatcher, levelRenderState, poseStack, cam, clone, tint, out);
                    }
                }
            }
        };
        maskStorage = null;
        NpcManager.forEachRim(body);   // リムライト(cut のNPCだけの撮影でも、そのNPCの分は出す)
        colorStorage = null;
        boolean[] colored = {false};
        NpcManager.forEachRim((d, t) -> { if (NpcManager.rimColor(d) != 0xFFFFFF) colored[0] = true; });
        if (colored[0]) {
            // 白以外の色のNPCがいるとき: 同じ形を、色そのもので、もう一度塗る(縁をその色にするため)
            SubmitNodeStorage normal = storage;
            storage = null;
            NpcManager.forEachRim((d, t) -> body.accept(d, 0xFF000000 | NpcManager.rimColor(d)));
            colorStorage = storage;
            storage = normal;
        }
        glowStorage = null;
        boolean[] glowing = {false};
        NpcManager.forEachRim((d, t) -> { if (NpcManager.rimGlowOn(d)) glowing[0] = true; });
        if (glowing[0]) {
            SubmitNodeStorage normal = storage;
            storage = null;
            NpcManager.forEachRim((d, t) -> body.accept(d, NpcManager.rimGlowTint(d)));
            glowStorage = storage;
            storage = normal;
        }
        if (net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingNpc()) {
            // cut(NPCだけの撮影): そのNPCだけを、色と透け具合つきで塗って、別に持つ(背景を切り抜く型)
            SubmitNodeStorage rim = storage;
            storage = null;
            layering = true;
            try {
                NpcManager.get(net.kztmc.mc.cinema.ui.panel.CameraPreview.cutNpc()).ifPresent(d -> body.accept(d, CutCollector.BLEND));
            } finally {
                layering = false;
            }
            maskStorage = storage;
            storage = rim;
        }
    }

    private static void submitEntity(EntityRenderDispatcher dispatcher, LevelRenderState levelRenderState, PoseStack poseStack,
                                     Vec3 cam, Entity entity, int tint, SubmitNodeCollector out) {
        if (entity == null) return;
        EntityRenderState state = SelectionOutline.extractFresh(dispatcher, entity, levelRenderState.worldPartialTicks);
        if (state == null || state.isInvisible || Boolean.TRUE.equals(state.getData(NpcFill.HIDDEN_KEY))) return;
        state.outlineColor = tint;
        dispatcher.submit(state, levelRenderState.cameraRenderState,
                state.x - cam.x(), state.y - cam.y(), state.z - cam.z(), poseStack, out);
    }

    /** フレームの終わりに、塗って、縁を出す(選択中の輪郭と同じ、バニラのフレームが閉じた後) */
    public static void draw(GraphicsResourceAllocator allocator, CameraRenderState cameraState, GpuBufferSlice terrainFog,
                            GameRenderer gameRenderer, FeatureRenderDispatcher featureRenderDispatcher, ShaderManager shaderManager) {
        active = false;
        maskReady = false;
        SubmitNodeStorage rimPending = storage;
        storage = null;
        SubmitNodeStorage colorPending = colorStorage;
        colorStorage = null;
        colorReady = false;
        SubmitNodeStorage glowPending = glowStorage;
        glowStorage = null;
        glowReady = false;
        SubmitNodeStorage maskPending = maskStorage;
        maskStorage = null;
        if (rimPending == null && maskPending == null) return;

        RenderTarget main = gameRenderer.mainRenderTarget();
        boolean preview = net.kztmc.mc.cinema.ui.panel.CameraPreview.capturing() != null;
        previewing = preview;
        if (maskPending != null) {
            if (maskOnly == null) {
                maskOnly = new TextureTarget("Cinema Cut Mask", main.width, main.height, GpuFormat.RGBA8_UNORM, null);
            } else if (maskOnly.width != main.width || maskOnly.height != main.height) {
                maskOnly.resize(main.width, main.height);
            }
            paintingLayer = true;
            try {
                maskReady = paint(maskPending, maskOnly, null, null, allocator, cameraState, terrainFog, gameRenderer, featureRenderDispatcher);
            } finally {
                paintingLayer = false;
            }
        }
        if (rimPending == null) return;
        // 縁のカクカクを抑える: NPCの形は、縦横2倍で塗って、重ねるときに平均する(大きすぎる画面では、そのまま)。
        // カメラのプレビューは、軽さを優先して、そのままの大きさで塗る(書き出しは、2倍のまま)
        coarse = preview && !net.kztmc.mc.cinema.ui.panel.CameraPreview.shooting();
        int ss = !coarse && main.height <= 1440 ? 2 : 1;
        int rw = main.width * ss;
        int rh = main.height * ss;
        RenderTarget mine = preview ? previewTarget : mainTarget;
        if (mine == null) {
            // 深度つき: NPCを塗るときの深度を残して、隠れている所に重ねないために使う(RimBlend)
            mine = new TextureTarget(preview ? "Cinema Rim Light (preview)" : "Cinema Rim Light",
                    rw, rh, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
        } else if (mine.width != rw || mine.height != rh) {
            mine.resize(rw, rh);
        }
        if (preview) previewTarget = mine;
        else mainTarget = mine;
        target = mine;
        RenderTarget keep = preview ? previewDepthKeep : mainDepthKeep;
        if (keep == null) {
            keep = new TextureTarget("Cinema Rim Depth", rw, rh, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
        } else if (keep.width != rw || keep.height != rh) {
            keep.resize(rw, rh);
        }
        if (preview) previewDepthKeep = keep;
        else mainDepthKeep = keep;
        depthKeep = keep;

        RenderTarget scene = preview ? previewSceneDepth : mainSceneDepth;
        if (scene == null) {
            scene = new TextureTarget("Cinema Scene Depth", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
        } else if (scene.width != main.width || scene.height != main.height) {
            scene.resize(main.width, main.height);
        }
        if (preview) previewSceneDepth = scene;
        else mainSceneDepth = scene;
        sceneDepth = scene;
        sceneDepth.copyDepthFrom(main);

        PostChain chain = shaderManager.getPostChain(CHAIN_ID, Set.of(TARGET_ID));
        if (chain == null) return;
        active = paint(rimPending, mine, keep, chain, allocator, cameraState, terrainFog, gameRenderer, featureRenderDispatcher);
        if (active && colorPending != null) {
            RenderTarget tinted = preview ? previewColor : mainColor;
            if (tinted == null) {
                // 深度つき: NPCどうしが重なった所で、手前のNPCの色を残す
                tinted = new TextureTarget("Cinema Rim Color", rw, rh, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
            } else if (tinted.width != rw || tinted.height != rh) {
                tinted.resize(rw, rh);
            }
            if (preview) previewColor = tinted;
            else mainColor = tinted;
            colorTarget = tinted;
            colorReady = paint(colorPending, colorTarget, null, null, allocator, cameraState, terrainFog, gameRenderer, featureRenderDispatcher);
        }
        if (active && glowPending != null) {
            RenderTarget shape = preview ? previewGlow : mainGlow;
            if (shape == null) {
                // 深度つき: 色と同じで、手前のNPCの設定を残す
                shape = new TextureTarget("Cinema Rim Glow Shape", rw, rh, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
            } else if (shape.width != rw || shape.height != rh) {
                shape.resize(rw, rh);
            }
            if (preview) previewGlow = shape;
            else mainGlow = shape;
            glowTarget = shape;
            glowReady = paint(glowPending, glowTarget, null, null, allocator, cameraState, terrainFog, gameRenderer, featureRenderDispatcher);
        }
    }

    // pending を dest に塗る。chain があれば、縁だけにする(なければ、塗っただけ)。塗れたら true
    private static boolean paint(SubmitNodeStorage pending, RenderTarget dest, RenderTarget keep, PostChain chain,
                                 GraphicsResourceAllocator allocator, CameraRenderState cameraState, GpuBufferSlice terrainFog,
                                 GameRenderer gameRenderer, FeatureRenderDispatcher featureRenderDispatcher) {
        RenderTarget main = gameRenderer.mainRenderTarget();
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.mul(cameraState.viewRotationMatrix);
        FeatureRenderDispatcher.PreparedFrame prepared = null;
        try {
            RenderSystem.setShaderFog(terrainFog);
            gameRenderer.lighting().setupFor(Lighting.Entry.LEVEL);

            prepared = featureRenderDispatcher.prepareFrame(pending);
            if (!prepared.hasAnyOutline()) return false;
            final FeatureRenderDispatcher.PreparedFrame frameToDraw = prepared;
            final RenderTarget rimTarget = dest;

            FrameGraphBuilder frame = new FrameGraphBuilder();
            ResourceHandle<RenderTarget> handle = frame.importExternal("cinema_rim_light", rimTarget);
            FramePass pass = frame.addPass("cinema_rim");
            handle = pass.readsAndWrites(handle);
            if (chain == null) pass.disableCulling();   // 縁取りの処理に渡さず、塗っただけで読み出すので、消されないようにする
            pass.executes(() -> {
                boolean depth = rimTarget.hasDepth();
                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder()
                        .createRenderPass(() -> "Cinema Rim", rimTarget.getColorTextureView(),
                                Optional.of(new Vector4f(0.0F)), depth ? rimTarget.getDepthTextureView() : null,
                                depth ? OptionalDouble.of(reverseDepth() ? 0.0 : 1.0) : OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(renderPass);
                    painting = depth;   // 縁取り用のパイプラインは、深度を書かない。深度つきで塗るあいだだけ、書く版にする
                    swapCalls = 0;
                    try {
                        frameToDraw.executeOutline(renderPass);
                    } finally {
                        painting = false;
                        if (depth && paintsLogged < 3) {
                            paintsLogged++;
                            Cinema.LOGGER.info("[Cinema][Rim] painted with depth: pipelines requested {}, depth variants {}",
                                    swapCalls, DEPTH_VARIANTS.size());
                        }
                    }
                }
            });
            if (keep != null && dest.hasDepth() && keep.hasDepth()) {
                // 縁を出す後処理の前に、NPCの深度を控えへコピーする(後処理に、深度を上書きされないように)
                FramePass copy = frame.addPass("cinema_rim_depth");
                handle = copy.readsAndWrites(handle);
                copy.executes(() -> keep.copyDepthFrom(rimTarget));
            }
            if (chain != null) chain.addToFrame(frame, dest.width, dest.height, PostChain.TargetBundle.of(TARGET_ID, handle));
            frame.execute(allocator, new FrameGraphBuilder.Inspector() {
                @Override public void beforeExecutePass(String name) {}
                @Override public void afterExecutePass(String name) {}
            });
            return true;
        } catch (RuntimeException ex) {
            if (!warned) {
                warned = true;
                Cinema.LOGGER.warn("[Cinema] could not draw the rim light", ex);
            }
            return false;
        } finally {
            if (prepared != null) prepared.close();
            modelViewStack.popMatrix();
        }
    }

    /**
     * p を描くとき、代わりに使うパイプライン。深度の設定がないもの(縁取り用など)は、同じ見た目のまま、深度を書く版にする。
     * リムライトの塗りのあいだだけ使う。すでに深度の設定があるものは、そのまま。
     */
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline depthVariant(com.mojang.renderpearl.api.pipeline.RenderPipeline p) {
        swapCalls++;
        if (p.getDepthStencilState() != null || DEPTH_OWN.contains(p)) return p;
        net.kztmc.mc.cinema.compat.VariantKey key = net.kztmc.mc.cinema.compat.VariantKey.of(p);
        com.mojang.renderpearl.api.pipeline.RenderPipeline v = DEPTH_VARIANTS.get(key);
        if (v == null) {
            try {
                v = buildDepthVariant(p);
            } catch (RuntimeException e) {
                Cinema.LOGGER.warn("[Cinema][Rim] could not make a depth variant of {}", p.getLocation(), e);
                v = p;
            }
            DEPTH_VARIANTS.put(key, v);
            DEPTH_OWN.add(v);
            Cinema.LOGGER.info("[Cinema][Rim] depth variant for {} (depth state was {})", p.getLocation(), p.getDepthStencilState());
        }
        return v;
    }

    private static com.mojang.renderpearl.api.pipeline.RenderPipeline buildDepthVariant(com.mojang.renderpearl.api.pipeline.RenderPipeline p) {
        com.mojang.renderpearl.api.pipeline.RenderPipeline.Builder b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/rim_depth_" + Integer.toHexString(System.identityHashCode(p)) + net.kztmc.mc.cinema.compat.VariantKey.suffix()))
                .withVertexShader(p.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX))
                .withFragmentShader(p.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.FRAGMENT))
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize())
                .withDepthStencilState(com.mojang.renderpearl.api.pipeline.DepthStencilState.DEFAULT);
        for (com.mojang.renderpearl.api.pipeline.BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        java.util.List<com.mojang.renderpearl.api.vertex.VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));
        net.minecraft.client.renderer.ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (java.util.Map.Entry<String, String> e : defines.values().entrySet()) {
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                try {
                    b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
                } catch (NumberFormatException notFloat) {
                    // 数でない定義は、飛ばす
                }
            }
        }
        b.withColorTargetState(p.getColorTargetStates().get(0));
        return b.build();
    }

    /** p を描くとき、代わりに使うパイプライン。輪郭用のものは、画像の色と透け具合を重ねて出す版にする。cut の型を塗るあいだだけ使う */
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline layerVariant(com.mojang.renderpearl.api.pipeline.RenderPipeline p) {
        if (!p.getLocation().getPath().startsWith("pipeline/outline_")) return p;
        return LAYER_VARIANTS.computeIfAbsent(net.kztmc.mc.cinema.compat.VariantKey.of(p), k -> {
            com.mojang.renderpearl.api.pipeline.RenderPipeline o = k.pipeline();
            com.mojang.renderpearl.api.pipeline.RenderPipeline.Builder b = com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", o.getLocation().getPath().replace("outline", "cut_layer") + net.kztmc.mc.cinema.compat.VariantKey.suffix()))
                    .withVertexShader(o.getShaders().get(com.mojang.renderpearl.api.pipeline.ShaderType.VERTEX))
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "core/cut_layer"))
                    .withCull(o.isCull())
                    .withPolygonMode(o.getPolygonMode())
                    .withPrimitiveTopology(o.getPrimitiveTopology())
                    .withPushConstantSize(o.pushConstantSize())
                    .withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(
                            Optional.of(com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM,
                            com.mojang.renderpearl.api.pipeline.ColorTargetState.WRITE_ALL));
            for (com.mojang.renderpearl.api.pipeline.BindGroupLayout layout : o.getBindGroupLayouts()) b.withBindGroupLayout(layout);
            java.util.List<com.mojang.renderpearl.api.vertex.VertexFormat> bindings = o.getVertexFormatBindings();
            for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));
            return b.build();
        });
    }

    /** 手前ほど深度が大きい(バニラの深度)か */
    static boolean reverseDepth() {
        com.mojang.renderpearl.api.pipeline.CompareOp op = com.mojang.renderpearl.api.pipeline.DepthStencilState.DEFAULT.depthTest();
        return op == com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL
                || op == com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN;
    }

    /** メインの画面へ重ねる(手を描く前、色の調整の前に呼ぶ。1フレームに1回だけ重ねる)。NPCが、手前の物に隠れている所には重ねない */
    public static void blit(GameRenderer gameRenderer) {
        if (!active || target == null) return;
        active = false;   // 重ねた(もう一度呼ばれても、二重に重ねない)
        RimBlend.draw(target, depthKeep != null ? depthKeep : target, sceneDepth != null ? sceneDepth : gameRenderer.mainRenderTarget(),
                colorReady ? colorTarget : null, gameRenderer.mainRenderTarget());
        if (glowReady) {
            RimGlow.draw(glowTarget, depthKeep != null ? depthKeep : target,
                    sceneDepth != null ? sceneDepth : gameRenderer.mainRenderTarget(),
                    colorReady ? colorTarget : null, gameRenderer.mainRenderTarget(), previewing, coarse);
        }
    }

    public static void resize(int width, int height) {
        // 縁を出す描画先は、大きさが画面と違うので、次に塗るときに合わせる
        if (mainSceneDepth != null) mainSceneDepth.resize(width, height);
    }

    public static void close() {
        if (mainTarget != null) mainTarget.destroyBuffers();
        if (previewTarget != null) previewTarget.destroyBuffers();
        mainTarget = null;
        previewTarget = null;
        if (mainDepthKeep != null) mainDepthKeep.destroyBuffers();
        if (previewDepthKeep != null) previewDepthKeep.destroyBuffers();
        mainDepthKeep = null;
        previewDepthKeep = null;
        depthKeep = null;
        for (RenderTarget t : new RenderTarget[] {mainSceneDepth, previewSceneDepth, mainColor, previewColor, mainGlow, previewGlow}) {
            if (t != null) t.destroyBuffers();
        }
        mainSceneDepth = null;
        previewSceneDepth = null;
        sceneDepth = null;
        mainColor = null;
        previewColor = null;
        colorTarget = null;
        mainGlow = null;
        previewGlow = null;
        glowTarget = null;
        RimGlow.close();
        if (maskOnly != null) maskOnly.destroyBuffers();
        maskOnly = null;
        target = null;
    }
}
