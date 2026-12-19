package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * ゲーム画面の部品(ホットバー・ハート・防具・満腹度・呼吸・経験値)を、1枚の画像にまとめて作る。
 * 作った画像は GUI画面NPC の画像として使うので、置いたアイテム・文字の編集も、そのまま使える。
 *
 * 画像の指定(ref)は「cinema:hud/部品/設定」。設定は「_」でつなぐ:
 *   v数字=値  m数字=ハートの数  s数字=ホットバーの選択(1〜9、0でなし)
 *   poison / wither / frozen=ハートの種類  hunger=満腹度の「空腹」  hc=ハードコア  bl=点滅
 * 例: cinema:hud/health/v15_m10_poison
 */
public final class HudTextures {
    private HudTextures() {}

    public static final String PREFIX = "cinema:hud/";
    public static final List<String> PARTS = List.of("hotbar", "health", "armor", "food", "air", "xp");

    public record Hud(String part, int v, int m, String style, boolean hc, boolean bl, int sel) {
        public Hud withPart(String p) { return new Hud(p, v, m, style, hc, bl, sel); }
        public Hud withV(int n) { return new Hud(part, n, m, style, hc, bl, sel); }
        public Hud withM(int n) { return new Hud(part, v, n, style, hc, bl, sel); }
        public Hud withStyle(String s) { return new Hud(part, v, m, s, hc, bl, sel); }
        public Hud withHc(boolean b) { return new Hud(part, v, m, style, b, bl, sel); }
        public Hud withBl(boolean b) { return new Hud(part, v, m, style, hc, b, sel); }
        public Hud withSel(int n) { return new Hud(part, v, m, style, hc, bl, n); }
    }

    public static boolean is(String ref) {
        return ref != null && ref.startsWith(PREFIX);
    }

    /** 部品ごとの、最初の設定 */
    public static String preset(String part) {
        return ref(new Hud(part, switch (part) {
            case "health", "armor", "food" -> 20;
            case "air" -> 10;
            case "xp" -> 50;
            default -> 0;
        }, 10, "normal", false, false, 1));
    }

    /** 設定のうち、その部品で意味があるものだけ、範囲に収める */
    private static Hud clamp(Hud h) {
        int m = Math.clamp(h.m(), 1, 10);
        int max = switch (h.part()) {
            case "health" -> m * 2;
            case "armor", "food" -> 20;
            case "air" -> 10;
            case "xp" -> 100;
            default -> 0;
        };
        return new Hud(h.part(), Math.clamp(h.v(), 0, max), m, h.style(), h.hc(), h.bl(), Math.clamp(h.sel(), 0, 9));
    }

    public static Hud parse(String ref) {
        String rest = is(ref) ? ref.substring(PREFIX.length()) : "";
        int slash = rest.indexOf('/');
        String part = slash >= 0 ? rest.substring(0, slash) : rest;
        if (!PARTS.contains(part)) part = "hotbar";
        String tokens = slash >= 0 ? rest.substring(slash + 1) : "";
        int v = 0, m = 10, sel = 1;
        String style = "normal";
        boolean hc = false, bl = false;
        for (String t : tokens.split("_")) {
            if (t.isEmpty()) continue;
            try {
                if (t.startsWith("v")) v = Integer.parseInt(t.substring(1));
                else if (t.startsWith("m")) m = Integer.parseInt(t.substring(1));
                else if (t.startsWith("s")) sel = Integer.parseInt(t.substring(1));
                else if (t.equals("hc")) hc = true;
                else if (t.equals("bl")) bl = true;
                else if (t.equals("poison") || t.equals("wither") || t.equals("frozen") || t.equals("hunger")) style = t;
            } catch (NumberFormatException ignored) {
                // 読めない設定は、飛ばす
            }
        }
        return clamp(new Hud(part, v, m, style, hc, bl, sel));
    }

    public static String ref(Hud raw) {
        Hud h = clamp(raw);
        StringBuilder sb = new StringBuilder(PREFIX).append(h.part()).append('/');
        switch (h.part()) {
            case "hotbar" -> sb.append('s').append(h.sel());
            case "health" -> {
                sb.append('v').append(h.v()).append("_m").append(h.m());
                if (!h.style().equals("normal") && !h.style().equals("hunger")) sb.append('_').append(h.style());
                if (h.hc()) sb.append("_hc");
                if (h.bl()) sb.append("_bl");
            }
            case "food" -> {
                sb.append('v').append(h.v());
                if (h.style().equals("hunger")) sb.append("_hunger");
            }
            default -> sb.append('v').append(h.v());
        }
        return sb.toString();
    }

    // ---- 画像を作る ----

    private record Tex(Identifier id, int width, int height) {}

    private static final int MAX_CACHE = 48;
    private static final Map<String, Tex> CACHE = new LinkedHashMap<>();
    private static final Map<String, NativeImage> SPRITES = new HashMap<>();
    private static int counter;

    public static Identifier idOf(String ref) {
        Tex t = texOf(ref);
        return t == null ? null : t.id();
    }

    public static int[] sizeOf(String ref) {
        Tex t = texOf(ref);
        return t == null ? null : new int[] {t.width(), t.height()};
    }

    /** ホットバーの、アイテムを置く位置(左上): 画像の左右に1pxずつ、選択の枠のための余白がある */
    public static List<int[]> hotbarSlots(String ref) {
        List<int[]> out = new ArrayList<>();
        if (!"hotbar".equals(parse(ref).part())) return out;
        for (int i = 0; i < 9; i++) out.add(new int[] {4 + i * 20, 4});
        return out;
    }

