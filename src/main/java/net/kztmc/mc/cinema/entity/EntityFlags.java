package net.kztmc.mc.cinema.entity;

import java.util.List;
import java.util.Map;

import net.kztmc.mc.cinema.npc.SceneFreeze;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** State shared by all mobs. Stored in the options of the NPC: the scale in percent, the others as 0 or 1. */
public final class EntityFlags {
    private EntityFlags() {}

    public static final String SCALE = "scale";
    public static final String FIRE = "fire";
    public static final String GLOW = "glow";
    public static final String BABY = "baby";
    public static final String DAMAGE = "damage";
    public static final String GHOST = "ghost";             // Like the vanilla effect: armor and held items stay visible
    public static final String GLOW_COLOR = "glow_color";
    public static final int GLOW_COLOR_DEFAULT = 0xFFFFFF;

    /** Call it before the position is set, since the scale and baby state change the hitbox */
    public static void apply(Entity e, Map<String, Integer> options) {
        if (e instanceof LivingEntity living) {
            AttributeInstance scale = living.getAttribute(Attributes.SCALE);
            if (scale != null) {
                double value = options.getOrDefault(SCALE, 100) / 100.0;
                if (scale.getBaseValue() != value) {
                    scale.setBaseValue(value);
                    e.refreshDimensions();
                }
            }
        }

        // Shared flag 0. Never set for fire-immune mobs
        boolean fire = !e.getType().fireImmune() && options.getOrDefault(FIRE, 0) == 1;
        EntityReflect.invokeFirst(e, List.of("setSharedFlag"), 0, fire);

        // Shared flag 6
        EntityReflect.invokeFirst(e, List.of("setSharedFlag"), 6, options.getOrDefault(GLOW, 0) == 1);

        // Shared flag 5
        EntityReflect.invokeFirst(e, List.of("setSharedFlag"), 5, options.getOrDefault(GHOST, 0) == 1);

        // Mob has an empty setBaby, so look for an override
        if (EntityReflect.hasMethodBefore(e, "setBaby", Mob.class)) {
            EntityReflect.invokeFirst(e, List.of("setBaby"), options.getOrDefault(BABY, 0) == 1);
        }

        // NPCs are not ticked, so hurtTime stays
        if (e instanceof LivingEntity living) {
            boolean hurt = options.getOrDefault(DAMAGE, 0) == 1;
            living.hurtDuration = hurt ? 10 : 0;
            living.hurtTime = hurt ? 10 : 0;
        }
    }

    /** Called by a mixin right after the render state is created */
    public static void adjustState(Entity e, EntityRenderState state) {
        Map<String, Integer> options = SceneFreeze.optionsOf(e);
        if (options.getOrDefault(GLOW, 0) == 1) {
            state.outlineColor = 0xFF000000 | (options.getOrDefault(GLOW_COLOR, GLOW_COLOR_DEFAULT) & 0xFFFFFF);
        }
    }

    public static boolean isFireImmune(String entityTypeId) {
        Identifier id = Identifier.tryParse(entityTypeId);
        return id != null && BuiltInRegistries.ENTITY_TYPE.getOptional(id).map(EntityType::fireImmune).orElse(false);
    }
}