package net.kztmc.mc.cinema.ui.npc;

import java.util.*;
import net.kztmc.mc.cinema.npc.EntityIds;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

/** Outline of selected NPCs, drawn separately from the vanilla glow */
public final class SelectionOutline {
    private SelectionOutline() {}

    public static final int COLOR = 0xFF4C9AFF;
    public static final int BASE_COLOR = 0xFFFF3B3B;   // The hidden base of a Fill
    public static final int CLONE_COLOR = 0xFFFFB02E;   // The selected clone

    public static final Identifier CHAIN_ID = Identifier.fromNamespaceAndPath("cinema", "selection_outline");
    public static final Identifier TARGET_ID = Identifier.fromNamespaceAndPath("cinema", "selection_outline");
    private static final Set<EntityRenderState> SELECTED_THIS_FRAME = Collections.newSetFromMap(new IdentityHashMap<>());

    public record Collected(Entity entity, EntityRenderState state, int color) {}
    private static final List<Collected> STATES = new ArrayList<>();
    // True while render states are created for highlighting parts, so they are not collected as selected
    public static boolean extractingGlow;

    public static boolean isSelected(Entity entity) {
        if (!(Minecraft.getInstance().gui.screen() instanceof CinemaScreen)) return false;
        UUID id = NpcManager.selectedId();
        if (id == null) return false;
        Entity selected = NpcManager.entityOf(id);
        if (selected == null) return false;
        if (entity == selected) return true;
        for (Entity part : EntityIds.subEntities(selected)) {
            if (part == entity) return true;
        }
        return false;
    }

    // Called right after a render state was created
    public static void collect(Entity entity, EntityRenderState state) {
        collect(entity, state, COLOR);
    }

    public static void collect(Entity entity, EntityRenderState state, int color) {
        if (extractingGlow) return;
        if (STATES.size() < 64) STATES.add(new Collected(entity, state, color));
        SELECTED_THIS_FRAME.add(state);
    }

    /** The red outline of the hidden Fill base, only while its group is selected in the editor */
    public static void collectMarker(Entity entity, EntityRenderState state) {
        if (!(Minecraft.getInstance().gui.screen() instanceof CinemaScreen)) return;
        if (NpcFill.isSelectedClone(entity)) {
            collect(entity, state, CLONE_COLOR);
            return;
        }
        UUID group = NpcFill.groupOfHiddenBase(entity);
        if (group == null || !group.equals(NpcGroups.selectedId())) return;
        if (isSelected(entity)) return;   // The selected one keeps its blue outline
        collect(entity, state, BASE_COLOR);
    }

    // Returns the ones collected in this frame and clears the list
    public static List<Collected> take() {
        List<Collected> out = new ArrayList<>(STATES);
        STATES.clear();
        return out;
    }

    // Creates a second render state just for the outline
    public static EntityRenderState extractFresh(EntityRenderDispatcher dispatcher, Entity entity, float partialTick) {
        extractingGlow = true;
        try {
            return dispatcher.extractEntity(entity, partialTick);
        } finally {
            extractingGlow = false;
        }
    }

    public static boolean isCollected(EntityRenderState state) {
        return SELECTED_THIS_FRAME.contains(state);
    }

    /** Leave no old states behind */
    public static void endFrame() {
        SELECTED_THIS_FRAME.clear();
    }
}