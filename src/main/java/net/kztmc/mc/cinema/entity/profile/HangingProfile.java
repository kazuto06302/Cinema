package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import net.kztmc.mc.cinema.entity.EntityFlags;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.npc.NpcData;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * Base of item frames and paintings, which vanilla snaps to a wall. Here they are placed exactly at the given position.
 * They face the closest of four directions from yRot, or up and down from xRot with allowsVertical.
 * Y is the bottom edge, or the center of the board when it faces up or down.
 * Changing the content snaps the position again, so call placeFreely last.
 */
public abstract class HangingProfile extends EntityProfile {
    /** In blocks */
    private static final double THICKNESS = 1.0 / 16.0;

    protected HangingProfile(String... ids) {
        super(ids);
        noHitbox();
        noWalk();
        hideStates(EntityFlags.FIRE);
    }

    /** {width, height} in blocks */
    protected abstract double[] sizeOf(Entity e);

    /** Item frames only */
    protected boolean allowsVertical() {
        return false;
    }

    @Override
    public void applyData(Entity e, NpcData d) {
        placeFreely(e, d);
    }

    /** Call it after anything that snaps the position, such as changing the content */
    protected final void placeFreely(Entity e, NpcData d) {
        Direction facing = facingOf(d);
        EntityReflect.invokeFirst(e, List.of("setDirection"), facing);   // This snaps the position, which is fixed below

        double[] size = sizeOf(e);
        double width = size[0];
        double height = size[1];
        double cx = d.x();
        double cz = d.z();
        double cy;
        double hx;
        double hy;
        double hz;
        if (facing.getAxis() == Direction.Axis.Y) {
            // The board is level, with its thickness on the vertical axis
            cy = d.y();
            hx = width / 2.0;
            hz = height / 2.0;
            hy = THICKNESS / 2.0;
        } else {
            cy = d.y() + height / 2.0;
            hy = height / 2.0;
            boolean alongZ = facing.getAxis() == Direction.Axis.Z;   // Facing north or south: thickness along Z, width along X
            hx = (alongZ ? width : THICKNESS) / 2.0;
            hz = (alongZ ? THICKNESS : width) / 2.0;
        }

        e.setPosRaw(cx, cy, cz);
        e.setBoundingBox(new AABB(cx - hx, cy - hy, cz - hz, cx + hx, cy + hy, cz + hz));
        e.xo = e.xOld = cx;
        e.yo = e.yOld = cy;
        e.zo = e.zOld = cz;
    }

    private Direction facingOf(NpcData d) {
        if (allowsVertical()) {
            if (d.xRot() <= -45f) return Direction.UP;
            if (d.xRot() >= 45f) return Direction.DOWN;
        }
        return Direction.fromYRot(d.yRot());
    }
}