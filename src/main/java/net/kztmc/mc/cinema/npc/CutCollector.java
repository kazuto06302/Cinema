package net.kztmc.mc.cinema.npc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.ItemQuads;

/**
 * cut の撮影で、NPCだけの「色と透け具合」を塗るときの、描画の受け取り口。輪郭用の描画に、画像の透け具合を使うかを、色のアルファで伝える
 * (シェーダー cut_layer.fsh が読む)。ゲームの中で不透明に描かれる種類は、画像に半透明の画素があっても、不透明として塗る。
 */
public final class CutCollector {
    private CutCollector() {}

    /** 画像の透け具合を、そのまま使う */
    public static final int BLEND = 0xFFFFFFFF;
    /** 画像の透け具合は使わず、見える画素は、ぜんぶ不透明にする */
    public static final int CUTOUT = 0xFEFFFFFF;

    public static SubmitNodeCollector of(SubmitNodeCollector base) {
        return SubmitWrapper.wrap(base, (to, name, a) -> {
            int i = SubmitWrapper.outlineIndex(name, a);
            if (i < 0 || (Integer) a[i] == 0) return false;
            switch (name) {
                case "submitModel" -> a[i] = ((RenderType) a[3]).hasBlending() ? blend((Integer) a[6]) : CUTOUT & 0xFF000000 | (Integer) a[6] & 0xFFFFFF;
                case "submitBlockModel" -> a[i] = a[1] instanceof RenderType t && t.hasBlending() || a[2] instanceof Boolean b && b ? BLEND : CUTOUT;
                case "submitMovingBlock" -> {
                    var state = ((MovingBlockRenderState) a[1]).blockState;
                    a[i] = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state).hasMaterialFlag(1) ? BLEND : CUTOUT;   // 1 = 半透明の面がある
                }
                case "submitItem" -> {
                    if (a.length != 8) {   // Fabric API のメッシュつき: 分けられない
                        a[i] = CUTOUT;
                        return false;
                    }
                    ItemQuads quads = (ItemQuads) a[6];
                    for (boolean translucent : new boolean[] {false, true}) {
                        var part = translucent ? quads.translucent() : quads.solid();
                        if (part.isEmpty()) continue;
                        to.submitItem((com.mojang.blaze3d.vertex.PoseStack) a[0], (net.minecraft.world.item.ItemDisplayContext) a[1], (Integer) a[2],
                                (Integer) a[3], translucent ? BLEND : CUTOUT, (int[]) a[5], ItemQuads.split(part),
                                (net.minecraft.client.renderer.item.ItemStackRenderState.FoilType) a[7]);
                    }
                    return true;
                }
                default -> { }
            }
            return false;
        });
    }

    /** 画像の透け具合を使う印のまま、色とアルファを伝える(254 は CUTOUT の印なので、避ける) */
    static int blend(int argb) {
        return argb >>> 24 == 254 ? argb | 0xFF000000 : argb;
    }
}
