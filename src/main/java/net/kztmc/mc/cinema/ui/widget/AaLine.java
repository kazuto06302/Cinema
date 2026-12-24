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
 * GUI の、縁をなめらかにした線。
 * 線の幅方向の「濃さの形」を描いた小さな画像(中は濃く、縁は 1 画素ぶんだけ、なだらかに薄く)を、回した四角に貼る。
 * 画面の実際の画素の細かさ(GUI の倍率ぶん細かく)で描くので、斜めの線の階段が目立たない。
 * 1 本につき、描画は 1 回(四角 1 枚)なので、軽い。
 */
public final class AaLine {
    private AaLine() {}

    private static final int SAMPLES = 8;   // 画像の、1 画素ぶんあたりの行数
    private static final Map<Integer, Identifier> PROFILES = new HashMap<>();
    private static boolean failed;

    /** 幅 w(実際の画素)の線の、濃さの形の画像。うまく作れなければ null */
    private static Identifier profile(int w) {
        Identifier id = PROFILES.get(w);
        if (id != null || failed) return id;
        try {
            int total = w + 2;                 // 両側に、1 画素ぶんのなだらかな縁
            int rows = total * SAMPLES;
            NativeImage img = new NativeImage(1, rows, true);
            for (int r = 0; r < rows; r++) {
                double d = (r + 0.5) / SAMPLES - total / 2.0;                   // 線の中心からの距離(実際の画素)
                double a = Math.max(0.0, Math.min(1.0, w / 2.0 - Math.abs(d) + 0.5));   // その画素の中心が、線にかかる割合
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

    /** (x0, y0)-(x1, y1)(GUI の座標)の、幅 width(GUI の 1 マス = 1)の線 */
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
            pose.scale(1f / k, 1f / k);   // ここから先は、実際の画素の単位
            int total = w + 2;
            g.blit(RenderPipelines.GUI_TEXTURED, id, 0, -total / 2, 0f, 0f, (int) Math.ceil(length * k), total,
                    1, total * SAMPLES, 1, total * SAMPLES, Theme.faded(color));
        } else {
            Theme.fill(g, 0, -width / 2, (int) Math.ceil(length), Math.max(1, width - width / 2), color);
        }
        pose.popMatrix();
    }
}
