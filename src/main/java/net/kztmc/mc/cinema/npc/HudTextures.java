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
import java.util.Set;
import java.util.TreeSet;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * Builds the HUD as one image in the vanilla layout. The result is used by GUI panels, so items and texts can be placed on it.
 * The reference is "cinema:hud/all/<settings>", with the settings joined by "_":
 * hp = health in half hearts, hm = number of hearts, ar = armor, fd = food, ai = bubbles, xp = experience in %, sl = selected
 * slot, 0 = none
 * poison / wither / frozen = kind of hearts, hunger, hc = hardcore, bl = blinking
 * noXXX hides a part, such as noarmor
 */
public final class HudTextures {
    private HudTextures() {}

    public static final String PREFIX = "cinema:hud/";
    public static final List<String> PARTS = List.of("hotbar", "health", "armor", "food", "air", "xp");

    private static final int W = 184;    // One extra pixel on both sides for the selection frame
    private static final int H = 60;     // Leaves room for a second row of hearts
    public static final int HOTBAR_Y = 38;

    public record Hud(int hp, int hm, int ar, int fd, int ai, int xp, int lv, int sel, String style, boolean hunger, boolean hc, boolean bl,
            Set<String> off) {
        public boolean on(String part) { return !off.contains(part); }

        public Hud toggle(String part) {
            Set<String> o = new TreeSet<>(off);
            if (!o.remove(part)) o.add(part);
            return new Hud(hp, hm, ar, fd, ai, xp, lv, sel, style, hunger, hc, bl, o);
        }

        public Hud withHp(int n) { return new Hud(n, hm, ar, fd, ai, xp, lv, sel, style, hunger, hc, bl, off); }
        public Hud withHm(int n) { return new Hud(hp, n, ar, fd, ai, xp, lv, sel, style, hunger, hc, bl, off); }
        public Hud withAr(int n) { return new Hud(hp, hm, n, fd, ai, xp, lv, sel, style, hunger, hc, bl, off); }
        public Hud withFd(int n) { return new Hud(hp, hm, ar, n, ai, xp, lv, sel, style, hunger, hc, bl, off); }
        public Hud withAi(int n) { return new Hud(hp, hm, ar, fd, n, xp, lv, sel, style, hunger, hc, bl, off); }
        public Hud withXp(int n) { return new Hud(hp, hm, ar, fd, ai, n, lv, sel, style, hunger, hc, bl, off); }
        public Hud withLv(int n) { return new Hud(hp, hm, ar, fd, ai, xp, n, sel, style, hunger, hc, bl, off); }
        public Hud withSel(int n) { return new Hud(hp, hm, ar, fd, ai, xp, lv, n, style, hunger, hc, bl, off); }
        public Hud withStyle(String s) { return new Hud(hp, hm, ar, fd, ai, xp, lv, sel, s, hunger, hc, bl, off); }
        public Hud withHunger(boolean b) { return new Hud(hp, hm, ar, fd, ai, xp, lv, sel, style, b, hc, bl, off); }
        public Hud withHc(boolean b) { return new Hud(hp, hm, ar, fd, ai, xp, lv, sel, style, hunger, b, bl, off); }
        public Hud withBl(boolean b) { return new Hud(hp, hm, ar, fd, ai, xp, lv, sel, style, hunger, hc, b, off); }

        /** Changes a value with the wheel. Does nothing if the part is hidden */
        public Hud step(String part, int delta) {
            if (!on(part)) return this;
            return switch (part) {
                case "health" -> withHp(hp + delta);
                case "armor" -> withAr(ar + delta);
                case "food" -> withFd(fd + delta);
                case "air" -> withAi(ai + delta);
                case "xp" -> withXp(xp + delta * 5);
                default -> withSel(sel + delta);
            };
        }
    }

    public static boolean is(String ref) {
        return ref != null && ref.startsWith(PREFIX);
    }

    public static String preset() {
        return ref(clamp(new Hud(20, 10, 20, 20, 10, 50, 0, 1, "normal", false, false, false, Set.of("armor", "air"))));
    }

