package net.kztmc.mc.cinema.npc;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Arranges the members of a group in Fill mode, starting at the last NPC, the base.
 * Base: not drawn itself (red outline in the editor). A clone takes its slot.
 * Other members: moved to a slot, without changing the saved position.
 * Remaining slots: clones of random members, which are not saved.
 * Calling it again changes nothing.
 */
public final class NpcFill {
    private NpcFill() {}

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    /** Marks a render state that must not be drawn */
    public static final RenderStateDataKey<Boolean> HIDDEN_KEY = RenderStateDataKey.create(() -> "cinema:fill_hidden");

    /** Opacity of an NPC (0 to 1), not set if it is opaque */
    public static final RenderStateDataKey<Float> OPACITY_KEY = RenderStateDataKey.create(() -> "cinema:opacity");

    /** memberId: the real NPC in this slot, or null for a clone */
    private record Slot(int index, long cell, double x, double z, UUID templateId, UUID cloneId, UUID memberId,
                        boolean removed) {}

    /**
     * cell is a number that stays the same when the count changes (line: i, square: row << 32
     * i, circle: ring << 32
     * i with -1 for the center)
     */
    private record Local(double x, double z, long cell) {}

    private record LayoutKey(NpcGroups.FillShape shape, double sx, double sz, int nx, int nz, double radius,
                             boolean hollow, boolean snap, int hidden, double jx, double jz, long seed,
                             List<UUID> members, List<Integer> mobs, Set<Long> removed,
                             double x, double z, float yaw) {}

    private static final class Clone {
        Slot slot;
        NpcData applied;
        Entity entity;

        Clone(Slot slot) {
            this.slot = slot;
        }
    }

    private static final class State {
        LayoutKey key;
        List<Slot> slots = List.of();
        final Map<UUID, Clone> clones = new LinkedHashMap<>();
        final Set<UUID> blockClones = new HashSet<>();   // Not entities, drawn by BlockProps
        final Map<Long, RandomSkins.Search> searches = new HashMap<>();   // Slots waiting for a random skin
        long searchAfter;   // Earliest time in ms for the next search after a failure

