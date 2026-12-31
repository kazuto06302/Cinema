package net.kztmc.mc.cinema.npc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.world.item.ItemDisplayContext;
import com.mojang.blaze3d.vertex.PoseStack;

/**
 * Collects one NPC for cut, with its color and alpha. The alpha of the color tells cut_layer.fsh whether to use the alpha of the
 * texture.
 * Types that are opaque in the game are painted opaque, even if the texture has translucent pixels.
 */
public final class CutCollector {
    private CutCollector() {}

    /** Use the alpha of the texture */
    public static final int BLEND = 0xFFFFFFFF;
    /** Ignore it and paint every visible pixel opaque */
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
                    a[i] = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state).hasMaterialFlag(1) ? BLEND : CUTOUT;   // 1 = has translucent faces
                }
                case "submitItem" -> {
                    if (a.length != 8) {   // With a Fabric API mesh the faces cannot be told apart
                        a[i] = CUTOUT;
                        return false;
                    }
                    ItemQuads quads = (ItemQuads) a[6];
                    for (boolean translucent : new boolean[] {false, true}) {
                        var part = translucent ? quads.translucent() : quads.solid();
                        if (part.isEmpty()) continue;
                        to.submitItem((PoseStack) a[0], (ItemDisplayContext) a[1], (Integer) a[2],
                                (Integer) a[3], translucent ? BLEND : CUTOUT, (int[]) a[5], ItemQuads.split(part),
                                (ItemStackRenderState.FoilType) a[7]);
                    }
                    return true;
                }
                default -> { }
            }
            return false;
        });
    }

    /** Keeps the BLEND marker while passing color and alpha. 254 is avoided, because it means CUTOUT */
    static int blend(int argb) {
        return argb >>> 24 == 254 ? argb | 0xFF000000 : argb;
    }
}
