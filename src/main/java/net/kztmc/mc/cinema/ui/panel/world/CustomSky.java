package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.LinkedMods;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Replaces the sky with an image.
 * The vanilla sky is not drawn. Instead, the image is placed parallel to the screen, with its size and position in % of the
 * screen. The horizon color shows through transparent parts.
 * Also works in dimensions without a sky, such as the Nether (forced).
 * Drawn in the vanilla sky pass with the vanilla End sky pipeline, without own shaders or GL calls.
 * With a shader pack, its sky is kept and the image is drawn on top. Without any sky, only the image is drawn.
 */
public final class CustomSky {
    private CustomSky() {}

    /** Distance of the image, similar to the End sky box */
    private static final float DISTANCE = 64f;
    public static final int MIN_SIZE = 5;
    public static final int MAX_SIZE = 120;   // The image must stay within the far plane
    private static final long RECHECK_MS = 2000;

    private static String loadedFile;       // The file that was read, or that failed
    private static long loadedModified = -1;
    private static long lastCheck;
    private static Identifier textureId;
    private static DynamicTexture texture;  // Null if it could not be read
    private static int imageW = 1, imageH = 1;
    private static int counter;

    private static GpuBuffer vertices;
    private static float builtHalfW = Float.NaN, builtHalfH = Float.NaN;

    /** On, and the image was read */
    public static boolean active() {
        return (ClientOverrides.skyOn || ClientOverrides.skySolid) && texture != null;
    }

    /** Whether the vanilla sky is replaced. With shaders it is kept and the image goes on top */
    public static boolean replacing() {
        return active() && !shadersActive();
    }

    // The sky pass runs only for the image, in a dimension without a sky. Set every frame in extractRenderState
    private static boolean forced;

    public static boolean forced() {
        return forced;
    }

    public static void setForced(boolean value) {
        forced = value;
    }

    /** With shaders: only draw on top */
    public static boolean overlaying() {
        return active() && shadersActive();
    }

    private static boolean irisChecked;
    private static boolean irisLoaded;
    private static Method irisInUse;
    private static Object irisApi;

    /**
     * False without Iris. Asks by reflection, so Iris is not required. If that fails although Iris is there, returns true to be
     * safe, which leaves the sky alone.
     */
    public static boolean shadersActive() {
        long now = System.nanoTime();
        if (now - shadersAt < 500_000_000L) return shadersCached;   // Only check every 0.5 s
        shadersAt = now;
        shadersCached = queryShaders();
        return shadersCached;
    }

    private static long shadersAt = Long.MIN_VALUE / 2;
    private static boolean shadersCached;

    private static boolean queryShaders() {
        if (!irisChecked) {
            irisChecked = true;
            irisLoaded = LinkedMods.IRIS;
            if (irisLoaded) {
                try {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    irisApi = api.getMethod("getInstance").invoke(null);
                    irisInUse = api.getMethod("isShaderPackInUse");
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                    Cinema.LOGGER.warn("[Cinema] could not query Iris; treating shaders as active (the custom sky is only overlaid)", ex);
                    irisInUse = null;
                }
            }
        }
        if (!irisLoaded) return false;
        if (irisInUse == null) return true;
        try {
            return (boolean) irisInUse.invoke(irisApi);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return true;
        }
    }

