package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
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
import com.mojang.blaze3d.platform.Window;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.entity.RimBlend;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Darkens or brightens faces by their direction, on top of the finished image, including shader packs.
 * The direction of a pixel comes from NormalBuffer, or else from the depth of its neighbors. It is compared with the directions
 * in FaceRules.
 * Used for both the main screen and captures.
 */
public final class FaceOverlay {
    private FaceOverlay() {}

    private static final int UBO_SIZE = 64 + 64 + 16 + 16 * FaceRules.MAX + 16 + 16 + 16 * FaceRules.MAX;   // inverse projection, view, settings, MAX rules, cursor, highlight color, MAX gains

    // Built like the vanilla ENTITY_OUTLINE_BLIT: a full-screen triangle that blends only the color. Has to be registered at
    // startup
    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/face_darkness"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/face_darkness"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("NormalDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("FaceInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(
                            Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    // Brightening: result = color * output + color. A separate pass before the dark one, with the same shader and BRIGHT defined
    private static final RenderPipeline PIPELINE_BRIGHT = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/face_brighten"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/face_darkness"))
                    .withShaderDefine("BRIGHT")
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("NormalDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("FaceInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(
                            Optional.of(new BlendFunction(BlendFactor.DST_COLOR, BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE)),
                            GpuFormat.RGBA8_UNORM, 7))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    // Camera of the last drawn level, whether it was the main view or a capture
    private static final Matrix4f projection = new Matrix4f();
    private static final Matrix4f viewRotation = new Matrix4f();
    private static float far = 256f;
    private static Vec3 cameraPos = Vec3.ZERO;
    private static boolean captured;
    private static boolean failed;
    private static int previewLogs;
    private static MappableRingBuffer ubo;

    // Direction of the face below the cursor, shown in the right panel. Read at intervals
    private static float[] hoverN;
    private static long hoverAt, hoverAsked;
    private static final long HOVER_ASK_MS = 90, HOVER_KEEP_MS = 400;

    private static void updateHover(float[] cursor) {
        if (CameraPreview.capturing() != null) return;   // Captures must not clear the value of the main screen
        long now = System.currentTimeMillis();
        if (cursor == null) {
            hoverN = null;
            return;
        }
        if (now - hoverAsked >= HOVER_ASK_MS && !NormalBuffer.hasPending()) {
            hoverAsked = now;
            NormalBuffer.pick(cursor[0], cursor[1], n -> {
                hoverN = n;
                hoverAt = System.currentTimeMillis();
            });
        }
        if (hoverN != null && now - hoverAt > HOVER_KEEP_MS) hoverN = null;
    }

    /** In the world, length 1. Null if there is none */
    public static float[] hoverNormal() {
        float[] n = hoverN;
        return n == null ? null : FaceRules.snap(n[0], n[1], n[2]);   // Snapped to the axes, as when it is added
    }

    /** Index of the rule that matches the face below the cursor within the tolerance, or -1 */
    public static int hoverRule() {
        float[] n = hoverNormal();
        if (n == null) return -1;
        float cos = (float) Math.cos(Math.toRadians(FaceSelect.tolerance));
        List<FaceRules.Rule> rules = FaceRules.all();
        for (int i = 0; i < rules.size(); i++) {
            FaceRules.Rule r = rules.get(i);
            if (n[0] * r.x + n[1] * r.y + n[2] * r.z >= cos) return i;
        }
        return -1;
    }

    /** Loads the class, which registers the pipelines */
    public static void init() {
        FaceLineOverlay.init();
        RimBlend.init();   // Registers the pipelines of the rim light too
    }

    /** Remembers the camera of every drawn level */
    public static void capture(CameraRenderState camera) {
        if (camera == null || camera.projectionMatrix == null || camera.viewRotationMatrix == null) return;
        projection.set(camera.projectionMatrix);
        viewRotation.set(camera.viewRotationMatrix);
        far = camera.depthFar > 0f ? camera.depthFar : 256f;
        if (camera.pos != null) cameraPos = camera.pos;
        captured = true;
    }