        void cancelSearches() {
            searches.values().forEach(RandomSkins.Search::cancel);
            searches.clear();
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Set<Entity> OWNED = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final Map<Entity, UUID> HIDDEN = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<UUID, double[]> ARRANGED = new HashMap<>();   // Other members to {x, y, z, yaw}
    private static final Set<UUID> HIDDEN_BLOCKS = new HashSet<>();   // Block NPCs that are not drawn: the base and deleted slots
    private static final Set<Entity> REMOVED = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private static final Map<UUID, UUID> SOURCE = new HashMap<>();   // Clone id to the id of its NPC, for entities and blocks

    private static UUID selectedGroup;
    private static Long selectedCell;
    private static Entity selectedEntity;
    private static UUID selectedMember;   // The selected real NPC

    /** Includes hitbox parts */
    public static boolean owns(Entity e) {
        return OWNED.contains(e);
    }

    /** The original NPC of a clone, or the id itself */
    public static UUID sourceOf(UUID id) {
        return SOURCE.getOrDefault(id, id);
    }

    /** Used to paint the clones for the rim light and cut */
    public static List<Entity> cloneEntities(UUID npc) {
        List<Entity> out = new ArrayList<>();
        for (State st : STATES.values()) {
            for (Clone c : st.clones.values()) {
                if (c.entity != null && c.slot.templateId().equals(npc)) out.add(c.entity);
            }
        }
        return out;
    }

    public static List<UUID> cloneBlocks(UUID npc) {
        List<UUID> out = new ArrayList<>();
        for (State st : STATES.values()) {
            for (UUID id : st.blockClones) {
                if (npc.equals(SOURCE.get(id))) out.add(id);
            }
        }
        return out;
    }

    public static boolean isHiddenBase(Entity e) {
        return HIDDEN.containsKey(e);
    }

    /** The group whose hidden base this is, or null. It gets the red outline */
    public static UUID groupOfHiddenBase(Entity e) {
        return HIDDEN.get(e);
    }

    /** Used by BlockProps to skip hidden blocks */
    public static boolean isHiddenBlock(UUID id) {
        return HIDDEN_BLOCKS.contains(id);
    }

    public static void markHidden(Entity e, EntityRenderState state) {
        if (HIDDEN.containsKey(e) || REMOVED.contains(e) || NpcManager.isHiddenEntity(e)) state.setData(HIDDEN_KEY, Boolean.TRUE);
        float opacity = NpcManager.opacityOfEntity(e);
        if (opacity < 1f) state.setData(OPACITY_KEY, opacity);
    }

    /** Puts the slot position on a member without changing the saved NPC. Called first in NpcManager#applyState */
    static NpcData arrange(NpcData d) {
        double[] p = ARRANGED.get(d.id());
        if (p == null || CameraNpc.isCamera(d)) return d;
        NpcData out = d.withCoords(p[0], p[1], p[2]);
        if (!Double.isNaN(p[3])) {   // Face one point. The saved rotation does not change
            float yaw = (float) p[3];
            out = out.withTransform(p[0], p[1], p[2], yaw, d.xRot(), yaw, yaw);
        }
        return out;
    }

    public static int count(UUID groupId) {
        State st = STATES.get(groupId);
        return st == null ? 0 : st.slots.size();
    }

    public static void reset() {
        STATES.values().forEach(State::cancelSearches);
        STATES.clear();
        SOURCE.clear();
        OWNED.clear();
        HIDDEN.clear();
        HIDDEN_BLOCKS.clear();
        REMOVED.clear();
        ARRANGED.clear();
        NpcTexts.clearAliases();
        selectedGroup = null;
        selectedCell = null;
        selectedEntity = null;
        selectedMember = null;
    }

    public static void refresh(ClientLevel level) {
        int stopped = NpcGroups.takeNotice();   // Tell the player about Fill groups that were stopped for being too large
        LocalPlayer me = Minecraft.getInstance().player;
        if (stopped > 0 && me != null) {
            me.sendSystemMessage(Component.literal(
                    Tr.get("cinema.ui.group.fill.notice", NpcGroups.FILL_LIMIT, stopped)));
        } else if (stopped > 0) {
            NpcGroups.requeueNotice(stopped);
        }
        String dim = level.dimension().identifier().toString();
        Set<UUID> alive = new HashSet<>();
        Map<UUID, double[]> arranged = new HashMap<>();
        HIDDEN.clear();
        HIDDEN_BLOCKS.clear();
        REMOVED.clear();

        for (NpcGroups.Group g : NpcGroups.groups()) {
            if (g.mode() != NpcGroups.Mode.FILL || NpcGroups.isIgnored(g.id()) || g.isFillSuspended()) continue;   // Ignored inside Fill and Ride groups, but not inside normal ones
            List<NpcData> members = membersOf(g.id());
            if (members.isEmpty()) continue;
            NpcData base = members.getLast();   // The last one in the list is the base
            if (!base.dimension().equals(dim)) continue;

            alive.add(g.id());
            if (NpcData.BLOCK.equals(base.kind())) HIDDEN_BLOCKS.add(base.id());   // A clone takes the place of a block base too
            Entity baseEntity = NpcManager.entityOf(base.id());
            if (baseEntity != null) {
                HIDDEN.put(baseEntity, g.id());
                for (Entity part : EntityIds.subEntities(baseEntity)) HIDDEN.put(part, g.id());
            }

            State st = STATES.computeIfAbsent(g.id(), k -> new State());
            NpcGroups.Fill f = g.fill();
            List<UUID> ids = new ArrayList<>();
            List<Integer> mobs = new ArrayList<>();
            for (NpcData m : members) {
                ids.add(m.id());
                mobs.add(f.mobOf(m.id()).weight);
            }
            LayoutKey key = new LayoutKey(f.shape, f.spacingX, f.spacingZ, f.count, f.countZ, f.radius,
                    f.hollow, f.snap, f.hidden, f.jitterX, f.jitterZ, f.seed, ids, mobs,
                    new HashSet<>(f.removed), base.x(), base.z(), base.yRot());
            if (!key.equals(st.key)) {
                st.key = key;
                long start = System.nanoTime();
                st.slots = layout(g.id(), f, members, base);
                Dev.log("Fill", "{}: {} with {} slots from {} members in {} ms", g.displayName(), f.shape, st.slots.size(), members.size(), Dev.ms(start));
            }
            searchSkins(g.id(), st, members, f);
            sync(level, st, members, base, dim, arranged, f);
        }

        for (Iterator<Map.Entry<UUID, State>> it = STATES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, State> en = it.next();
            if (alive.contains(en.getKey())) continue;
            en.getValue().cancelSearches();
            for (Clone c : en.getValue().clones.values()) remove(c);
            for (UUID id : en.getValue().blockClones) {
                BlockProps.remove(id);
                SOURCE.remove(id);
            }
            it.remove();
        }
        // Entity of the selected clone or NPC, for the outline
        selectedEntity = null;
        if (selectedGroup != null) {
            if (selectedMember != null) {
                selectedEntity = NpcManager.entityOf(selectedMember);
            } else if (selectedCell != null) {
                State sel = STATES.get(selectedGroup);
                if (sel != null) {
                    for (Clone c : sel.clones.values()) {
                        if (c.slot.cell() == selectedCell && c.entity != null) selectedEntity = c.entity;
                    }
                }
            }
            if (selectedEntity == null) {
                selectedGroup = null;
                selectedCell = null;
                selectedMember = null;
            }
        }
        // Apply the state again to members whose slot changed or that left the layout
        Set<UUID> touch = new HashSet<>();
        for (Map.Entry<UUID, double[]> en : arranged.entrySet()) {
            double[] old = ARRANGED.get(en.getKey());
            if (old == null || !Arrays.equals(old, en.getValue())) touch.add(en.getKey());
        }
        for (UUID id : ARRANGED.keySet()) {
            if (!arranged.containsKey(id)) touch.add(id);
        }
        ARRANGED.clear();
        ARRANGED.putAll(arranged);
        for (UUID id : touch) NpcManager.reapply(id);
    }

    private static List<NpcData> membersOf(UUID groupId) {
        List<NpcData> out = new ArrayList<>();
        for (NpcData d : NpcManager.defs()) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(groupId)) out.add(d);
        }
        return out;
    }

