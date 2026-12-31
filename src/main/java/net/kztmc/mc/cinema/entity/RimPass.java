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
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.compat.VariantKey;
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
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.ShaderDefines;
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
 * Rim light of NPCs. Paints the NPC, including its equipment, in the chosen color to its own target, keeps only the edge and
 * blends it onto the main target.
 * It is a post effect, so it looks the same with shader packs.
 */
public final class RimPass {
    private RimPass() {}

    public static final Identifier CHAIN_ID = Identifier.fromNamespaceAndPath("cinema", "rim_edge");
    public static final Identifier TARGET_ID = Identifier.fromNamespaceAndPath("cinema", "rim_edge");

    // The main screen and camera captures have different sizes, so each keeps its own targets
    private static RenderTarget mainTarget;
    private static RenderTarget previewTarget;
    private static RenderTarget target;
    // Copy of the NPC depth, taken before the edge filter overwrites it
    private static RenderTarget mainDepthKeep;
    private static RenderTarget previewDepthKeep;
    private static RenderTarget depthKeep;
    // Copy of the scene depth, taken right after the world is drawn, because vanilla clears it before drawing the hand
    private static RenderTarget sceneDepth;
    private static RenderTarget mainSceneDepth;
    private static RenderTarget previewSceneDepth;
    private static boolean layering;   // Collecting one NPC for cut, with its color and alpha
    /** True while painting for cut. NormalPipelineMixin then swaps outline pipelines for ones that write color and alpha */
    public static volatile boolean paintingLayer;
    private static final Map<VariantKey, RenderPipeline> LAYER_VARIANTS =
            new HashMap<>();
    private static SubmitNodeStorage storage;
    private static boolean warned;
    private static boolean active;
    private static boolean maskReady;   // maskOnly holds the NPC of this cut
    private static RenderTarget maskOnly;   // The shape of the NPC for cut, separate from the rim light
    /** True while painting. Pipelines without depth writes are then swapped for ones that write depth (NormalPipelineMixin) */
    public static volatile boolean painting;
    private static int swapCalls;
    private static int paintsLogged;
    private static final Map<VariantKey, RenderPipeline> DEPTH_VARIANTS =
            new HashMap<>();
    private static final Set<VariantKey> DESCRIBED = new HashSet<>();   // Already in the dev log
    private static final Set<RenderPipeline> DEPTH_OWN =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static SubmitNodeStorage maskStorage;
    // The shape in the rim color, used to tint the edge. Only painted if some NPC uses a color other than white
    private static SubmitNodeStorage colorStorage;
    private static RenderTarget colorTarget;
    private static RenderTarget mainColor;
    private static RenderTarget previewColor;
    private static boolean colorReady;
    // The shape with the glow settings packed into its color. Only painted if some NPC uses the glow
    private static SubmitNodeStorage glowStorage;
    private static RenderTarget glowTarget;
    private static RenderTarget mainGlow;
    private static RenderTarget previewGlow;
    private static boolean glowReady;
    private static boolean previewing;   // During a camera capture, either the preview or a screenshot
    private static boolean coarse;       // The live preview, drawn at fewer pixels

    /**
     * Premultiplied color and alpha of the NPC painted for cut, or null. Taken from the NPC itself, so it is exact with any
     * shader pack.
     */
    public static RenderTarget maskTarget() {
        return maskReady ? maskOnly : null;
    }

