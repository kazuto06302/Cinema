package net.kztmc.mc.cinema.ui.panel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.CinemaLinks;
import net.kztmc.mc.cinema.ui.core.SvgIcon;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/** The brand shown on the right while no panel is open: description, logo, version, buttons and linked mods */
public final class IdleBrand {
    private IdleBrand() {}

    private static final Identifier LOGO = Identifier.fromNamespaceAndPath("cinema", "textures/gui/logo.png");
    private static final int LOGO_W = 922;
    private static final int LOGO_H = 194;
    private static final int DISCORD_COLOR = 0xFF5865F2;
    private static final int DISCORD_HOVER = 0xFF4752C4;

    private static final String[] MESSAGE_KEYS = {
            "cinema.ui.brand.discord.help",
            "cinema.ui.brand.discord.bug",
            "cinema.ui.brand.discord.contact",
            "cinema.ui.brand.discord.feature",
            "cinema.ui.brand.discord.question",
    };
    /** Linked mods that are installed, empty if none */
    private static final String LOADED = loaded("sodium", "Sodium", "sodium-extra", "Sodium Extra", "iris", "Iris");

    private static String loaded(String... idsAndNames) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < idsAndNames.length; i += 2) {
            if (FabricLoader.getInstance().isModLoaded(idsAndNames[i])) names.add(idsAndNames[i + 1]);
        }
        return String.join(" / ", names);
    }

    /** How long one message stays, and how long it slides, in ms */
    private static final long HOLD_MS = 2200;
    private static final long SLIDE_MS = 350;

    // Hover from 0 to 1, for smooth colors
    private static float discordHover;
    private static float modrinthHover;
    private static float termsHover;
    private static float closeHover;

    /** Hidden together with the blur until "Cinema" at the top right is clicked. Not saved */
    private static boolean closed;
    private static long lastFrame;

    // Clickable areas of the last draw (x, y, width, height)
    private static int[] discordRect;
    private static int[] modrinthRect;
    private static int[] termsRect;
    private static int[] closeRect;

    private static final int MODRINTH_COLOR = 0xFF1A9E55;
    private static final int MODRINTH_HOVER = 0xFF15854A;
    private static final int TERMS_COLOR = 0xFF4B5263;
    private static final int TERMS_HOVER = 0xFF3D4352;
    private static final int LOADED_COLOR = 0xFF7EE2A8;

    public static boolean closed() {
        return closed;
    }

    /** cx: center, max: the widest the content can be, hoverable: whether to show hover effects */
    public static void draw(GuiGraphicsExtractor g, Font font, int cx, float max, int screenH, float amount,
                            int mouseX, int mouseY, boolean hoverable) {
        long now = System.currentTimeMillis();
        float ease = 1f - (float) Math.exp(-Math.min(100, now - lastFrame) / 70f);
        lastFrame = now;
        float base = Theme.fontScale();
        String sub = Tr.get("cinema.ui.brand.sub");
        String[] messages = new String[MESSAGE_KEYS.length];
        for (int i = 0; i < messages.length; i++) messages[i] = Tr.get(MESSAGE_KEYS[i]);
        float subScale = Math.min(base * 1.1f, max / Math.max(1, font.width(sub)));
        float smallScale = Math.min(base, max / Math.max(1, font.width(CinemaLinks.VERSION)));

        int logoW = Math.round(Math.min(max, Theme.u(520)));
        int logoH = Math.round(logoW * (float) LOGO_H / LOGO_W);

        int longest = 1;
        for (String m : messages) longest = Math.max(longest, font.width(m));
        int pad = Theme.u(8);
        int icon = Theme.u(18);
        int fixed = pad + icon + pad + Math.round(font.width(">") * base) + pad + pad;
        float msgScale = Math.min(base, Math.max(1f, max - fixed) / longest);
        int msgW = (int) Math.ceil(longest * msgScale);
        int msgH = Math.round(8 * msgScale);
        int contentW = fixed - Math.round(font.width(">") * base) + Math.round(font.width(">") * msgScale) + msgW;
        int buttonW = Math.max(contentW, Math.round(Math.min(max, Theme.u(400))));   // Wider than the content
        int border = 1;
        int depth = Math.max(1, Theme.u(3));
        int buttonH = Math.max(icon, msgH) + pad + border * 2;

        int subH = Math.round(8 * subScale);
        int smallH = Math.round(8 * smallScale);
        int gap = Theme.u(10);
        int wide = Theme.u(24);
        String mods = LOADED.isEmpty() ? "" : Tr.get("cinema.ui.brand.loaded", LOADED);
        float modsScale = Math.min(base, max / Math.max(1, font.width(mods)));
        int modsH = mods.isEmpty() ? 0 : Theme.u(6) + Math.round(8 * modsScale);
        int total = subH + gap + logoH + gap + smallH + modsH + wide + (buttonH + depth) * 2 + gap;
        int y = (screenH - total) / 2;

        Theme.textCentered(g, font, sub, cx, y, alpha(Theme.TEXT_LABEL, amount), subScale);
        y += subH + gap;
        g.blit(RenderPipelines.GUI_TEXTURED, LOGO, cx - logoW / 2, y, 0f, 0f, logoW, logoH,
                LOGO_W, LOGO_H, LOGO_W, LOGO_H, alpha(0xFFFFFFFF, amount));
        y += logoH + gap;
        Theme.textCentered(g, font, CinemaLinks.VERSION, cx, y, alpha(Theme.TEXT_LABEL, amount), smallScale);
        y += smallH;
        if (!mods.isEmpty()) {
            Theme.textCentered(g, font, mods, cx, y + Theme.u(6), alpha(LOADED_COLOR, amount), modsScale);
        }
        y += modsH + wide;

        int bx = cx - buttonW / 2;
        discordRect = new int[] {bx, y, buttonW, buttonH};
        boolean over = hoverable && inside(discordRect, mouseX, mouseY);
        discordHover += ((over ? 1f : 0f) - discordHover) * ease;
        // 3D look: shadow, thin white frame, fill, lighter top and darker bottom.
        // Uses real pixels, so the frame can be thinner than one GUI pixel
        int ps = Math.max(1, Math.round((float) Minecraft.getInstance().getWindow().getGuiScale()));
        int line = Math.max(1, ps / 2);
        int radius = ps * 3;
        int px = bx * ps, py = y * ps, pw = buttonW * ps, ph = buttonH * ps;
        g.pose().pushMatrix();
        g.pose().scale(1f / ps, 1f / ps);
        rounded(g, px, py + depth * ps, pw, ph, radius, alpha(0x80000000, amount));
        rounded(g, px, py, pw, ph, radius, alpha(0xFFFFFFFF, amount));
        int ix = px + line, iy = py + line, iw = pw - line * 2, ih = ph - line * 2;
        rounded(g, ix, iy, iw, ih, radius - line, alpha(mix(DISCORD_COLOR, DISCORD_HOVER, discordHover), amount));
        g.fill(ix + radius, iy, ix + iw - radius, iy + ps, alpha(0x66FFFFFF, amount));
        g.fill(ix + radius, iy + ih - depth * ps, ix + iw - radius, iy + ih, alpha(0x40000000, amount));
        g.pose().popMatrix();
        int x = bx + (buttonW - contentW) / 2 + pad;
        svg(g, "discord", x, y + (buttonH - icon) / 2, icon, alpha(0xFFFFFFFF, amount));
        x += icon + pad;
        int textY = y + (buttonH - msgH) / 2;
        Theme.text(g, font, ">", x, textY, alpha(0xFFFFFFFF, amount), msgScale);
        x += Math.round(font.width(">") * msgScale) + pad;
        // Clip the text before it reaches the frame and shadow
        int clipTop = Math.max(y + border, textY - pad / 2);
        int clipBottom = Math.min(y + buttonH - depth, textY + msgH + pad / 2);
        drawTicker(g, font, messages, x, clipTop, msgW, clipBottom - clipTop, textY, msgScale,
                alpha(0xFFFFFFFF, amount));
        y += buttonH + depth + gap;

        // Modrinth and terms, side by side in the width of the Discord button
        int half = (buttonW - gap) / 2;
        modrinthRect = new int[] {bx, y, half, buttonH};
        termsRect = new int[] {bx + buttonW - half, y, half, buttonH};
        modrinthHover += ((hoverable && inside(modrinthRect, mouseX, mouseY) ? 1f : 0f) - modrinthHover) * ease;
        termsHover += ((hoverable && inside(termsRect, mouseX, mouseY) ? 1f : 0f) - termsHover) * ease;
        textButton(g, font, modrinthRect, "modrinth", "Modrinth", mix(MODRINTH_COLOR, MODRINTH_HOVER, modrinthHover), base, depth, amount);
        textButton(g, font, termsRect, null, Tr.get("cinema.ui.brand.terms"), mix(TERMS_COLOR, TERMS_HOVER, termsHover), base, depth, amount);

        int size = Theme.u(24);
        int margin = Theme.u(16);
        closeRect = new int[] {g.guiWidth() - margin - size, margin, size, size};
        closeHover += ((hoverable && inside(closeRect, mouseX, mouseY) ? 1f : 0f) - closeHover) * ease;
        g.fill(closeRect[0], closeRect[1], closeRect[0] + size, closeRect[1] + size,
                alpha(mix(0x40000000, 0x90000000, closeHover), amount));
        Theme.textCentered(g, font, "×", closeRect[0] + size / 2, closeRect[1] + (size - Math.round(8 * base)) / 2,
                alpha(mix(Theme.TEXT_LABEL, 0xFFFFFFFF, closeHover), amount), base);
        if (hoverable && inside(closeRect, mouseX, mouseY)) {
            int tw = Theme.textWidth(font, Tr.get("cinema.ui.brand.close"), smallScale);
            Theme.text(g, font, Tr.get("cinema.ui.brand.close"), closeRect[0] - tw - Theme.u(6),
                    closeRect[1] + (size - smallH) / 2, alpha(Theme.TEXT_LABEL, amount), smallScale);
        }
    }

    /** Shown at the place of the close button while closed */
    public static void drawReopen(GuiGraphicsExtractor g, Font font, float amount, int mouseX, int mouseY,
                                  boolean hoverable) {
        discordRect = modrinthRect = termsRect = null;
        float base = Theme.fontScale();
        int h = Theme.u(24);
        int margin = Theme.u(16);
        int w = Theme.textWidth(font, "Cinema", base) + Theme.u(16);
        closeRect = new int[] {g.guiWidth() - margin - w, margin, w, h};
        boolean over = hoverable && inside(closeRect, mouseX, mouseY);
        closeHover = over ? 1f : 0f;
        g.fill(closeRect[0], closeRect[1], closeRect[0] + w, closeRect[1] + h,
                alpha(over ? 0x90000000 : 0x40000000, amount));
        int textY = closeRect[1] + (h - Math.round(8 * base)) / 2;
        Theme.textCentered(g, font, "Cinema", closeRect[0] + w / 2, textY,
                alpha(over ? 0xFFFFFFFF : Theme.TEXT_LABEL, amount), base);
        if (over) {
            String tip = Tr.get("cinema.ui.brand.open");
            int tw = Theme.textWidth(font, tip, base);
            Theme.text(g, font, tip, closeRect[0] - tw - Theme.u(6), textY, alpha(Theme.TEXT_LABEL, amount), base);
        }
    }

    /** Same look as the Discord button. iconName: an SVG to the left of the text, or null */
    private static void textButton(GuiGraphicsExtractor g, Font font, int[] r, String iconName, String label, int color,
                                   float scale, int depth, float amount) {
        int ps = Math.max(1, Math.round((float) Minecraft.getInstance().getWindow().getGuiScale()));
        int line = Math.max(1, ps / 2);
        int radius = ps * 3;
        int px = r[0] * ps, py = r[1] * ps, pw = r[2] * ps, ph = r[3] * ps;
        g.pose().pushMatrix();
        g.pose().scale(1f / ps, 1f / ps);
        rounded(g, px, py + depth * ps, pw, ph, radius, alpha(0x80000000, amount));
        rounded(g, px, py, pw, ph, radius, alpha(0xFFFFFFFF, amount));
        int ix = px + line, iy = py + line, iw = pw - line * 2, ih = ph - line * 2;
        rounded(g, ix, iy, iw, ih, radius - line, alpha(color, amount));
        g.fill(ix + radius, iy, ix + iw - radius, iy + ps, alpha(0x66FFFFFF, amount));
        g.fill(ix + radius, iy + ih - depth * ps, ix + iw - radius, iy + ih, alpha(0x40000000, amount));
        g.pose().popMatrix();
        int icon = iconName == null ? 0 : Theme.u(16);
        int space = iconName == null ? 0 : Theme.u(5);
        float s = Math.min(scale, (r[2] - Theme.u(6) - icon - space) / (float) Math.max(1, font.width(label)));
        int left = r[0] + (r[2] - icon - space - Theme.textWidth(font, label, s)) / 2;
        if (iconName != null) svg(g, iconName, left, r[1] + (r[3] - icon) / 2, icon, alpha(0xFFFFFFFF, amount));
        Theme.text(g, font, label, left + icon + space, r[1] + (r[3] - Math.round(8 * s)) / 2,
                alpha(0xFFFFFFFF, amount), s);
    }

    /** Aligned to real pixels to stay sharp */
    private static void svg(GuiGraphicsExtractor g, String name, int x, int y, int size, int color) {
        int ps = Math.max(1, Math.round((float) Minecraft.getInstance().getWindow().getGuiScale()));
        g.pose().pushMatrix();
        g.pose().scale(1f / ps, 1f / ps);
        SvgIcon.draw(g, name, x * ps, y * ps, size * ps, color);
        g.pose().popMatrix();
    }

    /** Rounded rectangle in real pixels, drawn row by row */
    private static void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        for (int i = 0; i < r; i++) {
            double d = r - i - 0.5;
            int cut = r - (int) Math.round(Math.sqrt(r * (double) r - d * d));
            g.fill(x + cut, y + i, x + w - cut, y + i + 1, color);
            g.fill(x + cut, y + h - i - 1, x + w - cut, y + h - i, color);
        }
        g.fill(x, y + r, x + w, y + h - r, color);
    }

    /** Shows the messages in turn, sliding from bottom to top and clipped */
    private static void drawTicker(GuiGraphicsExtractor g, Font font, String[] messages, int x, int y, int w, int h, int textY,
                                   float scale, int color) {
        long step = HOLD_MS + SLIDE_MS;
        long now = System.currentTimeMillis();
        int index = (int) (now / step % messages.length);
        float t = Math.max(0f, (now % step - HOLD_MS) / (float) SLIDE_MS);
        float e = t * t * (3f - 2f * t);
        float move = h;
        g.enableScissor(x, y, x + w, y + h);
        // The old one fades out upward, the new one fades in from below
        ticker(g, font, messages[index], x, textY, -move * e, scale, alpha(color, 1f - e));
        ticker(g, font, messages[(index + 1) % messages.length], x, textY, move * (1f - e), scale, alpha(color, e));
        g.disableScissor();
    }

    /** dy keeps its fraction for smooth motion */
    private static void ticker(GuiGraphicsExtractor g, Font font, String s, int x, int y, float dy, float scale, int color) {
        if (color >>> 24 < 4) return;
        g.pose().pushMatrix();
        g.pose().translate(0f, dy);
        Theme.text(g, font, s, x, y, color, scale);
        g.pose().popMatrix();
    }

    private static int mix(int from, int to, float t) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 0xFF, b = to >>> shift & 0xFF;
            out |= Math.round(a + (b - a) * Math.clamp(t, 0f, 1f)) << shift;
        }
        return out;
    }

    public static boolean contains(double mx, double my) {
        return inside(discordRect, mx, my)
                || inside(modrinthRect, mx, my) || inside(termsRect, mx, my) || inside(closeRect, mx, my);
    }

    /** Opens the clicked link. Returns false if there is none */
    public static boolean click(double mx, double my) {
        if (inside(discordRect, mx, my)) open(CinemaLinks.DISCORD);
        else if (inside(modrinthRect, mx, my)) open(CinemaLinks.MODRINTH);
        else if (inside(termsRect, mx, my)) {
            UiSounds.click();
            Minecraft mc = Minecraft.getInstance();
            mc.gui.setScreen(new TermsScreen(mc.gui.screen()));
        }
        else if (inside(closeRect, mx, my)) {
            closed = !closed;
            UiSounds.click();
        }
        else return false;
        return true;
    }

    private static boolean inside(int[] r, double mx, double my) {
        return r != null && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    private static int alpha(int color, float amount) {
        return Math.round((color >>> 24) * Math.clamp(amount, 0f, 1f)) << 24 | (color & 0xFFFFFF);
    }

    static void open(String url) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return;
        UiSounds.click();
        try {
            String[] cmd = switch (Util.getPlatform()) {
                case WINDOWS -> new String[] {"rundll32", "url.dll,FileProtocolHandler", url};
                case OSX -> new String[] {"open", url};
                default -> new String[] {"xdg-open", url};
            };
            new ProcessBuilder(cmd).start();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not open {}", url, ex);
        }
    }
}
