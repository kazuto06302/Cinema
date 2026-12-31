package net.kztmc.mc.cinema.ui.widget;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/** A square button of the dock. Has no background of its own, only a hover effect. */
public class DockButton extends AbstractWidget {
    private final String tooltip;
    // Body parts, as a human shape
    public static final Icon PARTS = (g, x, y, s, c) -> {
        int u = Math.max(1, s / 10);
        int cx = x + s / 2;
        int top = y + (s - u * 8) / 2;
        Theme.fill(g, cx - u, top, cx + u, top + u * 2, c);
        Theme.fill(g, cx - u * 3, top + u * 2 + 1, cx + u * 3, top + u * 3 + 1, c);
        Theme.fill(g, cx - u, top + u * 2 + 1, cx + u, top + u * 5 + 1, c);
        Theme.fill(g, cx - u, top + u * 5 + 1, cx, top + u * 7 + 1, c);
        Theme.fill(g, cx + 1, top + u * 5 + 1, cx + u, top + u * 7 + 1, c);
    };

    /** x, y: top left, size: length of a side */
    @FunctionalInterface
    public interface Icon {
        void paint(GuiGraphicsExtractor g, int x, int y, int size, int color);
    }

    public static final Icon MENU = (g, x, y, s, c) -> {
        int w = s / 2;
        int h = Math.max(2, s / 12);
        int gap = Math.max(2, s / 6);
        int bx = x + (s - w) / 2;
        int by = y + (s - (h * 3 + gap * 2)) / 2;
        for (int i = 0; i < 3; i++) Theme.fill(g, bx, by + i * (h + gap), bx + w, by + i * (h + gap) + h, c);
    };

    public static final Icon MINIMIZE = (g, x, y, s, c) -> {
        int w = s / 2;
        int h = Math.max(2, s / 10);
        Theme.fill(g, x + (s - w) / 2, y + (s - h) / 2, x + (s + w) / 2, y + (s + h) / 2, c);
    };

    public static final Icon SETTINGS = (g, x, y, s, c) -> {
        float cx = x + s / 2f;
        float cy = y + s / 2f;
        float rTip = s * 0.30f;
        float rBody = s * 0.22f;
        float rHole = s * 0.10f;
        int x0 = (int) Math.floor(cx - rTip) - 1;
        int x1 = (int) Math.ceil(cx + rTip) + 1;
        int y0 = (int) Math.floor(cy - rTip) - 1;
        int y1 = (int) Math.ceil(cy + rTip) + 1;

        for (int py = y0; py <= y1; py++) {
            int runStart = Integer.MIN_VALUE;
            for (int px = x0; px <= x1 + 1; px++) {
                boolean on = px <= x1 && gear(px + 0.5f - cx, py + 0.5f - cy, rTip, rBody, rHole);
                if (on && runStart == Integer.MIN_VALUE) {
                    runStart = px;
                } else if (!on && runStart != Integer.MIN_VALUE) {
                    Theme.fill(g, runStart, py, px, py + 1, c);   // Draw a run of pixels at once
                    runStart = Integer.MIN_VALUE;
                }
            }
        }
    };

