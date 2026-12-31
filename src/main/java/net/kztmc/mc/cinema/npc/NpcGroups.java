package net.kztmc.mc.cinema.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.core.Tr;

/**
 * Groups of NPCs, shown as folders in the list.
 * Saved in their own file (config/cinema/<world>.groups.json), so the format of NpcData does not change.
 * In the list, groups come first in their own order, then the NPCs without a group.
 */
public final class NpcGroups {
    private NpcGroups() {}

    private static UUID selectedGroup;

    public enum Mode { NORMAL, RIDE, FILL }

    public enum FillShape { LINE, RECT, CIRCLE }

    public static final class Group {
        private final UUID id;
        private String name;
        private boolean open = true;
        private Mode mode = Mode.NORMAL;
        private boolean fillSuspended;   // Not generated because there would be too many
        private boolean fillApproved;    // The player allowed it, so do not stop it again
        private final Fill fill = new Fill();
        public Fill fill() { return fill; }

        private Group(UUID id, String name) {
            this.id = id;
            this.name = name;
        }

        public UUID id() { return id; }
        public String name() { return name; }
        public boolean isOpen() { return open; }
        public Mode mode() { return mode; }

        public boolean isFillSuspended() { return fillSuspended; }

        /** A default name if it is blank */
        public String displayName() { return name.isBlank() ? Tr.get("cinema.ui.npc.group") : name; }
    }

    private static class GroupData {
        String id;
        String name;
        boolean open = true;
        String mode;
        boolean suspended;
        boolean approved;
        FillData fill;
    }

    private static class FileData {
        List<GroupData> groups = new ArrayList<>();
        Map<String, String> members = new HashMap<>();   // NPC id to group id
        Map<String, String> parents = new HashMap<>();   // Nested group id to parent id
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<Group> GROUPS = new ArrayList<>();
    private static final Map<UUID, UUID> MEMBER_OF = new HashMap<>();
    private static final Map<UUID, UUID> PARENT_OF = new HashMap<>();   // Group to its parent

    public static final int MAX_DEPTH = 1;

    public static List<Group> groups() {
        return List.copyOf(GROUPS);
    }

    public static Group find(UUID id) {
        for (Group g : GROUPS) {
            if (g.id.equals(id)) return g;
        }
        return null;
    }

    /** Null if it is in no group */
    public static Group groupOf(UUID npc) {
        UUID group = MEMBER_OF.get(npc);
        return group == null ? null : find(group);
    }

    /** Null if it is not nested */
    public static Group parentOf(UUID group) {
        UUID p = PARENT_OF.get(group);
        return p == null ? null : find(p);
    }

    /** 0 = outermost */
    public static int depthOf(UUID group) {
        int d = 0;
        UUID cur = PARENT_OF.get(group);
        while (cur != null && d < 16) {
            d++;
            cur = PARENT_OF.get(cur);
        }
        return d;
    }

    public static List<Group> childrenOf(UUID parent) {
        List<Group> out = new ArrayList<>();
        for (Group g : GROUPS) {
            if (parent.equals(PARENT_OF.get(g.id))) out.add(g);
        }
        return out;
    }

    /** All nested groups, outermost first */
    public static List<Group> descendantsOf(UUID parent) {
        List<Group> out = new ArrayList<>();
        for (Group c : childrenOf(parent)) {
            out.add(c);
            out.addAll(descendantsOf(c.id));
        }
        return out;
    }

    public static boolean isDescendant(UUID group, UUID ancestor) {
        UUID cur = PARENT_OF.get(group);
        int guard = 0;
        while (cur != null && guard++ < 16) {
            if (cur.equals(ancestor)) return true;
            cur = PARENT_OF.get(cur);
        }
        return false;
    }

    /** Inside a Fill or Ride group, the mode of nested groups is ignored */
    public static boolean isIgnored(UUID group) {
        UUID cur = PARENT_OF.get(group);
        int guard = 0;
        while (cur != null && guard++ < 16) {
            Group p = find(cur);
            if (p != null && p.mode != Mode.NORMAL) return true;
            cur = PARENT_OF.get(cur);
        }
        return false;
    }

    private static int height(UUID group) {
        int h = 0;
        for (Group c : childrenOf(group)) h = Math.max(h, 1 + height(c.id));
        return h;
    }

    /** Rejects cycles and going over the maximum depth. parent = null always works */
    public static boolean canNest(UUID child, UUID parent) {
        if (find(child) == null) return false;
        if (parent == null) return true;
        if (find(parent) == null || child.equals(parent) || isDescendant(parent, child)) return false;
        return depthOf(parent) + 1 + height(child) <= MAX_DEPTH;
    }

