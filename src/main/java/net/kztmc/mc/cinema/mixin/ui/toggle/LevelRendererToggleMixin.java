package net.kztmc.mc.cinema.mixin.ui.toggle;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.kztmc.mc.cinema.npc.FadedCollector;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.npc.SelectionOutline;
import net.kztmc.mc.cinema.ui.panel.world.RenderToggleFilter;
import net.kztmc.mc.cinema.ui.panel.world.RenderToggles;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererToggleMixin {
    @Redirect(method = "submitEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"))
    private <S extends EntityRenderState> void cinema$filter(EntityRenderDispatcher d, S state, CameraRenderState cam, double x, double y, double z, PoseStack ps, SubmitNodeCollector out) {
        if (!RenderToggleFilter.shouldRender(state)) return;
        Float opacity = state.getData(NpcFill.OPACITY_KEY);   // Also fades armor, held items and the shadow
        d.submit(state, cam, x, y, z, ps, opacity == null ? out : FadedCollector.of(out, opacity));
    }

    @Inject(method = "submitEntities", at = @At("TAIL"))
    private void cinema$clearStates(PoseStack ps, LevelRenderState s, SubmitNodeCollector out, CallbackInfo ci) {
        NpcManager.clearStates();
        SelectionOutline.endFrame();
    }

    @Redirect(method = "submitFeatures", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;submit(Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private void cinema$particles(ParticlesRenderState state, SubmitNodeCollector out, CameraRenderState cam) {
        if (RenderToggles.isOn(RenderToggles.Item.PARTICLES)) state.submit(out, cam);
        QuadParticleRenderState only = ParticleNpc.cutState();
        if (only != null) only.submit(out, cam);   // cut is capturing a particle NPC, so draw only its particles
    }

    @Redirect(method = {"executeSolid", "executeClassicTransparency"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Z)V"))
    private void cinema$blocks(ChunkSectionsToRender sections, ChunkSectionLayerGroup group, RenderPass pass,
                               GpuSampler sampler, GpuTextureView atlas, boolean wireframe) {
        if (RenderToggles.isOn(RenderToggles.Item.BLOCKS)) sections.renderGroup(group, pass, sampler, atlas, wireframe);
    }

    /** Without blocks there are no cracks. With cut, they are only in the terrain image */
    @Inject(method = "submitBlockDestroyAnimation", at = @At("HEAD"), cancellable = true)
    private void cinema$blockCracks(PoseStack poseStack, SubmitNodeCollector out, LevelRenderState state, CallbackInfo ci) {
        if (!RenderToggles.isOn(RenderToggles.Item.BLOCKS)) ci.cancel();
    }

    /** Hidden together with blocks */
    @Redirect(method = "submitBlockEntities",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private void cinema$blockEntities(BlockEntityRenderDispatcher dispatcher, BlockEntityRenderState state,
                                      PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (RenderToggles.isOn(RenderToggles.Item.BLOCKS)) dispatcher.submit(state, poseStack, collector, camera);
    }
}