    /**
     * Loads the image outside of the render pass, called from extractRenderState of SkyRenderer.
     * Loads it again if another file was chosen or the file changed.
     */
    public static void prepare() {
        if (ClientOverrides.skySolid) {
            prepareSolid();
            return;
        }
        if (!ClientOverrides.skyOn) {   // Free the image while it is off
            if (texture != null || loadedFile != null) {
                release();
                loadedFile = null;
                loadedModified = -1;
            }
            return;
        }
        String file = ClientOverrides.skyFile;
        if (file == null || file.isBlank()) {
            release();
            return;
        }
        long now = System.currentTimeMillis();
        boolean same = file.equals(loadedFile);
        if (same && now - lastCheck < RECHECK_MS) return;
        lastCheck = now;

        Path path = ImageNpc.directory().resolve(file);
        long modified;
        try {
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException ex) {
            release();
            loadedFile = file;
            loadedModified = -1;
            return;
        }
        if (same && modified == loadedModified) return;   // Nothing changed, whether it was readable or not

        release();
        loadedFile = file;
        loadedModified = modified;
        try {
            NativeImage image = ImageNpc.readImage(path);
            sampleHorizon(image);
            imageW = Math.max(1, image.getWidth());
            imageH = Math.max(1, image.getHeight());
            DynamicTexture created = new DynamicTexture(() -> "cinema_sky_" + file, image);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/sky_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, created);
            texture = created;
            textureId = id;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the sky image {}", file, ex);
        }
    }

    /** Solid sky: a 1x1 image, created again when the color changes. The fog gets the same color */
    private static void prepareSolid() {
        int color = ClientOverrides.skyColor & 0xFFFFFF;
        String key = "#" + color;
        if (texture != null && key.equals(loadedFile)) return;
        release();
        loadedFile = key;
        loadedModified = -1;
        NativeImage image = new NativeImage(1, 1, false);
        image.setPixel(0, 0, 0xFF000000 | color);
        imageW = 1;
        imageH = 1;
        horizonR = ((color >> 16) & 0xFF) / 255f;
        horizonG = ((color >> 8) & 0xFF) / 255f;
        horizonB = (color & 0xFF) / 255f;
        horizonKnown = true;
        DynamicTexture created = new DynamicTexture(() -> "cinema_sky_color", image);
        Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/sky_" + (counter++));
        Minecraft.getInstance().getTextureManager().register(id, created);
        texture = created;
        textureId = id;
    }

    /** Frees the image and the vertices, for example on changing worlds */
    public static void reset() {
        forced = false;
        release();
        loadedFile = null;
        loadedModified = -1;
        closeVertices();
    }

    private static void release() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(textureId);
        texture = null;
        textureId = null;
    }

    private static void closeVertices() {
        if (vertices != null) vertices.close();
        vertices = null;
        builtHalfW = Float.NaN;
        builtHalfH = Float.NaN;
    }

    // ---- For SkyKey, which draws again with shaders ----

    static GpuTextureView textureView() {
        return texture.getTextureView();
    }

    static GpuSampler sampler() {
        return texture.getSampler();
    }

    /** {center x, center y, half width, half height} on a screen from -1 to 1. Same placement as in draw */
    static float[] screenRect() {
        if (ClientOverrides.skySolid) return new float[] {0f, 0f, 1.2f, 1.2f};
        Minecraft mc = Minecraft.getInstance();
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        float halfW = Math.clamp(ClientOverrides.skySize, MIN_SIZE, MAX_SIZE) / 100f;
        float halfH = halfW * aspect * imageH / imageW;
        return new float[] {ClientOverrides.skyYaw / 100f, ClientOverrides.skyPitch / 100f, halfW, halfH};
    }

    static float light() {
        return !ClientOverrides.skySolid && ClientOverrides.skyBright ? worldBrightness(Minecraft.getInstance()) : 1f;
    }

    /** Draws the image in the sky pass, with the pipeline and space of the vanilla End sky */
    public static void draw(RenderPass pass) {
        if (texture == null) return;
        buildVertices(1f, 1f);   // The vertices span -1 to 1 and are scaled by the matrix
        if (vertices == null) return;

        // Size and offset in % of the screen
        Minecraft mc = Minecraft.getInstance();
        float fov = Math.clamp(mc.gameRenderer.mainCamera().getFov(), 1f, 170f);
        float screenHalfH = (float) (DISTANCE * Math.tan(Math.toRadians(fov) / 2.0));
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        float screenHalfW = screenHalfH * aspect;
        float halfW = screenHalfW * Math.clamp(ClientOverrides.skySize, MIN_SIZE, MAX_SIZE) / 100f;
        float halfH = halfW * imageH / imageW;
        float offX = ClientOverrides.skyYaw / 100f * screenHalfW;
        float offY = ClientOverrides.skyPitch / 100f * screenHalfH;
        boolean solid = ClientOverrides.skySolid;
        if (solid) {   // A solid color covers the whole screen, a little larger so that view bobbing shows no edges
            halfW = screenHalfW * 1.2f;
            halfH = screenHalfH * 1.2f;
            offX = 0f;
            offY = 0f;
        }

        // Without the camera rotation, so it is always in front (-Z) and parallel to the screen
        Matrix4f model = new Matrix4f().translate(offX, offY, 0f).rotateY((float) Math.PI).scale(halfW, halfH, 1f);
        float light = !solid && ClientOverrides.skyBright ? worldBrightness(mc) : 1f;   // A solid color does not get darker at night
        GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTransform(model, new Vector4f(light, light, light, 1f));
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer indexBuffer = indices.getBuffer(6);

        pass.pushDebugGroup(() -> "cinema_custom_sky");
        pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.END_SKY));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transform);
        pass.setUniform("Sampler0", texture.getTextureView(), texture.getSampler());
        pass.setVertexBuffer(0, vertices.slice());
        pass.setIndexBuffer(indexBuffer, indices.type());
        pass.drawIndexed(6, 1, 0, 0, 0);
        pass.popDebugGroup();
    }

    // ---- Fog color. Distant terrain fades into it, so it has to match the image, or the edge of the render distance would stand
    // out in the vanilla color ----
    private static float horizonR, horizonG, horizonB;
    private static boolean horizonKnown;
    private static final Vector4f FOG = new Vector4f(0f, 0f, 0f, 1f);

    /**
     * Average color of the lower half, near the horizon, without transparent pixels. Images that are almost transparent keep the
     * vanilla fog
     */
    private static void sampleHorizon(NativeImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int stepX = Math.max(1, w / 48), stepY = Math.max(1, h / 48);
        double r = 0, g = 0, b = 0, weight = 0;
        for (int y = h / 2; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int argb = image.getPixel(x, y);
                double a = ARGB.alpha(argb) / 255.0;
                r += ARGB.red(argb) * a;
                g += ARGB.green(argb) * a;
                b += ARGB.blue(argb) * a;
                weight += a;
            }
        }
        horizonKnown = weight > 1.0;
        if (horizonKnown) {
            horizonR = (float) (r / weight / 255.0);
            horizonG = (float) (g / weight / 255.0);
            horizonB = (float) (b / weight / 255.0);
        }
    }

    /** Used by FogOverrideMixin. Null if the sky is not replaced or shaders are in use */
    public static Vector4f fogColor() {
        if (!horizonKnown || !(replacing() || forced)) return null;
        float light = !ClientOverrides.skySolid && ClientOverrides.skyBright ? worldBrightness(Minecraft.getInstance()) : 1f;
        return FOG.set(horizonR * light, horizonG * light, horizonB * light, 1f);
    }

    /** About 1.0 by day and 0.24 at night, including weather */
    public static float worldBrightness(Minecraft mc) {
        if (mc.level == null) return 1f;
        try {
            // Read it from the camera probe that the vanilla sky uses. It is smooth, while reading attributes by position is slow
            Float f = mc.gameRenderer.mainCamera().attributeProbe().getValue(
                    EnvironmentAttributes.SKY_LIGHT_FACTOR, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            return f == null ? 1f : Math.clamp(f, 0f, 1f);
        } catch (RuntimeException ex) {
            return 1f;
        }
    }

    /**
     * Only rebuilt when the size or ratio changes.
     * Clockwise from the top left as seen from the origin toward +Z, where +X is on the left. u is reversed, so the image is not
     * mirrored.
     */
    private static void buildVertices(float halfW, float halfH) {
        if (vertices != null && halfW == builtHalfW && halfH == builtHalfH) return;
        closeVertices();
        try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize())) {
            BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            vertex(builder, -halfW, halfH, 1f, 0f);
            vertex(builder, halfW, halfH, 0f, 0f);
            vertex(builder, halfW, -halfH, 0f, 1f);
            vertex(builder, -halfW, -halfH, 1f, 1f);
            try (MeshData mesh = builder.buildOrThrow()) {
                vertices = RenderSystem.getDevice().createBuffer(() -> "cinema_custom_sky", 40, mesh.vertexBuffer());
            }
        }
        builtHalfW = halfW;
        builtHalfH = halfH;
    }

    private static void vertex(BufferBuilder builder, float x, float y, float u, float v) {
        builder.addVertex(x, y, DISTANCE).setUv(u, v).setColor(0xFFFFFFFF);
    }
}
