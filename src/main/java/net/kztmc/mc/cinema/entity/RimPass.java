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
import net.kztmc.mc.cinema.npc.ModelNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.npc.SelectionOutline;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.ShaderManager;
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
    private static SubmitNodeStorage storage;   // 生き物・ブロック・モデル(バニラの輪郭の描画に出す。モデルは、縁取りの描画の種類なので、輪郭の段に入る)
    private static boolean warned;
    private static boolean active;

    /** リムライトを付けたNPCを、塗り用の描画に出す(レベルのエンティティを集める段で呼ぶ) */
    public static void submit(LevelRenderer renderer, EntityRenderDispatcher dispatcher, LevelRenderState levelRenderState,
                              PoseStack poseStack, boolean improvedTransparency) {
        storage = null;
        Vec3 cam = levelRenderState.cameraRenderState.pos;
        NpcManager.forEachRim((d, tint) -> {
            if (NpcData.MODEL.equals(d.kind())) {
                if (storage == null) {
                    storage = new SubmitNodeStorage();
                    storage.setUseImprovedTransparency(improvedTransparency);
                }
                ModelNpc.submitRim(poseStack, levelRenderState, storage, d, tint);
                return;
            }
            if (NpcData.BLOCK.equals(d.kind())) {
                if (storage == null) {
                    storage = new SubmitNodeStorage();
                    storage.setUseImprovedTransparency(improvedTransparency);
                }
                BlockProps.submitOutline(renderer, poseStack, levelRenderState, storage, d.id(), tint);
                return;
            }
            Entity entity = NpcManager.entityOf(d.id());   // 生き物。防具・持ち物も、体と一緒に塗られる
            if (entity == null) return;
            EntityRenderState state = SelectionOutline.extractFresh(dispatcher, entity, levelRenderState.worldPartialTicks);
            if (state == null || state.isInvisible || Boolean.TRUE.equals(state.getData(NpcFill.HIDDEN_KEY))) return;
            if (storage == null) {
                storage = new SubmitNodeStorage();
                storage.setUseImprovedTransparency(improvedTransparency);
            }
            state.outlineColor = tint;
            dispatcher.submit(state, levelRenderState.cameraRenderState,
                    state.x - cam.x(), state.y - cam.y(), state.z - cam.z(), poseStack, storage);
        });
    }

    /** フレームの終わりに、塗って、縁を出す(選択中の輪郭と同じ、バニラのフレームが閉じた後) */
    public static void draw(GraphicsResourceAllocator allocator, CameraRenderState cameraState, GpuBufferSlice terrainFog,
                            GameRenderer gameRenderer, FeatureRenderDispatcher featureRenderDispatcher, ShaderManager shaderManager) {
        active = false;
        SubmitNodeStorage pending = storage;
        storage = null;
        if (pending == null) return;

        RenderTarget main = gameRenderer.mainRenderTarget();
        boolean preview = net.kztmc.mc.cinema.ui.panel.CameraPreview.capturing() != null;
        RenderTarget mine = preview ? previewTarget : mainTarget;
        if (mine == null) {
            mine = new TextureTarget(preview ? "Cinema Rim Light (preview)" : "Cinema Rim Light",
                    main.width, main.height, GpuFormat.RGBA8_UNORM, null);
        } else if (mine.width != main.width || mine.height != main.height) {
            mine.resize(main.width, main.height);
        }
        if (preview) previewTarget = mine;
        else mainTarget = mine;
        target = mine;

        PostChain chain = shaderManager.getPostChain(CHAIN_ID, Set.of(TARGET_ID));
        if (chain == null) return;

        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.mul(cameraState.viewRotationMatrix);
        FeatureRenderDispatcher.PreparedFrame prepared = null;
        try {
            RenderSystem.setShaderFog(terrainFog);
            gameRenderer.lighting().setupFor(Lighting.Entry.LEVEL);

            prepared = featureRenderDispatcher.prepareFrame(pending);
            if (!prepared.hasAnyOutline()) return;
            final FeatureRenderDispatcher.PreparedFrame frameToDraw = prepared;
            final RenderTarget rimTarget = target;

            FrameGraphBuilder frame = new FrameGraphBuilder();
            ResourceHandle<RenderTarget> handle = frame.importExternal("cinema_rim_light", rimTarget);
            FramePass pass = frame.addPass("cinema_rim");
            handle = pass.readsAndWrites(handle);
            pass.executes(() -> {
                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder()
                        .createRenderPass(() -> "Cinema Rim", rimTarget.getColorTextureView(),
                                Optional.of(new Vector4f(0.0F)), null, OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(renderPass);
                    frameToDraw.executeOutline(renderPass);
                }
            });
            chain.addToFrame(frame, main.width, main.height, PostChain.TargetBundle.of(TARGET_ID, handle));
            frame.execute(allocator, new FrameGraphBuilder.Inspector() {
                @Override public void beforeExecutePass(String name) {}
                @Override public void afterExecutePass(String name) {}
            });
            active = true;
        } catch (RuntimeException ex) {
            if (!warned) {
                warned = true;
                Cinema.LOGGER.warn("[Cinema] could not draw the rim light", ex);
            }
        } finally {
            if (prepared != null) prepared.close();
            modelViewStack.popMatrix();
        }
    }

    /** メインの画面へ重ねる(選択中の輪郭の合成のあとで呼ぶ) */
    public static void blit(GameRenderer gameRenderer) {
        if (active && target != null) {
            target.blitAndBlendToTexture(gameRenderer.mainRenderTarget().getColorTextureView(),
                    gameRenderer.mainRenderTarget().getDepthTextureView());
        }
    }

    public static void resize(int width, int height) {
        if (mainTarget != null) mainTarget.resize(width, height);
    }

    public static void close() {
        if (mainTarget != null) mainTarget.destroyBuffers();
        if (previewTarget != null) previewTarget.destroyBuffers();
        mainTarget = null;
        previewTarget = null;
        target = null;
    }
}
