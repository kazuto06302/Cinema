package net.kztmc.mc.cinema.npc;

import java.util.List;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;

/** Pose of the whole body. EntityProfile#poses defines which ones a mob offers. Part edits go on top of it. */
public enum NpcPose {
    STANDING("cinema.ui.right.pose.standing", Pose.STANDING),
    CROUCHING("cinema.ui.right.pose.crouching", Pose.CROUCHING),
    SWIMMING("cinema.ui.right.pose.swimming", Pose.SWIMMING),
    FALL_FLYING("cinema.ui.right.pose.fall_flying", Pose.FALL_FLYING),
    SITTING("cinema.ui.right.pose.sitting", Pose.STANDING);   // Sitting is a flag of the mob, not a vanilla Pose

    public static final List<NpcPose> HUMANOID = List.of(STANDING, CROUCHING, SWIMMING);

    public static final List<NpcPose> PLAYER = List.of(STANDING, CROUCHING, SWIMMING, FALL_FLYING);

    public final String labelKey;
    public final Pose pose;

    NpcPose(String labelKey, Pose pose) {
        this.labelKey = labelKey;
        this.pose = pose;
    }

    public NpcPose next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public static NpcPose of(String name) {
        for (NpcPose p : values()) {
            if (p.name().equalsIgnoreCase(name)) return p;
        }
        return STANDING;
    }

    /** canSit: whether the mob offers sitting, so the flag of others is not touched */
    public void apply(Entity e, boolean canSit) {
        e.setShiftKeyDown(this == CROUCHING);
        e.setSwimming(this == SWIMMING);
        e.setPose(pose);

        // Gliding: shared flag 7, and the ticks that tilt the body
        EntityReflect.invokeFirst(e, List.of("setSharedFlag"), 7, this == FALL_FLYING);
        if (e instanceof LivingEntity) {
            EntityReflect.setInt(e, "fallFlyTicks", this == FALL_FLYING ? 10 : 0);

            float swim = this == SWIMMING ? 1f : 0f;
            EntityReflect.setFloat(e, "swimAmount", swim);
            EntityReflect.setFloat(e, "swimAmountO", swim);
        }

        // Wolves, cats and parrots use setInSittingPose, foxes setSitting
        if (canSit) {
            EntityReflect.invokeFirst(e, List.of("setInSittingPose", "setSitting"), this == SITTING);
        }
    }
}