    /** parent = null moves it to the top level. Returns false if not possible */
    public static boolean setParent(UUID child, UUID parent) {
        if (!canNest(child, parent)) return false;
        if (Objects.equals(PARENT_OF.get(child), parent)) return true;
        NpcManager.recordChange();
        if (parent == null) PARENT_OF.remove(child);
        else PARENT_OF.put(child, parent);
        NpcManager.markDirty();
        return true;
    }

    public static String nextDefaultName() {
        return Tr.get("cinema.ui.npc.group") + " " + (GROUPS.size() + 1);
    }

    public static Group add(String name) {
        NpcManager.recordChange();
        Group g = new Group(UUID.randomUUID(), name);
        GROUPS.add(g);
        NpcManager.markDirty();
        return g;
    }

    public static void rename(UUID id, String name) {
        Group g = find(id);
        if (g == null) return;
        String next = name == null ? "" : name;
        if (next.equals(g.name)) return;
        NpcManager.recordText(id, "groupname");   // Typing in the same field is one undo step
        g.name = next;
        NpcManager.markDirty();
    }

    public static void setOpen(UUID id, boolean open) {
        Group g = find(id);
        if (g == null) return;
        g.open = open;
        NpcManager.markDirty();
    }

    /** The NPCs in it are kept and leave the group */
    public static void remove(UUID id) {
        if (find(id) != null) NpcManager.recordChange();
        UUID grand = PARENT_OF.get(id);
        for (Map.Entry<UUID, UUID> en : PARENT_OF.entrySet()) {   // Nested groups move up one level
            if (id.equals(en.getValue())) en.setValue(grand);
        }
        PARENT_OF.values().removeIf(Objects::isNull);
        PARENT_OF.remove(id);
        GROUPS.removeIf(g -> g.id.equals(id));
        MEMBER_OF.values().removeIf(id::equals);
        if (id.equals(selectedGroup)) selectedGroup = null;
        NpcManager.markDirty();
    }

    /** Null or an unknown group takes the NPC out of its group */
    public static void assign(UUID npc, UUID group) {
        UUID next = group == null || find(group) == null ? null : group;
        if (Objects.equals(MEMBER_OF.get(npc), next)) return;
        NpcManager.recordChange();
        if (next == null) MEMBER_OF.remove(npc);
        else MEMBER_OF.put(npc, group);
        NpcManager.markDirty();
    }

    public static void forgetNpc(UUID npc) {
        for (Group g : GROUPS) g.fill.mobs.remove(npc);
        if (MEMBER_OF.remove(npc) != null) NpcManager.markDirty();
    }

    public static void copyMembership(UUID from, UUID to) {
        UUID group = MEMBER_OF.get(from);
        if (group != null) MEMBER_OF.put(to, group);
    }

    public static void clear() {
        GROUPS.clear();
        MEMBER_OF.clear();
        PARENT_OF.clear();
        selectedGroup = null;
    }

    /** All groups with their members and nesting, for undo */
    record Memento(List<GroupData> groups, Map<UUID, UUID> members, Map<UUID, UUID> parents) {}

    static Memento snapshot() {
        List<GroupData> groups = new ArrayList<>();
        for (Group g : GROUPS) groups.add(toData(g));
        return new Memento(groups, Map.copyOf(MEMBER_OF), Map.copyOf(PARENT_OF));
    }

    /** Whether folders are open is not an edit, so it stays */
    static void restore(Memento m) {
        Map<UUID, Boolean> open = new HashMap<>();
        for (Group g : GROUPS) open.put(g.id, g.open);
        GROUPS.clear();
        for (GroupData gd : m.groups()) {
            Group g = readGroup(gd, UUID.fromString(gd.id), null);
            g.open = open.getOrDefault(g.id, g.open);
            GROUPS.add(g);
        }
        MEMBER_OF.clear();
        MEMBER_OF.putAll(m.members());
        PARENT_OF.clear();
        PARENT_OF.putAll(m.parents());
        if (selectedGroup != null && find(selectedGroup) == null) selectedGroup = null;
    }

    private static Path file(String worldKey) {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(worldKey + ".groups.json");
    }

