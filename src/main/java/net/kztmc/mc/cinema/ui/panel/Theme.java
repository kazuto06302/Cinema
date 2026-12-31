package net.kztmc.mc.cinema.ui.panel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/** Colors and drawing helpers for the whole UI. Change the look here. */
public final class Theme {
    private Theme() {}

    public static final float FONT_PX = 18f;
    // ---- Colors, computed by setThemeColor ----
    public static int PANEL, PANEL_BORDER, SURFACE, SURFACE_HOVER, BORDER;
    public static int ACCENT, ACCENT_DIM;
    // TEXT_TITLE (panel titles), TEXT (values), TEXT_LABEL (names), TEXT_NOTE (hints) and TEXT_DIM (minor), from strong to weak
    public static int TEXT, TEXT_DIM, TEXT_NOTE, TEXT_LABEL, TEXT_TITLE;
    public static int GHOST_HOVER, SECTION, SECTION_LINE;
    public static int POPUP, POPUP_HOVER;
    public static int SELECTED, CARD, TOOLTIP_BG, TOOLTIP_BORDER;
    // Independent of the theme
    public static final int DANGER = 0xE6E5575F;
    public static final int DANGER_DIM = 0xE63A1D23;
    public static final int CHANGED = 0xFFFFD34D;
    public static final int DISABLED = 0xFF6A7080;
    public static final int SLOT = 0x66000000;
    public static final int SECTION_CARD = 0x14FFFFFF;

    public static final int DEFAULT_THEME = 0x5B9DFF;

    private static final float MUTE = 0.5f;   // How far colors move toward gray
    private static int base = DEFAULT_THEME;

    private static final float ICON_BOX = 9f;    // Width of the emoji box for an 8 px font
    private static final float ICON_GAP = 3f;    // Between the box and the text, same scale
    private static final float ICON_DX = 0f;     // Shifts the emoji, + = right, same scale
    private static final float ICON_DY = 0.5f;   // Shifts the emoji, + = down, same scale
    /** Opacity of everything drawn, changed only while panels open or close */
    public static float fade = 1f;

    public static final boolean TEXT_SHADOW = true;

    public static boolean probeAnyButton;

    /** Row spacing in % */
    public static final int ROW_SPACING_MIN = 25, ROW_SPACING_MAX = 200;
    public static int rowSpacing = 100;
    /** 100 % is twice the base gap */
    private static final float ROW_BASE = 2f;

    /** base: the gap before Theme.u */
    public static int rowGap(int base) {
        return Math.max(1, Math.round(u(base) * rowSpacing * ROW_BASE / 100f));
    }

    /** Added below items without a gap. Can shrink by 1 px at most, so they do not overlap */
    public static int rowExtra() {
        return Math.max(-u(1), Math.round(u(4) * (rowSpacing * ROW_BASE - 100) / 100f));
    }

    /** Rounded corners */
    public static boolean rounded = true;
    /** If off, tabs, toggles and so on switch at once */
    public static boolean animations = true;

    public static float fontScale() {
        double gui = Minecraft.getInstance().getWindow().getGuiScale();
        return Mth.clamp((float) (FONT_PX / (8.0 * gui)), 0.4f, 1.0f);
    }
    public static int u(int base) {
        return Math.max(1, Math.round(base * fontScale()));
    }

    /** How far section cards extend beyond their content on each side */
    public static int cardPad() {
        return u(3);
    }

