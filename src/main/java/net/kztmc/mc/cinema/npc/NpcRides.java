package net.kztmc.mc.cinema.npc;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/**
 * グループのモードが Ride のとき、メンバーを積み重ねる。一覧のいちばん下が土台で、その上のNPCが、順に乗る。
 * 乗る位置は、バニラの Entity#positionRider(乗られる側の、乗る位置の定義)で決める。
 * 乗り手の NpcData の座標は書き換えない(Normal に戻したら、元の座標へ戻す)。
 * 何度呼んでも同じ結果になる(冪等)。毎tickと、NPCの編集のたびに呼ぶ。
 */
public final class NpcRides {
    private NpcRides() {}

    private static boolean busy;                 // refresh の中から、refresh が呼ばれても、何もしない
    private static Method positionRider;         // Entity#positionRider(Entity)
    private static boolean lookedUp;
    private static boolean warnedLink;
    private static boolean warnedSeat;

    public static void refresh() {
        if (busy) return;
        busy = true;
        try {
            // 生きているNPC → ID
            Map<Entity, UUID> idOf = new IdentityHashMap<>();
            for (NpcData d : NpcManager.defs()) {
                Entity e = NpcManager.entityOf(d.id());
                if (e != null && !e.isRemoved()) idOf.put(e, d.id());
            }

            // Ride のグループごとの鎖(上 → 下)。上のNPCは、すぐ下のNPCに乗る
            Map<Entity, Entity> want = new IdentityHashMap<>();   // 乗る側 → 乗られる側
            List<List<Entity>> chains = new ArrayList<>();
            for (NpcGroups.Group group : NpcGroups.groups()) {
                if (group.mode() != NpcGroups.Mode.RIDE || NpcGroups.isIgnored(group.id())) continue;   // Fill・Ride のグループの中のグループは、無視(Normal の中なら、そのまま)
                List<Entity> chain = new ArrayList<>();
                for (NpcData d : NpcManager.defs()) {
                    NpcGroups.Group g = NpcGroups.groupOf(d.id());
                    if (g == null || !g.id().equals(group.id())) continue;
                    Entity e = NpcManager.entityOf(d.id());
                    if (e != null && idOf.containsKey(e)) chain.add(e);
                }
                if (chain.size() < 2) continue;
                for (int i = 0; i + 1 < chain.size(); i++) want.put(chain.get(i), chain.get(i + 1));
                chains.add(chain);
            }

            // 1. 違う相手に乗っているもの・乗らなくなったものを、先に降ろす(入れ替えで、輪にならないように)
            List<UUID> restore = new ArrayList<>();
            for (Map.Entry<Entity, UUID> en : idOf.entrySet()) {
                Entity e = en.getKey();
                Entity current = e.getVehicle();
                Entity w = want.get(e);
                if (current != null && current != w && NpcManager.isNpc(current)) {
                    e.stopRiding();
                    if (w == null) restore.add(en.getValue());   // Normal に戻った: 元の座標へ
                }
            }

            // 2. 乗せる
            for (Map.Entry<Entity, UUID> en : idOf.entrySet()) {
                Entity e = en.getKey();
                Entity w = want.get(e);
                if (w == null || e.getVehicle() == w) continue;
                if (!EntityReflect.invokeQuiet(e, List.of("startRiding"), w, true)) {
                    EntityReflect.invokeQuiet(e, List.of("startRiding"), w, true, false);
                }
                if (e.getVehicle() != w) {
                    if (!warnedLink) {
                        warnedLink = true;
                        Cinema.LOGGER.warn("[Cinema] could not make {} ride {}", e.getClass().getName(), w.getClass().getName());
                    }
                    continue;
                }
                // 乗ると、姿勢が立ちに戻るので、設定の姿勢をかけ直す
                NpcManager.get(en.getValue()).ifPresent(d ->
                        d.npcPose().apply(e, EntityProfiles.of(e).poses().contains(NpcPose.SITTING)));
            }

            // 3. 土台から順に、位置を合わせる
            for (List<Entity> chain : chains) {
                for (int i = chain.size() - 2; i >= 0; i--) {
                    Entity vehicle = chain.get(i + 1);
                    Entity rider = chain.get(i);
                    if (rider.getVehicle() != vehicle) continue;
                    seat(vehicle, rider);
                    rider.setOldPosAndRot();   // 前回位置も揃える(補間で、ずれて見えないように)
                }
            }

            // 4. 降ろしたNPCは、保存した座標・状態へ戻す(refresh の中なので、再帰しない)
            for (UUID id : restore) NpcManager.reapply(id);
        } finally {
            busy = false;
        }
    }

    private static void seat(Entity vehicle, Entity rider) {
        if (!lookedUp) {
            lookedUp = true;
            for (Method m : Entity.class.getDeclaredMethods()) {
                if (m.getName().equals("positionRider") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == Entity.class) {
                    m.setAccessible(true);
                    positionRider = m;
                }
            }
        }
        if (positionRider == null) {
            warnSeat("Entity#positionRider(Entity) was not found. Run /cinema modelsig-style dump for Entity");
            return;
        }
        try {
            positionRider.invoke(vehicle, rider);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            warnSeat("positionRider failed: " + ex);
        }
    }

    private static void warnSeat(String message) {
        if (warnedSeat) return;
        warnedSeat = true;
        Cinema.LOGGER.warn("[Cinema] {}", message);
    }

    /** このNPCは、Ride のグループの乗り手(いちばん下の土台ではない)か */
    public static boolean isRider(UUID npc) {
        NpcGroups.Group group = NpcGroups.groupOf(npc);
        if (group == null || group.mode() != NpcGroups.Mode.RIDE || NpcGroups.isIgnored(group.id()) || CameraNpc.isCamera(npc)) return false;
        UUID base = null;
        int count = 0;
        for (NpcData d : NpcManager.defs()) {
            if (CameraNpc.isCamera(d)) continue;
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(group.id())) {
                base = d.id();   // 一覧の、いちばん後ろが土台
                count++;
            }
        }
        return count >= 2 && !npc.equals(base);
    }
}