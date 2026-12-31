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
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.world.SkyKey;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Depth of field for placed cameras, both preview and shots, but not for the main screen.
 * Vanilla clears the depth before drawing the hand, so keepDepth copies it right after the level and apply blurs the finished
 * image.
 * Depth is reversed (1 = near), also with a shader pack.
 * For one NPC in cut, its mask is blurred the same way to get soft edges.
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
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))   // Replace the color without blending
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static TextureTarget color;
    private static TextureTarget softMask;   // cut: the blurred NPC mask, white = opaque
    private static TextureTarget depth;   // Right after the level was drawn
    private static boolean depthReady;
    private static MappableRingBuffer ubo;
    private static boolean trimEdge;   // cut: remove one pixel at the edge of the mask
    private static boolean failed;
    private static Method depthVersion;   // Iris method that returns the version of a depth buffer

    /** Loads the class, which registers the pipelines */
    public static void init() {}

    static void release() {
        for (TextureTarget t : new TextureTarget[] {color, softMask, depth}) if (t != null) t.destroyBuffers();
        color = softMask = depth = null;
        depthReady = false;
    }

    private static boolean wanted(NpcData d) {
        return !failed && d != null && CameraNpc.dof(d);
    }

    /**
     * Call it before drawing the level for a capture.
     * Iris only rebinds the depth if its version differs from the last one. Versions count per target, so if they match, the
     * depth would go to the main screen.
     * In that case, resize target to get a new version.
     */
    public static void beforeRender(NpcData d, RenderTarget main, RenderTarget target) {
        // Also needed for a solid sky (SkyKey) and for the terrain of cut (TerrainMask)
        if (!(wanted(d) || CameraPreview.cuttingTerrain() || SkyKey.active())
                || !ShaderControl.inUse()) return;
        try {
            if (depthVersion == null) {
                depthVersion = Class.forName("net.irisshaders.iris.targets.Blaze3dRenderTargetExt")
                        .getMethod("iris$getDepthBufferVersion");
            }
            if (depthVersion.invoke(main).equals(depthVersion.invoke(target))) {
                target.resize(target.width, target.height);   // Raises the version by one
            }
        } catch (ReflectiveOperationException e) {
            fail(new IllegalStateException("could not read the Iris depth buffer version", e));
        }
    }

    /** Call it after the level while the depth still exists. Does nothing outside of a capture */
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
     * view: {width, height} in the ratio of the camera. With shaders the image is stretched in target, so the blur circle is
     * measured with view.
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
     * For cut. mask is white where the NPC is. Writes the blurred colors inside the mask, multiplied with the opacity, and
     * returns the blurred mask.
     * Returns null and changes nothing if the blur is off.
     * trim removes one pixel at the edge. Not for terrain, because grass and leaves would vanish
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
        failed = true;   // Do not log it on every frame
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

    // mode: 0 = normal, 1 = only colors inside the mask, 2 = the mask itself
    private static void pass(RenderTarget out, RenderTarget target, NpcData d, int[] size, int mode, RenderTarget mask) {
        if (ubo == null) {
            ubo = new MappableRingBuffer(() -> "Cinema DoF", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 48);
        }
        float far = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.depthFar;
        // Relative to the image height, so previews and shots look the same. 100 % = 2.5 % of the height
        float radius = CameraNpc.dofBlur(d) / 100f * 0.025f * size[1];
        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder.intoBuffer(view.data())
                    .putVec4(CameraNpc.dofFocus(d), CameraNpc.dofRange(d), radius, far)
                    .putVec4(1f / size[0], 1f / size[1], Camera.PROJECTION_Z_NEAR, mode)
                    .putVec4(CameraPreview.shooting() ? 96f : 40f, trimEdge ? 1f : 0f, 0f, 0f);   // Number of samples. The small preview needs fewer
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