    /** Looks for skins for player clones that have none yet and saves them in the group settings */
    private static void searchSkins(UUID groupId, State st, List<NpcData> members, NpcGroups.Fill f) {
        if (!f.randomSkins) {
            st.cancelSearches();
            return;
        }
        if (System.currentTimeMillis() < st.searchAfter) return;
        Set<UUID> players = new HashSet<>();
        for (NpcData m : members) {
            if (NpcData.PLAYER.equals(m.kind())) players.add(m.id());
        }
        for (Slot s : st.slots) {
            if (s.memberId() != null || !players.contains(s.templateId())) continue;
            long cell = s.cell();
            if (f.skinAt(cell) != null || st.searches.containsKey(cell)) continue;
            st.searches.put(cell, RandomSkins.find(name -> skinFound(groupId, st, cell, name)));
        }
    }

    private static void skinFound(UUID groupId, State st, long cell, String name) {
        st.searches.remove(cell);
        if (name == null) {   // No connection, so wait a little before searching again
            st.searchAfter = System.currentTimeMillis() + 60_000;
            return;
        }
        NpcGroups.Group g = NpcGroups.find(groupId);
        if (g == null || !g.fill().randomSkins) return;
        NpcGroups.Fill f = g.fill();
        if (f.skins.containsValue(name) || f.chosen.containsValue(name)) return;   // Already used, so search again on the next tick
        f.skins.put(cell, name);   // Assigned automatically, so it does not go into the undo history
        NpcManager.markDirty();
    }

    public static int searchingSkins(UUID groupId) {
        State st = STATES.get(groupId);
        return st == null ? 0 : st.searches.size();
    }

    /** Picks new skins for every automatic slot. Skins chosen by hand stay */
    public static void rerollSkins(UUID groupId) {
        State st = STATES.get(groupId);
        if (st != null) st.searchAfter = 0;
        NpcGroups.updateFill(groupId, f -> f.skins.clear());
    }

