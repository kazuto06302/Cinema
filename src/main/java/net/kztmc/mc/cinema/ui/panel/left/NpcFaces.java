package net.kztmc.mc.cinema.ui.panel.left;

import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.npc.MobIcons;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** NPCリストの行に出す、アイコン(プレイヤー / モブ)。 */
public final class NpcFaces {
    private NpcFaces() {}

    public static void paint(GuiGraphicsExtractor g, NpcData d, int x, int y, int size) {
        if (NpcData.CAMERA.equals(d.kind())) {
            paintCamera(g, x, y, size);
        } else if (NpcData.PARTICLE.equals(d.kind())) {
            paintParticle(g, x, y, size);
        } else if (NpcData.IMAGE.equals(d.kind())) {
            paintImage(g, x, y, size);
        } else if (NpcData.MODEL.equals(d.kind())) {
            paintModel(g, x, y, size);
        } else if (NpcData.GUI.equals(d.kind())) {
            paintGui(g, x, y, size);
        } else if (NpcData.CRACK.equals(d.kind())) {
            paintCrack(g, x, y, size);
        } else if (NpcData.BLOCK.equals(d.kind())) {
            BlockProps.paintIcon(g, BlockProps.idOf(d), x, y, size);
        } else if (NpcData.PLAYER.equals(d.kind())) {
            MobIcons.paintPlayer(g, Minecraft.getInstance().font, d.skin().orElse(""), x, y, size);
        } else {
            MobIcons.paint(g, Minecraft.getInstance().font, d.entityType(), "", x, y, size);
        }
    }

    // ひび割れ: 石の色の四角に、折れ線(図形で描く)
    private static void paintCrack(GuiGraphicsExtractor g, int x, int y, int size) {
        g.fill(x + 2 * size / 16, y + 2 * size / 16, x + 14 * size / 16, y + 14 * size / 16, 0xFF8A8A8A);
        int[][] cells = {{7, 2}, {7, 3}, {8, 4}, {8, 5}, {7, 6}, {6, 7}, {7, 8}, {8, 9}, {9, 10}, {9, 11}, {8, 12}, {8, 13},
                {5, 7}, {4, 8}, {3, 8}, {9, 8}, {10, 7}, {11, 7}, {12, 6}};
        for (int[] c : cells) {
            g.fill(x + c[0] * size / 16, y + c[1] * size / 16, x + (c[0] + 1) * size / 16, y + (c[1] + 1) * size / 16, 0xFF2A2A2A);
        }
    }

