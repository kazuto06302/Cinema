package net.kztmc.mc.cinema.ui.panel.output;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.ProgressHud;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
 * Captures every combination of the selected cameras and shaders.
 * Switches the shader, waits for it to compile and captures all cameras with it. The original shader is restored at the end.
 * Saves to screenshots/cinema/<time>/ as "camera<N>_<shader>.png". tick is called on every tick.
 */
public final class ScreenshotBatch {
    private ScreenshotBatch() {}

    private enum Phase { IDLE, NEXT_SHADER, WAIT_SHADER, WARM, CAMERA, WAIT_SHOT, FLUSH }

    // Set by the sliders of the output screen
    private static float shaderWaitSec = 5f;   // Minimum wait after switching the shader, for compiling
    private static float cameraWaitSec = 2f;   // Minimum time to draw each camera, for loading the terrain

    /** Capture as soon as the terrain is ready and ignore the seconds above */
    private static boolean autoAdvance = true;
    // In automatic mode, continue after this time even if the terrain is not ready
    private static final float AUTO_SHADER_SEC = 10f;
    private static final float AUTO_CAMERA_SEC = 2f;

    private static float shaderWait() { return autoAdvance ? AUTO_SHADER_SEC : shaderWaitSec; }
    private static float cameraWait() { return autoAdvance ? AUTO_CAMERA_SEC : cameraWaitSec; }

    private static boolean cutOption;   // cut: separate images for each NPC, the terrain and the sky

    public static boolean cutOption() { return cutOption; }
    public static void setCutOption(boolean v) { cutOption = v; }

    /** What cut saves */
    public enum Part { TERRAIN, NPCS, SKY, FULL }

    private static final EnumSet<Part> cutParts = EnumSet.allOf(Part.class);

    public static Set<Part> cutParts() { return EnumSet.copyOf(cutParts); }
    public static void setCutParts(Set<Part> parts) {
        cutParts.clear();
        cutParts.addAll(parts);
    }
    public static boolean cutPart(Part part) { return cutParts.contains(part); }
    public static void setCutPart(Part part, boolean on) {
        if (on) cutParts.add(part);
        else cutParts.remove(part);
    }

    // Also combine the images of cut into one layered file
    private static boolean psdOption;
    private static boolean xcfOption;

    public static boolean psdOption() { return psdOption; }
    public static void setPsdOption(boolean v) { psdOption = v; }
    public static boolean xcfOption() { return xcfOption; }
    public static void setXcfOption(boolean v) { xcfOption = v; }

    /** One capture. part is null for a normal image. npc and number (from 1) are set for single NPCs */
    private record Job(Part part, NpcData npc, int number) {}

    /** The captures for each camera. Only the first one waits for the terrain */
    private static List<Job> plan(boolean cut) {
        if (!cut) return List.of(new Job(null, null, 0));
        List<Job> out = new ArrayList<>();
        for (Part part : cutParts) {
            if (part != Part.NPCS) {
                out.add(new Job(part, null, 0));
                continue;
            }
            List<NpcData> npcs = cutTargets();
            for (int i = 0; i < npcs.size(); i++) out.add(new Job(part, npcs.get(i), i + 1));
        }
        return out;
    }

    /** Files per camera with the current settings, 0 = nothing to capture */
    static int plannedPerCamera() {
        int shots = plan(cutOption).size();
        return shots == 0 || !cutOption ? shots : shots + layeredOption();
    }

    /** Layered files that cut adds per camera */
    public static int layeredOption() { return (psdOption ? 1 : 0) + (xcfOption ? 1 : 0); }

