package net.kztmc.mc.cinema.ui.widget;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.HashMap;
import java.util.Map;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Smooth lines for the GUI.
 * Draws one rotated quad with a small texture that is solid inside and fades over one pixel at the edges, in real pixels.
 */
public final class AaLine {
    private AaLine() {}

    private static final int SAMPLES = 8;   // Rows per real pixel
    private static final Map<Integer, Identifier> PROFILES = new HashMap<>();
    private static boolean failed;

    /** The texture for a line of w real pixels. Null if it could not be created */
    private static Identifier profile(int w) {
        Identifier id = PROFILES.get(w);
        if (id != null || failed) return id;
        try {
            int total = w + 2;                 // One fading pixel on both sides
            int rows = total * SAMPLES;
            NativeImage img = new NativeImage(1, rows, true);
            for (int r = 0; r < rows; r++) {
                double d = (r + 0.5) / SAMPLES - total / 2.0;                   // Distance to the center of the line in real pixels
                double a = Math.max(0.0, Math.min(1.0, w / 2.0 - Math.abs(d) + 0.5));   // How much the line covers this pixel
                img.setPixel(0, r, (Math.round((float) a * 255f) << 24) | 0xFFFFFF);
            }
            id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/aa_line_" + w);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "cinema_aa_line", img));
            PROFILES.put(w, id);
            return id;
        } catch (RuntimeException ex) {
            failed = true;
            Cinema.LOGGER.warn("[Cinema] the smooth line image could not be made; plain lines are used", ex);
            return null;
        }
    }

    /** Coordinates and width in GUI pixels */
    public static void draw(GuiGraphicsExtractor g, double x0, double y0, double x1, double y1, int color, int width) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double length = Math.hypot(dx, dy);
        if (length < 1) return;
        int k = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        int w = Math.max(1, width * k);
        Identifier id = profile(w);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x0, (float) y0);
        pose.rotate((float) Math.atan2(dy, dx));
        if (id != null) {
            pose.scale(1f / k, 1f / k);   // Real pixels from here on
            int total = w + 2;
            g.blit(RenderPipelines.GUI_TEXTURED, id, 0, -total / 2, 0f, 0f, (int) Math.ceil(length * k), total,
                    1, total * SAMPLES, 1, total * SAMPLES, Theme.faded(color));
        } else {
            Theme.fill(g, 0, -width / 2, (int) Math.ceil(length), Math.max(1, width - width / 2), color);
        }
        pose.popMatrix();
    }
}