    public static void load(String worldKey) {
        clear();
        Path path = file(worldKey);
        NpcStorage.unprotect(path);
        if (!Files.exists(path)) return;
        try (Reader reader = Files.newBufferedReader(path)) {
            FileData data = GSON.fromJson(reader, FileData.class);
            if (data == null) return;
            for (GroupData gd : data.groups) {
                try {
                    Group g = readGroup(gd, UUID.fromString(gd.id), null);
                    GROUPS.add(g);
                } catch (IllegalArgumentException ignored) {
                    // Skip broken ids
                }
            }
            if (data.parents != null) {
                data.parents.forEach((child, parent) -> {
                    try {
                        UUID c = UUID.fromString(child);
                        UUID p = UUID.fromString(parent);
                        // Leave out links that would form a loop, which only happens in hand-edited files
                        if (find(c) != null && find(p) != null && !c.equals(p) && !isDescendant(p, c)) PARENT_OF.put(c, p);
                    } catch (IllegalArgumentException ignored) {
                        // Skip broken ids
                    }
                });
            }
            data.members.forEach((npc, group) -> {
                try {
                    MEMBER_OF.put(UUID.fromString(npc), UUID.fromString(group));
                } catch (IllegalArgumentException ignored) {
                    // Skip broken ids
                }
            });
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", path, ex);
            NpcStorage.keepBroken(path);
        }
    }

    /** idMap replaces NPC ids when importing */
    private static Group readGroup(GroupData gd, UUID id, Map<UUID, UUID> idMap) {
        Group g = new Group(id, gd.name == null ? "" : gd.name);
        g.open = gd.open;
        g.fillSuspended = gd.suspended;
        g.fillApproved = gd.approved;
        try {
            if (gd.mode != null) g.mode = Mode.valueOf(gd.mode);
        } catch (IllegalArgumentException ignored) {
            // Unknown modes stay NORMAL
        }

        if (gd.fill != null) {
            Fill f = g.fill;
            try {
                f.shape = FillShape.valueOf(gd.fill.shape);
            } catch (IllegalArgumentException | NullPointerException ignored) {
                // Unknown shapes stay a line
            }
            f.spacingX = clampSpacing(gd.fill.spacingX);
            f.spacingZ = clampSpacing(gd.fill.spacingZ);
            f.count = Math.max(1, gd.fill.count);
            f.hollow = gd.fill.hollow;
            f.snap = gd.fill.snap;
            f.seed = gd.fill.seed;
            f.linked = gd.fill.linked;
            f.countZ = Math.max(1, gd.fill.countZ);
            f.radius = Math.clamp(gd.fill.radius, 0.5, 50);
            f.hidden = Math.clamp(gd.fill.hidden, 0, 100);
            f.jitterX = Math.clamp(gd.fill.jitterX, 0, 20);
            f.jitterZ = Math.clamp(gd.fill.jitterZ, 0, 20);
            f.lookAt = gd.fill.lookAt;
            f.lookX = Math.clamp(gd.fill.lookX, -3.0E7, 3.0E7);
            f.lookZ = Math.clamp(gd.fill.lookZ, -3.0E7, 3.0E7);
            if (gd.fill.removed != null) f.removed.addAll(gd.fill.removed);
            f.randomSkins = gd.fill.randomSkins;
            readSkins(gd.fill.skins, f.skins);
            readSkins(gd.fill.chosen, f.chosen);
            if (gd.fill.mobs != null) {
                gd.fill.mobs.forEach((key, md) -> {
                    try {
                        MobFill m = new MobFill();
                        m.weight = Math.clamp(md.weight, 0, 1000);
                        UUID npc = UUID.fromString(key);
                        if (idMap != null) npc = idMap.get(npc);
                        if (npc != null) f.mobs.put(npc, m);
                    } catch (IllegalArgumentException ignored) {
                        // Skip broken ids
                    }
                });
            }
        }
        return g;
    }

    private static void readSkins(Map<Long, String> from, Map<Long, String> to) {
        if (from == null) return;
        from.forEach((cell, name) -> {
            if (cell != null && name != null && name.matches("[A-Za-z0-9_]{1,16}")) to.put(cell, name);
        });
    }

