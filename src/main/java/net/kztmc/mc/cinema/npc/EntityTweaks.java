package net.kztmc.mc.cinema.npc;

import java.util.Map;

import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

/** Entry point for NpcManager and others. The settings themselves are in the profiles of the entity package. */
public final class EntityTweaks {
    private EntityTweaks() {}
    private static boolean tridentLogged;

    public static int defaultAnimTick(String entityTypeId) {
        return EntityProfiles.of(entityTypeId).defaultAnimTick();
    }

    public static int animTickMax(String entityTypeId) {
        return EntityProfiles.of(entityTypeId).animTickMax();
    }

    /** Called once after creation, for both icons and NPCs, with default options */
    public static void prepare(Entity e) {
        EntityProfile profile = EntityProfiles.of(e);
        profile.prepare(e);
        applyAnim(e, profile.defaultAnimTick(), Map.of());
    }

    public static void applyAnim(Entity e, float time) {
        applyAnim(e, time, Map.of());
    }

    /**
     * Written directly, since NPCs are not ticked.
     * Rendering uses tickCount + partialTick, so tickCount = floor(time) and the partial tick is the rest.
     * The pose goes on top of the animation.
     */
    public static void applyAnim(Entity e, float time, Map<String, Integer> options) {
        float t = Math.max(0f, time);
        int n = (int) Math.floor(t);
        e.tickCount = n;
        SceneFreeze.setPartialTick(e, t - n);
        SceneFreeze.setOptions(e, options);

        EntityProfile profile = EntityProfiles.of(e);
        profile.applyAnim(e, t, options);
        profile.applyPose(e, t);
    }

    /** Called right after the render state is created, by a mixin and by icon drawing */
    public static void adjustRenderState(Entity e, Object state, float partialTick) {
        EntityProfiles.of(e).adjustRenderState(e, state, e.tickCount + partialTick, SceneFreeze.optionsOf(e));
    }

    public static boolean hasNoHitbox(Entity e) {
        return SceneFreeze.isFrozenNpc(e) && (e instanceof NpcPlayer || EntityProfiles.of(e).hasNoHitbox());
    }

    private static void fixTridentPose(Entity entity, EntityRenderState state) {
        if (!(entity instanceof LivingEntity living) || !living.isUsingItem()) return;
        if (!living.getUseItem().is(Items.TRIDENT)) return;

        boolean mainHand = living.getUsedItemHand() == InteractionHand.MAIN_HAND;
        boolean rightArm = mainHand == (living.getMainArm() == HumanoidArm.RIGHT);
        String field = rightArm ? "rightArmPose" : "leftArmPose";

        Object current = EntityReflect.getObjectQuiet(state, field);
        if (!tridentLogged) {
            tridentLogged = true;
            Cinema.LOGGER.info("[Cinema] trident: {} = {} (state {})", field, current, state.getClass().getSimpleName());
        }
        if (!(current instanceof Enum<?> pose)) return;
        for (Object k : pose.getDeclaringClass().getEnumConstants()) {
            String name = ((Enum<?>) k).name();
            if (name.equals("THROW_TRIDENT") || name.equals("THROW_SPEAR")) {
                EntityReflect.setObject(state, field, k);
                return;
            }
        }
    }
}