    private static Hud clamp(Hud h) {
        int m = Math.clamp(h.hm(), 1, 20);   // A new row every 10, up to 2
        return new Hud(Math.clamp(h.hp(), 0, m * 2), m, Math.clamp(h.ar(), 0, 20), Math.clamp(h.fd(), 0, 20), Math.clamp(h.ai(), 0, 10),
                Math.clamp(h.xp(), 0, 100), Math.clamp(h.lv(), 0, 9999), Math.clamp(h.sel(), 0, 9), h.style(), h.hunger(), h.hc(), h.bl(), h.off());
    }

    public static Hud parse(String ref) {
        String rest = is(ref) ? ref.substring(PREFIX.length()) : "";
        int slash = rest.indexOf('/');
        String tokens = slash >= 0 ? rest.substring(slash + 1) : "";
        int hp = 20, hm = 10, ar = 20, fd = 20, ai = 10, xp = 50, lv = 0, sl = 1;
        String style = "normal";
        boolean hunger = false, hc = false, bl = false;
        Set<String> off = new TreeSet<>();
        boolean any = false;
        for (String t : tokens.split("_")) {
            if (t.isEmpty()) continue;
            any = true;
            try {
                if (t.startsWith("hp")) hp = Integer.parseInt(t.substring(2));
                else if (t.startsWith("hm")) hm = Integer.parseInt(t.substring(2));
                else if (t.startsWith("ar")) ar = Integer.parseInt(t.substring(2));
                else if (t.startsWith("fd")) fd = Integer.parseInt(t.substring(2));
                else if (t.startsWith("ai")) ai = Integer.parseInt(t.substring(2));
                else if (t.startsWith("xp")) xp = Integer.parseInt(t.substring(2));
                else if (t.startsWith("lv")) lv = Integer.parseInt(t.substring(2));
                else if (t.startsWith("sl")) sl = Integer.parseInt(t.substring(2));
                else if (t.startsWith("no") && PARTS.contains(t.substring(2))) off.add(t.substring(2));
                else if (t.equals("poison") || t.equals("wither") || t.equals("frozen")) style = t;
                else if (t.equals("hunger")) hunger = true;
                else if (t.equals("hc")) hc = true;
                else if (t.equals("bl")) bl = true;
            } catch (NumberFormatException ignored) {
                // Skip settings that cannot be read
            }
        }
        if (!any) off.addAll(Set.of("armor", "air"));
        return clamp(new Hud(hp, hm, ar, fd, ai, xp, lv, sl, style, hunger, hc, bl, off));
    }

    public static String ref(Hud raw) {
        Hud h = clamp(raw);
        StringBuilder sb = new StringBuilder(PREFIX).append("all/");
        sb.append("hp").append(h.hp()).append("_hm").append(h.hm()).append("_ar").append(h.ar()).append("_fd").append(h.fd())
                .append("_ai").append(h.ai()).append("_xp").append(h.xp()).append("_lv").append(h.lv()).append("_sl").append(h.sel());
        if (!h.style().equals("normal")) sb.append('_').append(h.style());
        if (h.hunger()) sb.append("_hunger");
        if (h.hc()) sb.append("_hc");
        if (h.bl()) sb.append("_bl");
        for (String o : h.off()) sb.append("_no").append(o);
        return sb.toString();
    }

    private static int rows(Hud h) {
        return (h.hm() + 9) / 10;
    }

    /** {x, y, width, height} of a part, as in vanilla */
    public static int[] rect(Hud h, String part) {
        return switch (part) {
            case "hotbar" -> new int[] {1, HOTBAR_Y, 182, 22};
            case "xp" -> new int[] {1, HOTBAR_Y - 7, 182, 5};
            case "health" -> new int[] {1, HOTBAR_Y - 17 - (rows(h) - 1) * 10, Math.min(h.hm(), 10) * 8 + 1, 9 + (rows(h) - 1) * 10};
            case "armor" -> new int[] {1, HOTBAR_Y - 27 - (rows(h) - 1) * 10, 81, 9};
            case "food" -> new int[] {102, HOTBAR_Y - 17, 81, 9};
            default -> new int[] {102, HOTBAR_Y - 27, 81, 9};
        };
    }

    /** Also finds hidden parts. Null if there is none */
    public static String partAt(String ref, double gx, double gy) {
        Hud h = parse(ref);
        for (String part : List.of("hotbar", "health", "armor", "food", "air", "xp")) {
            int[] r = rect(h, part);
            if (gx >= r[0] && gx < r[0] + r[2] && gy >= r[1] && gy < r[1] + r[3]) return part;
        }
        return null;
    }