    private static GroupData toData(Group g) {
        GroupData gd = new GroupData();
        gd.id = g.id.toString();
        gd.name = g.name;
        gd.open = g.open;
        gd.mode = g.mode.name();
        gd.suspended = g.fillSuspended;
        gd.approved = g.fillApproved;
        gd.fill = new FillData();
        gd.fill.shape = g.fill.shape.name();
        gd.fill.spacingX = g.fill.spacingX;
        gd.fill.spacingZ = g.fill.spacingZ;
        gd.fill.count = g.fill.count;
        gd.fill.hollow = g.fill.hollow;
        gd.fill.snap = g.fill.snap;
        gd.fill.seed = g.fill.seed;
        gd.fill.linked = g.fill.linked;
        gd.fill.countZ = g.fill.countZ;
        gd.fill.radius = g.fill.radius;
        gd.fill.hidden = g.fill.hidden;
        gd.fill.jitterX = g.fill.jitterX;
        gd.fill.jitterZ = g.fill.jitterZ;
        gd.fill.removed = new ArrayList<>(g.fill.removed);
        gd.fill.randomSkins = g.fill.randomSkins;
        gd.fill.skins = new HashMap<>(g.fill.skins);
        gd.fill.chosen = new HashMap<>(g.fill.chosen);
        gd.fill.lookAt = g.fill.lookAt;
        gd.fill.lookX = g.fill.lookX;
        gd.fill.lookZ = g.fill.lookZ;
        gd.fill.mobs = new HashMap<>();
        g.fill.mobs.forEach((npc, m) -> {
            if (m.weight == 100) return;
            MobData md = new MobData();
            md.weight = m.weight;
            gd.fill.mobs.put(npc.toString(), md);
        });
        return gd;
    }

    /** The settings of a group without its members */
    public static JsonElement toJson(UUID groupId) {
        Group g = find(groupId);
        return g == null ? null : GSON.toJsonTree(toData(g));
    }

    /**
     * Adds a group from an import or a copy. Files from others are not trusted, so their approval for large Fills is dropped.
     * idMap: old NPC id to new id. The caller assigns the members.
     */
    public static Group importJson(JsonElement json, Map<UUID, UUID> idMap, boolean trusted) {
        GroupData gd = GSON.fromJson(json, GroupData.class);
        if (gd == null) return null;
        NpcManager.recordChange();
        if (!trusted) {
            gd.approved = false;
            gd.suspended = false;
        }
        Group g = readGroup(gd, UUID.randomUUID(), idMap);
        GROUPS.add(g);
        checkOversized(g);
        NpcManager.markDirty();
        return g;
    }

    public static void save(String worldKey) {
        Path path = file(worldKey);
        if (NpcStorage.isProtected(path)) return;
        if (GROUPS.isEmpty() && !Files.exists(path)) return;   // No file for worlds that never used groups
        try {
            FileData data = new FileData();
            for (Group g : GROUPS) {
                data.groups.add(toData(g));
            }
            MEMBER_OF.forEach((npc, group) -> data.members.put(npc.toString(), group.toString()));
            PARENT_OF.forEach((child, parent) -> data.parents.put(child.toString(), parent.toString()));
            NpcStorage.write(path, GSON.toJson(data));
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not write {}", path, ex);
        }
    }


    public static Group selected() {
        Group g = selectedGroup == null ? null : find(selectedGroup);
        if (g == null) selectedGroup = null;
        return g;
    }

    public static UUID selectedId() {
        Group g = selected();
        return g == null ? null : g.id;
    }

    /** Null deselects. The selected NPC is deselected */
    public static void select(UUID id) {
        selectedGroup = id;
        if (id != null) NpcManager.select(null);
    }

    public static void setMode(UUID id, Mode mode) {
        Group g = find(id);
        if (g == null || g.mode == mode) return;
        NpcManager.recordChange();
        g.mode = mode;
        NpcManager.markDirty();
    }

    /** target = null moves it to the end */
    public static void move(UUID id, UUID target, boolean before) {
        Group moving = find(id);
        if (moving == null) return;
        NpcManager.recordChange();
        GROUPS.remove(moving);
        int index = GROUPS.size();
        if (target != null) {
            for (int i = 0; i < GROUPS.size(); i++) {
                if (GROUPS.get(i).id.equals(target)) {
                    index = before ? i : i + 1;
                    break;
                }
            }
        }
        GROUPS.add(index, moving);
        NpcManager.markDirty();
    }


    /** Fills with more clones than this are not generated when entering a world or importing */
    public static final int FILL_LIMIT = 500;

    private static int notice;   // Stopped groups that were not announced yet

    /** Stops a Fill over the limit, unless it was approved */
    private static void checkOversized(Group g) {
        if (g.mode == Mode.FILL && !g.fillApproved && !g.fillSuspended && g.fill.estimate() > FILL_LIMIT) {
            g.fillSuspended = true;
            notice++;
        }
    }

    public static void suspendOversized() {
        for (Group g : GROUPS) checkOversized(g);
    }

    static void requeueNotice(int n) {
        notice += n;
    }

    /** Resets the counter */
    public static int takeNotice() {
        int n = notice;
        notice = 0;
        return n;
    }

