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
 * Stacks the members of a group in Ride mode, with the last one in the list at the bottom.
 * Positions come from Entity#positionRider in vanilla. The saved positions do not change, so leaving the mode restores them.
 * Called on every tick and every edit. Calling it again changes nothing.
 */
public final class NpcRides {
    private NpcRides() {}

    private static boolean busy;                 // Guards against refresh calling itself
    private static Method positionRider;
    private static boolean lookedUp;
    private static boolean warnedLink;
    private static boolean warnedSeat;

    public static void refresh() {
        if (busy) return;
        busy = true;
        try {
            Map<Entity, UUID> idOf = new IdentityHashMap<>();
            for (NpcData d : NpcManager.defs()) {
                Entity e = NpcManager.entityOf(d.id());
                if (e != null && !e.isRemoved()) idOf.put(e, d.id());
            }

            // One chain per group, from top to bottom. Everyone rides the one right below
            Map<Entity, Entity> want = new IdentityHashMap<>();   // Rider to vehicle
            List<List<Entity>> chains = new ArrayList<>();
            for (NpcGroups.Group group : NpcGroups.groups()) {
                if (group.mode() != NpcGroups.Mode.RIDE || NpcGroups.isIgnored(group.id())) continue;   // Ignored inside Fill and Ride groups, but not inside normal ones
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

            // 1. Dismount first, so that swapping cannot create a loop
            List<UUID> restore = new ArrayList<>();
            for (Map.Entry<Entity, UUID> en : idOf.entrySet()) {
                Entity e = en.getKey();
                Entity current = e.getVehicle();
                Entity w = want.get(e);
                if (current != null && current != w && NpcManager.isNpc(current)) {
                    e.stopRiding();
                    if (w == null) restore.add(en.getValue());   // No longer riding: back to its own position
                }
            }

            // 2. Mount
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
                // Mounting resets the pose
                NpcManager.get(en.getValue()).ifPresent(d ->
                        d.npcPose().apply(e, EntityProfiles.of(e).poses().contains(NpcPose.SITTING)));
            }

            // 3. Set the positions from the bottom up
            for (List<Entity> chain : chains) {
                for (int i = chain.size() - 2; i >= 0; i--) {
                    Entity vehicle = chain.get(i + 1);
                    Entity rider = chain.get(i);
                    if (rider.getVehicle() != vehicle) continue;
                    seat(vehicle, rider);
                    rider.setOldPosAndRot();   // Avoid interpolating from the old position
                }
            }

            // 4. Restore the ones that dismounted. This does not call refresh again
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
            warnSeat("Entity#positionRider(Entity) was not found.");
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

    /** Everyone except the one at the bottom */
    public static boolean isRider(UUID npc) {
        NpcGroups.Group group = NpcGroups.groupOf(npc);
        if (group == null || group.mode() != NpcGroups.Mode.RIDE || NpcGroups.isIgnored(group.id()) || CameraNpc.isCamera(npc)) return false;
        UUID base = null;
        int count = 0;
        for (NpcData d : NpcManager.defs()) {
            if (CameraNpc.isCamera(d)) continue;
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(group.id())) {
                base = d.id();   // The last one in the list is at the bottom
                count++;
            }
        }
        return count >= 2 && !npc.equals(base);
    }
}