    public static void apply(RenderTarget target) {
        if (failed || !captured || target == null || !target.hasDepth()) return;
        float[] cursor = cursor();   // Only set while faces are highlighted
        updateHover(cursor);
        if (cursor == null && FaceRules.isEmpty() && FaceLines.isEmpty() && !FaceLineOverlay.hasPending()) return;
        try {
            draw(target, cursor);
        } catch (RuntimeException e) {
            failed = true;   // Do not log it on every frame
            Cinema.LOGGER.error("[Cinema] the face darkness overlay failed and was turned off", e);
        }
    }

    /**
     * Position of the cursor (0 to 1, 0 = bottom) while faces are highlighted, or null. Only with the editor open, the cursor
     * over the world and no capture running
     */
    private static float[] cursor() {
        if (!FaceSelect.active || CameraPreview.capturing() != null) return null;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.gui.screen() instanceof CinemaScreen screen) || !screen.cursorOverWorld()) return null;
        Window window = mc.getWindow();
        float u = (float) (mc.mouseHandler.getScaledXPos(window) / window.getGuiScaledWidth());
        float v = 1f - (float) (mc.mouseHandler.getScaledYPos(window) / window.getGuiScaledHeight());
        if (u < 0f || u > 1f || v < 0f || v > 1f) return null;
        return new float[] {u, v};
    }

    /**
     * Asked by NormalPassMixin before drawing the normals. True while selecting a face in the world or if there are any rules,
     * also in captures
     */
    static boolean wantsNormals() {
        if (failed || !FaceSelect.exact) return false;
        return !FaceRules.isEmpty() || !FaceLines.isEmpty() || (FaceSelect.active && cursor() != null);
    }

    /**
     * Reads the face below the cursor and adds it to the rules. The result arrives a little later and rebuilds the screen.
     * Returns false if it cannot be read, for example outside of the world.
     */
    public static boolean pickAtCursor() {
        float[] c = cursor();
        if (c == null || !FaceSelect.exact) return false;
        boolean started = NormalBuffer.pick(c[0], c[1], n -> {
            int before = FaceRules.all().size();
            int i = n == null ? -1 : FaceRules.add(n[0], n[1], n[2], -0.5f);
            boolean added = i >= 0 && FaceRules.all().size() != before;
            if (added) WorldSettings.markDirty();
            Minecraft.getInstance().execute(() -> {
                if (added) {
                    if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen s) s.refresh();
                } else {
                    UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 0.6f, 1.0f);   // Not added, because it already exists or there are too many
                }
            });
        });
        if (started) UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 1.5f, 1.0f);
        return started;
    }

    /**
     * Reads the face below the cursor and sets the first or second point of a line. Returns false if it cannot be read, for
     * example outside of the world
     */
    public static boolean pickLineAtCursor() {
        float[] c = cursor();
        if (c == null || !FaceLines.drawMode) return false;
        if (FaceLines.waitingForEnd()) {
            // For the second point, intersect the view ray with the plane of the first face, so it lands where the cursor is even
            // over another face or the sky
            double[] hit = rayOnPlane(c[0], c[1], FaceLines.pending);
            boolean ok = hit != null && FaceLines.finish(hit[0], hit[1], hit[2]);
            UiSounds.play(SoundEvents.UI_BUTTON_CLICK, ok ? 1.5f : 0.6f, 1.0f);
            if (ok && Minecraft.getInstance().gui.screen() instanceof CinemaScreen s) s.refresh();
            return ok;
        }
        return FaceLineOverlay.requestPick(c[0], c[1], r -> {
            boolean ok = FaceLines.onPicked(r);
            Minecraft.getInstance().execute(() -> {
                if (ok) {
                    UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 1.5f, 1.0f);
                    if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen s) s.refresh();
                } else {
                    UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 0.6f, 1.0f);   // Unreadable, or not on the face
                }
            });
        });
    }

    // The point in the world where the ray through (u, v) meets the face of the line, or null if it is parallel or behind the
    // camera. 0 = bottom
    private static double[] rayOnPlane(float u, float v, FaceLines.Line l) {
        float x = u * 2f - 1f, y = v * 2f - 1f;
        Matrix4f inverse = new Matrix4f(projection).invert();
        Vector4f a = inverse.transform(new Vector4f(x, y, 0f, 1f));
        Vector4f b = inverse.transform(new Vector4f(x, y, 1f, 1f));
        if (a.w == 0f || b.w == 0f) return null;
        Vector3f d = new Vector3f(b.x / b.w - a.x / a.w, b.y / b.w - a.y / a.w, b.z / b.w - a.z / a.w);
        if (d.lengthSquared() < 1e-12f) return null;
        if (d.z > 0f) d.negate();   // -Z is forward
        Vector4f w = new Matrix4f(viewRotation).invert().transform(new Vector4f(d.x, d.y, d.z, 0f));
        double dx = w.x, dy = w.y, dz = w.z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= len;
        dy /= len;
        dz /= len;
        double denom = dx * l.nx + dy * l.ny + dz * l.nz;
        if (Math.abs(denom) < 1e-3) return null;
        double t = ((l.ox - cameraPos.x) * l.nx + (l.oy - cameraPos.y) * l.ny + (l.oz - cameraPos.z) * l.nz) / denom;
        if (!(t > 0.0) || t > 512.0) return null;
        return new double[] {cameraPos.x + dx * t, cameraPos.y + dy * t, cameraPos.z + dz * t};
    }

    // Position of a world point on the screen (0 to 1, 0 = bottom), or null if it is not visible
    private static float[] screenOf(double x, double y, double z) {
        Vector4f v = new Vector4f((float) (x - cameraPos.x), (float) (y - cameraPos.y), (float) (z - cameraPos.z), 0f);
        new Matrix4f(viewRotation).transform(v);
        Vector4f c = new Vector4f(v.x, v.y, v.z, 1f);
        projection.transform(c);
        if (c.w <= 0f) return null;
        return new float[] {c.x / c.w * 0.5f + 0.5f, c.y / c.w * 0.5f + 0.5f};
    }

    /** Grabs a point near the cursor. Returns true if there was one */
    public static boolean grabPointAtCursor() {
        float[] c = cursor();
        if (c == null || !FaceLines.drawMode) return false;
        Window w = Minecraft.getInstance().getWindow();
        double best = 9.0 * 9.0;   // Within 9 GUI pixels
        FaceLines.Line found = null;
        int which = 0;
        List<FaceLines.Line> all = new ArrayList<>(FaceLines.all());
        if (FaceLines.pending != null) all.add(FaceLines.pending);
        for (FaceLines.Line l : all) {
            for (int k = 0; k < 2; k++) {
                if (k == 1 && l == FaceLines.pending) continue;   // There is no second point yet
                float[] s = k == 0 ? screenOf(l.ax, l.ay, l.az) : screenOf(l.bx, l.by, l.bz);
                if (s == null) continue;
                double dx = (s[0] - c[0]) * w.getGuiScaledWidth(), dy = (s[1] - c[1]) * w.getGuiScaledHeight();
                double d = dx * dx + dy * dy;
                if (d < best) {
                    best = d;
                    found = l;
                    which = k;
                }
            }
        }
        if (found == null) return false;
        FaceLines.dragLine = found;
        FaceLines.dragWhich = which;
        UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 1.2f, 1.0f);
        return true;
    }

    /** Moves the grabbed point to the cursor, on its own face */
    public static void dragPointToCursor() {
        FaceLines.Line l = FaceLines.dragLine;
        float[] c = cursor();
        if (l == null || c == null) return;
        double[] hit = rayOnPlane(c[0], c[1], l);
        if (hit != null) FaceLines.movePoint(l, FaceLines.dragWhich, hit);
    }

    private static void draw(RenderTarget target, float[] cursor) {
        // The candidate for the second point below the cursor, for the preview
        FaceLines.preview = null;
        if (cursor != null && FaceLines.drawMode && FaceLines.pending != null) {
            double[] h = rayOnPlane(cursor[0], cursor[1], FaceLines.pending);
            if (h != null && FaceLines.inside(FaceLines.pending, h, 0.0)) FaceLines.preview = h;
        }
        Matrix4f inverseProjection = new Matrix4f(projection).invert();
        Matrix4f toWorld = new Matrix4f(viewRotation).invert();

        // The projection tells whether depth is stored from 0 to 1 directly or remapped from -1 to 1
        Vector4f nearPoint = projection.transform(new Vector4f(0f, 0f, -0.05f, 1f));
        boolean remap = nearPoint.z / nearPoint.w < -0.5f;
        Vector4f farPoint = projection.transform(new Vector4f(0f, 0f, -far, 1f));
        float ndcFar = farPoint.z / farPoint.w;
        float skyDepth = remap ? ndcFar * 0.5f + 0.5f : ndcFar;   // Depth where nothing was drawn

        if (ubo == null) {
            ubo = new MappableRingBuffer(() -> "Cinema face darkness",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UBO_SIZE);
        }
        // How to get the direction: 2 = drawn normals (exact), 0 = from the depth
        boolean exact = FaceSelect.exact && NormalBuffer.available(target.width, target.height);
        // 3 = with a shader pack. The depth of the screen is not that of the world then, so only use the one drawn with the
        // normals
        float mode = exact ? (ShaderControl.inUse() ? 3f : 2f) : 0f;

        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder b = Std140Builder.intoBuffer(view.data())
                    .putMat4f(inverseProjection)
                    .putMat4f(toWorld)
                    .putVec4(remap ? 1f : 0f, skyDepth, mode, (float) Math.min(FaceRules.MAX, FaceRules.all().size()));
            for (int i = 0; i < FaceRules.MAX; i++) {
                if (i < FaceRules.all().size()) {
                    FaceRules.Rule r = FaceRules.all().get(i);
                    b.putVec4(r.x, r.y, r.z, r.dark());
                } else {
                    b.putVec4(0f, 0f, 0f, 0f);
                }
            }
            float inner = (float) Math.cos(Math.toRadians(FaceSelect.tolerance));
            float outer = (float) Math.cos(Math.toRadians(Math.min(89f, FaceSelect.tolerance + FaceSelect.SOFT)));
            b.putVec4(cursor != null ? cursor[0] : 0f, cursor != null ? cursor[1] : 0f, inner, outer);
            b.putVec4(0.15f, 0.85f, 1.0f, cursor != null && !FaceLines.waitingForEnd() ? 0.55f : 0f);   // Light blue. For the second point of a line, FaceLineOverlay highlights the allowed face instead
            for (int i = 0; i < FaceRules.MAX; i++) {   // Gain (x)
                b.putVec4(i < FaceRules.all().size() ? FaceRules.all().get(i).gain() : 0f, 0f, 0f, 0f);
            }
        }

        if (Dev.on() && CameraPreview.capturing() != null && previewLogs++ < 4) {
            Dev.log("Preview", "face overlay drawn on the camera preview: {}x{}, rules {}, exact {}, shader pack {}",
                    target.width, target.height, FaceRules.all().size(), exact, ShaderControl.inUse());
        }
        boolean bright = false;
        for (FaceRules.Rule r : FaceRules.all()) if (r.gain() > 0f) bright = true;
        if (bright) drawPass(target, PIPELINE_BRIGHT, exact);   // Before the dark pass
        drawPass(target, PIPELINE, exact);
        ubo.rotate();
        FaceLineOverlay.draw(target, inverseProjection, toWorld, remap, skyDepth, mode, exact, cameraPos);
    }

    private static void drawPass(RenderTarget target, RenderPipeline pipeline, boolean exact) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face darkness", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("FaceInfo", ubo.currentBuffer());
            pass.setUniform("DepthSampler", target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            // The drawn normals. Without them, bind the depth as a placeholder
            pass.setUniform("ColorSampler", exact ? NormalBuffer.colorView() : target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            // The depth drawn with the normals. Without it, bind the screen depth as a placeholder
            pass.setUniform("NormalDepthSampler", exact ? NormalBuffer.depthView() : target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }
}
