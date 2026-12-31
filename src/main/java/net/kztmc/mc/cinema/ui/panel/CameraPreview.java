package net.kztmc.mc.cinema.ui.panel;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.compat.CaptureRecovery;
import net.kztmc.mc.cinema.compat.IrisPreview;
import net.kztmc.mc.cinema.compat.PreviewTerrain;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.compat.SodiumIsolation;
import net.kztmc.mc.cinema.entity.RimPass;
import net.kztmc.mc.cinema.mixin.ui.GameRendererAccessor;
import net.kztmc.mc.cinema.mixin.ui.GuiBlitInvoker;
import net.kztmc.mc.cinema.mixin.ui.SkyRendererAccessor;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch;
import net.kztmc.mc.cinema.ui.panel.world.ColorGrade;
import net.kztmc.mc.cinema.ui.panel.world.GlassLayer;
import net.kztmc.mc.cinema.ui.panel.world.NormalBuffer;
import net.kztmc.mc.cinema.ui.panel.world.SkyKey;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * The window with the view of a placed camera. It stays open whatever is selected.
 * Like the vanilla panorama, it swaps the camera (CameraViewMixin), draws the level and copies the result into its own texture.
 */
public final class CameraPreview {
    private CameraPreview() {}

    /** Updates per second, 0 = automatic */
    public static final List<Integer> RATES = List.of(0, 10, 20, 30, 60);
    /** Shared by all cameras. Saved in UiSettings */
    public static int rate;
    private static final int AUTO_MAX = 60;      // Automatic: the most per second
    private static final int AUTO_FRAMES = 3;    // Automatic: one capture per this many frames, since a capture costs about as much as a frame
    private static int framesSince;              // Frames since the last capture
    private static boolean drawnThisFrame;       // Whether the GUI of this frame shows the image. If not, nothing is captured

    private static boolean open;
    private static boolean pinned;           // Also shown while the editor is closed
    private static UUID shown;
    private static UUID lastSelected;        // To notice when the selection changes

    private static NpcData capturing;        // Null unless capturing
    private static RenderTarget target;
    private static float shownAspect = 9f / 16f;   // Height / width of the shown frame, which can differ from the target
    private static UUID captured;            // The camera whose image is in target
    private static long lastCapture;         // In ns
    private static FogRenderer previewFog;   // Fog buffer just for the preview
    private static int[] rect;               // {x, y, w, h} of the last draw
    private static long drawnAt;
    private static int[] prevRect, nextRect, pinRect, closeRect;
    private static int[] headRect, gripRect;
    private static final long APPEAR_MS = 180;   // Same as the panels
    private static long appearStart;
    private static int backdrop = 0xFF000000;      // The fog color of the capture, drawn below the image
    private static boolean placed;               // The player moved or resized it
    private static double winX, winY, winW;
    private static int mode;                     // 0 = none, 1 = moving, 2 = resizing
    private static int lastW, lastH;             // Size of the image in the last draw

    // ---- Single shots for the export ----
    private static NpcData shotCamera;
    private static Consumer<NativeImage> shotSink;
    private static int shotFrames;
    private static long shotWarmMs;  // Keep drawing at least this long, so the terrain can load
    private static boolean shotSkipMin;   // Capture as soon as the terrain is ready
    private static long shotStart;   // In ns
    private static final long SHOT_EXTRA_MS = 10_000;   // The longest extra wait for unfinished terrain

    /** Cameras in the current dimension, in the order used by the preview */
    public static List<NpcData> cameraList() {
        return cameras();
    }

    /**
     * Captures one image of a camera at its own resolution, even if the preview is closed.
     * sink gets the image and has to close it, or null if it failed.
     * Draws for at least warmMs, and up to 10 seconds longer until the terrain is built.
     */
    public static void requestShot(NpcData d, long warmMs, boolean skipMinWait,
                                   Consumer<NativeImage> sink) {
        shotCamera = d;
        shotSink = sink;
        shotFrames = 0;
        shotStart = 0;
        shotWarmMs = Math.max(0, warmMs);
        shotSkipMin = skipMinWait;
        releaseIn = RELEASE_TICKS;
    }

