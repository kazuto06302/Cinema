package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** Opens over ticks 0 to 20 and closes over 20 to 40. Vanilla moves the peek amount by 0.05 per tick */
public final class ShulkerProfile extends EntityProfile {
    private static final float STEP = 0.05f;
    private static final int OPEN_TICKS = 20;

    /** How far the shell opens (0 to 1). At 1.0 the lid rises by one block. Vanilla idles at about 0.3 */
    private static final float MAX_PEEK = 1.0f;

    public ShulkerProfile() {
        super("minecraft:shulker");
        defaultAnim(0);   // Fully open
    }

    @Override
    public void applyAnim(Entity e, float time) {
        int n = (int) Math.floor(time);
        EntityReflect.setFloat(e, "currentPeekAmountO", peek(n));
        EntityReflect.setFloat(e, "currentPeekAmount", peek(n + 1));

        // Moving across blocks sets this counter to 6. NPCs are not ticked, so it would stay there and keep drawing the old
        // position
        EntityReflect.setInt(e, "clientSideTeleportInterpolation", 0);
    }

    /** Opens until OPEN_TICKS, closes until twice that */
    private static float peek(int tick) {
        int t = Math.max(0, Math.min(tick, OPEN_TICKS * 2));
        int steps = t <= OPEN_TICKS ? t : OPEN_TICKS * 2 - t;
        return Math.min(MAX_PEEK, steps * STEP);
    }
}