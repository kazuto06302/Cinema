package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;

import net.kztmc.mc.cinema.entity.EntityMotion;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The pose is a mix of BinaryAnimators, which are not ticked for NPCs, so their values are written directly */
public final class AxolotlProfile extends EntityProfile {
    private static final float CYCLE_TICKS = 40f;
    private static final String[] COLORS = {"LUCY", "WILD", "GOLD", "CYAN", "BLUE"};

    public AxolotlProfile() {
        super("minecraft:axolotl");
        choice("mode", "cinema.entity.axolotl.mode.label", 0, "cinema.entity.axolotl.mode.value_0", "cinema.entity.axolotl.mode.value_1", "cinema.entity.axolotl.mode.value_2");
        dropdownChoice("color", "cinema.entity.axolotl.color.label", 0, "cinema.entity.axolotl.color.value_0", "cinema.entity.axolotl.color.value_1", "cinema.entity.axolotl.color.value_2", "cinema.entity.axolotl.color.value_3", "cinema.entity.axolotl.color.value_4");
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int mode = options.getOrDefault("mode", 0);
        setFactor(e, "inWaterAnimator", mode == 0 || mode == 2 ? 1f : 0f);
        setFactor(e, "onGroundAnimator", mode == 1 ? 1f : 0f);
        setFactor(e, "playingDeadAnimator", mode == 2 ? 1f : 0f);
        setFactor(e, "movingAnimator", options.getOrDefault(EntityMotion.WALK, 0) != 0 ? 1f : 0f);

        int color = Math.max(0, Math.min(COLORS.length - 1, options.getOrDefault("color", 0)));
        EntityReflect.invokeWithEnumArg(e, "setVariant", COLORS[color]);
    }

    private static void setFactor(Entity e, String field, float factor) {
        Object animator = EntityReflect.getObject(e, field);
        if (animator == null) return;
        int length = EntityReflect.getIntQuiet(animator, "animationLength", 10);
        int ticks = Math.round(factor * length);
        EntityReflect.setInt(animator, "ticks", ticks);
        EntityReflect.setInt(animator, "ticksOld", ticks);
    }

    @Override
    public void adjustRenderState(Entity e, Object state, float time, Map<String, Integer> options) {
        float walk = options.getOrDefault(EntityMotion.WALK, 0) / 100f;
        if (walk != 0f) {
            // The legs, tail and gills follow ageInTicks, so replace it with the walk slider
            EntityReflect.setFloat(state, "ageInTicks", Math.abs(walk) * CYCLE_TICKS);
        }
    }
}