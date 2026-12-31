package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

/** Eating counts down from 40 to 0 */
public final class SheepProfile extends EntityProfile {
    private static final int EAT_TICKS = 40;

    public SheepProfile() {
        super("minecraft:sheep");
        toggle("eat", "cinema.entity.sheep.eat.label", false);
        dyeOption("color", "cinema.entity.sheep.color.label", 0);
        toggle("sheared", "cinema.entity.sheep.sheared.label", false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int n = (int) Math.floor(time);
        boolean eat = options.getOrDefault("eat", 0) == 1;
        // Rendering uses "remaining - partialTick", so 40 - n gives 40 - time
        EntityReflect.setInt(e, "eatAnimationTick", eat ? Math.max(0, EAT_TICKS - n) : 0);
        EntityReflect.invokeFirst(e, List.of("setColor"), DyeColor.byId(options.getOrDefault("color", 0)));
        EntityReflect.invokeFirst(e, List.of("setSheared"), options.getOrDefault("sheared", 0) == 1);
    }
}