    public record IconLabel(String icon, String text) {}
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        panel(g, x, y, w, h, PANEL_BORDER);
    }
    /** With a custom border color, for example gray for something disabled */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int border) {
        roundRect(g, x, y, w, h, PANEL);
        int c = rounded ? 2 : 0;   // Leave 2 px free at rounded corners
        fill(g, x + c, y, x + w - c, y + 1, border);
        fill(g, x + c, y + h - 1, x + w - c, y + h, border);
        fill(g, x, y + c, x + 1, y + h - c, border);
        fill(g, x + w - 1, y + c, x + w, y + h - c, border);
    }
    public static int lerp(int a, int b, float t) {
        t = Math.clamp(t, 0f, 1f);
        int out = 0;
        for (int shift = 24; shift >= 0; shift -= 8) {
            int ca = (a >>> shift) & 0xFF;
            int cb = (b >>> shift) & 0xFF;
            out |= ((int) (ca + (cb - ca) * t) & 0xFF) << shift;
        }
        return out;
    }
    public static void roundRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        color = faded(color);
        if (((color >>> 24) & 0xFF) == 0 || w <= 0 || h <= 0) return;
        int r = fontScale() < 0.7f ? 1 : 2;
        if (!rounded || w <= r * 2 || h <= r * 2) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        if (r == 2) {
            g.fill(x + 2, y, x + w - 2, y + 1, color);
            g.fill(x + 1, y + 1, x + w - 1, y + 2, color);
            g.fill(x, y + 2, x + w, y + h - 2, color);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
            g.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
        } else {
            g.fill(x + 1, y, x + w - 1, y + 1, color);
            g.fill(x, y + 1, x + w, y + h - 1, color);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
        }
    }


    public static void text(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color) {
        text(g, font, s, x, y, color, fontScale());
    }
    public static void text(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color, float scale) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.scale(scale, scale);
        g.text(font, s, 0, 0, faded(color), TEXT_SHADOW);
        pose.popMatrix();
    }

    public static void textCentered(GuiGraphicsExtractor g, Font font, String s, int cx, int y, int color) {
        text(g, font, s, cx - textWidth(font, s) / 2, y, color);
    }
    public static void textCentered(GuiGraphicsExtractor g, Font font, String s, int cx, int y, int color, float scale) {
        text(g, font, s, cx - textWidth(font, s, scale) / 2, y, color, scale);
    }

    public static void textRight(GuiGraphicsExtractor g, Font font, String s, int right, int y, int color) {
        text(g, font, s, right - textWidth(font, s), y, color);
    }

    public static int textH() {
        return Math.max(3, Math.round(8 * fontScale()));
    }
    public static int textWidth(Font font, String s) {
        return Math.round(font.width(s) * fontScale());
    }
    public static int textWidth(Font font, String s, float scale) {
        return Math.round(font.width(s) * scale);
    }
    public static String fit(Font font, String s, int maxWidth, float scale) {
        if (textWidth(font, s, scale) <= maxWidth) return s;
        int budget = (int) ((maxWidth - textWidth(font, "…", scale)) / scale);
        return font.plainSubstrByWidth(s, Math.max(0, budget)) + "…";
    }
    public static String fit(Font font, String s, int maxWidth) {
        if (textWidth(font, s) <= maxWidth) return s;
        int budget = (int) ((maxWidth - textWidth(font, "…")) / fontScale());
        return font.plainSubstrByWidth(s, Math.max(0, budget)) + "…";
    }

    public static IconLabel splitIcon(String label) {
        int space = label.indexOf(' ');
        if (space <= 0 || space >= label.length() - 1) return new IconLabel(null, label);
        String head = label.substring(0, space);
        if (head.codePointCount(0, head.length()) > 3) return new IconLabel(null, label);
        for (int i = 0; i < head.length(); ) {
            int cp = head.codePointAt(i);
            if (cp < 0x80 || Character.isLetterOrDigit(cp)) return new IconLabel(null, label);
            i += Character.charCount(cp);
        }
        return new IconLabel(head, label.substring(space + 1).stripLeading());
    }
    public static int iconSlot() {
        return Math.round((ICON_BOX + ICON_GAP) * fontScale());
    }
    public static void labelWithIcon(GuiGraphicsExtractor g, Font font, String label, int x, int y, int color, int maxWidth) {
        IconLabel l = splitIcon(label);
        if (l.icon() == null) {
            text(g, font, fit(font, label, maxWidth), x, y, color);
            return;
        }
        float fs = fontScale();
        float w = font.width(l.icon());                          // For an 8 px font
        float scale = fs * (w > ICON_BOX ? ICON_BOX / w : 1f);   // Shrink only emoji that are too wide for the box
        float ix = x + (ICON_BOX * fs - w * scale) / 2f + ICON_DX * fs;
        float iy = y + (8f * fs - 8f * scale) / 2f + ICON_DY * fs;        // Keep shrunk ones centered on the text

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(ix, iy);
        pose.scale(scale, scale);
        g.text(font, l.icon(), 0, 0, faded(color), TEXT_SHADOW);
        pose.popMatrix();

        int slot = iconSlot();
        text(g, font, fit(font, l.text(), Math.max(0, maxWidth - slot)), x + slot, y, color);
    }

    public static boolean isClick(int button) {
        return probeAnyButton || button == 0 || button == 1;
    }
    public static boolean isRightClick(int button) {
        return button == 2 || button == 3;
    }

    static { setThemeColor(DEFAULT_THEME); }

    public static int themeColor() { return base; }

    /** Computes all colors from the theme color (RGB) */
    public static void setThemeColor(int rgb) {
        base = rgb & 0xFFFFFF;
        int muted = mix(base, 0x808080, MUTE);   // A weaker tint for backgrounds and text

        // Accents: the base color, darker and lighter
        ACCENT        = tone(base, 0f, 0f, 0xFF);
        ACCENT_DIM    = tone(base, 0f, 0.35f, 0xFF);
        SELECTED      = tone(base, 0f, 0.60f, 0xFF);
        SECTION       = tone(base, 0.30f, 0f, 0xFF);
        SECTION_LINE  = tone(base, 0.30f, 0f, 0x55);

        // Backgrounds: more black is darker, and alpha sets how much shows through
        PANEL          = tone(muted, 0f, 0.88f, 0xE6);
        PANEL_BORDER   = tone(muted, 0f, 0.66f, 0xFF);
        SURFACE        = tone(muted, 0f, 0.78f, 0x00);
        SURFACE_HOVER  = tone(muted, 0f, 0.68f, 0xE6);
        GHOST_HOVER    = tone(muted, 0f, 0.68f, 0x00);   // Fades in from alpha 0
        BORDER         = tone(muted, 0f, 0.58f, 0xFF);
        POPUP          = tone(muted, 0f, 0.78f, 0xFF);
        POPUP_HOVER    = tone(muted, 0f, 0.68f, 0xFF);
        CARD           = tone(muted, 0f, 0.75f, 0xFF);
        TOOLTIP_BG     = tone(muted, 0f, 0.90f, 0xF2);
        TOOLTIP_BORDER = tone(muted, 0f, 0.45f, 0xFF);

        // Text: more white is brighter
        TEXT      = tone(muted, 0.88f, 0f, 0xFF);
        TEXT_DIM  = tone(muted, 0.55f, 0.26f, 0xFF);
        TEXT_NOTE = tone(muted, 0.12f, 0f, 0xFF);
        TEXT_LABEL = tone(muted, 0.60f, 0.18f, 0xFF);   // A little brighter than TEXT_DIM, so labels stay readable
        TEXT_TITLE = 0xFFFFFFFF;
    }

    /** Mixes a and b by t (0 to 1), RGB only */
    private static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** Mixes in shares of white and black and adds alpha (0 to 255) */
    private static int tone(int rgb, float white, float black, int alpha) {
        int c = mix(mix(rgb, 0xFFFFFF, white), 0x000000, black);
        return (alpha << 24) | c;
    }

    public static int faded(int argb) {
        if (fade >= 1f) return argb;
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, fade));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    public static void fill(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
        g.fill(x0, y0, x1, y1, faded(color));
    }

    public static void outline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.outline(x, y, w, h, faded(color));
    }

    public static void fillGradient(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int c0, int c1) {
        g.fillGradient(x0, y0, x1, y1, faded(c0), faded(c1));
    }

}