    /** Top left corner of the items */
    public static List<int[]> hotbarSlots(String ref) {
        List<int[]> out = new ArrayList<>();
        if (!parse(ref).on("hotbar")) return out;
        for (int i = 0; i < 9; i++) out.add(new int[] {4 + i * 20, HOTBAR_Y + 3});
        return out;
    }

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

    private static synchronized Tex texOf(String ref) {
        Tex cached = CACHE.get(ref);
        if (cached != null) return cached;
        Hud h = parse(ref);
        try {
            NativeImage image = compose(h);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/hud_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "cinema_hud_" + id.getPath(), image));
            Tex tex = new Tex(id, W, H);
            CACHE.put(ref, tex);
            while (CACHE.size() > MAX_CACHE) {   // Moving a slider creates many of them, so drop the oldest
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

    public static synchronized void reset() {
        for (Tex t : CACHE.values()) Minecraft.getInstance().getTextureManager().release(t.id());
        CACHE.clear();
        for (NativeImage image : SPRITES.values()) image.close();
        SPRITES.clear();
    }

    private static NativeImage compose(Hud h) {
        NativeImage img = new NativeImage(W, H, true);
        if (h.on("xp")) {
            int[] r = rect(h, "xp");
            put(img, "experience_bar_background", r[0], r[1]);
            putCropped(img, "experience_bar_progress", r[0], r[1], Math.min(182, (int) (h.xp() / 100.0 * 183.0)));
        }
        if (h.on("health")) {
            int[] r = rect(h, "health");
            int baseY = HOTBAR_Y - 17;
            String style = switch (h.style()) {
                case "poison" -> "poisoned_";
                case "wither" -> "withered_";
                case "frozen" -> "frozen_";
                default -> "";
            };
            String blink = h.bl() ? "_blinking" : "";
            String hard = h.hc() ? "hardcore_" : "";
            for (int i = 0; i < h.hm(); i++) {
                int x = r[0] + (i % 10) * 8;
                int y = baseY - (i / 10) * 10;
                put(img, "heart/container" + (h.hc() ? "_hardcore" : "") + blink, x, y);
                if (h.hp() >= i * 2 + 2) put(img, "heart/" + style + hard + "full" + blink, x, y);
                else if (h.hp() == i * 2 + 1) put(img, "heart/" + style + hard + "half" + blink, x, y);
            }
        }
        if (h.on("armor")) {
            int[] r = rect(h, "armor");
            for (int i = 0; i < 10; i++) {
                String name = h.ar() >= i * 2 + 2 ? "armor_full" : h.ar() == i * 2 + 1 ? "armor_half" : "armor_empty";
                put(img, name, r[0] + i * 8, r[1]);
            }
        }
        if (h.on("food")) {
            int[] r = rect(h, "food");
            String suffix = h.hunger() ? "_hunger" : "";
            for (int i = 0; i < 10; i++) {   // Food and bubbles are counted from the right
                int fx = r[0] + (9 - i) * 8;
                put(img, "food_empty" + suffix, fx, r[1]);   // The empty outline goes below the fill, as in vanilla
                if (h.fd() >= i * 2 + 2) put(img, "food_full" + suffix, fx, r[1]);
                else if (h.fd() == i * 2 + 1) put(img, "food_half" + suffix, fx, r[1]);
            }
        }
        if (h.on("air")) {
            int[] r = rect(h, "air");
            for (int i = 0; i < 10; i++) {
                put(img, i < h.ai() ? "air" : "air_empty", r[0] + (9 - i) * 8, r[1]);
            }
        }
        if (h.on("hotbar")) {
            int[] r = rect(h, "hotbar");
            put(img, "hotbar", r[0], r[1]);
            if (h.sel() >= 1) put(img, "hotbar_selection", r[0] - 1 + (h.sel() - 1) * 20, r[1] - 1);
        }
        return img;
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

    /** Blends the source, up to the given width. getPixel and setPixel both use ARGB */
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
                    dst.setPixel(dx, dy, s);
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
                dst.setPixel(dx, dy, out);
            }
        }
    }
}
