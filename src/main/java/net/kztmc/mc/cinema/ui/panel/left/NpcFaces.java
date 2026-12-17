package net.kztmc.mc.cinema.ui.panel.left;

import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.npc.MobIcons;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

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

    // 散らばった、大小の点
    private static void paintParticle(GuiGraphicsExtractor g, int x, int y, int size) {
        int[][] dots = {{3, 4, 2}, {10, 2, 1}, {7, 7, 3}, {13, 9, 2}, {4, 12, 1}, {11, 13, 2}};   // x, y, 大きさ(16 のマス目)
        for (int[] dot : dots) {
            int s = Math.max(1, dot[2] * size / 16);
            int px = x + dot[0] * size / 16;
            int py = y + dot[1] * size / 16;
            Theme.fill(g, px, py, px + s, py + s, Theme.TEXT);
        }
    }

    // 箱と、右へ広がるレンズ
    private static void paintCamera(GuiGraphicsExtractor g, int x, int y, int size) {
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