    /** Visible NPCs in the current dimension. Clones are in the image of their original */
    public static List<NpcData> cutTargets() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        String dimension = mc.level.dimension().identifier().toString();
        List<NpcData> list = new ArrayList<>();
        for (NpcData d : NpcManager.defs()) {
            if (!d.dimension().equals(dimension) || NpcManager.isHidden(d)) continue;
            String k = d.kind();
            if (NpcData.PLAYER.equals(k) || NpcData.MOB.equals(k) || NpcData.BLOCK.equals(k)
                    || NpcData.MODEL.equals(k) || NpcData.IMAGE.equals(k) || NpcData.GUI.equals(k)
                    || NpcData.PARTICLE.equals(k)) list.add(d);
        }
        return list;
    }

    public static boolean autoAdvance() { return autoAdvance; }
    public static void setAutoAdvance(boolean v) { autoAdvance = v; }
    public static float shaderWaitSec() { return shaderWaitSec; }
    public static void setShaderWaitSec(float v) { shaderWaitSec = Math.max(0f, v); }
    public static float cameraWaitSec() { return cameraWaitSec; }
    public static void setCameraWaitSec(float v) { cameraWaitSec = Math.max(0f, v); }

    private static final int SHADER_TIMEOUT_TICKS = 1200; // Give up if the shader does not change
    private static final int WARM_TICKS = 20;            // Extra wait after the change, since the first frames are dark or rough
    private static final int SHOT_TIMEOUT_TICKS = 300;

    private static Phase phase = Phase.IDLE;
    private static List<String> shaders = List.of();
    private static List<UUID> cameras = List.of();
    private static int shaderIndex, cameraIndex;
    private static int wait, waited;
    private static String original;                       // Shader before the start, null if unknown
    private static Path dir;
    private static final AtomicInteger savedCount = new AtomicInteger();
    private static final AtomicInteger failedCount = new AtomicInteger();
    private static final AtomicInteger skippedCount = new AtomicInteger();   // Not saved because the NPC is not in the image
    private static volatile NativeImage result;
    private static volatile boolean arrived;
    private static volatile int shotToken;   // Number of the awaited shot. Images with another number were given up on or canceled
    private static final AtomicInteger writing = new AtomicInteger();   // Images being written
    private static String currentLabel = "";
    private static String currentCamera = "";

    /** count: how many images failed at once, for example all cameras if the shader did not change */
    public record Failure(String shader, String camera, String reason, int count) {}

    private static final List<Failure> failures = new CopyOnWriteArrayList<>();

    public static List<Failure> failures() {
        return failures;
    }

    // Shown in the log, in the chat at the end and in failures.txt
    private static void fail(String shader, String camera, String reason, int count) {
        failures.add(new Failure(shaderLabel(shader), camera, reason, count));
        failedCount.addAndGet(count);
        Cinema.LOGGER.warn("[Cinema] screenshot failed: [{}] {}: {}", shaderLabel(shader), camera, reason);
    }

    private static String cameraName(UUID id) {
        List<NpcData> list = CameraPreview.cameraList();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(id)) return Tr.get("cinema.ui.npc.camera") + " " + (i + 1);
        }
        return Tr.get("cinema.ui.npc.camera") + " " + id.toString().substring(0, 8);
    }

    private static String allCameras() {
        return Tr.get("cinema.ui.output.fail.all_cameras");
    }

    // ---- Progress at the bottom right, also visible while the screen is closed ----
    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "screenshot_progress"),
                (g, delta) -> drawHud(g));
    }

    private static String phaseLabel() {
        return switch (phase) {
            case NEXT_SHADER, WAIT_SHADER, WARM -> Tr.get("cinema.ui.output.phase.shader");
            case CAMERA, WAIT_SHOT -> Tr.get("cinema.ui.output.phase.shoot");
            case FLUSH -> Tr.get("cinema.ui.output.phase.save");
            default -> "";
        };
    }

    private static void drawHud(GuiGraphicsExtractor g) {
        if (!running()) return;
        int margin = ProgressHud.margin();
        ProgressHud.draw(g, g.guiWidth() - margin, g.guiHeight() - margin,
                Tr.get("cinema.ui.output.hud.title", done(), total()),
                currentLabel + (currentCamera.isEmpty() ? "" : "  " + currentCamera),
                phaseLabel() + (failures.isEmpty() ? "" : "  " + Tr.get("cinema.ui.output.hud.failed", failedCount.get())),
                failures.isEmpty() ? Theme.TEXT_DIM : Theme.CHANGED, done(), total());
    }

    public static boolean running() {
        return phase != Phase.IDLE;
    }

    public static int total() {
        return shaders.size() * cameras.size() * outputsPerCamera();
    }

    public static int done() {
        return savedCount.get() + failedCount.get() + skippedCount.get();
    }

    public static int skipped() {
        return skippedCount.get();
    }

    public static String currentLabel() {
        return currentLabel;
    }

    public static Path directory() {
        return dir;
    }

    /** shaderList: pack names or ShaderControl.OFF, cameraList: ids of placed cameras */
    public static boolean start(List<String> shaderList, List<UUID> cameraList) {
        if (running() || shaderList.isEmpty() || cameraList.isEmpty()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        List<Job> planned = plan(cutOption);
        if (planned.isEmpty()) return false;
        cut = cutOption;
        jobs = planned;
        psd = cut && psdOption;
        xcf = cut && xcfOption;
        stack = null;
        jobIndex = 0;
        freeMatte();
        shaders = new ArrayList<>(shaderList);
        cameras = new ArrayList<>(cameraList);
        shaderIndex = 0;
        cameraIndex = 0;
        savedCount.set(0);
        failedCount.set(0);
        skippedCount.set(0);
        failures.clear();
        currentCamera = "";
        original = ShaderControl.current();
        dir = mc.gameDirectory.toPath().resolve("screenshots").resolve("cinema")
                .resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss")));
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not create {}", dir, ex);
            return false;
        }
        phase = Phase.NEXT_SHADER;
        Dev.log("Export", "started: {} shaders, {} cameras, {} images per camera, cut {}, psd {}, xcf {}, to {}", shaders.size(), cameras.size(),
                outputsPerCamera(), cut, psd, xcf, dir);
        return true;
    }

    public static void cancel() {
        if (!running()) return;
        finish(true);
    }

    public static void tick(Minecraft mc) {
        if (phase == Phase.IDLE) return;
        if (mc.level == null) {
            finish(true);
            return;
        }
        switch (phase) {
            case NEXT_SHADER -> {
                if (shaderIndex >= shaders.size()) {
                    phase = Phase.FLUSH;   // Wait until everything is written
                    return;
                }
                String name = shaders.get(shaderIndex);
                currentLabel = shaderLabel(name);
                if (ShaderControl.matches(name)) {
                    wait = 5;
                    phase = Phase.WARM;
                } else {
                    if (!ShaderControl.apply(name)) {
                        // The shader cannot be applied, so skip its images
                        fail(name, allCameras(), Tr.get("cinema.ui.output.fail.apply"), cameras.size() * outputsPerCamera());
                        shaderIndex++;
                        return;
                    }
                    wait = Math.max(1, Math.round(shaderWait() * 20));
                    waited = 0;
                    phase = Phase.WAIT_SHADER;
                }
            }
            case WAIT_SHADER -> {
                waited++;
                // Skip the rest of the wait once the terrain and the shader are ready, but wait at least one second in case the
                // change has not started
                if (autoAdvance && waited >= 20 && wait > 0 && ShaderControl.matches(shaders.get(shaderIndex))
                        && mc.levelRenderer.hasRenderedAllSections()) {
                    wait = WARM_TICKS;
                    phase = Phase.WARM;
                    return;
                }
                if (--wait > 0) return;
                String name = shaders.get(shaderIndex);
                if (ShaderControl.matches(name)) {
                    wait = WARM_TICKS;
                    phase = Phase.WARM;
                } else if (waited >= SHADER_TIMEOUT_TICKS) {
                    fail(name, allCameras(), Tr.get("cinema.ui.output.fail.shader_timeout", SHADER_TIMEOUT_TICKS / 20),
                            cameras.size() * outputsPerCamera());
                    shaderIndex++;
                    phase = Phase.NEXT_SHADER;
                } else {
                    wait = 20;   // Not changed yet, so wait a little longer
                }
            }
            case WARM -> {
                if (--wait > 0) return;
                cameraIndex = 0;
                jobIndex = 0;
                freeMatte();
                phase = Phase.CAMERA;
            }
            case CAMERA -> {
                if (cameraIndex >= cameras.size()) {
                    shaderIndex++;
                    phase = Phase.NEXT_SHADER;
                    return;
                }
                if (writing.get() >= MAX_WRITING) return;   // Large images would fill the memory, so let the writing catch up first
                List<NpcData> list = CameraPreview.cameraList();
                NpcData camera = null;
                int number = 0;
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).id().equals(cameras.get(cameraIndex))) {
                        camera = list.get(i);
                        number = i + 1;
                        break;
                    }
                }
                if (camera == null) {   // Deleted, or in another dimension
                    fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                            Tr.get("cinema.ui.output.fail.no_camera"), outputsPerCamera() - jobIndex);
                    jobIndex = 0;
                    freeMatte();
                    cameraIndex++;
                    return;
                }
                dropShot();
                int token = shotToken;
                wait = SHOT_TIMEOUT_TICKS + Math.round(cameraWait() * 20);
                pendingNumber = number;
                currentCamera = cameraName(cameras.get(cameraIndex));
                // cut also reads the shape for the terrain and NPCs, to make the background transparent.
                // The terrain is loaded by then, so only the first capture waits
                boolean first = jobIndex == 0;
                if (first) stack = psd || xcf ? new Stack(camera, number, shaders.get(shaderIndex), jobsPerCamera()) : null;
                Job job = jobs.get(jobIndex);
                switch (job.part()) {
                    case TERRAIN -> CameraPreview.setCut(2, null);
                    case NPCS -> CameraPreview.setCut(1, job.npc().id());
                    case SKY -> CameraPreview.setCut(4, null);
                    case FULL -> CameraPreview.setCut(0, null);   // The normal image with everything
                    case null -> CameraPreview.setCut(0, null);
                }
                freeMatte();
                if (maskJob()) {
                    CameraPreview.setMaskSink(mask -> {
                        if (token != shotToken) {
                            if (mask != null) mask.close();
                            return;
                        }
                        maskResult = mask;
                        maskArrived = true;
                    });
                }
                CameraPreview.requestShot(camera, first ? Math.round(cameraWait() * 1000) : 0, first ? autoAdvance : true, image -> {
                    if (token != shotToken) {   // Nobody is waiting for it any more, so free it
                        if (image != null) image.close();
                        return;
                    }
                    result = image;
                    arrived = true;
                });
                phase = Phase.WAIT_SHOT;
            }
            case WAIT_SHOT -> {
                boolean needMask = maskJob();
                Part part = jobs.get(jobIndex).part();
                if (arrived && (!needMask || maskArrived || result == null)) {
                    NativeImage image = result;
                    result = null;
                    if (image == null) {
                        fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                                Tr.get("cinema.ui.output.fail.render"), 1);
                        skipLayer();
                        freeMatte();
                        nextJob();
                    } else if (part == null) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "", null, 0, false);
                        nextJob();
                    } else if (part == Part.TERRAIN) {
                        NativeImage mask = maskResult;
                        maskResult = null;
                        maskArrived = false;
                        boolean soft = CameraPreview.softMask() && mask != null;
                        write(() -> soft ? softCutout(image, mask, 1f) : terrainCutout(image, mask), pendingNumber, shaders.get(shaderIndex), "_terrain",
                                Tr.get("cinema.ui.output.layer.terrain"), Double.MAX_VALUE, false);
                        nextJob();
                    } else if (part == Part.SKY) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "_sky",
                                Tr.get("cinema.ui.output.layer.sky"), Double.POSITIVE_INFINITY, false);
                        nextJob();
                    } else if (part == Part.FULL) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "_full",
                                Tr.get("cinema.ui.output.layer.full"), Double.NEGATIVE_INFINITY, false);
                        nextJob();
                    } else {
                        NpcData npc = jobs.get(jobIndex).npc();
                        String suffix = "_npc" + jobs.get(jobIndex).number() + "_" + fileSafe(NpcNames.of(npc));
                        NativeImage mask = maskResult;
                        maskResult = null;
                        maskArrived = false;
                        boolean soft = CameraPreview.softMask() && mask != null;
                        boolean particle = NpcData.PARTICLE.equals(npc.kind());
                        boolean flat = particle || NpcData.IMAGE.equals(npc.kind()) || NpcData.GUI.equals(npc.kind());
                        float opacity = particle ? 1f : NpcManager.savedOpacity(npc);   // Particles already contain their opacity
                        write(() -> soft ? softCutout(image, mask, opacity) : cutout(image, mask, opacity, flat), pendingNumber, shaders.get(shaderIndex), suffix,
                                NpcNames.of(npc), stack == null ? 0 : stack.distance(npc), true);
                        nextJob();
                    }
                    phase = Phase.CAMERA;
                } else if (--wait <= 0) {
                    dropShot();
                    freeMatte();
                    fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                            Tr.get("cinema.ui.output.fail.timeout"), 1);
                    skipLayer();
                    nextJob();
                    phase = Phase.CAMERA;
                }
            }
            case FLUSH -> {
                if (writing.get() == 0) finish(false);
            }
            default -> {}
        }
    }

    private static final int MAX_WRITING = 3;   // Images being saved or cut out at the same time
    private static int pendingNumber;

    private static boolean cut;                       // Whether this run uses cut
    private static List<Job> jobs = List.of();        // Captures per camera
    private static int jobIndex;
    private static volatile NativeImage maskResult;   // The shape, read together with the image for the terrain and NPCs
    private static volatile boolean maskArrived;

    // Whether the current capture needs the shape
    private static boolean maskJob() {
        Part part = jobs.get(jobIndex).part();
        return part == Part.TERRAIN || part == Part.NPCS;
    }

    private static int jobsPerCamera() {
        return jobs.size();
    }

    private static int outputsPerCamera() {
        return jobsPerCamera() + (psd ? 1 : 0) + (xcf ? 1 : 0);
    }

    private static void freeMatte() {
        NativeImage m = maskResult;
        maskResult = null;
        maskArrived = false;
        if (m != null) m.close();
    }

    // The next capture of the same camera, or the next camera
    private static void nextJob() {
        if (++jobIndex >= jobsPerCamera()) {
            jobIndex = 0;
            cameraIndex++;
        }
    }

    /**
     * Cuts one NPC out of image. Slow for large images, so it runs on the thread that saves them.
     * layer has only the NPC, with its color multiplied with alpha. Null if the NPC is not visible.
     * Opaque pixels use image, the real look with light and shaders. Translucent ones have the background mixed in, so they use
     * layer, adjusted to the brightness around them.
     * flat: images, GUI panels and particles, which look exactly like layer, so their edge can be kept as well.
     * opacity: applied here because the capture is opaque. Closes image and layer
     */
    private static NativeImage cutout(NativeImage image, NativeImage layer, float opacity, boolean flat) {
        try (image; layer) {
            int width = image.getWidth();
            int height = image.getHeight();
            NativeImage out = new NativeImage(width, height, true);
            if (layer == null || layer.getWidth() != width || layer.getHeight() != height) return out;
            int[] own = new int[width * height];
            boolean[] inner = new boolean[width * height];   // The 4 neighbors are part of the NPC too
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) own[y * width + x] = layer.getPixel(x, y);
            }
            for (int y = 1; y < height - 1; y++) {
                for (int x = 1; x < width - 1; x++) {
                    int i = y * width + x;
                    inner[i] = own[i - 1] >>> 24 != 0 && own[i + 1] >>> 24 != 0 && own[i - width] >>> 24 != 0 && own[i + width] >>> 24 != 0;
                }
            }
            double[] light = lightOf(image, own, inner);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int i = y * width + x;
                    int a = own[i] >>> 24;
                    // The outermost pixels are mixed with the background, so remove them unless flat
                    if (a == 0 || !inner[i] && !flat) continue;
                    int rgb = a == 255 && inner[i] || light == null && !flat ? image.getPixel(x, y) & 0xFFFFFF : lit(own[i], light);
                    out.setPixel(x, y, Math.round(a * opacity) << 24 | rgb);
                }
            }
            return out;
        }
    }

    /**
     * Makes the sky (mask = 0) transparent. Translucent pixels, such as glass, use the color of mask, which has no sky in it.
     * The edge is kept, because grass and leaves would vanish. With mask = null the sky stays
     */
    private static NativeImage terrainCutout(NativeImage image, NativeImage mask) {
        if (mask == null) return image;
        try (mask) {
            if (mask.getWidth() != image.getWidth() || mask.getHeight() != image.getHeight()) return image;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int m = mask.getPixel(x, y);
                    int a = m >>> 24;
                    if (a < 255) image.setPixel(x, y, a == 0 ? 0 : a << 24 | lit(m, null));
                }
            }
            return image;
        }
    }

    /** Undoes the multiplication with alpha and applies the light. Null = no light */
    private static int lit(int premultiplied, double[] light) {
        int a = premultiplied >>> 24;
        int rgb = 0;
        for (int c = 0; c < 3; c++) {
            int shift = 16 - c * 8;
            double v = Math.min(255.0, (premultiplied >> shift & 255) * 255.0 / a) * (light == null ? 1.0 : light[c]);
            rgb |= (int) Math.min(255, Math.round(v)) << shift;
        }
        return rgb;
    }

    /** How much brighter image is than layer on opaque pixels, as the median for R, G and B. Null if there are too few pixels */
    private static double[] lightOf(NativeImage image, int[] own, boolean[] inner) {
        int width = image.getWidth();
        int[][] histogram = new int[3][257];   // 0x to 4x in steps of 1/64
        int[] counts = new int[3];
        for (int i = 0; i < own.length; i++) {
            if (!inner[i] || own[i] >>> 24 != 255) continue;
            int seen = image.getPixel(i % width, i / width);
            for (int c = 0; c < 3; c++) {
                int shift = 16 - c * 8;
                int base = own[i] >> shift & 255;
                if (base < 32) continue;   // The ratio is unreliable for dark colors
                histogram[c][Math.min(256, (int) Math.round((seen >> shift & 255) * 64.0 / base))]++;
                counts[c]++;
            }
        }
        double[] out = new double[3];
        for (int c = 0; c < 3; c++) {
            if (counts[c] < 64) return null;
            int sum = 0;
            for (int k = 0; k <= 256; k++) {
                sum += histogram[c][k];
                if (sum * 2 >= counts[c]) {
                    out[c] = k / 64.0;
                    break;
                }
            }
        }
        return out;
    }

    /**
     * Cuts out an NPC with depth of field. mask is the opacity, and the colors of image are already multiplied with it, so divide
     * them.
     * opacity and the thread are as in cutout. Closes image and mask
     */
    private static NativeImage softCutout(NativeImage image, NativeImage mask, float opacity) {
        try (image; mask) {
            int width = image.getWidth();
            int height = image.getHeight();
            NativeImage out = new NativeImage(width, height, true);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int a = x < mask.getWidth() && y < mask.getHeight() ? mask.getPixel(x, y) >> 16 & 0xFF : 0;
                    if (a == 0) {
                        out.setPixel(x, y, 0);
                        continue;
                    }
                    int p = image.getPixel(x, y);
                    int r = Math.min(255, ((p >> 16 & 0xFF) * 255 + a / 2) / a);
                    int g = Math.min(255, ((p >> 8 & 0xFF) * 255 + a / 2) / a);
                    int b = Math.min(255, ((p & 0xFF) * 255 + a / 2) / a);
                    out.setPixel(x, y, Math.round(a * opacity) << 24 | r << 16 | g << 8 | b);
                }
            }
            return out;
        }
    }

    /** Cancels the pending shot and frees images that were not used */
    private static void dropShot() {
        shotToken++;
        CameraPreview.cancelShot();
        NativeImage unused = result;
        result = null;
        arrived = false;
        if (unused != null) unused.close();
    }

    // ---- Layered files (PSD and XCF) ----
    private static boolean psd, xcf;   // Whether this run writes them
    private static Stack stack;

    /** The images of one camera. The thread that saves the last one combines them, without the ones that failed */
    private static final class Stack {
        /** distance to the camera sets the order. The sky is at the back, then the terrain, and the full image is at the front */
        private record Layer(String name, Path file, double distance) {}

        private final Vec3 eye;
        private final int number;
        private final String shader;
        private final boolean writePsd = psd, writeXcf = xcf;
        private final List<Layer> parts = new ArrayList<>();
        private int remaining;

        Stack(NpcData camera, int number, String shader, int jobs) {
            this.eye = new Vec3(camera.x(), camera.y(), camera.z());
            this.number = number;
            this.shader = shader;
            this.remaining = jobs;
        }

        double distance(NpcData npc) {
            return eye.distanceTo(new Vec3(npc.x(), npc.y(), npc.z()));
        }

        /** Null if it failed. Returns true for the last one */
        synchronized boolean finished(Layer part) {
            if (part != null) parts.add(part);
            return --remaining == 0;
        }

        /** Reads the saved PNG files and combines them */
        void write(Path dir) {
            if (parts.isEmpty()) {
                skippedCount.addAndGet((writePsd ? 1 : 0) + (writeXcf ? 1 : 0));
                return;
            }
            parts.sort(Comparator.comparingDouble(Layer::distance).reversed());
            List<LayeredImage.Layer> layers = new ArrayList<>();
            for (Layer p : parts) {   // The full image is a hidden layer, for comparison
                layers.add(new LayeredImage.Layer(p.name(), p.distance() != Double.NEGATIVE_INFINITY, () -> open(p.file())));
            }
            String base = "camera" + number + "_" + fileSafe(shaderLabel(shader));
            if (writePsd) save(dir.resolve(base + ".psd"), file -> {
                int[] size = size();
                // The flattened image is the full image if there is one, otherwise the layers are combined
                Layer top = parts.getLast();
                LayeredImage.writePsd(file, size[0], size[1], layers,
                        () -> top.distance() == Double.NEGATIVE_INFINITY ? open(top.file()) : flatten(size[0], size[1]));
            });
            if (writeXcf) save(dir.resolve(base + ".xcf"), file -> {
                int[] size = size();
                LayeredImage.writeXcf(file, size[0], size[1], layers);
            });
        }

        private int[] size() throws IOException {
            if (parts.isEmpty()) throw new IOException("no layers");
            try (LayeredImage.Pixels p = open(parts.getFirst().file())) {
                return new int[] {p.width(), p.height()};
            }
        }

        private interface Writer {
            void write(Path file) throws IOException;
        }

        private void save(Path file, Writer writer) {
            try {
                writer.write(file);
                savedCount.incrementAndGet();
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save {}", file, ex);
                fail(shader, Tr.get("cinema.ui.npc.camera") + " " + number, Tr.get("cinema.ui.output.fail.write",
                        file.getFileName().toString(), String.valueOf(ex.getMessage())), 1);
                try {
                    Files.deleteIfExists(file);   // Do not leave a broken file
                } catch (IOException ignored) {
                    // Leave it if it cannot be deleted
                }
            }
        }

        private static LayeredImage.Pixels open(Path file) throws IOException {
            NativeImage image;
            try (InputStream in = Files.newInputStream(file)) {
                image = NativeImage.read(in);
            }
            return pixels(image);
        }

        /** The layers combined on white */
        private LayeredImage.Pixels flatten(int width, int height) throws IOException {
            NativeImage out = new NativeImage(width, height, false);
            try {
                for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) out.setPixel(x, y, 0xFFFFFFFF);
                for (Layer layer : parts) {
                    try (LayeredImage.Pixels p = open(layer.file())) {
                        for (int y = 0; y < Math.min(height, p.height()); y++) {
                            for (int x = 0; x < Math.min(width, p.width()); x++) {
                                int over = p.at(x, y);
                                int a = over >>> 24;
                                if (a == 0) continue;
                                int under = out.getPixel(x, y);
                                int mixed = 0xFF000000;
                                for (int shift = 0; shift <= 16; shift += 8) {
                                    mixed |= ((over >> shift & 255) * a + (under >> shift & 255) * (255 - a) + 127) / 255 << shift;
                                }
                                out.setPixel(x, y, mixed);
                            }
                        }
                    }
                }
                return pixels(out);
            } catch (IOException | RuntimeException ex) {
                out.close();
                throw ex;
            }
        }

        private static LayeredImage.Pixels pixels(NativeImage image) {
            return new LayeredImage.Pixels() {
                @Override public int width() { return image.getWidth(); }
                @Override public int height() { return image.getHeight(); }
                @Override public int at(int x, int y) { return image.getPixel(x, y); }
                @Override public void close() { image.close(); }
            };
        }
    }

    // Counts a failed image. If it was the last one, combine the rest
    private static void skipLayer() {
        Stack s = stack;
        if (s == null || !s.finished(null)) return;
        Path to = dir;
        background(() -> s.write(to));
    }

    // The run does not finish before this work is done
    private static void background(Runnable work) {
        writing.incrementAndGet();
        Thread t = new Thread(() -> {
            try {
                work.run();
            } finally {
                writing.decrementAndGet();
            }
        }, "Cinema screenshot writer");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Creates the image from source and saves it in the background, including the cutting out, so drawing does not stop.
     * layerName, distance: name and order in the layered file. skipBlank: do not save fully transparent images
     */
    private static void write(Supplier<NativeImage> source, int cameraNumber, String shader, String suffix,
                              String layerName, double distance, boolean skipBlank) {
        String file = "camera" + cameraNumber + "_" + fileSafe(shaderLabel(shader)) + suffix + ".png";
        Path target = dir.resolve(file);
        String cameraLabel = Tr.get("cinema.ui.npc.camera") + " " + cameraNumber;
        Stack layers = stack;
        Path to = dir;
        background(() -> {
            Stack.Layer part = null;
            long start = System.nanoTime();
            Path partial = target.resolveSibling(file + ".part");   // Rename it when finished, so the gallery never reads half a file
            try (NativeImage image = source.get()) {
                if (skipBlank && blank(image)) {
                    skippedCount.incrementAndGet();
                    Dev.log("Export", "{} is not in view of {}; no image was saved", layerName, cameraLabel);
                } else {
                    image.writeToFile(partial);
                    Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
                    savedCount.incrementAndGet();
                    Dev.log("Export", "saved {} in {} ms", file, Dev.ms(start));
                    part = new Stack.Layer(layerName, target, distance);
                }
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save {}", target, ex);
                try {
                    Files.deleteIfExists(partial);
                } catch (IOException ignored) {
                    // Leave it if it cannot be deleted
                }
                fail(shader, cameraLabel, Tr.get("cinema.ui.output.fail.write", target.getFileName().toString(),
                        String.valueOf(ex.getMessage())), 1);
            }
            if (layers != null && layers.finished(part)) layers.write(to);
        });
    }

    private static boolean blank(NativeImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) if (image.getPixel(x, y) >>> 24 != 0) return false;
        }
        return true;
    }

    private static void finish(boolean cancelled) {
        phase = Phase.IDLE;
        Dev.log("Export", "{}: {} saved, {} failed, {} out of view", cancelled ? "canceled" : "finished", savedCount.get(), failedCount.get(),
                skippedCount.get());
        dropShot();
        freeMatte();
        Minecraft mc = Minecraft.getInstance();
        // Restore the original shader, unless it is unknown
        if (original != null && !ShaderControl.matches(original)) ShaderControl.apply(original);
        String message = cancelled
                ? Tr.get("cinema.ui.output.cancelled", savedCount.get())
                : Tr.get("cinema.ui.output.done", savedCount.get(), failedCount.get(), dir == null ? "" : dir.toString());
        if (!cancelled && skippedCount.get() > 0) message += " " + Tr.get("cinema.ui.output.skipped", skippedCount.get());
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] " + message));
        if (!failures.isEmpty()) reportFailures(mc);
        if (!cancelled) UiSounds.success();
    }

    // Reports where and why it failed in the chat and in failures.txt
    private static void reportFailures(Minecraft mc) {
        List<String> lines = new ArrayList<>();
        for (Failure f : failures) {
            lines.add("[" + f.shader() + "] " + f.camera() + ": " + f.reason()
                    + (f.count() > 1 ? " (" + Tr.get("cinema.ui.output.fail.count", f.count()) + ")" : ""));
        }
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[Cinema] " + Tr.get("cinema.ui.output.fail.header", failedCount.get())));
            int shown = Math.min(lines.size(), 8);
            for (int i = 0; i < shown; i++) mc.player.sendSystemMessage(Component.literal("  - " + lines.get(i)));
            if (lines.size() > shown) {
                mc.player.sendSystemMessage(Component.literal("  - " + Tr.get("cinema.ui.output.fail.more", lines.size() - shown)));
            }
        }
        if (dir != null) {
            try {
                Files.write(dir.resolve("failures.txt"), lines, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                Cinema.LOGGER.warn("[Cinema] could not write failures.txt", ex);
            }
        }
    }

    private static String shaderLabel(String name) {
        if (ShaderControl.OFF.equals(name)) return Tr.get("cinema.ui.output.shader.off");
        return name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    }

    private static String fileSafe(String s) {
        return s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    public static String progress() {
        return Tr.get("cinema.ui.output.progress", done(), total(), currentLabel);
    }
}
