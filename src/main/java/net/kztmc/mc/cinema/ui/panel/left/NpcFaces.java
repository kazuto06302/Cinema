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
        } else if (NpcData.BLOCK.equals(d.kind())) {
            BlockProps.paintIcon(g, BlockProps.idOf(d), x, y, size);
        } else if (NpcData.PLAYER.equals(d.kind())) {
            MobIcons.paintPlayer(g, Minecraft.getInstance().font, d.skin().orElse(""), x, y, size);
        } else {
            MobIcons.paint(g, Minecraft.getInstance().font, d.entityType(), "", x, y, size);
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