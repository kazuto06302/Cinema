package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/** The tentacles open and then close as tentacleMovement goes from 0 to 2 * pi. Uses the vanilla formula at a fixed speed */
public final class SquidProfile extends EntityProfile {
    /** Radians per tick. Vanilla picks about 0.1 to 0.2 per squid */
    private static final float TENTACLE_SPEED = 0.2f;

    private static final float TWO_PI = (float) (Math.PI * 2.0);

    public SquidProfile() {
        super("minecraft:squid", "minecraft:glow_squid");
        defaultAnim(10);   // Tentacles open
    }

    @Override
    public void applyAnim(Entity e, float time) {
        int n = (int) Math.floor(time);
        float oldMove = Math.min(TENTACLE_SPEED * n, TWO_PI);
        float move = Math.min(TENTACLE_SPEED * (n + 1), TWO_PI);

        EntityReflect.setFloat(e, "oldTentacleMovement", oldMove);
        EntityReflect.setFloat(e, "tentacleMovement", move);
        EntityReflect.setFloat(e, "oldTentacleAngle", angle(oldMove));
        EntityReflect.setFloat(e, "tentacleAngle", angle(move));
    }

    /** The vanilla formula for water: opens in the first half and stays closed in the second */
    private static float angle(float move) {
        if (move >= (float) Math.PI) return 0f;
        float f = move / (float) Math.PI;
        return Mth.sin(f * f * (float) Math.PI) * (float) Math.PI * 0.25f;
    }
}