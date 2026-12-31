package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.Arrays;
import java.util.List;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.core.Draggable;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * The graph of the tone curve with tabs for the channels.
 * Click an empty spot to add a point, drag to move it, right-click to remove it.
 */
final class ToneCurveGraph extends AbstractWidget implements Draggable {
    private static final String[] NAMES = {"RGB", "R", "G", "B"};
    private static final int[] COLORS = {0xFFE6E6E6, 0xFFE05555, 0xFF55C855, 0xFF5588F0};

    /** Kept across rebuilds */
    private static int channel;

    /** The reset button, disabled while the channel is unchanged */
    ModernButton resetButton;

    static int channel() {
        return channel;
    }

    private final Runnable onChange;
    private int dragIndex = -1;
    private int hoverIndex = -1;
    private double dragX, dragY;

    ToneCurveGraph(int x, int y, int w, int h, Runnable onChange) {
        super(x, y, w, h, Component.literal("Tone curve"));
        this.onChange = onChange;
    }

    static int heightFor(int w) {
        return tabH() + pad() + (w - pad() * 2) + pad();
    }

    private static int pad() {
        return Theme.u(4);
    }

    private static int tabH() {
        return Theme.textH() + Theme.u(4);
    }

    private int plotL() {
        return getX() + pad();
    }

    private int plotT() {
        return getY() + tabH() + pad();
    }

    private int plotW() {
        return getWidth() - pad() * 2;
    }

    private int plotH() {
        return plotW();
    }

    private int sx(float x) {
        return plotL() + Math.round(x * (plotW() - 1));
    }

    private int sy(float y) {
        return plotT() + Math.round((1f - y) * (plotH() - 1));
    }

    private float fx(double mx) {
        return (float) Mth.clamp((mx - plotL()) / (double) (plotW() - 1), 0.0, 1.0);
    }

    private float fy(double my) {
        return (float) Mth.clamp(1.0 - (my - plotT()) / (double) (plotH() - 1), 0.0, 1.0);
    }

    private int hit() {
        return Math.max(5, Theme.u(4));
    }

