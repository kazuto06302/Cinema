package net.kztmc.mc.cinema.ui.panel.world;

import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.npc.SelectionOutline;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

public final class RenderToggleFilter {
    private RenderToggleFilter() {}

    public static boolean shouldRender(EntityRenderState state) {
        if (state.getData(NpcFill.HIDDEN_KEY) != null) return false;   // The hidden base of a Fill
        if (SelectionOutline.isCollected(state)) return true;
        if (NpcManager.isNpcState(state)) return true;
        if (state instanceof AvatarRenderState) return RenderToggles.isOn(RenderToggles.Item.PLAYERS);
        return RenderToggles.isOn(RenderToggles.Item.ENTITIES);
    }
}