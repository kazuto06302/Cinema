package net.kztmc.mc.cinema.npc;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;

/**
 * グループのモードが Fill のとき、いちばん下のNPCを中心に、メンバーの複製を、線・四角・円に並べる。
 * 複製は、保存しない(設定とシードから、毎回同じ配置を作る)。何度呼んでも同じ結果になる(冪等)。
 */
public final class NpcFill {
    private NpcFill() {}

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private record Slot(int index, double x, double z, UUID templateId, UUID cloneId) {}

    private record LayoutKey(NpcGroups.FillShape shape, double sx, double sz, int count, boolean hollow,
                             boolean snap, long seed, List<UUID> members, double x, double z, float yaw) {}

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
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Set<Entity> OWNED = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    public static final RenderStateDataKey<Boolean> HIDDEN_KEY = RenderStateDataKey.create(() -> "cinema:fill_hidden");
    private static final Set<Entity> HIDDEN = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    /** 複製(と、その当たり判定の部位)か。NpcManager#isNpc が使う */
    public static boolean owns(Entity e) {
        return OWNED.contains(e);
    }

    /** いま出ている複製の数(右パネルの表示用) */
    public static int count(UUID groupId) {
        State st = STATES.get(groupId);
        return st == null ? 0 : st.clones.size();
    }

    /** レベルが変わったとき・接続のとき */
    public static void reset() {
        STATES.clear();
        OWNED.clear();
        HIDDEN.clear();
        NpcTexts.clearAliases();
    }

    // ================= 毎tick =================

    public static void refresh(ClientLevel level) {
        String dim = level.dimension().identifier().toString();
        Set<UUID> alive = new HashSet<>();
        HIDDEN.clear();

        for (NpcGroups.Group g : NpcGroups.groups()) {
            if (g.mode() != NpcGroups.Mode.FILL) continue;
            List<NpcData> members = membersOf(g.id());
            if (members.isEmpty()) continue;
            NpcData base = members.get(members.size() - 1);   // 一覧のいちばん後ろ(下)が中心
            if (!base.dimension().equals(dim)) continue;

            alive.add(g.id());
            if (g.fill().shape == NpcGroups.FillShape.CIRCLE && g.fill().hollow) {   // 円・中空: 中心の本体は描かない
                Entity be = NpcManager.entityOf(base.id());
                if (be != null) {
                    HIDDEN.add(be);
                    HIDDEN.addAll(java.util.Arrays.asList(EntityIds.subEntities(be)));
                }
            }
            State st = STATES.computeIfAbsent(g.id(), k -> new State());
            NpcGroups.Fill f = g.fill();
            List<UUID> ids = new ArrayList<>();
            for (NpcData m : members) ids.add(m.id());
            LayoutKey key = new LayoutKey(f.shape, f.spacingX, f.spacingZ, f.count, f.hollow, f.snap, f.seed,
                    ids, base.x(), base.z(), base.yRot());
            if (!key.equals(st.key)) {
                st.key = key;
                st.slots = layout(g.id(), f, members, base);
            }
            sync(level, st, members, base, dim);
        }

        for (Iterator<Map.Entry<UUID, State>> it = STATES.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, State> en = it.next();
            if (alive.contains(en.getKey())) continue;
            for (Clone c : en.getValue().clones.values()) remove(c);
            it.remove();
        }
    }