    /** Empty if it has no skin, null if no player is selected */
    public static String selectedSkin(UUID groupId) {
        if (!hasSelection(groupId)) return null;
        NpcData d = null;
        if (selectedMember != null) {
            d = NpcManager.get(selectedMember).orElse(null);
        } else {
            State st = STATES.get(groupId);
            if (st == null) return null;
            for (Clone c : st.clones.values()) {
                if (c.slot.cell() == selectedCell) d = c.applied;
            }
        }
        return d == null || !NpcData.PLAYER.equals(d.kind()) ? null : d.skin().orElse("");
    }

    /** Empty removes the chosen skin */
    public static void setSelectedSkin(UUID groupId, String name) {
        if (selectedSkin(groupId) == null) return;
        if (selectedMember != null) NpcManager.setSkin(selectedMember, name);
        else setChosen(groupId, selectedCell, name);
    }

    /** Calls after with the name, or with null if none was found */
    public static void rerollSelected(UUID groupId, Consumer<String> after) {
        if (selectedSkin(groupId) == null) return;
        UUID member = selectedMember;
        Long cell = selectedCell;
        RandomSkins.find(name -> {
            if (name != null) NpcManager.separately(() -> {
                if (member != null) NpcManager.setSkin(member, name);
                else setChosen(groupId, cell, name);
            });
            after.accept(name);
        });
    }

    private static void setChosen(UUID groupId, long cell, String name) {
        NpcGroups.updateFill(groupId, f -> {
            if (name == null || name.isBlank()) f.chosen.remove(cell);
            else f.chosen.put(cell, name);
        });
    }

    private static void sync(ClientLevel level, State st, List<NpcData> members, NpcData base, String dim,
                             Map<UUID, double[]> arranged, NpcGroups.Fill f) {
        Map<UUID, NpcData> byId = new HashMap<>();
        for (NpcData m : members) byId.put(m.id(), m);

        Set<UUID> wanted = new HashSet<>();
        Set<UUID> wantedBlocks = new HashSet<>();
        for (Slot s : st.slots) {
            if (s.memberId() != null) {   // A real NPC: set its position. Nothing is drawn in a deleted slot
                Float lookYaw = lookYaw(f, s.x(), s.z());
                arranged.put(s.memberId(), new double[] {s.x(), base.y(), s.z(),
                        lookYaw == null ? Double.NaN : lookYaw});
                if (s.removed()) {
                    NpcData mb = byId.get(s.memberId());
                    if (mb != null && NpcData.BLOCK.equals(mb.kind())) HIDDEN_BLOCKS.add(mb.id());
                    Entity me = NpcManager.entityOf(s.memberId());
                    if (me != null) {
                        REMOVED.add(me);
                        REMOVED.addAll(Arrays.asList(EntityIds.subEntities(me)));
                    }
                }
                continue;
            }
            wanted.add(s.cloneId());
            NpcData tpl = byId.get(s.templateId());
            if (tpl == null) continue;
            String skin = NpcData.PLAYER.equals(tpl.kind()) ? f.skinAt(s.cell()) : null;
            if (skin != null) tpl = tpl.withSkin(skin);
            NpcData def = defOf(tpl, base.y(), s, dim, lookYaw(f, s.x(), s.z()));

            if (NpcData.BLOCK.equals(tpl.kind())) {   // Block clones have no entity, only their data
                Clone old = st.clones.remove(s.cloneId());   // It was another type before
                if (old != null) remove(old);
                wantedBlocks.add(s.cloneId());
                SOURCE.put(s.cloneId(), s.templateId());
                BlockProps.sync(level, def);
                continue;
            }

            Clone c = st.clones.get(s.cloneId());
            if (c != null && (!c.slot.templateId().equals(s.templateId()) || c.entity.isRemoved()
                    || !c.applied.skin().equals(def.skin()))) {
                remove(c);
                st.clones.remove(s.cloneId());
                c = null;
            }
            if (c == null) {
                if (!level.hasChunk(SectionPos.blockToSectionCoord(def.x()), SectionPos.blockToSectionCoord(def.z()))) continue;
                NpcTexts.alias(def.id(), tpl.id());
                Entity e = NpcManager.spawnTransient(level, def);
                if (e == null) {
                    NpcTexts.unalias(def.id());
                    continue;
                }
                OWNED.add(e);
                OWNED.addAll(Arrays.asList(EntityIds.subEntities(e)));
                SOURCE.put(s.cloneId(), s.templateId());
                NpcManager.own(e, s.templateId());   // Opacity, visibility and rim light come from the original NPC
                c = new Clone(s);
                c.entity = e;
                c.applied = def;
                st.clones.put(s.cloneId(), c);
            } else if (!def.equals(c.applied)) {
                NpcManager.applyTransient(c.entity, def);
                c.applied = def;
                c.slot = s;
            }
        }

        for (Iterator<Map.Entry<UUID, Clone>> it = st.clones.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Clone> en = it.next();
            if (wanted.contains(en.getKey())) continue;
            remove(en.getValue());
            it.remove();
        }
        removeStaleBlocks(st, wantedBlocks);
    }