    private int pointAt(double mx, double my) {
        List<float[]> l = ToneCurve.points(channel);
        int best = -1;
        double bestD = hit() * (double) hit();
        for (int i = 0; i < l.size(); i++) {
            double dx = sx(l.get(i)[0]) - mx, dy = sy(l.get(i)[1]) - my;
            double d = dx * dx + dy * dy;
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private boolean inPlot(double mx, double my) {
        return mx >= plotL() - hit() / 2.0 && mx < plotL() + plotW() + hit() / 2.0
                && my >= plotT() - hit() / 2.0 && my < plotT() + plotH() + hit() / 2.0;
    }

    private static int alpha(int color, int a) {
        return (a << 24) | (color & 0xFFFFFF);
    }

    /** Real pixels per GUI pixel */
    private static int scale() {
        return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
    }

    // ---- The curves are drawn into one image in real pixels with smooth edges, only when something changed ----

    private static final Identifier TEX_ID = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/tone_curve");
    private static DynamicTexture tex;
    private static int texW, texH, texKey;
    private static boolean texFailed;

    private void drawCurves(GuiGraphicsExtractor g) {
        if (texFailed) return;
        int k = scale();
        int w = plotW() * k, h = plotH() * k;
        if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return;
        try {
            boolean recreated = false;
            if (tex == null || texW != w || texH != h) {
                if (tex != null) Minecraft.getInstance().getTextureManager().release(TEX_ID);
                tex = new DynamicTexture(() -> "cinema_tone_curve", w, h, true);
                Minecraft.getInstance().getTextureManager().register(TEX_ID, tex);
                texW = w;
                texH = h;
                recreated = true;
            }
            int key = Arrays.hashCode(new int[] {channel, w, h, Arrays.hashCode(ToneCurve.flat(0)),
                    Arrays.hashCode(ToneCurve.flat(1)), Arrays.hashCode(ToneCurve.flat(2)), Arrays.hashCode(ToneCurve.flat(3))});
            if (recreated || key != texKey) {
                raster(tex.getPixels(), w, h, k);
                tex.upload();
                texKey = key;
            }
            g.blit(RenderPipelines.GUI_TEXTURED, TEX_ID, plotL(), plotT(), 0f, 0f, plotW(), plotH(), w, h, w, h,
                    Theme.faded(0xFFFFFFFF));
        } catch (RuntimeException ex) {
            texFailed = true;
            Cinema.LOGGER.warn("[Cinema] the tone curve image could not be drawn", ex);
        }
    }

    private void raster(NativeImage img, int w, int h, int k) {
        img.fillRect(0, 0, w, h, 0);
        // The diagonal, which changes nothing
        aaLine(img, 0.5f * k, h - 0.5f * k, w - 0.5f * k, 0.5f * k, Math.max(1.2f, 0.6f * k), alpha(0xFFFFFF, 0x50));
        for (int c = 0; c < ToneCurve.CHANNELS; c++) {
            if (c != channel && !ToneCurve.isDefault(c)) polyline(img, c, k, alpha(COLORS[c], 0x66), 0.8f);
        }
        polyline(img, channel, k, COLORS[channel], 1.1f);
    }

    private void polyline(NativeImage img, int c, int k, int color, float thickness) {
        List<float[]> pts = ToneCurve.points(c);
        float t = Math.max(1.5f, thickness * k);
        int pw = plotW(), ph = plotH();
        for (int i = 0; i + 1 < pts.size(); i++) {
            float[] a = pts.get(i), b = pts.get(i + 1);
            aaLine(img, (a[0] * (pw - 1) + 0.5f) * k, ((1f - a[1]) * (ph - 1) + 0.5f) * k,
                    (b[0] * (pw - 1) + 0.5f) * k, ((1f - b[1]) * (ph - 1) + 0.5f) * k, t, color);
        }
    }

    /** A line in pixel coordinates with thickness t. Edge pixels are blended by their coverage */
    private static void aaLine(NativeImage img, float x0, float y0, float x1, float y1, float t, int color) {
        float len = (float) Math.hypot(x1 - x0, y1 - y0);
        if (len < 1e-4f) return;
        boolean steep = Math.abs(y1 - y0) > Math.abs(x1 - x0);
        float p0 = steep ? y0 : x0, s0 = steep ? x0 : y0, p1 = steep ? y1 : x1, s1 = steep ? x1 : y1;
        if (p0 > p1) {
            float tp = p0; p0 = p1; p1 = tp;
            float ts = s0; s0 = s1; s1 = ts;
        }
        float span = p1 - p0;
        if (span < 1e-4f) return;
        float slope = (s1 - s0) / span;
        float th = t * len / span;   // Width of the line across the longer direction
        for (int p = (int) Math.floor(p0); p < (int) Math.ceil(p1); p++) {
            float cp = Math.min(p + 1f, p1) - Math.max(p, p0);   // How much of this column the line covers
            if (cp <= 0f) continue;
            float pc = Math.max(p0, Math.min(p1, p + 0.5f));
            float sc = s0 + slope * (pc - p0);
            float lo = sc - th / 2f, hi = sc + th / 2f;
            int top = (int) Math.floor(lo), bot = (int) Math.floor(hi);
            if (top == bot) {
                dot(img, steep, p, top, (hi - lo) * cp, color);
            } else {
                dot(img, steep, p, top, (top + 1f - lo) * cp, color);
                for (int q = top + 1; q < bot; q++) dot(img, steep, p, q, cp, color);
                dot(img, steep, p, bot, (hi - bot) * cp, color);
            }
        }
    }

    private static void dot(NativeImage img, boolean steep, int p, int s, float cov, int color) {
        if (cov < 0.02f) return;
        int x = steep ? s : p, y = steep ? p : s;
        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) return;
        float sa = Math.min(1f, cov) * ((color >>> 24) & 0xFF) / 255f;
        int d = img.getPixel(x, y);
        float da = (d >>> 24) / 255f;
        float oa = sa + da * (1f - sa);
        if (oa <= 0f) return;
        int r = mix((color >> 16) & 0xFF, (d >> 16) & 0xFF, sa, da, oa);
        int gg = mix((color >> 8) & 0xFF, (d >> 8) & 0xFF, sa, da, oa);
        int b = mix(color & 0xFF, d & 0xFF, sa, da, oa);
        img.setPixel(x, y, (Math.round(oa * 255f) << 24) | (r << 16) | (gg << 8) | b);
    }

    private static int mix(int sc, int dc, float sa, float da, float oa) {
        return Math.min(255, Math.round((sc * sa + dc * da * (1f - sa)) / oa));
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), Theme.SURFACE);
        hoverIndex = isMouseOver(mx, my) && inPlot(mx, my) ? pointAt(mx, my) : -1;