    /** sink is not called */
    public static void cancelShot() {
        shotCamera = null;
        shotSink = null;
        cutMaskSink = null;
        cutKind = 0;
        cutNpc = null;
    }

    /**
     * 0 = normal, 1 = one NPC only, 2 = terrain only (empty sky becomes transparent), 3 = nothing, 4 = sky only, with clouds,
     * rain and snow
     */
    private static int cutKind;
    private static UUID cutNpc;

    private static boolean shotSoft;   // Whether the last cut has a blurred mask

    /** If so, its colors are already multiplied with the opacity */
    public static boolean softMask() {
        return shotSoft;
    }

    // Gets the shape in white together with the image, for an NPC or the terrain. Null = not needed
    private static Consumer<NativeImage> cutMaskSink;

    /** Also read the mask on the next shot. Call it before requestShot */
    public static void setMaskSink(Consumer<NativeImage> sink) {
        cutMaskSink = sink;
    }

    /** Call it before requestShot. 3 captures neither terrain nor NPCs, to compare NPC images with */
    public static void setCut(int kind, UUID npc) {
        cutKind = kind;
        cutNpc = npc;
    }

    public static boolean cutting() {
        return capturing != null && shotCamera != null && cutKind != 0;
    }

    /** One NPC only, or nothing */
    public static boolean cuttingNoTerrain() {
        return cutting() && (cutKind == 1 || cutKind == 3);
    }

    /** Clouds are only drawn in the sky image */
    public static boolean cuttingNoClouds() {
        return cutting() && cutKind != 4;
    }

    /** Terrain, sky or nothing */
    public static boolean cuttingNoNpc() {
        return cutting() && cutKind != 1;
    }

    public static boolean cuttingNpc() {
        return cutting() && cutKind == 1;
    }

    public static boolean cuttingTerrain() {
        return cutting() && cutKind == 2;
    }

    public static UUID cutNpc() {
        return cutNpc;
    }

    /** A shot for the export, not the preview */
    public static boolean shooting() {
        return capturing != null && shotCamera != null;
    }