    private static boolean gear(float dx, float dy, float rTip, float rBody, float rHole) {
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d < rHole || d > rTip) return false;
        float angle = (float) Math.atan2(dy, dx);
        float sector = (float) (Math.PI * 2.0 / 8.0);
        // Angle within one tooth, from -0.5 to 0.5
        float t = angle / sector;
        t -= Math.floor(t + 0.5f);
        float a = Math.abs(t);
        // Teeth are trapezoids
        float toothWidth = 0.29f;
        if (a < toothWidth) return d <= rTip;
        return d <= rBody;
    }

    /** Video camera */
    public static final Icon CAMERA = (g, x, y, s, c) -> {
        int u = Math.max(1, s / 10);
        int cx = x + s / 2;
        int cy = y + s / 2;
        Theme.fill(g, cx - u * 3, cy - u * 2, cx + u, cy + u * 2, c);
        Theme.fill(g, cx + u, cy - u / 2 - 1, cx + u * 2, cy + u / 2 + 1, c);
        Theme.fill(g, cx + u * 2, cy - u * 3 / 2, cx + u * 3, cy + u * 3 / 2, c);
    };

    private final Icon icon;
    private final Runnable onPress;
    private float hover;

    public DockButton(int x, int y, int size, Icon icon, String tooltip, Runnable onPress) {
        super(x, y, size, size, Component.literal(tooltip));
        String name = NAMES.get(icon);
        this.icon = name == null ? icon : textured(name, icon);
        this.onPress = onPress;
        this.tooltip = tooltip;
    }

    /** Gallery: a frame with a mountain and the sun */
    public static final Icon GALLERY = (g, x, y, s, c) -> {
        int u = Math.max(1, s / 10);
        int left = x + (s - u * 6) / 2;
        int top = y + (s - u * 5) / 2;
        Theme.outline(g, left, top, u * 6, u * 5, c);
        Theme.fill(g, left + u * 4, top + u, left + u * 5, top + u * 2, c);
        for (int i = 0; i < u * 2; i++) {
            Theme.fill(g, left + u * 2 - i / 2 - 1, top + u * 2 + i, left + u * 2 + i / 2 + 1, top + u * 2 + i + 1, c);
        }
        Theme.fill(g, left + 1, top + u * 4, left + u * 6 - 1, top + u * 5 - 1, c);
    };

    /** These two only exist as images (render.png, output.png) */
    public static final Icon RENDER = (g, x, y, s, c) -> {};
    public static final Icon OUTPUT = (g, x, y, s, c) -> {};

    // Icons that assets/cinema/textures/gui/dock/<name>.png (16x16) replaces
    private static final Map<Icon, String> NAMES = new IdentityHashMap<>();

    static {
        NAMES.put(MENU, "menu");
        NAMES.put(MINIMIZE, "minimize");
        NAMES.put(PARTS, "parts");
        NAMES.put(CAMERA, "camera");
        NAMES.put(SETTINGS, "settings");
        NAMES.put(RENDER, "render");
        NAMES.put(OUTPUT, "output");
    }

    /** Draws the 16x16 image tinted with the button color, or fallback without one */
    private static Icon textured(String name, Icon fallback) {
        Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/dock/" + name + ".png");
        long[] checkedAt = {0};
        boolean[] present = {false};
        int[] shift = {0, 0};   // Shift in image pixels to center the visible part
        return (g, x, y, s, c) -> {
            long now = System.currentTimeMillis();
            if (now - checkedAt[0] > 1000) {   // Notices resource pack changes quickly
                checkedAt[0] = now;
                var resource = Minecraft.getInstance().getResourceManager().getResource(id);
                present[0] = resource.isPresent();
                shift[0] = 0;
                shift[1] = 0;
                if (present[0]) centering(resource.get(), shift);
            }
            if (!present[0]) {
                Minecraft mc = Minecraft.getInstance();
                Theme.textCentered(g, mc.font, "?", x + s / 2, y + (s - Theme.textH()) / 2, c);
                return;
            }
            // Whole multiples of 16 stay sharp. Only shrink it for small buttons
            int size = s < 16 ? s : 16 * Math.max(1, (int) (s * 0.7f) / 16);
            int ox = Math.round(shift[0] * size / 16f);
            int oy = Math.round(shift[1] * size / 16f);
            g.blit(RenderPipelines.GUI_TEXTURED, id, x + (s - size) / 2 + ox, y + (s - size) / 2 + oy, 0f, 0f,
                    size, size, 16, 16, 16, 16, Theme.faded(c));
        };
    }

    // Finds the visible part of the image and how far to shift it to the center (8, 8)
    static void centering(Resource resource, int[] shift) {
        try (InputStream in = resource.open()) {
            BufferedImage image = ImageIO.read(in);
            if (image == null) return;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
            for (int py = 0; py < image.getHeight(); py++) {
                for (int px = 0; px < image.getWidth(); px++) {
                    if ((image.getRGB(px, py) >>> 24) == 0) continue;
                    minX = Math.min(minX, px);
                    minY = Math.min(minY, py);
                    maxX = Math.max(maxX, px);
                    maxY = Math.max(maxY, py);
                }
            }
            if (maxX < 0) return;
            // An odd width cannot be centered exactly, so round it
            shift[0] = (image.getWidth() - (minX + maxX + 1)) / 2;
            shift[1] = (image.getHeight() - (minY + maxY + 1)) / 2;
        } catch (IOException | RuntimeException ignored) {
            // Unreadable: do not shift it
        }
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean hov = active && isMouseOver(mx, my);
        if (hov) Tooltips.request(this, tooltip);
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        if (hover > 0.02f) {
            Theme.roundRect(g, getX() + 1, getY() + 1, getWidth() - 2, getHeight() - 2,
                    Theme.lerp(Theme.GHOST_HOVER, Theme.SURFACE_HOVER, hover));
        }
        int color = active ? Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover) : (Theme.TEXT_DIM & 0x00FFFFFF) | 0x59000000;
        icon.paint(g, getX(), getY(), getWidth(), color);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        onPress.run();
        UiSounds.click();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}