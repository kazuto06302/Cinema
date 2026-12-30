package net.kztmc.mc.cinema.ui.panel;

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

/** 右パネルがないときの、右側の題字: 説明・ロゴ・バージョン・Discord / Modrinth / 利用規約のボタン・作者・閉じる。連動するModが入っていれば、その名前も出す */
public final class IdleBrand {
    private IdleBrand() {}

    private static final Identifier LOGO = Identifier.fromNamespaceAndPath("cinema", "textures/gui/logo.png");
    private static final int LOGO_W = 922;
    private static final int LOGO_H = 194;
    private static final int DISCORD_COLOR = 0xFF5865F2;
    private static final int DISCORD_HOVER = 0xFF4752C4;

    private static final String CREDIT = "created by @Kazut0_";
    private static final String[] MESSAGE_KEYS = {
            "cinema.ui.brand.discord.help",
            "cinema.ui.brand.discord.bug",
            "cinema.ui.brand.discord.contact",
            "cinema.ui.brand.discord.feature",
            "cinema.ui.brand.discord.question",
    };
    /** 連動するMod(Sodium・Sodium Extra・Iris)のうち、読み込まれているもの。なければ空 */
    private static final String LOADED = loaded("sodium", "Sodium", "sodium-extra", "Sodium Extra", "iris", "Iris");

