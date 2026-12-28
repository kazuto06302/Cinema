package net.kztmc.mc.cinema.npc;

import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 画面に写っているNPCを、クリックで選ぶ(視線にいちばん近いもの。壁の向こうでも選べる) */
public final class WorldPick {
    private WorldPick() {}

    private static final double RANGE = 128.0;

    /**
     * from から dir の向きにあるNPCを選ぶ。Fill の複製に当たったら、そのグループを選んで、その複製を選んだ状態にする。
     * 選択が変わったら true(何もない所・選択中のものは false)
     */
    public static boolean select(Vec3 from, Vec3 dir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 to = from.add(dir.scale(RANGE));

        UUID hit = null;
        double best = Double.MAX_VALUE;
        for (NpcData d : NpcManager.defs()) {
            if (!d.dimension().equals(dimension) || NpcManager.isHidden(d)) continue;
            Entity e = NpcManager.entityOf(d.id());
            if (e != null && NpcFill.isNotDrawn(e)) continue;
            if (NpcFill.isHiddenBlock(d.id())) continue;
            // カメラの目印は、近くでは描かない
            if (CameraNpc.isCamera(d) && from.distanceTo(new Vec3(d.x(), d.y(), d.z())) < CameraNpc.HIDE_DISTANCE) continue;
            AABB box = NpcManager.boundsOf(d.id());
            if (box == null) continue;
            Optional<Vec3> r = box.inflate(0.1).clip(from, to);
            if (r.isEmpty()) continue;
            double distance = from.distanceToSqr(r.get());
            if (distance < best) {
                best = distance;
                hit = d.id();
            }
        }

        NpcFill.CloneHit clone = NpcFill.pickClone(from, to);
        if (clone != null && clone.distance() < best) {
            if (clone.groupId().equals(NpcGroups.selectedId())) return false;
            NpcGroups.select(clone.groupId());
            NpcFill.pick(clone.groupId(), from, dir);
            return true;
        }
        if (hit == null || hit.equals(NpcManager.selectedId())) return false;
        NpcManager.select(hit);
        return true;
    }
}
