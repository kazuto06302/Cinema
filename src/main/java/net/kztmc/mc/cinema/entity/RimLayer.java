package net.kztmc.mc.cinema.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.function.Function;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/** NPCの体に、リムライトを重ねる層(服・防具には付かない)。設定がないNPCには、何もしない */
public final class RimLayer<S extends LivingEntityRenderState, M extends EntityModel<? super S>> extends RenderLayer<S, M> {
    private final Function<S, Identifier> texture;

    public RimLayer(RenderLayerParent<S, M> parent, Function<S, Identifier> texture) {
        super(parent);
        this.texture = texture;
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, S state, float yRot, float xRot) {
        Integer tint = state.getData(NpcFill.RIM_KEY);
        if (tint == null || state.isInvisible || Boolean.TRUE.equals(state.getData(NpcFill.HIDDEN_KEY))) return;
        collector.order(1).submitModel(getParentModel(), state, poseStack, RimLight.type(texture.apply(state)),
                light, OverlayTexture.NO_OVERLAY, tint, null, state.outlineColor);
    }
}
