package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Draws the shadow or light of FaceLines after FaceOverlay.
 * face_line.fsh finds the direction and position of each pixel's face and sets the strength by the distance to the line.
 * The same shader reads the face below the cursor (PICK).
 */
public final class FaceLineOverlay {
    private FaceLineOverlay() {}

    private static final int UBO_SIZE = 64 * 4 + 16 + 16 + 16 * FaceLines.MAX * 6;
    private static final int PICK_FLOATS = 13;

    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/face_line"))
                .withBindGroupLayout(BindGroupLayout.builder()
                        .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("NormalDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("LineInfo", UniformType.UNIFORM_BUFFER)
                        .build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
    }

    // Shadow: blends black by alpha
    private static final RenderPipeline DARK = RenderPipelines.register(base("face_line_dark")
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))
            .build());

    // Light: multiplies the color with 1 + amount, as in FaceOverlay
    private static final RenderPipeline BRIGHT = RenderPipelines.register(base("face_line_bright")
            .withShaderDefine("BRIGHT")
            .withColorTargetState(new ColorTargetState(
                    Optional.of(new BlendFunction(BlendFactor.DST_COLOR, BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE)),
                    GpuFormat.RGBA8_UNORM, 7))
            .build());

    // Circles at the points while drawing lines
    private static final RenderPipeline MARKER = RenderPipelines.register(base("face_line_marker")
            .withShaderDefine("MARKER")
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))
            .build());

    // Writes direction and position into 6 pixels as raw float bits
    private static final RenderPipeline PICK = RenderPipelines.register(base("face_line_pick")
            .withShaderDefine("PICK")
            .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
            .build());

    private static MappableRingBuffer ubo;
    private static TextureTarget pickTarget;
    private static boolean failed;

    // The requested pixel, read on the next draw
    private static float pendingU, pendingV;
    private static Consumer<double[]> pendingCb;
    private static long pendingAt;

    /** Loads the class, which registers the pipelines */
    public static void init() {}

    public static boolean hasPending() {
        return pendingCb != null && System.currentTimeMillis() - pendingAt <= 1000;
    }

    /**
     * Asks for the face at (u, v), from 0 to 1 with 0 at the bottom. After the next draw, cb gets {direction x, y, z, position x,
     * y, z} in the world, or null if the direction is unreliable.
     * Returns false if another request is pending.
     */
    public static boolean requestPick(float u, float v, Consumer<double[]> cb) {
        if (failed) return false;
        pendingU = u;
        pendingV = v;
        pendingCb = cb;
        pendingAt = System.currentTimeMillis();
        return true;
    }

    /** Does nothing without lines or a request */
    static void draw(RenderTarget target, Matrix4f inverseProjection, Matrix4f toWorld, boolean remap, float skyDepth,
                     float mode, boolean exact, Vec3 camera) {
        boolean pick = hasPending();
        if (pendingCb != null && !pick) pendingCb = null;   // Drop outdated requests
        // Only finished lines have an effect. The markers also show the unfinished one
        final int effects = Math.min(FaceLines.MAX, FaceLines.all().size());
        List<FaceLines.Line> lines = new ArrayList<>(FaceLines.all());
        FaceLines.Line open = FaceLines.pending;
        if (open != null && lines.size() < FaceLines.MAX) lines.add(open);
        final boolean onScreen = FaceLines.drawMode && CameraPreview.capturing() == null;   // No markers in previews and shots
        final int markers = onScreen ? lines.size() : 0;
        final boolean choosing = onScreen && open != null && lines.contains(open);   // The second point is being chosen
        if (failed || ((effects == 0 && markers == 0) && !pick)) return;
        try {
            if (ubo == null) {
                ubo = new MappableRingBuffer(() -> "Cinema face lines",
                        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UBO_SIZE);
            }
            int n = Math.min(FaceLines.MAX, lines.size());   // Lines in the UBO, including the unfinished one
            try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
                Std140Builder b = Std140Builder.intoBuffer(view.data())
                        .putMat4f(inverseProjection)
                        .putMat4f(toWorld)
                        .putMat4f(new Matrix4f(inverseProjection).invert())
                        .putMat4f(new Matrix4f(toWorld).invert())
                        .putVec4(remap ? 1f : 0f, skyDepth, mode, (float) effects)
                        .putVec4(pick ? pendingU : 0f, pick ? pendingV : 0f, (float) markers, choosing ? 1f : 0f);
                for (int i = 0; i < FaceLines.MAX; i++) {   // Direction of the face, and the edge at -u
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : l.nx, l == null ? 0f : l.ny, l == null ? 0f : l.nz, l == null ? 0f : l.e0);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // Horizontal axis of the face, and the edge at +u
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : l.ux, l == null ? 0f : l.uy, l == null ? 0f : l.uz, l == null ? 0f : l.e1);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // Origin relative to the camera, and the edge at -v
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : (float) (l.ox - camera.x), l == null ? 0f : (float) (l.oy - camera.y),
                            l == null ? 0f : (float) (l.oz - camera.z), l == null ? 0f : l.f0);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // Edge at +v, blur, shadow and light
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : l.f1, l == null ? 0f : l.blur, l == null ? 0f : l.dark(), l == null ? 0f : l.gain());
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // First point
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : (float) (l.ax - camera.x), l == null ? 0f : (float) (l.ay - camera.y),
                            l == null ? 0f : (float) (l.az - camera.z), 0f);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // Second point, or the candidate below the cursor
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    double[] q = l == null ? null : (l == open ? FaceLines.preview : new double[] {l.bx, l.by, l.bz});
                    b.putVec4(q == null ? 0f : (float) (q[0] - camera.x), q == null ? 0f : (float) (q[1] - camera.y),
                            q == null ? 0f : (float) (q[2] - camera.z), q == null ? 0f : 1f);
                }
            }
            if (effects > 0) {
                drawPass(target, BRIGHT, exact);   // Light before shadow. Behind the first point both are swapped, so shadow lines need this pass too
                drawPass(target, DARK, exact);
            }
            if (markers > 0) drawPass(target, MARKER, exact);
            if (pick) {
                Consumer<double[]> cb = pendingCb;
                pendingCb = null;
                readPick(target, exact, cb, camera);
            }
            ubo.rotate();
        } catch (RuntimeException e) {
            failed = true;   // Do not log it on every frame
            Cinema.LOGGER.error("[Cinema] the face line overlay failed and was turned off", e);
            Consumer<double[]> cb = pendingCb;
            pendingCb = null;
            if (cb != null) cb.accept(null);
        }
    }

    private static void bind(RenderPass pass, RenderTarget target, boolean exact) {
        pass.setUniform("LineInfo", ubo.currentBuffer());
        pass.setUniform("DepthSampler", target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        pass.setUniform("ColorSampler", exact ? NormalBuffer.colorView() : target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        pass.setUniform("NormalDepthSampler", exact ? NormalBuffer.depthView() : target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
    }

    private static void drawPass(RenderTarget target, RenderPipeline pipeline, boolean exact) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face lines", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            bind(pass, target, exact);
            pass.draw(3, 1, 0, 0);
        }
    }

    // Writes direction and position into 6 pixels and reads them back
    private static void readPick(RenderTarget target, boolean exact, Consumer<double[]> cb, Vec3 camera) {
        if (pickTarget == null) pickTarget = new TextureTarget("Cinema face line pick", PICK_FLOATS, 1, GpuFormat.RGBA8_UNORM, null);
        final TextureTarget t = pickTarget;
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face line pick", t.getColorTextureView(), Optional.of(new Vector4f(0f)), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PICK));
            RenderSystem.bindDefaultUniforms(pass);
            bind(pass, target, exact);
            pass.draw(3, 1, 0, 0);
        }
        final GpuBuffer buffer = RenderSystem.getDevice().createBuffer(
                () -> "Cinema face line pick", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) PICK_FLOATS * 4L);
        final double cx = camera.x, cy = camera.y, cz = camera.z;
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(t.getColorTexture(), buffer, 0L, () -> {
            double[] result = null;
            try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                float[] v = new float[PICK_FLOATS];
                for (int i = 0; i < PICK_FLOATS; i++) {
                    int o = i * 4;
                    int bits = (view.data().get(o) & 0xFF) | (view.data().get(o + 1) & 0xFF) << 8
                            | (view.data().get(o + 2) & 0xFF) << 16 | (view.data().get(o + 3) & 0xFF) << 24;
                    v[i] = Float.intBitsToFloat(bits);
                }
                double len = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                if (len > 0.5 && len < 1.5 && !Float.isNaN(v[3]) && !Float.isInfinite(v[3])) {
                    result = new double[PICK_FLOATS];
                    for (int i = 0; i < PICK_FLOATS; i++) result[i] = v[i];
                    result[0] = v[0] / len;
                    result[1] = v[1] / len;
                    result[2] = v[2] / len;
                    result[3] = v[3] + cx;
                    result[4] = v[4] + cy;
                    result[5] = v[5] + cz;
                }
            } catch (RuntimeException e) {
                Cinema.LOGGER.warn("[Cinema][Line] could not read the face under the cursor", e);
            } finally {
                buffer.close();
            }
            cb.accept(result);
        }, 0, 0, 0, PICK_FLOATS, 1);
    }
}