    private static String loaded(String... idsAndNames) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < idsAndNames.length; i += 2) {
            if (FabricLoader.getInstance().isModLoaded(idsAndNames[i])) names.add(idsAndNames[i + 1]);
        }
        return String.join(" / ", names);
    }

    /** 1つの文を出している時間と、次へ滑る時間(ミリ秒) */
    private static final long HOLD_MS = 2200;
    private static final long SLIDE_MS = 350;

    // マウスを重ねた具合(0..1)。色を、なめらかに切り替える
    private static float discordHover;
    private static float modrinthHover;
    private static float termsHover;
    private static float closeHover;

    /** ×で閉じたら、右上の「Cinema」を押すまで出さない(右側のぼかしも出さない)。ゲームを終えると戻る */
    private static boolean closed;
    private static long lastFrame;

    // 最後に描いた、押せる所(x, y, 幅, 高さ)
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

    /** cx は帯の中央、max は中身の幅の上限。hoverable が false なら、マウスを重ねた表示をしない */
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
        float smallScale = Math.min(base, max / Math.max(1, font.width(CREDIT)));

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
        int buttonW = Math.max(contentW, Math.round(Math.min(max, Theme.u(400))));   // ボタンは、中身より広げる
        int border = 1;
        int depth = Math.max(1, Theme.u(3));
        int buttonH = Math.max(icon, msgH) + pad + border * 2;

        int subH = Math.round(8 * subScale);
        int smallH = Math.round(8 * smallScale);
        int gap = Theme.u(10);
        int wide = Theme.u(24);
        String mods = LOADED.isEmpty() ? "" : Tr.get("cinema.ui.brand.loaded", LOADED);
        float modsScale = Math.min(base, max / Math.max(1, font.width(mods)));
        int modsH = mods.isEmpty() ? 0 : Theme.u(6) + Math.round(8 * modsScale);   // バージョンの下の行
        int total = subH + gap + logoH + gap + smallH + modsH + wide + (buttonH + depth + gap) * 2 + smallH;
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

        // Discord のボタン: アイコン > 流れる文
        int bx = cx - buttonW / 2;
        discordRect = new int[] {bx, y, buttonW, buttonH};
        boolean over = hoverable && inside(discordRect, mouseX, mouseY);
        discordHover += ((over ? 1f : 0f) - discordHover) * ease;
        // 立体感: 下に影 → 細い白い枠 → 中の色 → 上の縁を明るく、下の縁を暗く。
        // 枠を GUI の1ドットより細くするため、画面の実ピクセルで描く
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
        int x = bx + (buttonW - contentW) / 2 + pad;   // 中身は、ボタンの中央に
        svg(g, "discord", x, y + (buttonH - icon) / 2, icon, alpha(0xFFFFFFFF, amount));
        x += icon + pad;
        int textY = y + (buttonH - msgH) / 2;
        Theme.text(g, font, ">", x, textY, alpha(0xFFFFFFFF, amount), msgScale);
        x += Math.round(font.width(">") * msgScale) + pad;
        // 文は、ボタンの枠や下の影にかからないように、文字の行のまわりだけに出す
        int clipTop = Math.max(y + border, textY - pad / 2);
        int clipBottom = Math.min(y + buttonH - depth, textY + msgH + pad / 2);
        drawTicker(g, font, messages, x, clipTop, msgW, clipBottom - clipTop, textY, msgScale,
                alpha(0xFFFFFFFF, amount));
        y += buttonH + depth + gap;

        // Modrinth と利用規約: Discord のボタンと同じ幅の中に、横に並べる
        int half = (buttonW - gap) / 2;
        modrinthRect = new int[] {bx, y, half, buttonH};
        termsRect = new int[] {bx + buttonW - half, y, half, buttonH};
        modrinthHover += ((hoverable && inside(modrinthRect, mouseX, mouseY) ? 1f : 0f) - modrinthHover) * ease;
        termsHover += ((hoverable && inside(termsRect, mouseX, mouseY) ? 1f : 0f) - termsHover) * ease;
        textButton(g, font, modrinthRect, "modrinth", "Modrinth", mix(MODRINTH_COLOR, MODRINTH_HOVER, modrinthHover), base, depth, amount);
        textButton(g, font, termsRect, null, Tr.get("cinema.ui.brand.terms"), mix(TERMS_COLOR, TERMS_HOVER, termsHover), base, depth, amount);
        y += buttonH + depth + gap;

        // 閉じるボタン(画面の右上)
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

        // 作者
        Theme.textCentered(g, font, CREDIT, cx, y, alpha(Theme.TEXT_LABEL, amount), smallScale);
    }

    /** 閉じている間に右上に出す、もう一度開くボタン。閉じる×と同じ場所で、押すと開く */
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

    /** 文字のボタン(iconName があれば、その SVG を左に並べる)。立体感は、Discord のボタンと同じ(影・細い白い枠・上下の縁) */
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

    /** SVG のアイコンを描く。ぼやけないように、画面の実ピクセルに合わせる */
    private static void svg(GuiGraphicsExtractor g, String name, int x, int y, int size, int color) {
        int ps = Math.max(1, Math.round((float) Minecraft.getInstance().getWindow().getGuiScale()));
        g.pose().pushMatrix();
        g.pose().scale(1f / ps, 1f / ps);
        SvgIcon.draw(g, name, x * ps, y * ps, size * ps, color);
        g.pose().popMatrix();
    }

    /** 角の丸い四角(実ピクセル用)。1行ずつ、円に合わせて端を削る */
    private static void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        for (int i = 0; i < r; i++) {
            double d = r - i - 0.5;
            int cut = r - (int) Math.round(Math.sqrt(r * (double) r - d * d));
            g.fill(x + cut, y + i, x + w - cut, y + i + 1, color);
            g.fill(x + cut, y + h - i - 1, x + w - cut, y + h - i, color);
        }
        g.fill(x, y + r, x + w, y + h - r, color);
    }

    /** 文を、下から上へ滑らせて、順に出し続ける(ボタンの外は切り取る) */
    private static void drawTicker(GuiGraphicsExtractor g, Font font, String[] messages, int x, int y, int w, int h, int textY,
                                   float scale, int color) {
        long step = HOLD_MS + SLIDE_MS;
        long now = System.currentTimeMillis();
        int index = (int) (now / step % messages.length);
        float t = Math.max(0f, (now % step - HOLD_MS) / (float) SLIDE_MS);
        float e = t * t * (3f - 2f * t);
        float move = h;
        g.enableScissor(x, y, x + w, y + h);
        // 出ていく文は薄くしながら上へ、次の文は濃くしながら下から
        ticker(g, font, messages[index], x, textY, -move * e, scale, alpha(color, 1f - e));
        ticker(g, font, messages[(index + 1) % messages.length], x, textY, move * (1f - e), scale, alpha(color, e));
        g.disableScissor();
    }

    /** 文を1つ描く。ずれは小数のまま動かして、滑らかにする */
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

    /** 押せる所の上か */
    public static boolean contains(double mx, double my) {
        return inside(discordRect, mx, my)
                || inside(modrinthRect, mx, my) || inside(termsRect, mx, my) || inside(closeRect, mx, my);
    }

    /** 押した所のリンクを開く。押せる所でなければ false */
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

    /** ブラウザでリンクを開く */
    private static void open(String url) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return;
        UiSounds.click();
        try {
            String[] cmd = switch (Util.getPlatform()) {
                case WINDOWS -> new String[] {"rundll32", "url.dll,FileProtocolHandler", url};
                case OSX -> new String[] {"open", url};
                default -> new String[] {"xdg-open", url};
            };
            new ProcessBuilder(cmd).start();
        } catch (java.io.IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not open {}", url, ex);
        }
    }
}