    /** Null unless capturing */
    public static NpcData capturing() {
        return capturing;
    }

    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "camera_preview"),
                (g, delta) -> drawHud(g));
    }

    public static boolean isOpen() {
        return open;
    }

    public static void setOpen(boolean value) {
        open = value;
        lastCapture = 0;
    }

    private static List<NpcData> cameras() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        String dimension = mc.level.dimension().identifier().toString();
        return NpcManager.defs().stream()
                .filter(d -> CameraNpc.isCamera(d) && d.dimension().equals(dimension))
                .toList();
    }

    // Index of the shown camera, or the first one if it is gone
    private static int indexIn(List<NpcData> list) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(shown)) return i;
        }
        if (!list.isEmpty()) shown = list.get(0).id();
        return 0;
    }

    // Selecting another camera shows it
    private static void followSelection() {
        UUID selected = NpcManager.selectedId();
        if (Objects.equals(selected, lastSelected)) return;
        lastSelected = selected;
        if (NpcManager.selectedData().filter(CameraNpc::isCamera).isPresent()) {
            shown = selected;
            lastCapture = 0;
        }
    }

    /** -1 = previous, +1 = next. Only while the preview is open */
    public static void stepByKey(int direction) {
        if (open) step(direction);
    }

    /** Shows the preview over the game, even while the editor is closed */
    public static void togglePreviewByKey() {
        if (open && pinned) {
            setOpen(false);
        } else {
            setOpen(true);
            pinned = true;
        }
    }

    // Also moves the selection if a camera is being edited
    private static void step(int direction) {
        List<NpcData> list = cameras();
        if (list.size() < 2) return;
        shown = list.get(Math.floorMod(indexIn(list) + direction, list.size())).id();
        lastCapture = 0;
        if (NpcManager.selectedData().filter(CameraNpc::isCamera).isPresent()) {
            NpcManager.select(shown);
            lastSelected = shown;
        }
    }

    private static final int RELEASE_TICKS = 100;
    private static int releaseIn;   // Ticks until the targets are released after a shot, 0 = nothing to release

    // Do not keep targets of the export size, such as 4K. They are created again when needed
    private static void releaseAfterShot() {
        if (releaseIn == 0 || shotCamera != null || ScreenshotBatch.running()) return;
        if (--releaseIn > 0) return;
        if (!open && target != null) {   // While open, the next draw returns to the display size
            target.destroyBuffers();
            target = null;
            captured = null;
        }
        DofPass.release();
        TerrainMask.release();
        GlassLayer.release();
        NormalBuffer.release();
        SkyKey.release();
        ColorGrade.release();
        RimPass.close();
    }

    // Follows the selection. The capture itself happens in captureInFrame
    public static void tick(Minecraft mc) {
        releaseAfterShot();
        followSelection();
        if (activeCamera(mc) == null) {
            captured = null;
            PreviewTerrain.forget();
        }
    }

    private static NpcData activeCamera(Minecraft mc) {
        boolean active = open && mc.level != null && (mc.gui.screen() instanceof CinemaScreen
                || pinned && mc.gui.screen() == null && !mc.gui.hud.isHidden());
        List<NpcData> list = active ? cameras() : List.of();
        return list.isEmpty() ? null : list.get(indexIn(list));
    }

    /**
     * Called inside GameRenderer#render, after the main level and before the GUI.
     * Outside of the frame it would compete with the main view for GPU buffers and make the terrain flicker.
     * The target, sky and fog are its own, so the main screen is not overwritten.
     */
    public static void captureInFrame(Minecraft mc) {
        Dev.frame();
        boolean shot = shotCamera != null && mc.level != null;
        NpcData d = shot ? shotCamera : activeCamera(mc);
        if (!shot) PreviewStats.frame(d != null);
        if (d == null) {
            if (shotCamera != null) failShot();
            return;
        }
        if (!shot) {
            boolean visible = drawnThisFrame;   // The GUI state of this frame already exists
            drawnThisFrame = false;
            framesSince++;
            if (!visible) return;
            boolean auto = rate <= 0;
            long now = System.nanoTime();
            long interval = 1_000_000_000L / (auto ? AUTO_MAX : rate);
            if (target != null && now - lastCapture < interval) return;
            if (auto && target != null && lastCapture != 0 && framesSince < AUTO_FRAMES) return;
            framesSince = 0;
            // Add up the interval to reach the chosen rate on average. Only start over if it is far behind
            lastCapture = now - lastCapture > interval * 2 ? now : lastCapture + interval;
        }
        GameRenderer renderer = mc.gameRenderer;
        RenderTarget main = renderer.mainRenderTarget();
        if (main.width <= 0 || main.height <= 0 || !main.hasDepth()) return;
        long begun = System.nanoTime();
        boolean ownShaders = IrisPreview.start(shot);   // Whether the preview can have its own shader pipeline
        boolean sharedShaders = !ownShaders && ShaderControl.inUse();
        int[] size = CameraNpc.size(d);
        if (!shot) {
            // The preview only needs its display size, while shots use the full resolution.
            // While resizing, keep the target and adjust it on release
            size = mode == 2 && target != null && d.id().equals(captured) && !sharedShaders
                    ? new int[] {target.width, target.height} : previewSize(size, main, sharedShaders);
        }
        int[] winSize = size;   // The window size that sets the projection ratio
        // Iris rebuilds its buffers whenever the target size changes. Without its own pipeline, the preview has to keep the size
        // of the main screen.
        // Only the projection uses the ratio of the camera. The image is stretched in the target and looks right again in the
        // frame
        if (!shot && sharedShaders) size = new int[] {main.width, main.height};
        shownAspect = (float) winSize[1] / winSize[0];
        Object viewBefore = target == null ? null : target.getColorTextureView();
        UUID capturedBefore = captured;
        if (target == null) {
            target = new TextureTarget("Cinema camera preview", size[0], size[1],
                    main.getColorTexture().getFormat(), main.getDepthTexture().getFormat());
        } else if (target.width != size[0] || target.height != size[1]) {
            target.resize(size[0], size[1]);
        }
        if (previewFog == null) previewFog = new FogRenderer();

        GameRendererAccessor access = (GameRendererAccessor) renderer;
        SkyRendererAccessor sky = (SkyRendererAccessor) (Object) mc.levelRenderer.skyRenderer();
        FogRenderer mainFog = access.cinema$fogRenderer();
        RenderTarget skyTarget = sky.cinema$renderTarget();
        // The capture changes the list of visible sections, so keep it
        LevelRenderer level = mc.levelRenderer;
        List<SectionRenderDispatcher.RenderSection> visible = new ArrayList<>(level.visibleSections());
        List<SectionRenderDispatcher.RenderSection> nearby = new ArrayList<>(level.nearbyVisibleSections());
        Window window = mc.getWindow();
        int windowW = window.getWidth();
        int windowH = window.getHeight();
        capturing = d;
        // Keeps the state of Sodium for the main view, to restore it afterwards
        SodiumIsolation.Snapshot sodium = SodiumIsolation.begin(mc, shot);
        renderer.mainCamera().enablePanoramicMode();   // Hides the hand and so on
        renderer.setRenderBlockOutline(false);
        try {
            window.setWidth(winSize[0]);    // The projection ratio comes from the window size
            window.setHeight(winSize[1]);
            access.cinema$setFogRenderer(previewFog);
            access.cinema$setMainTarget(target);
            sky.cinema$setRenderTarget(target);
            if (!ownShaders) DofPass.beforeRender(d, main, target);   // Make sure the depth is written to target
            // Use the partial tick of the main view. With 1.0, things would only move once per tick
            DeltaTracker delta = mc.getDeltaTracker();
            renderer.update(delta);
            renderer.extract(delta, true);
            long extracted = System.nanoTime();
            // Fill empty parts with the fog color, as in the main view
            Vector4f fog = renderer.gameRenderState().levelRenderState.cameraRenderState.fogData.color;
            float fr = fog.x(), fg = fog.y(), fb = fog.z();
            // Pixels that stay transparent would show the background, so the same color is drawn below the image
            backdrop = 0xFF000000 | Math.round(Math.clamp(fr, 0f, 1f) * 255) << 16
                    | Math.round(Math.clamp(fg, 0f, 1f) * 255) << 8 | Math.round(Math.clamp(fb, 0f, 1f) * 255);
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                    target.getColorTexture(), new Vector4f(fr, fg, fb, 1f),
                    target.getDepthTexture(), 1.0);
            updateGlobals(renderer);   // Shaders get the position of the placed camera too
            // With improved transparency, glass and water write no depth and look like sky, so turn it off when glass over the
            // sky matters
            var options = renderer.gameRenderState().optionsRenderState;
            boolean improved = options.improvedTransparency;
            double fadeIn = options.chunkSectionFadeInTime;
            options.chunkSectionFadeInTime = 0;   // New sections would be captured while still fading in
            if (cuttingTerrain() || GlassLayer.wanted()) options.improvedTransparency = false;
            try {
                renderer.renderLevel();
            } finally {
                options.improvedTransparency = improved;
                options.chunkSectionFadeInTime = fadeIn;
            }
            long rendered = System.nanoTime();
            level.blitEntityOutline();   // Outlines go onto the current target
            // Depth of field. For one NPC, the mask is blurred as well
            RenderTarget softMask = null;
            // Some particles write no depth, so they are not blurred
            if (cuttingNpc() && ParticleNpc.is(cutNpc)) softMask = null;
            else if (cuttingNpc()) softMask = DofPass.applyCut(target, d, winSize, RimPass.maskTarget(), true);
            else if (cuttingTerrain() && TerrainMask.target() != null) softMask = DofPass.applyCut(target, d, winSize, TerrainMask.target(), false);
            else DofPass.apply(target, d, winSize);
            previewFog.endFrame();
            captured = d.id();
            if (!shot) {
                PreviewStats.captured(extracted - begun, rendered - extracted, System.nanoTime() - begun,
                        target.width, target.height, ownShaders && IrisPreview.active());
            }
            if (shot && shotStart == 0) shotStart = System.nanoTime();
            long shotElapsed = shot ? (System.nanoTime() - shotStart) / 1_000_000 : 0;
            if (shot && ++shotFrames >= 3 && (shotSkipMin || shotElapsed >= shotWarmMs)
                    && (level.hasRenderedAllSections() || shotElapsed >= shotWarmMs + SHOT_EXTRA_MS)) {
                Consumer<NativeImage> sink = shotSink;
                Dev.log("Shot", "{}x{} (cut {}) after {} frames and {} ms, terrain ready {}", target.width, target.height, cutKind,
                        shotFrames, shotElapsed, level.hasRenderedAllSections());
                shotCamera = null;
                shotSink = null;
                RenderTarget shape = cutKind == 2 ? TerrainMask.target() : RimPass.maskTarget();
                Screenshot.takeScreenshot(target, sink);
                Consumer<NativeImage> maskOut = cutMaskSink;
                cutMaskSink = null;
                if (maskOut != null) {
                    shotSoft = softMask != null;
                    RenderTarget maskTarget = softMask != null ? softMask : shape;
                    if (maskTarget == null) maskOut.accept(null);   // The shape is empty, for example because the NPC is out of view
                    else if (shotSoft) Screenshot.takeScreenshot(maskTarget, maskOut);
                    else readWithAlpha(maskTarget, maskOut);
                }
            }
        } catch (RuntimeException ex) {
            if (shot) failShot();
            open = false;   // Do not fail on every frame
            CaptureRecovery.afterFailure(renderer);
            Cinema.LOGGER.warn("[Cinema] could not render the camera preview", ex);
        } finally {
            sky.cinema$setRenderTarget(skyTarget);
            access.cinema$setMainTarget(main);
            access.cinema$setFogRenderer(mainFog);
            window.setWidth(windowW);
            window.setHeight(windowH);
            IrisPreview.end();
            SodiumIsolation.end(sodium);
            capturing = null;
            renderer.mainCamera().disablePanoramicMode();
            renderer.setRenderBlockOutline(true);
            renderer.update(mc.getDeltaTracker());
            level.visibleSections().clear();
            level.visibleSections().addAll(visible);
            level.nearbyVisibleSections().clear();
            level.nearbyVisibleSections().addAll(nearby);
            // The window state was created with the capture size, so create it again
            access.cinema$extractWindow();
            // The GUI state was kept during the capture (PreviewGuiMixin).
            // Create it again only if the texture or the shown camera changed
            Object viewAfter = target == null ? null : target.getColorTextureView();
            if (viewBefore != viewAfter || !Objects.equals(capturedBefore, captured)) {
                mc.gui.extractRenderState(mc.getDeltaTracker(), mc.level != null, true);
            }
        }
    }

    /** Vanilla screenshots drop the alpha */
    private static void readWithAlpha(RenderTarget from, Consumer<NativeImage> sink) {
        int width = from.width;
        int height = from.height;
        GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Cinema cut layer",
                GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
                (long) width * height * 4L);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(from.getColorTexture(), buffer, 0L, () -> {
            NativeImage image = null;
            try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                image = new NativeImage(width, height, false);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) image.setPixelABGR(x, height - y - 1, view.data().getInt((x + y * width) * 4));
                }
            } catch (RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not read the cut layer", ex);
                if (image != null) image.close();
                image = null;
            } finally {
                buffer.close();
            }
            sink.accept(image);
        }, 0);
    }

    /** Drawing at the full resolution of the camera is slow, so use at most the displayed size, with the same ratio */
    private static int[] previewSize(int[] full, RenderTarget main, boolean sharedShaders) {
        if (sharedShaders && main.width > 0 && main.height > 0) {
            double k = Math.min((double) main.width / full[0], (double) main.height / full[1]);   // The largest size with this ratio that fits the main screen
            return new int[] {Math.max(16, (int) Math.round(full[0] * k)), Math.max(16, (int) Math.round(full[1] * k))};
        }
        int shown = rect != null ? (int) Math.round(rect[2] * Minecraft.getInstance().getWindow().getGuiScale()) : 640;
        int cap = Math.clamp(shown, 320, 1280);
        int longSide = Math.max(full[0], full[1]);
        if (longSide <= cap) return full;
        double k = (double) cap / longSide;
        return new int[] {Math.max(16, (int) Math.round(full[0] * k)), Math.max(16, (int) Math.round(full[1] * k))};
    }

    private static void failShot() {
        Consumer<NativeImage> sink = shotSink;
        shotCamera = null;
        shotSink = null;
        if (sink != null) sink.accept(null);
    }

    // What GameRenderer#render does before the level
    private static void updateGlobals(GameRenderer renderer) {
        GameRenderState state = renderer.gameRenderState();
        ((GameRendererAccessor) renderer).cinema$globalSettings().update(
                state.windowRenderState.width, state.windowRenderState.height,
                state.optionsRenderState.glintStrength,
                state.levelRenderState.gameTime, state.levelRenderState.worldPartialTicks,
                state.optionsRenderState.menuBackgroundBlurriness,
                state.levelRenderState.cameraRenderState.pos,
                state.optionsRenderState.textureFiltering == TextureFilteringMethod.RGSS);
    }

    /** Enough for the camera switcher and the close button */
    private static int minWidth(Font font, List<NpcData> list) {
        int pad = Theme.u(4);
        int bh = Theme.textH() + pad;
        return bh * 3 + Theme.textWidth(font, label(list, indexIn(list))) + pad * 2;
    }

    private static int bodyH(List<NpcData> list, int w) {
        if (list.isEmpty()) return Theme.textH() * 3;
        return Math.round(w * (target != null ? shownAspect : 9f / 16f));
    }

    /** Drawn at the top between left and right, or where the player put it */
    public static void draw(GuiGraphicsExtractor g, Font font, int left, int right, int top, int screenWidth,
                            int mx, int my) {
        if (!open) return;
        int edge = Theme.u(2);
        int pad = Theme.u(4);
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        List<NpcData> list = cameras();
        int minW = minWidth(font, list);
        int w = placed ? Math.clamp(Math.round(winW), minW, Math.max(minW, Math.round(sw * 0.9f)))
                : Math.min(right - left - pad * 4, Math.round(screenWidth * 0.4f));
        if (w < minW) return;

        int index = indexIn(list);
        int bh = Theme.textH() + pad;
        int headH = bh + edge * 2;
        int h = bodyH(list, w);
        int totalW = w + edge * 2;
        int totalH = headH + h + edge;
        int px = placed ? Math.clamp(Math.round(winX), 0, Math.max(0, sw - totalW)) : left + (right - left - w) / 2 - edge;
        int py = placed ? Math.clamp(Math.round(winY), 0, Math.max(0, sh - totalH)) : top;
        int x = px + edge;
        int by = py + edge;

        // Slides down and fades in when it was not drawn for a while
        long nowMs = System.currentTimeMillis();
        if (nowMs - drawnAt > 250) appearStart = nowMs;
        float t = Theme.animations ? Math.clamp((nowMs - appearStart) / (float) APPEAR_MS, 0f, 1f) : 1f;
        float inv = 1f - t;
        float eased = 1f - inv * inv * inv;
        float prevFade = Theme.fade;
        boolean appearing = t < 1f;
        if (appearing) {
            Theme.fade = prevFade * eased;
            g.pose().pushMatrix();
            g.pose().translate(0f, -Theme.u(36) * (1f - eased));
        }
        drawFrame(g, font, list, x, py, w, h, headH, edge);

        // Left: camera switcher. Right: keep in game, close
        String name = label(list, index);
        int nameW = Theme.textWidth(font, name) + pad * 2;
        prevRect = button(g, font, "<", x, by, bh, bh, mx, my, list.size() > 1, false);
        Theme.textCentered(g, font, name, x + bh + nameW / 2, by + pad / 2, Theme.TEXT);
        nextRect = button(g, font, ">", x + bh + nameW, by, bh, bh, mx, my, list.size() > 1, false);
        closeRect = button(g, font, "x", x + w - bh, by, bh, bh, mx, my, true, false);
        String pin = Tr.get("cinema.ui.camera.pin");
        int pinW = Theme.textWidth(font, pin) + pad * 2;
        int pinX = x + w - bh - pad - pinW;
        int leftEnd = x + bh + nameW + bh + pad;   // Right edge of the left buttons. Hide anything that would overlap them
        pinRect = null;
        if (pinX >= leftEnd) {
            pinRect = button(g, font, pin, pinX, by, pinW, bh, mx, my, true, pinned);
        }

        // The handle for resizing, at the bottom right
        int gs = Theme.u(9);
        gripRect = new int[] {px + totalW - gs, py + totalH - gs, gs, gs};
        int dot = Math.max(1, Theme.u(1));
        int dotColor = mode == 2 || inside(mx, my, gripRect) ? Theme.TEXT : Theme.TEXT_NOTE;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; i + j < 3; j++) {
                int dx = gripRect[0] + gs - dot - edge - i * dot * 2;
                int dy = gripRect[1] + gs - dot - edge - j * dot * 2;
                Theme.fill(g, dx, dy, dx + dot, dy + dot, dotColor);
            }
        }

        if (appearing) {
            g.pose().popMatrix();
            Theme.fade = prevFade;
        }

        headRect = new int[] {px, py, totalW, headH};
        rect = new int[] {px, py, totalW, totalH};
        lastW = w;
        lastH = h;
        drawnAt = System.currentTimeMillis();
    }

    // Shown in game while the editor is closed, at the same place but without buttons
    private static void drawHud(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!open || !pinned || mc.level == null || mc.gui.screen() != null || mc.gui.hud.isHidden()) return;
        List<NpcData> list = cameras();
        if (list.isEmpty()) return;
        int index = indexIn(list);
        int edge = Theme.u(2);
        int pad = Theme.u(4);
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        int minW = minWidth(mc.font, list);
        int w = placed ? Math.clamp(Math.round(winW), minW, Math.max(minW, Math.round(sw * 0.9f))) : Math.round(sw * 0.28f);
        int headH = Theme.textH() + pad + edge * 2;
        int h = bodyH(list, w);
        int px = placed ? Math.clamp(Math.round(winX), 0, Math.max(0, sw - w - edge * 2)) : pad * 2;
        int py = placed ? Math.clamp(Math.round(winY), 0, Math.max(0, sh - headH - h - edge)) : pad;
        drawFrame(g, mc.font, list, px + edge, py, w, h, headH, edge);
        Theme.text(g, mc.font, label(list, index), px + edge + pad, py + edge + pad / 2, Theme.TEXT);
    }

    private static void drawFrame(GuiGraphicsExtractor g, Font font, List<NpcData> list, int x, int top, int w, int h,
                                  int headH, int edge) {
        drawnThisFrame = true;
        boolean ready = target != null && !list.isEmpty();
        int y = top + headH;
        Theme.panel(g, x - edge, top, w + edge * 2, headH + h + edge);

        if (list.isEmpty()) {
            Theme.textCentered(g, font, Tr.get("cinema.ui.camera.none"), x + w / 2, y + Theme.textH(), Theme.TEXT_DIM);
        } else if (!ready || !shown.equals(captured)) {
            Theme.fill(g, x, y, x + w, y + h, 0xFF000000);   // Just switched, and not captured yet
        } else {
            Theme.fill(g, x, y, x + w, y + h, backdrop);   // Below pixels that stayed transparent
            // The target is upside down, so v goes from 1 to 0. Use the variant with alpha while fading in
            boolean fading = Theme.fade < 1f;
            ((GuiBlitInvoker) (Object) g).cinema$blit(
                    fading ? RenderPipelines.GUI_TEXTURED : RenderPipelines.GUI_OPAQUE_TEXTURED_BACKGROUND,
                    target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                    x, y, x + w, y + h, 0f, 1f, 1f, 0f,
                    fading ? (Math.round(Math.max(0f, Theme.fade) * 255) << 24) | 0xFFFFFF : -1);
            NpcData shownCamera = list.get(indexIn(list));
            if (CameraNpc.grid(shownCamera)) drawGrid(g, x, y, w, h);
        }
    }

    private static void drawGrid(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        int color = 0x99FFFFFF;
        int t = Math.max(1, Theme.u(1) / 2);
        for (int i = 1; i <= 2; i++) {
            int vx = x + w * i / 3;
            int hy = y + h * i / 3;
            Theme.fill(g, vx - t / 2, y, vx - t / 2 + t, y + h, color);
            Theme.fill(g, x, hy - t / 2, x + w, hy - t / 2 + t, color);
        }
    }

    private static String label(List<NpcData> list, int index) {
        return Tr.get("cinema.ui.npc.camera") + " " + (list.isEmpty() ? 0 : index + 1) + "/" + list.size();
    }

    private static int[] button(GuiGraphicsExtractor g, Font font, String text, int x, int y, int w, int h,
                                int mx, int my, boolean enabled, boolean on) {
        int[] r = {x, y, w, h};
        boolean hover = enabled && inside(mx, my, r);
        if (on || hover) Theme.roundRect(g, x, y, w, h, on ? Theme.SURFACE_HOVER : Theme.GHOST_HOVER);
        Theme.textCentered(g, font, text, x + w / 2, y + Theme.u(4) / 2,
                enabled && (on || hover) ? Theme.TEXT : Theme.TEXT_DIM);
        return r;
    }

    private static boolean inside(double mx, double my, int[] r) {
        return r != null && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    /** OUTSIDE: not handled. CHANGED: the screen has to be rebuilt */
    public static Click click(double mx, double my, int button) {
        if (!contains(mx, my)) return Click.OUTSIDE;
        // Right-click opens the settings of the camera
        if (Theme.isRightClick(button) && !inside(mx, my, prevRect) && !inside(mx, my, nextRect)
                && !inside(mx, my, pinRect) && !inside(mx, my, closeRect)) {
            List<NpcData> list = cameras();
            if (list.isEmpty()) return Click.INSIDE;
            shown = list.get(indexIn(list)).id();
            NpcManager.select(shown);
            lastSelected = shown;
            UiSounds.click();
            return Click.CHANGED;
        }
        if (!Theme.isClick(button)) return Click.INSIDE;
        if (inside(mx, my, prevRect)) step(-1);
        else if (inside(mx, my, nextRect)) step(1);
        else if (inside(mx, my, pinRect)) pinned = !pinned;
        else if (inside(mx, my, closeRect)) setOpen(false);
        else if (inside(mx, my, gripRect)) {
            place();
            mode = 2;
            return Click.INSIDE;
        } else {
            place();
            mode = 1;
            return Click.INSIDE;
        }
        UiSounds.click();
        return Click.CHANGED;
    }

    // Keep the current position and size as chosen by the player
    private static void place() {
        if (placed || rect == null) return;
        placed = true;
        winX = rect[0];
        winY = rect[1];
        winW = lastW;
    }

    /** True while moving or resizing */
    public static boolean drag(double dx, double dy) {
        if (mode == 0) return false;
        Window window = Minecraft.getInstance().getWindow();
        if (mode == 1) {
            winX += dx;
            winY += dy;
        } else {
            double ratio = lastH / (double) Math.max(1, lastW);   // Keep the ratio by using the average of both directions
            int minW = minWidth(Minecraft.getInstance().font, cameras());
            winW = Math.clamp(winW + (dx + dy / ratio) / 2, minW, Math.max(minW, window.getGuiScaledWidth() * 0.9));
        }
        return true;
    }

    public static boolean release() {
        boolean was = mode != 0;
        mode = 0;
        return was;
    }

    public enum Click { OUTSIDE, INSIDE, CHANGED }

    /** If so, the click must not reach the world */
    public static boolean contains(double mx, double my) {
        return open && rect != null && System.currentTimeMillis() - drawnAt < 250
                && mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3];
    }
}