    /** Allowing it also approves it for the future */
    public static void setFillSuspended(UUID id, boolean suspended) {
        Group g = find(id);
        if (g == null) return;
        NpcManager.recordChange();
        g.fillSuspended = suspended;
        if (!suspended) g.fillApproved = true;
        NpcManager.markDirty();
    }

    public static final class Fill {
        /** Number of clones, without generating them */
        public long estimate() {
            long nx = Math.max(1, count);
            long nz = Math.max(1, countZ);
            switch (shape) {
                case LINE:
                    return nx;
                case RECT:
                    return hollow && nx > 1 && nz > 1 ? 2 * nx + 2 * nz - 4 : nx * nz;
                default: {
                    double r0 = Math.max(0.1, radius);
                    long total = hollow ? nx : nx + 1;
                    if (!hollow) {
                        double gap = Math.max(0.5, 2 * Math.PI * r0 / nx);
                        for (int k = 1; ; k++) {
                            double r = r0 - k * gap;
                            if (r < gap * 0.5) break;
                            total += Math.max(1, Math.round(nx * r / r0));
                        }
                    }
                    return total;
                }
            }
        }

        public FillShape shape = FillShape.LINE;
        public double spacingX = 2.0;
        public double spacingZ = 2.0;
        public boolean linked = true;   // X and Z spacing change together
        public int count = 5;           // Line and circle: count, square: columns
        public int countZ = 5;          // Square: rows
        public double radius = 3.0;     // Circle
        public boolean hollow;
        public boolean snap;
        public long seed = 1L;
        public int hidden;   // Share of empty clone slots in %
        public double jitterX;
        public double jitterZ;
        public final Map<UUID, MobFill> mobs = new HashMap<>();
        /** Default settings if there are none, without saving them */
        public MobFill mobOf(UUID npc) {
            MobFill m = mobs.get(npc);
            return m != null ? m : new MobFill();
        }
        public final Set<Long> removed = new HashSet<>();   // Cells of clones deleted by hand
        public boolean randomSkins;   // A different skin for every player clone
        public final Map<Long, String> skins = new HashMap<>();    // Cell to the assigned skin
        public final Map<Long, String> chosen = new HashMap<>();   // Cell to a skin chosen by hand, which wins

        /** Null = same as the original NPC */
        public String skinAt(long cell) {
            String name = chosen.get(cell);
            return name != null || !randomSkins ? name : skins.get(cell);
        }

        public boolean lookAt;
        public double lookX;
        public double lookZ;
    }

    private static class FillData {
        String shape = "LINE";
        double spacingX = 2.0;
        double spacingZ = 2.0;
        int count = 5;
        boolean hollow;
        boolean snap;
        long seed = 1L;
        boolean linked = true;
        int countZ = 5;
        double radius = 3.0;
        int hidden;
        double jitterX;
        double jitterZ;
        Map<String, MobData> mobs = new HashMap<>();
        List<Long> removed = new ArrayList<>();
        boolean randomSkins;
        Map<Long, String> skins = new HashMap<>();
        Map<Long, String> chosen = new HashMap<>();
        boolean lookAt;
        double lookX;
        double lookZ;
    }

    public static final class MobFill {
        public int weight = 100;      // Weight relative to the other members
    }

    private static class MobData {
        int weight = 100;
    }

    public static void updateMob(UUID groupId, UUID npc, Consumer<MobFill> change) {
        Group g = find(groupId);
        if (g == null) return;
        NpcManager.recordChange();
        change.accept(g.fill.mobs.computeIfAbsent(npc, k -> new MobFill()));
        NpcManager.markDirty();
    }

    public static void updateFill(UUID id, Consumer<Fill> change) {
        Group g = find(id);
        if (g == null) return;
        NpcManager.recordChange();
        change.accept(g.fill);
        NpcManager.markDirty();
    }

    public static double clampSpacing(double v) {
        return Math.clamp(v, -100, 100);
    }

    /** axis: 0 = X, 1 = Z. While linked, the other axis is scaled by the same ratio */
    public static void setSpacing(UUID id, int axis, double value) {
        updateFill(id, f -> {
            double v = clampSpacing(value);
            double old = axis == 0 ? f.spacingX : f.spacingZ;
            if (f.linked && old != 0 && v != 0 && (old < 0) == (v < 0)) {
                double ratio = v / old;
                f.spacingX = clampSpacing(f.spacingX * ratio);
                f.spacingZ = clampSpacing(f.spacingZ * ratio);
            } else {
                f.linked = false;   // There is no ratio with 0 or a changed sign, so unlink them
                if (axis == 0) f.spacingX = v;
                else f.spacingZ = v;
            }
        });
    }
}