        int cellW = (getWidth() - pad() * 2) / NAMES.length;
        for (int c = 0; c < NAMES.length; c++) {
            int cx = getX() + pad() + c * cellW;
            boolean sel = c == channel;
            if (sel) Theme.fill(g, cx, getY() + Theme.u(2), cx + cellW, getY() + tabH(), Theme.SELECTED);
            Theme.textCentered(g, font, NAMES[c], cx + cellW / 2, getY() + Theme.u(2) + Theme.u(1) + 1,
                    sel ? COLORS[c] : alpha(COLORS[c], 0x99));
            if (!ToneCurve.isDefault(c)) {
                int d = Math.max(1, Theme.u(1));
                Theme.fill(g, cx + cellW - d - 2, getY() + Theme.u(2) + 2, cx + cellW - 2, getY() + Theme.u(2) + 2 + d, COLORS[c]);
            }
        }

        if (resetButton != null) resetButton.active = resetButton.visible && !ToneCurve.isDefault(channel);

        int L = plotL(), T = plotT(), W = plotW(), H = plotH();
        Theme.fill(g, L, T, L + W, T + H, 0xFF101010);
        for (int k = 1; k < 4; k++) {
            int gx = L + (W - 1) * k / 4, gy = T + (H - 1) * k / 4;
            Theme.fill(g, gx, T, gx + 1, T + H, Theme.BORDER);
            Theme.fill(g, L, gy, L + W, gy + 1, Theme.BORDER);
        }
        Theme.outline(g, L - 1, T - 1, W + 2, H + 2, Theme.PANEL_BORDER);
        drawCurves(g);

        List<float[]> l = ToneCurve.points(channel);
        int hs = Math.max(2, Theme.u(2));
        for (int i = 0; i < l.size(); i++) {
            int px = sx(l.get(i)[0]), py = sy(l.get(i)[1]);
            boolean on = i == dragIndex || (dragIndex < 0 && i == hoverIndex);
            Theme.fill(g, px - hs - 1, py - hs - 1, px + hs + 2, py + hs + 2, 0xFF000000);
            Theme.fill(g, px - hs, py - hs, px + hs + 1, py + hs + 1, on ? 0xFFFFFFFF : COLORS[channel]);
        }

        // Input and output (0 to 255) of the active point
        int shown = dragIndex >= 0 ? dragIndex : hoverIndex;
        if (shown >= 0 && shown < l.size()) {
            String t = Math.round(l.get(shown)[0] * 255) + " \u2192 " + Math.round(l.get(shown)[1] * 255);
            Theme.text(g, font, t, L + Theme.u(2), T + Theme.u(2), Theme.TEXT);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !isMouseOver(event.x(), event.y())) return false;
        double mx = event.x(), my = event.y();
        if (my < getY() + tabH()) {
            if (!Theme.isClick(event.button())) return false;
            int cellW = (getWidth() - pad() * 2) / NAMES.length;
            int c = (int) Math.floor((mx - (getX() + pad())) / cellW);
            if (c < 0 || c >= NAMES.length) return false;
            channel = c;
            UiSounds.click();
            return true;
        }
        if (!inPlot(mx, my)) return false;
        int hit = pointAt(mx, my);
        if (Theme.isRightClick(event.button())) {
            if (hit >= 0 && ToneCurve.remove(channel, hit)) {
                hoverIndex = -1;
                UiSounds.click();
                onChange.run();
            }
            return true;
        }
        if (!Theme.isClick(event.button())) return false;
        if (hit < 0) {
            hit = ToneCurve.add(channel, fx(mx), fy(my));
            if (hit < 0) {
                UiSounds.deny();
                return true;
            }
            onChange.run();
        }
        dragIndex = hit;
        dragX = mx;
        dragY = my;
        UiSounds.click();
        return true;
    }

    private void dragTo(double mx, double my) {
        if (dragIndex < 0 || dragIndex >= ToneCurve.points(channel).size()) return;
        ToneCurve.move(channel, dragIndex, fx(mx), fy(my));
        onChange.run();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragIndex < 0) return false;
        dragX = event.x();
        dragY = event.y();
        dragTo(dragX, dragY);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragIndex < 0) return false;
        dragIndex = -1;
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (dragIndex < 0) return;
        dragX += dx;
        dragY += dy;
        dragTo(dragX, dragY);
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        dragIndex = -1;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}
