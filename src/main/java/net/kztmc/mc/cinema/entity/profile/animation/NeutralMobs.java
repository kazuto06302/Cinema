package net.kztmc.mc.cinema.entity.profile.animation;

import java.util.List;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** Anger of neutral mobs. Some versions store the remaining time and others the end time, so try both */
public final class NeutralMobs {
    private NeutralMobs() {}

    /** Long enough to never run out */
    private static final long LONG_TICKS = 1_000_000L;

    private static boolean warned;

    public static void setAngry(Entity e, boolean angry) {
        long end = angry ? e.level().getGameTime() + LONG_TICKS : 0L;
        if (EntityReflect.invokeQuiet(e, List.of("setPersistentAngerEndTime"), end)) return;
        if (EntityReflect.invokeQuiet(e, List.of("setTimeToRemainAngry", "setRemainingPersistentAngerTime"),
                angry ? (int) LONG_TICKS : 0)) {
            return;
        }
        if (!warned) {
            warned = true;
            Cinema.LOGGER.warn("[Cinema] could not set the angry state on {}. Run /cinema fields {}",
                    e.getClass().getName(), e.getType().getDescriptionId());
        }
    }
}