    private static List<NpcData> membersOf(UUID groupId) {
        List<NpcData> out = new ArrayList<>();
        for (NpcData d : NpcManager.defs()) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(groupId)) out.add(d);
        }
        return out;
    }

    // ================= 複製の出し入れ =================

    private static void sync(ClientLevel level, State st, List<NpcData> members, NpcData base, String dim) {
        Map<UUID, NpcData> byId = new HashMap<>();
        for (NpcData m : members) byId.put(m.id(), m);

        Set<UUID> wanted = new HashSet<>();
        for (Slot s : st.slots) {
            wanted.add(s.cloneId());
            NpcData tpl = byId.get(s.templateId());
            if (tpl == null) continue;
            NpcData def = defOf(tpl, base, s, dim);

            Clone c = st.clones.get(s.cloneId());
            if (c != null && (!c.slot.templateId().equals(s.templateId()) || c.entity.isRemoved())) {
                remove(c);                      // 種類が変わった: 作り直す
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
                for (Entity part : EntityIds.subEntities(e)) OWNED.add(part);
                c = new Clone(s);
                c.entity = e;
                c.applied = def;
                st.clones.put(s.cloneId(), c);
            } else if (!def.equals(c.applied)) {
                NpcManager.applyTransient(c.entity, def);   // 位置・元のNPCの編集に、追従する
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
    }

    private static void remove(Clone c) {
        if (c.entity == null) return;
        OWNED.remove(c.entity);
        for (Entity part : EntityIds.subEntities(c.entity)) OWNED.remove(part);
        NpcTexts.unalias(c.applied.id());
        NpcManager.despawnTransient(c.entity);
        c.entity = null;
    }

    /** 元のNPCの設定のまま、位置と向き(横)だけ、中心に合わせた複製の定義 */
    private static NpcData defOf(NpcData tpl, NpcData base, Slot s, String dim) {
        return tpl.withId(s.cloneId()).withDimension(dim)
                .withTransform(s.x(), base.y(), s.z(), base.yRot(), tpl.xRot(), base.headYRot(), base.bodyYRot());
    }

    // ================= 配置の計算 =================
    private static List<Slot> layout(UUID groupId, NpcGroups.Fill f, List<NpcData> members, NpcData base) {
        List<double[]> local = shape(f);
        double yaw = Math.toRadians(base.yRot());
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);

        List<Slot> out = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        for (int i = 0; i < local.size(); i++) {
            double[] p = local.get(i);
            if (Math.hypot(p[0], p[1]) < 0.05) continue;   // 本体の位置は、本体自身がいる
            double x = base.x() + p[0] * cos - p[1] * sin;
            double z = base.z() + p[0] * sin + p[1] * cos;
            if (f.snap) {
                int bx = (int) Math.floor(x);
                int bz = (int) Math.floor(z);
                x = bx + 0.5;   // 近くの .5(ブロックの中心)
                z = bz + 0.5;
                if (Math.abs(x - base.x()) < 0.05 && Math.abs(z - base.z()) < 0.05) continue;   // 本体と同じ位置
                if (!used.add(((long) bx << 32) ^ (bz & 0xFFFFFFFFL))) continue;                 // 同じブロックは、1つだけ
            }
            UUID template = members.get((int) Math.floorMod(hash(f.seed, i, 0), (long) members.size())).id();
            UUID clone = UUID.nameUUIDFromBytes((groupId + "/fill/" + i).getBytes(StandardCharsets.UTF_8));
            out.add(new Slot(i, x, z, template, clone));
        }
        return out;
    }
    /** 本体を (0, 0) とした、形ごとのスロットの座標。線・四角は、本体が端(角) */
    private static List<double[]> shape(NpcGroups.Fill f) {
        List<double[]> out = new ArrayList<>();
        double sx = f.spacingX;
        double sz = f.spacingZ;
        int n = Math.max(1, f.count);
        switch (f.shape) {
            case LINE -> {
                for (int i = 0; i < n; i++) out.add(new double[] {i * sx, 0});
            }
            case RECT -> {
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < n; j++) {
                        if (f.hollow && i != 0 && j != 0 && i != n - 1 && j != n - 1) continue;
                        out.add(new double[] {i * sx, j * sz});
                    }
                }
            }
            case CIRCLE -> {   // 本体が中心
                double r0 = n <= 1 ? 0 : 1.0 / (2 * Math.sin(Math.PI / n));   // 間隔1で、隣と1離れる半径
                ring(out, r0, n, 0, sx, sz);
                if (!f.hollow) {
                    for (int k = 1; ; k++) {
                        double r = r0 - k;
                        if (r < 0.75) break;
                        int m = Math.max(1, (int) Math.floor(2 * Math.PI * r));
                        ring(out, r, m, (k % 2) * Math.PI / m, sx, sz);   // 1つおきに、半分ずらす
                    }
                }
            }
        }
        return out;
    }

    private static void ring(List<double[]> out, double r, int m, double offset, double sx, double sz) {
        for (int k = 0; k < m; k++) {
            double a = offset + 2 * Math.PI * k / m;
            out.add(new double[] {Math.cos(a) * r * sx, Math.sin(a) * r * sz});
        }
    }

    private static long hash(long seed, int index, int salt) {
        long z = seed + (index * 2L + salt) * GOLDEN;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static void markHidden(Entity e, EntityRenderState state) {
        if (HIDDEN.contains(e)) state.setData(HIDDEN_KEY, Boolean.TRUE);
    }
}