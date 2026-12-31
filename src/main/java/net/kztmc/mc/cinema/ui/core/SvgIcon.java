package net.kztmc.mc.cinema.ui.core;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Draws assets/cinema/svg/<name>.svg as an image of exactly the needed size, so the edges stay sharp. Images are kept for each
 * size.
 */
public final class SvgIcon {
    private SvgIcon() {}

    private static final Map<String, Identifier> CACHE = new HashMap<>();

    /** size is in the units of the current pose. color sets the color and opacity */
    public static void draw(GuiGraphicsExtractor g, String name, int x, int y, int size, int color) {
        if (size <= 0) return;
        Identifier id = CACHE.computeIfAbsent(name + "_" + size, key -> create(name, key, size));
        if (id == null) return;
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, size, size, size, size, size, size, color);
    }

    /** Null if it cannot be read */
    private static Identifier create(String name, String key, int size) {
        Minecraft mc = Minecraft.getInstance();
        var resource = mc.getResourceManager().getResource(
                Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "svg/" + name + ".svg"));
        if (resource.isEmpty()) return null;
        try (BufferedReader in = resource.get().openAsReader()) {
            int[] alpha = SvgRaster.alpha(in.lines().collect(Collectors.joining("\n")), size);
            NativeImage image = new NativeImage(size, size, false);
            for (int i = 0; i < alpha.length; i++) image.setPixel(i % size, i / size, alpha[i] << 24 | 0xFFFFFF);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "svg/" + key);
            mc.getTextureManager().register(id, new DynamicTexture(() -> "cinema_svg_" + key, image));
            return id;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read svg {}", name, ex);
            return null;
        }
    }
}