    private static synchronized Tex texOf(String ref) {
        Tex cached = CACHE.get(ref);
        if (cached != null) return cached;
        Hud h = parse(ref);
        try {
            NativeImage image = compose(h);
            int w = image.getWidth();
            int hh = image.getHeight();
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/hud_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "cinema_hud_" + id.getPath(), image));
            Tex tex = new Tex(id, w, hh);
            CACHE.put(ref, tex);
            while (CACHE.size() > MAX_CACHE) {   // スライダーで動かすと増えるので、古いものから捨てる
                Iterator<Map.Entry<String, Tex>> it = CACHE.entrySet().iterator();
                Map.Entry<String, Tex> eldest = it.next();
                it.remove();
                Minecraft.getInstance().getTextureManager().release(eldest.getValue().id());
            }
            return tex;
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not build the HUD image {}", ref, ex);
            return null;
        }
    }

    /** ワールドを出入りしたり、リソースが変わったとき(作り直す) */
    public static synchronized void reset() {
        for (Tex t : CACHE.values()) Minecraft.getInstance().getTextureManager().release(t.id());
        CACHE.clear();
        for (NativeImage image : SPRITES.values()) image.close();
        SPRITES.clear();
    }

    private static NativeImage compose(Hud h) {
        switch (h.part()) {
            case "health" -> {
                int n = h.m();
                NativeImage img = new NativeImage(n * 8 + 1, 9, true);
                String style = switch (h.style()) {
                    case "poison" -> "poisoned_";
                    case "wither" -> "withered_";
                    case "frozen" -> "frozen_";
                    default -> "";
                };
                String blink = h.bl() ? "_blinking" : "";
                String hard = h.hc() ? "hardcore_" : "";
                for (int i = 0; i < n; i++) {
                    put(img, "heart/container" + (h.hc() ? "_hardcore" : "") + blink, i * 8, 0);
                    if (h.v() >= i * 2 + 2) put(img, "heart/" + style + hard + "full" + blink, i * 8, 0);
                    else if (h.v() == i * 2 + 1) put(img, "heart/" + style + hard + "half" + blink, i * 8, 0);
                }
                return img;
            }
            case "armor" -> {
                NativeImage img = new NativeImage(81, 9, true);
                for (int i = 0; i < 10; i++) {
                    String name = h.v() >= i * 2 + 2 ? "armor_full" : h.v() == i * 2 + 1 ? "armor_half" : "armor_empty";
                    put(img, name, i * 8, 0);
                }
                return img;
            }
            case "food" -> {
                NativeImage img = new NativeImage(81, 9, true);
                String suffix = h.style().equals("hunger") ? "_hunger" : "";
                for (int i = 0; i < 10; i++) {   // 満腹度は、右から減る(右が最初)
                    String name = h.v() >= i * 2 + 2 ? "food_full" : h.v() == i * 2 + 1 ? "food_half" : "food_empty";
                    put(img, name + suffix, (9 - i) * 8, 0);
                }
                return img;
            }
            case "air" -> {
                NativeImage img = new NativeImage(81, 9, true);
                for (int i = 0; i < 10; i++) {   // 泡も、右から
                    put(img, i < h.v() ? "air" : "air_empty", (9 - i) * 8, 0);
                }
                return img;
            }
            case "xp" -> {
                NativeImage img = new NativeImage(182, 5, true);
                put(img, "experience_bar_background", 0, 0);
                putCropped(img, "experience_bar_progress", 0, 0, Math.min(182, (int) (h.v() / 100.0 * 183.0)));
                return img;
            }
            default -> {
                NativeImage img = new NativeImage(184, 24, true);
                put(img, "hotbar", 1, 1);
                if (h.sel() >= 1) put(img, "hotbar_selection", (h.sel() - 1) * 20, 0);
                return img;
            }
        }
    }

    private static NativeImage sprite(String name) {
        NativeImage cached = SPRITES.get(name);
        if (cached != null) return cached;
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "textures/gui/sprites/hud/" + name + ".png");
        Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(id);
        if (r.isEmpty()) return null;
        try (InputStream in = r.get().open()) {
            NativeImage image = NativeImage.read(in);
            SPRITES.put(name, image);
            return image;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the HUD sprite {}", id, ex);
            return null;
        }
    }

    private static void put(NativeImage dst, String name, int x, int y) {
        NativeImage src = sprite(name);
        if (src != null) putCropped(dst, src, x, y, src.getWidth());
    }

    private static void putCropped(NativeImage dst, String name, int x, int y, int width) {
        NativeImage src = sprite(name);
        if (src != null) putCropped(dst, src, x, y, width);
    }

    /** 重ねる(半透明も混ぜる)。幅 width までだけ使う */
    private static void putCropped(NativeImage dst, NativeImage src, int x, int y, int width) {
        for (int sy = 0; sy < src.getHeight(); sy++) {
            for (int sx = 0; sx < Math.min(width, src.getWidth()); sx++) {
                int dx = x + sx;
                int dy = y + sy;
                if (dx < 0 || dy < 0 || dx >= dst.getWidth() || dy >= dst.getHeight()) continue;
                int s = src.getPixel(sx, sy);
                int sa = s >>> 24;
                if (sa == 0) continue;
                int d = dst.getPixel(dx, dy);
                int da = d >>> 24;
                if (sa == 255 || da == 0) {
                    dst.setPixelABGR(dx, dy, s);
                    continue;
                }
                int oa = sa + da * (255 - sa) / 255;
                int out = oa << 24;
                for (int shift = 0; shift <= 16; shift += 8) {
                    int sc = (s >> shift) & 255;
                    int dc = (d >> shift) & 255;
                    int c = (sc * sa + dc * da * (255 - sa) / 255) / Math.max(1, oa);
                    out |= (Math.min(255, c) & 255) << shift;
                }
                dst.setPixelABGR(dx, dy, out);
            }
        }
    }
}
