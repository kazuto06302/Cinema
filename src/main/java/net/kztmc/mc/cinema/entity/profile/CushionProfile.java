package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

/** The color is the dye number, 0 to 15 */
public final class CushionProfile extends EntityProfile {
    public CushionProfile() {
        super("minecraft:cushion");
        dyeOption("color", "cinema.entity.cushion.color.label", 0);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        EntityReflect.invokeFirst(e, List.of("setColor", "setDyeColor"), DyeColor.byId(options.getOrDefault("color", 0)));
    }
}