    private static void removeStaleBlocks(State st, Set<UUID> wantedBlocks) {
        for (Iterator<UUID> it = st.blockClones.iterator(); it.hasNext(); ) {
            UUID id = it.next();
            if (wantedBlocks.contains(id)) continue;
            BlockProps.remove(id);
            SOURCE.remove(id);
            it.remove();
        }
        st.blockClones.addAll(wantedBlocks);
    }

    private static void remove(Clone c) {
        if (c.entity == null) return;
        OWNED.remove(c.entity);
        Arrays.asList(EntityIds.subEntities(c.entity)).forEach(OWNED::remove);
        SOURCE.remove(c.applied.id());
        NpcManager.disown(c.entity);
        NpcTexts.unalias(c.applied.id());
        NpcManager.despawnTransient(c.entity);
        c.entity = null;
    }

    /** Only the position comes from the slot, and the yaw if everyone faces one point */
    private static NpcData defOf(NpcData tpl, double y, Slot s, String dim, Float yaw) {
        float rot = yaw != null ? yaw : tpl.yRot();
        float head = yaw != null ? yaw : tpl.headYRot();
        float body = yaw != null ? yaw : tpl.bodyYRot();
        return tpl.withId(s.cloneId()).withDimension(dim)
                .withTransform(s.x(), y, s.z(), rot, tpl.xRot(), head, body);
    }

    /** Yaw toward the look-at point, or null if it is off or the point is right here */
    private static Float lookYaw(NpcGroups.Fill f, double x, double z) {
        if (!f.lookAt) return null;
        double dx = f.lookX - x;
        double dz = f.lookZ - z;
        if (dx * dx + dz * dz < 1.0E-6) return null;
        return Mth.wrapDegrees(
                (float) (Mth.atan2(dz, dx) * 57.29577951308232) - 90.0f);
    }

    private static List<Slot> layout(UUID groupId, NpcGroups.Fill f, List<NpcData> members, NpcData base) {
        List<Local> local = shape(f);
        double yaw = Math.toRadians(base.yRot());
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);

        // The other members, from the one above the base upward
        List<UUID> others = new ArrayList<>();
        for (int i = members.size() - 2; i >= 0; i--) {
            if (members.get(i).dimension().equals(base.dimension())) others.add(members.get(i).id());
        }

        int[] weights = new int[members.size()];
        long totalWeight = 0;
        for (int k = 0; k < members.size(); k++) {
            weights[k] = f.mobOf(members.get(k).id()).weight;
            totalWeight += weights[k];
        }