    /** Called while the entities of the level are collected */
    public static void submit(LevelRenderer renderer, EntityRenderDispatcher dispatcher, LevelRenderState levelRenderState,
                              PoseStack poseStack, boolean improvedTransparency) {
        storage = null;
        Vec3 cam = levelRenderState.cameraRenderState.pos;
        BiConsumer<NpcData, Integer> body = (d, tint) -> {
            if (storage == null) {
                storage = new SubmitNodeStorage();
                storage.setUseImprovedTransparency(improvedTransparency);
            }
            SubmitNodeCollector out = layering ? CutCollector.of(storage) : storage;
            switch (d.kind()) {
                case NpcData.MODEL -> ModelNpc.submitRim(poseStack, levelRenderState, out, d, layering ? CutCollector.CUTOUT : tint);
                case NpcData.IMAGE -> ImageNpc.submitMask(poseStack, levelRenderState, out, d, tint);   // Images and GUI panels are only painted for cut
                case NpcData.GUI -> GuiNpc.submitMask(poseStack, levelRenderState, out, d, tint);
                case NpcData.PARTICLE -> ParticleNpc.submitLayer(poseStack, out, d);
                case NpcData.BLOCK -> {
                    if (!NpcFill.isHiddenBlock(d.id())) BlockProps.submitOutline(renderer, poseStack, levelRenderState, out, d.id(), tint);
                    for (UUID clone : NpcFill.cloneBlocks(d.id())) {
                        BlockProps.submitOutline(renderer, poseStack, levelRenderState, out, clone, tint);
                    }
                }
                default -> {   // Living entities, including armor and held items
                    submitEntity(dispatcher, levelRenderState, poseStack, cam, NpcManager.entityOf(d.id()), tint, out);
                    for (Entity clone : NpcFill.cloneEntities(d.id())) {
                        submitEntity(dispatcher, levelRenderState, poseStack, cam, clone, tint, out);
                    }
                }
            }
        };
        maskStorage = null;
        NpcManager.forEachRim(body);   // With cut, only for the NPC being captured
        colorStorage = null;
        boolean[] colored = {false};
        NpcManager.forEachRim((d, t) -> { if (NpcManager.rimColor(d) != 0xFFFFFF) colored[0] = true; });
        if (colored[0]) {
            // Paint the same shape again in its own color, for tinting the edge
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
        if (CameraPreview.cuttingNpc()) {
            // For cut, paint just this NPC with color and alpha
            SubmitNodeStorage rim = storage;
            storage = null;
            layering = true;
            try {
                NpcManager.get(CameraPreview.cutNpc()).ifPresent(d -> body.accept(d, CutCollector.BLEND));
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

    /** Runs at the end of the frame, after the vanilla frame is closed */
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
        boolean preview = CameraPreview.capturing() != null;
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
        // Paint at twice the size and average it when blending, for smoother edges. Skipped for the preview and for very large
        // targets
        coarse = preview && !CameraPreview.shooting();
        int ss = !coarse && main.height <= 1440 ? 2 : 1;
        int rw = main.width * ss;
        int rh = main.height * ss;
        RenderTarget mine = preview ? previewTarget : mainTarget;
        if (mine == null) {
            // With depth, so RimBlend can skip hidden parts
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
                // With depth, so the front NPC wins where NPCs overlap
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
                // With depth, for the same reason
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

    // Paints the pending nodes into dest and, with a chain, reduces them to the edge. Returns whether anything was painted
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
            if (chain == null) pass.disableCulling();   // Nothing else in the graph reads it, so keep the pass from being culled
            pass.executes(() -> {
                boolean depth = rimTarget.hasDepth();
                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder()
                        .createRenderPass(() -> "Cinema Rim", rimTarget.getColorTextureView(),
                                Optional.of(new Vector4f(0.0F)), depth ? rimTarget.getDepthTextureView() : null,
                                depth ? OptionalDouble.of(reverseDepth() ? 0.0 : 1.0) : OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(renderPass);
                    painting = depth;   // Outline pipelines do not write depth
                    swapCalls = 0;
                    try {
                        frameToDraw.executeOutline(renderPass);
                    } finally {
                        painting = false;
                        if (Dev.on() && depth && paintsLogged < 3) {
                            paintsLogged++;
                            Dev.log("Rim", "painted with depth: pipelines requested {}, depth variants {}",
                                    swapCalls, DEPTH_VARIANTS.size());
                        }
                    }
                }
            });
            if (keep != null && dest.hasDepth() && keep.hasDepth()) {
                // Copy the NPC depth before the edge filter overwrites it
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

    /** Pipelines without a depth state get a copy that writes depth. Others are returned as they are. Only used while painting */
    public static RenderPipeline depthVariant(RenderPipeline p) {
        swapCalls++;
        if (p.getDepthStencilState() != null || DEPTH_OWN.contains(p)) return p;
        VariantKey key = VariantKey.of(p);
        RenderPipeline v = DEPTH_VARIANTS.get(key);
        if (v == null) {
            try {
                v = buildDepthVariant(p);
            } catch (RuntimeException e) {
                Cinema.LOGGER.warn("[Cinema][Rim] could not make a depth variant of {}", p.getLocation(), e);
                v = p;
            }
            DEPTH_VARIANTS.put(key, v);
            DEPTH_OWN.add(v);
        }
        if (Dev.on() && DESCRIBED.add(key)) {
            Dev.log("Rim", "depth variant for {} (depth state was {})", p.getLocation(), p.getDepthStencilState());
        }
        return v;
    }

    private static RenderPipeline buildDepthVariant(RenderPipeline p) {
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/rim_depth_" + Integer.toHexString(System.identityHashCode(p)) + VariantKey.suffix()))
                .withVertexShader(p.getShaders().get(ShaderType.VERTEX))
                .withFragmentShader(p.getShaders().get(ShaderType.FRAGMENT))
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize())
                .withDepthStencilState(DepthStencilState.DEFAULT);
        for (BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));
        ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (Map.Entry<String, String> e : defines.values().entrySet()) {
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                try {
                    b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
                } catch (NumberFormatException notFloat) {
                    // Skip defines that are not numbers
                }
            }
        }
        b.withColorTargetState(p.getColorTargetStates().get(0));
        return b.build();
    }

    /** Outline pipelines get a copy that blends the color and alpha of the texture. Only used while painting for cut */
    public static RenderPipeline layerVariant(RenderPipeline p) {
        if (!p.getLocation().getPath().startsWith("pipeline/outline_")) return p;
        return LAYER_VARIANTS.computeIfAbsent(VariantKey.of(p), k -> {
            RenderPipeline o = k.pipeline();
            RenderPipeline.Builder b = RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", o.getLocation().getPath().replace("outline", "cut_layer") + VariantKey.suffix()))
                    .withVertexShader(o.getShaders().get(ShaderType.VERTEX))
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "core/cut_layer"))
                    .withCull(o.isCull())
                    .withPolygonMode(o.getPolygonMode())
                    .withPrimitiveTopology(o.getPrimitiveTopology())
                    .withPushConstantSize(o.pushConstantSize())
                    .withColorTargetState(new ColorTargetState(
                            Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM,
                            ColorTargetState.WRITE_ALL));
            for (BindGroupLayout layout : o.getBindGroupLayouts()) b.withBindGroupLayout(layout);
            List<VertexFormat> bindings = o.getVertexFormatBindings();
            for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));
            return b.build();
        });
    }

    /** Whether closer means a larger depth, as in vanilla */
    static boolean reverseDepth() {
        CompareOp op = DepthStencilState.DEFAULT.depthTest();
        return op == CompareOp.GREATER_THAN_OR_EQUAL
                || op == CompareOp.GREATER_THAN;
    }

    /**
     * Blends onto the main target before the hand and the color grading, once per frame. Parts hidden behind other things are
     * skipped
     */
    public static void blit(GameRenderer gameRenderer) {
        if (!active || target == null) return;
        active = false;   // Later calls in the same frame do nothing
        RimBlend.draw(target, depthKeep != null ? depthKeep : target, sceneDepth != null ? sceneDepth : gameRenderer.mainRenderTarget(),
                colorReady ? colorTarget : null, gameRenderer.mainRenderTarget());
        if (glowReady) {
            RimGlow.draw(glowTarget, depthKeep != null ? depthKeep : target,
                    sceneDepth != null ? sceneDepth : gameRenderer.mainRenderTarget(),
                    colorReady ? colorTarget : null, gameRenderer.mainRenderTarget(), previewing, coarse);
        }
    }

    public static void resize(int width, int height) {
        // The edge targets have their own size and are resized when they are painted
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
