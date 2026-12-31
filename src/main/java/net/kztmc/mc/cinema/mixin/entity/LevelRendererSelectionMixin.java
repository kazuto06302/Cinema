package net.kztmc.mc.cinema.mixin.entity;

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

import java.util.*;

import net.kztmc.mc.cinema.CinemaTools;
import net.kztmc.mc.cinema.entity.ModelPartTree;
import net.kztmc.mc.cinema.entity.PartAxes;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.kztmc.mc.cinema.entity.PartGlow;
import net.kztmc.mc.cinema.entity.RimPass;
import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.CrackNpc;
import net.kztmc.mc.cinema.npc.GuiNpc;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.kztmc.mc.cinema.npc.ModelNpc;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.npc.SelectionOutline;
import net.kztmc.mc.cinema.ui.panel.DofPass;
import net.kztmc.mc.cinema.ui.panel.TerrainMask;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.right.ViewProjection;
import net.kztmc.mc.cinema.ui.panel.world.FaceOverlay;
import net.kztmc.mc.cinema.ui.panel.world.SkyKey;
import net.minecraft.client.model.geom.ModelPart;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererSelectionMixin {
    @Shadow @Final private GameRenderer gameRenderer;
    @Shadow @Final private EntityRenderDispatcher entityRenderDispatcher;
    @Shadow @Final private FeatureRenderDispatcher featureRenderDispatcher;
    @Shadow @Final private ShaderManager shaderManager;

    @Unique private RenderTarget cinema$target;
    @Unique private SubmitNodeStorage cinema$storage;
    @Unique private boolean cinema$active;

    @Inject(method = "submitEntities", at = @At("TAIL"))
    private void cinema$submitSelected(PoseStack poseStack, LevelRenderState levelRenderState, SubmitNodeCollector output, CallbackInfo ci) {
        FaceOverlay.capture(levelRenderState.cameraRenderState);
        boolean preview = CameraPreview.capturing() != null;   // No editor visuals in camera captures
        if (!preview) CinemaTools.frame();
        if (!preview) ViewProjection.capture(levelRenderState.cameraRenderState);
        BlockProps.submit((LevelRenderer) (Object) this, poseStack, levelRenderState, output);
        ImageNpc.submit(poseStack, levelRenderState, output);
        ModelNpc.submit(poseStack, levelRenderState, output);
        GuiNpc.submit(poseStack, levelRenderState, output);
        cinema$storage = null;
        List<SelectionOutline.Collected> selected = SelectionOutline.take();
        RimPass.submit((LevelRenderer) (Object) this, entityRenderDispatcher, levelRenderState, poseStack, gameRenderer.useImprovedTransparency());
        if (preview) return;
        boolean outlines = CinemaState.outlines;
        // Arrows of the selected part and camera frames, added to Gizmos for this frame
        try (var scope = ((LevelRenderer) (Object) this).collectPerFrameRenderThreadGizmos()) {
            PartAxes.emit();
            if (outlines) {
                CameraNpc.emitGizmos();
                ParticleNpc.emitGizmos();
                ImageNpc.emitGizmos();
                ModelNpc.emitGizmos();
                GuiNpc.emitGizmos();
                CrackNpc.emitGizmos();
            }
        }
        UUID blockSelected = BlockProps.selectedBlock();
        if (!outlines || selected.isEmpty() && blockSelected == null) return;

        cinema$storage = new SubmitNodeStorage();
        cinema$storage.setUseImprovedTransparency(gameRenderer.useImprovedTransparency());
        Vec3 cam = levelRenderState.cameraRenderState.pos;
        String glow = PartGlow.target();

        for (SelectionOutline.Collected c : selected) {
            EntityRenderState outline = c.state();
            int color = c.color();

            // For a selected part, make a state that draws only this part, if the model has it
            if (glow != null && color == SelectionOutline.COLOR && glowExists(c.entity(), glow)) {
                EntityRenderState fresh = SelectionOutline.extractFresh(entityRenderDispatcher, c.entity(), levelRenderState.worldPartialTicks);
                if (fresh != null) {
                    fresh.setData(PartEdits.GLOW_KEY, glow);
                    outline = fresh;
                    color = Theme.CHANGED;
                }
            }

            outline.outlineColor = color;
            entityRenderDispatcher.submit(outline, levelRenderState.cameraRenderState,
                    outline.x - cam.x(), outline.y - cam.y(), outline.z - cam.z(), poseStack, cinema$storage);
        }
        if (blockSelected != null) {
            BlockProps.submitOutline((LevelRenderer) (Object) this, poseStack, levelRenderState, cinema$storage,
                    blockSelected, SelectionOutline.COLOR);
        }
    }

    /** Runs its own small frame graph after the vanilla frame is closed, when PreparedFrame and the shared buffers are free */
    @Inject(method = "render", at = @At("TAIL"))
    private void cinema$drawOutline(GraphicsResourceAllocator allocator, boolean renderOutline,
                                    CameraRenderState cameraState, GpuBufferSlice terrainFog, Vector4f fogColor,
                                    boolean shouldRenderSky, boolean consistentDepthRequired, CallbackInfo ci) {
        cinema$active = false;
        DofPass.keepDepth(gameRenderer.mainRenderTarget());   // For the camera blur
        SkyKey.keepDepth(gameRenderer.mainRenderTarget());   // For the custom sky with a shader pack
        TerrainMask.capture(gameRenderer.mainRenderTarget());   // For the terrain image of cut
        RimPass.draw(allocator, cameraState, terrainFog, gameRenderer, featureRenderDispatcher, shaderManager);
        SubmitNodeStorage storage = cinema$storage;
        cinema$storage = null;
        if (storage == null) return;

        RenderTarget main = gameRenderer.mainRenderTarget();
        if (cinema$target == null) {
            cinema$target = new TextureTarget("Cinema Selection Outline", main.width, main.height,
                    GpuFormat.RGBA8_UNORM, null);
        } else if (cinema$target.width != main.width || cinema$target.height != main.height) {
            cinema$target.resize(main.width, main.height);
        }

        PostChain chain = shaderManager.getPostChain(SelectionOutline.CHAIN_ID, Set.of(SelectionOutline.TARGET_ID));
        if (chain == null) return;

        // Vanilla restored the view matrix at the end of render, so apply it again while drawing
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.mul(cameraState.viewRotationMatrix);
        FeatureRenderDispatcher.PreparedFrame prepared = null;
        try {
            RenderSystem.setShaderFog(terrainFog);
            gameRenderer.lighting().setupFor(Lighting.Entry.LEVEL);

            prepared = featureRenderDispatcher.prepareFrame(storage);
            if (!prepared.hasAnyOutline()) return;
            final FeatureRenderDispatcher.PreparedFrame frameToDraw = prepared;
            final RenderTarget target = cinema$target;

            FrameGraphBuilder frame = new FrameGraphBuilder();
            ResourceHandle<RenderTarget> handle = frame.importExternal("cinema_selection_outline", target);
            FramePass pass = frame.addPass("cinema_outline");
            handle = pass.readsAndWrites(handle);
            pass.executes(() -> {
                try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder()
                        .createRenderPass(() -> "Cinema Outline", target.getColorTextureView(),
                                Optional.of(new Vector4f(0.0F)), null, OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(renderPass);
                    frameToDraw.executeOutline(renderPass);
                }
            });
            chain.addToFrame(frame, main.width, main.height,
                    PostChain.TargetBundle.of(SelectionOutline.TARGET_ID, handle));
            frame.execute(allocator, new FrameGraphBuilder.Inspector() {
                @Override public void beforeExecutePass(String name) {}
                @Override public void afterExecutePass(String name) {}
            });
            cinema$active = true;
        } finally {
            if (prepared != null) prepared.close();
            modelViewStack.popMatrix();
        }
    }

    /** Blend after the vanilla glow outlines */
    @Inject(method = "blitEntityOutline", at = @At("TAIL"))
    private void cinema$blit(CallbackInfo ci) {
        RimPass.blit(gameRenderer);   // Usually already done by FaceOverlayMixin
        if (cinema$active && cinema$target != null) {
            cinema$target.blitAndBlendToTexture(
                    gameRenderer.mainRenderTarget().getColorTextureView(),
                    gameRenderer.mainRenderTarget().getDepthTextureView()
            );
        }
    }

    @Inject(method = "resize", at = @At("TAIL"))
    private void cinema$resize(int width, int height, CallbackInfo ci) {
        if (cinema$target != null) cinema$target.resize(width, height);
        RimPass.resize(width, height);
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void cinema$close(CallbackInfo ci) {
        RimPass.close();
        if (cinema$target != null) {
            cinema$target.destroyBuffers();
            cinema$target = null;
        }
    }

    @Unique
    private static boolean glowExists(Entity entity, String glow) {
        if (glow.startsWith("@")) {
            EquipmentSlot slot = glow.equals(PartEdits.ITEM_MAIN) ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
            return entity instanceof LivingEntity living && !living.getItemBySlot(slot).isEmpty();
        }
        ModelPart root = ModelPartTree.rootOf(entity);
        return root != null && PartEdits.find(root, glow) != null;
    }
}