    // GUI画面: 枠と、3x3のスロット(図形で描く)
    private static void paintGui(GuiGraphicsExtractor g, int x, int y, int size) {
        int u = Math.max(1, size / 16);
        int l = x + 2 * size / 16, r = x + 14 * size / 16, t = y + 2 * size / 16, b = y + 14 * size / 16;
        Theme.fill(g, l, t, r, t + u, Theme.TEXT);
        Theme.fill(g, l, b - u, r, b, Theme.TEXT);
        Theme.fill(g, l, t, l + u, b, Theme.TEXT);
        Theme.fill(g, r - u, t, r, b, Theme.TEXT);
        int s = Math.max(1, 2 * size / 16);
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                Theme.fill(g, l + 3 * u + i * (s + u), t + 3 * u + j * (s + u), l + 3 * u + i * (s + u) + s, t + 3 * u + j * (s + u) + s, Theme.TEXT);
            }
        }
    }

    // JSONモデル: 立方体の枠(図形で描く)
    private static void paintModel(GuiGraphicsExtractor g, int x, int y, int size) {
        int u = Math.max(1, size / 16);
        int l = x + 3 * size / 16, r = x + 12 * size / 16, t = y + 5 * size / 16, b = y + 14 * size / 16;
        int o = 2 * size / 16;   // 奥行きのずれ
        Theme.fill(g, l, t, r - o, t + u, Theme.TEXT);
        Theme.fill(g, l, b - u, r - o, b, Theme.TEXT);
        Theme.fill(g, l, t, l + u, b, Theme.TEXT);
        Theme.fill(g, r - o - u, t, r - o, b, Theme.TEXT);
        Theme.fill(g, l + o, t - o, r, t - o + u, Theme.TEXT);
        Theme.fill(g, r - u, t - o, r, b - o, Theme.TEXT);
        for (int i = 0; i <= o; i++) {
            Theme.fill(g, l + i, t - i, l + i + u, t - i + u, Theme.TEXT);
            Theme.fill(g, r - o + i, t - i, r - o + i + u, t - i + u, Theme.TEXT);
            Theme.fill(g, r - o + i, b - i, r - o + i + u, b - i + u, Theme.TEXT);
        }
    }

    // 画像: 額と、山と太陽(図形で描く)
    private static void paintImage(GuiGraphicsExtractor g, int x, int y, int size) {
        int u = Math.max(1, size / 16);
        int l = x + 2 * size / 16, r = x + 14 * size / 16, t = y + 3 * size / 16, b = y + 13 * size / 16;
        Theme.fill(g, l, t, r, t + u, Theme.TEXT);
        Theme.fill(g, l, b - u, r, b, Theme.TEXT);
        Theme.fill(g, l, t, l + u, b, Theme.TEXT);
        Theme.fill(g, r - u, t, r, b, Theme.TEXT);
        Theme.fill(g, r - 5 * size / 16, t + 2 * size / 16, r - 3 * size / 16, t + 4 * size / 16, Theme.TEXT);   // 太陽
        for (int i = 0; i < 4 * size / 16 + 1; i++) {   // 山
            Theme.fill(g, l + u + i, b - u - i - 1, l + u + 2 + i * 2, b - u - i, Theme.TEXT);
        }
    }

    // パーティクルの画像(assets/cinema/textures/gui/npc/particle.png、16x16)。文字の色を掛けて描く。無ければ、図形で描く
    private static final Identifier PARTICLE_IMAGE =
            Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/npc/particle.png");
    private static long particleCheckedAt;
    private static boolean particleImage;

    private static void paintParticle(GuiGraphicsExtractor g, int x, int y, int size) {
        long now = System.currentTimeMillis();
        if (now - particleCheckedAt > 1000) {
            particleCheckedAt = now;
            particleImage = Minecraft.getInstance().getResourceManager().getResource(PARTICLE_IMAGE).isPresent();
        }
        if (particleImage) {
            g.blit(RenderPipelines.GUI_TEXTURED, PARTICLE_IMAGE, x, y, 0f, 0f, size, size, 16, 16, 16, 16, Theme.TEXT);
        } else {
            paintParticleShape(g, x, y, size);
        }
    }

    // 画像が無いときの、散らばった、大小の点
    private static void paintParticleShape(GuiGraphicsExtractor g, int x, int y, int size) {
        int[][] dots = {{3, 4, 2}, {10, 2, 1}, {7, 7, 3}, {13, 9, 2}, {4, 12, 1}, {11, 13, 2}};   // x, y, 大きさ(16 のマス目)
        for (int[] dot : dots) {
            int s = Math.max(1, dot[2] * size / 16);
            int px = x + dot[0] * size / 16;
            int py = y + dot[1] * size / 16;
            Theme.fill(g, px, py, px + s, py + s, Theme.TEXT);
        }
    }

    // カメラの画像(assets/cinema/textures/gui/npc/camera.png、16x16)。文字の色を掛けて描く。無ければ、図形で描く
    private static final Identifier CAMERA_IMAGE =
            Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/npc/camera.png");
    private static long cameraCheckedAt;
    private static boolean cameraImage;

    private static void paintCamera(GuiGraphicsExtractor g, int x, int y, int size) {
        long now = System.currentTimeMillis();
        if (now - cameraCheckedAt > 1000) {   // リソースパックの入れ替えにも、すぐ追従する
            cameraCheckedAt = now;
            cameraImage = Minecraft.getInstance().getResourceManager().getResource(CAMERA_IMAGE).isPresent();
        }
        if (cameraImage) {
            g.blit(RenderPipelines.GUI_TEXTURED, CAMERA_IMAGE, x, y, 0f, 0f, size, size, 16, 16, 16, 16, Theme.TEXT);
        } else {
            paintCameraShape(g, x, y, size);
        }
    }

    // 画像が無いときの、箱と、右へ広がるレンズ
    private static void paintCameraShape(GuiGraphicsExtractor g, int x, int y, int size) {
        int bodyW = size * 5 / 8;
        Theme.fill(g, x + size / 16, y + size / 4, x + size / 16 + bodyW, y + size * 3 / 4, Theme.TEXT);
        int lensX = x + size / 16 + bodyW;
        int lensW = Math.max(2, size - size / 16 - bodyW - size / 16);
        for (int i = 0; i < lensW; i++) {
            int half = size / 10 + i * (size / 5) / lensW;
            Theme.fill(g, lensX + i, y + size / 2 - half, lensX + i + 1, y + size / 2 + half, Theme.TEXT);
        }
    }
}