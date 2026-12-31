package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/**
 * Base of mobs that look different in water, such as fish lying on their side on land.
 * NPCs are not in water, so it is a flag. Mobs that always swim do not show the option.
 */
public abstract class WaterProfile extends EntityProfile {
    protected static final String WATER = "water";
    private final int waterDefault;
    private final boolean selectable;

    /**
     * waterDefault: the initial value, or the fixed one if it is not selectable
     * selectable: for mobs that use both, such as turtles
     */
    protected WaterProfile(boolean waterDefault, boolean selectable, String... ids) {
        super(ids);
        this.waterDefault = waterDefault ? 1 : 0;
        this.selectable = selectable;
        if (selectable) {
            toggle(WATER, "cinema.entity.water.setting.label", waterDefault);
        }
    }

    @Override
    public final void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int water = selectable ? options.getOrDefault(WATER, waterDefault) : waterDefault;
        EntityReflect.setBooleanFirst(e, water == 1, "wasTouchingWater", "touchingWater", "inWater");
        applyExtra(e, time, options);
    }

    protected void applyExtra(Entity e, float time, Map<String, Integer> options) {}
}