        List<Slot> out = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        int next = 0;
        for (int i = 0; i < local.size(); i++) {
            Local p = local.get(i);
            boolean baseSpot = i == 0 && Math.hypot(p.x(), p.z()) < 0.05;   // The position of the base, which gets a clone
            double x = base.x() + p.x() * cos - p.z() * sin;
            double z = base.z() + p.x() * sin + p.z() * cos;
            if (f.snap) {   // To the nearest .5, the center of a block
                int bx = (int) Math.floor(x);
                int bz = (int) Math.floor(z);
                if (!used.add(((long) bx << 32) ^ (bz & 0xFFFFFFFFL))) continue;
                x = bx + 0.5;
                z = bz + 0.5;
            }

            UUID member = !baseSpot && next < others.size() ? others.get(next++) : null;
            boolean gone = f.removed.contains(p.cell());
            UUID template;
            if (member != null) {
                template = member;   // Real NPCs always appear, whatever the weights are. In a deleted slot they are just not drawn
            } else {
                if (gone) continue;
                if (rand01(f.seed, i, 2) * 100.0 >= 100 - f.hidden) continue;
                if (totalWeight <= 0) continue;
                template = members.get(pick(weights, totalWeight, rand01(f.seed, i, 0))).id();
            }

            if (f.jitterX > 0 || f.jitterZ > 0) {
                double jx = (rand01(f.seed, i, 3) * 2 - 1) * f.jitterX;
                double jz = (rand01(f.seed, i, 4) * 2 - 1) * f.jitterZ;
                x += jx * cos - jz * sin;
                z += jx * sin + jz * cos;
            }

            UUID clone = UUID.nameUUIDFromBytes((groupId + "/fill/" + i).getBytes(StandardCharsets.UTF_8));
            out.add(new Slot(i, p.cell(), x, z, template, clone, member, member != null && gone));
        }
        return out;
    }

    private static int pick(int[] weights, long total, double r) {
        double target = r * total;
        double acc = 0;
        for (int k = 0; k < weights.length; k++) {
            acc += weights[k];
            if (target < acc) return k;
        }
        return weights.length - 1;
    }
    public static boolean pick(UUID groupId, Vec3 from, Vec3 dir) {
        selectedGroup = null;
        selectedCell = null;
        selectedMember = null;
        selectedEntity = null;
        State st = STATES.get(groupId);
        if (st == null) return false;

        Vec3 to = from.add(dir.scale(128.0));
        double best = Double.MAX_VALUE;
        Entity hitEntity = null;
        Long hitCell = null;
        UUID hitMember = null;

        for (Clone c : st.clones.values()) {
            if (c.entity == null || isNotDrawn(c.entity)) continue;
            Optional<Vec3> r = c.entity.getBoundingBox().inflate(0.1).clip(from, to);
            if (r.isEmpty()) continue;
            double d = from.distanceToSqr(r.get());
            if (d < best) {
                best = d;
                hitEntity = c.entity;
                hitCell = c.slot.cell();
                hitMember = null;
            }
        }
        for (Slot s : st.slots) {   // The slot of a real NPC. Deleted slots cannot be selected
            if (s.memberId() == null || s.removed()) continue;
            Entity e = NpcManager.entityOf(s.memberId());
            if (e == null || isNotDrawn(e)) continue;
            Optional<Vec3> r = e.getBoundingBox().inflate(0.1).clip(from, to);
            if (r.isEmpty()) continue;
            double d = from.distanceToSqr(r.get());
            if (d < best) {
                best = d;
                hitEntity = e;
                hitCell = s.cell();
                hitMember = s.memberId();
            }
        }

        if (hitEntity == null) return false;
        selectedGroup = groupId;
        selectedCell = hitCell;
        selectedMember = hitMember;
        selectedEntity = hitEntity;
        return true;
    }

    /** The hidden base, a deleted slot or a hidden NPC */
    static boolean isNotDrawn(Entity e) {
        return HIDDEN.containsKey(e) || REMOVED.contains(e) || NpcManager.isHiddenEntity(e);
    }

    /** distance: squared, from the start of the ray */
    record CloneHit(UUID groupId, double distance) {}

    /** The clone closest along the ray, or null */
    static CloneHit pickClone(Vec3 from, Vec3 to) {
        CloneHit best = null;
        for (Map.Entry<UUID, State> entry : STATES.entrySet()) {
            State st = entry.getValue();
            List<AABB> boxes = new ArrayList<>();
            for (Clone c : st.clones.values()) {
                if (c.entity != null && !isNotDrawn(c.entity)) boxes.add(c.entity.getBoundingBox());
            }
            for (UUID id : st.blockClones) {
                AABB box = BlockProps.bounds(id);
                if (box != null && !NpcManager.isHidden(sourceOf(id))) boxes.add(box);
            }
            for (AABB box : boxes) {
                Optional<Vec3> r = box.inflate(0.1).clip(from, to);
                if (r.isEmpty()) continue;
                double d = from.distanceToSqr(r.get());
                if (best == null || d < best.distance()) best = new CloneHit(entry.getKey(), d);
            }
        }
        return best;
    }

    public static boolean hasSelection(UUID groupId) {
        return groupId != null && groupId.equals(selectedGroup) && (selectedCell != null || selectedMember != null);
    }

    /** The selected real NPC, or null for a clone. Deleting a real NPC asks for confirmation first */
    public static UUID selectedMember() {
        return selectedMember;
    }

    /** Only for the selected group while editing */
    public static boolean isSelectedClone(Entity e) {
        return e == selectedEntity && selectedGroup != null && selectedGroup.equals(NpcGroups.selectedId());
    }

    /** The deletion is saved. Returns false if nothing is selected */
    public static boolean deleteSelected() {
        if (selectedGroup == null || selectedCell == null) return false;
        UUID group = selectedGroup;
        long cell = selectedCell;
        selectedGroup = null;
        selectedCell = null;
        selectedEntity = null;
        selectedMember = null;
        NpcGroups.updateFill(group, f -> f.removed.add(cell));
        return true;
    }

    public static void restoreAll(UUID groupId) {
        NpcGroups.updateFill(groupId, f -> f.removed.clear());
    }

    public static int removedCount(UUID groupId) {
        NpcGroups.Group g = NpcGroups.find(groupId);
        return g == null ? 0 : g.fill().removed.size();
    }

    /** Random number in [0, 1), fixed by the seed and the index */
    private static double rand01(long seed, int index, int salt) {
        return (hash(seed, index, salt) >>> 11) * 0x1.0p-53;
    }
    /** Slot positions relative to the base, which is at index 0 */
    private static List<Local> shape(NpcGroups.Fill f) {
        List<Local> out = new ArrayList<>();
        double sx = f.spacingX;
        double sz = f.spacingZ;
        int nx = Math.max(1, f.count);
        int nz = Math.max(1, f.countZ);
        switch (f.shape) {
            case LINE -> {   // The base is at one end
                for (int i = 0; i < nx; i++) out.add(new Local(i * sx, 0, i));
            }
            case RECT -> {   // The base is in a corner
                for (int j = 0; j < nz; j++) {
                    for (int i = 0; i < nx; i++) {
                        if (f.hollow && i != 0 && j != 0 && i != nx - 1 && j != nz - 1) continue;
                        out.add(new Local(i * sx, j * sz, ((long) j << 32) | i));
                    }
                }
            }
            case CIRCLE -> {   // The base is in the center
                double r0 = Math.max(0.1, f.radius);
                int n = Math.max(1, f.count);
                if (!f.hollow) out.add(new Local(0, 0, -1L));   // A hollow circle has no center slot
                ring(out, r0, n, 0, 0);
                if (!f.hollow) {
                    double gap = Math.max(0.5, 2 * Math.PI * r0 / n);
                    for (int k = 1; ; k++) {
                        double r = r0 - k * gap;
                        if (r < gap * 0.5) break;
                        int m = Math.max(1, (int) Math.round(n * r / r0));
                        ring(out, r, m, (k % 2) * Math.PI / m, k);
                    }
                }
            }
        }
        return out;
    }

    private static void ring(List<Local> out, double r, int m, double offset, int ringNo) {
        for (int k = 0; k < m; k++) {
            double a = offset + 2 * Math.PI * k / m;
            out.add(new Local(Math.cos(a) * r, Math.sin(a) * r, ((long) (ringNo + 1) << 32) | k));
        }
    }

    private static long hash(long seed, int index, int salt) {
        long z = seed + (index * 2L + salt) * GOLDEN;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** The position fields are disabled for these */
    public static boolean isArranged(UUID npc) {
        return ARRANGED.containsKey(npc) && !CameraNpc.isCamera(npc);
    }
}