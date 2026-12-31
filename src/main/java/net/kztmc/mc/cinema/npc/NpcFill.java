package net.kztmc.mc.cinema.npc;

import java.nio.charset.StandardCharsets;
import java.util.*;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * グループのモードが Fill のとき、いちばん下のNPC(基準)を起点に、メンバーを並べる。
 *   基準の本体 : 描かない(編集画面では赤い輪郭)。その位置のスロットには、複製が入る
 *   2体目以降  : 位置だけ、スロットへ移す(保存の座標は、書き換えない)。位置以外は、そのNPC固有
 *   残りのスロット: メンバーからランダムに選んだ、複製(位置以外は、元のNPC固有。保存しない)
 * 何度呼んでも同じ結果になる(冪等)。
 */
public final class NpcFill {
    private NpcFill() {}

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    /** 描画の情報に付ける印: このNPCは、描かない */
    public static final RenderStateDataKey<Boolean> HIDDEN_KEY = RenderStateDataKey.create(() -> "cinema:fill_hidden");

    /** 描画の情報に付ける印: このNPCの不透明度(0〜1。不透明なら付けない) */
    public static final RenderStateDataKey<Float> OPACITY_KEY = RenderStateDataKey.create(() -> "cinema:opacity");

    /** memberId が null でなければ、そのスロットには、本物のNPC(2体目以降)が入る。null なら複製 */
    private record Slot(int index, long cell, double x, double z, UUID templateId, UUID cloneId, UUID memberId,
                        boolean removed) {}

    /** 形の中の位置。cell は、数を変えても変わらない番号(線: i / 四角: 行<<32 | i / 円: 輪<<32 | i、中心は -1) */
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
        final Set<UUID> blockClones = new HashSet<>();   // ブロックNPCの複製(エンティティではなく、BlockProps が描く)
        final Map<Long, RandomSkins.Search> searches = new HashMap<>();   // ランダムなスキンを探している位置
        long searchAfter;   // 見つからなかったとき、次に探してよい時刻(ミリ秒)

        void cancelSearches() {
            searches.values().forEach(RandomSkins.Search::cancel);
            searches.clear();
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Set<Entity> OWNED = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final Map<Entity, UUID> HIDDEN = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<UUID, double[]> ARRANGED = new HashMap<>();   // 2体目以降 → { x, y, z }
    private static final Set<UUID> HIDDEN_BLOCKS = new HashSet<>();   // 描かないブロックのNPC(基準・削除した位置)
    private static final Set<Entity> REMOVED = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private static final Map<UUID, UUID> SOURCE = new HashMap<>();   // 複製のID → 元のNPCのID(エンティティ・ブロックとも)

    private static UUID selectedGroup;
    private static Long selectedCell;
    private static Entity selectedEntity;
    private static UUID selectedMember;   // 選んでいる本物のNPC(2体目以降)

    /** 複製(と、その当たり判定の部位)か。NpcManager#isNpc が使う */
    public static boolean owns(Entity e) {
        return OWNED.contains(e);
    }

    /** 複製なら、元のNPCのID。複製でなければ、そのまま返す */
    public static UUID sourceOf(UUID id) {
        return SOURCE.getOrDefault(id, id);
    }

    /** このNPCから作った複製の、エンティティ(リムライト・cut の型を塗るとき用) */
    public static List<Entity> cloneEntities(UUID npc) {
        List<Entity> out = new ArrayList<>();
        for (State st : STATES.values()) {
            for (Clone c : st.clones.values()) {
                if (c.entity != null && c.slot.templateId().equals(npc)) out.add(c.entity);
            }
        }
        return out;
    }

    /** このブロックNPCから作った複製のID */
    public static List<UUID> cloneBlocks(UUID npc) {
        List<UUID> out = new ArrayList<>();
        for (State st : STATES.values()) {
            for (UUID id : st.blockClones) {
                if (npc.equals(SOURCE.get(id))) out.add(id);
            }
        }
        return out;
    }

    /** 描かない基準の本体か */
    public static boolean isHiddenBase(Entity e) {
        return HIDDEN.containsKey(e);
    }

    /** 描かない基準の本体なら、そのグループのID。違えば null(赤い輪郭を出すかの判定に使う) */
    public static UUID groupOfHiddenBase(Entity e) {
        return HIDDEN.get(e);
    }

    /** 描かないブロックのNPCか(Fill の基準・削除した位置の本物)。BlockProps が描画で使う */
    public static boolean isHiddenBlock(UUID id) {
        return HIDDEN_BLOCKS.contains(id);
    }

    public static void markHidden(Entity e, EntityRenderState state) {
        if (HIDDEN.containsKey(e) || REMOVED.contains(e) || NpcManager.isHiddenEntity(e)) state.setData(HIDDEN_KEY, Boolean.TRUE);
        float opacity = NpcManager.opacityOfEntity(e);
        if (opacity < 1f) state.setData(OPACITY_KEY, opacity);
    }

    /** 2体目以降の本物のNPCには、スロットの位置をかぶせる(保存の定義は、そのまま)。NpcManager#applyState の先頭から呼ぶ */
    static NpcData arrange(NpcData d) {
        double[] p = ARRANGED.get(d.id());
        if (p == null || CameraNpc.isCamera(d)) return d;
        NpcData out = d.withCoords(p[0], p[1], p[2]);
        if (!Double.isNaN(p[3])) {   // 一点を向く(保存の向きは、書き換えない)
            float yaw = (float) p[3];
            out = out.withTransform(p[0], p[1], p[2], yaw, d.xRot(), yaw, yaw);
        }
        return out;
    }

    /** 配置するスロットの数(右パネルの表示用) */
    public static int count(UUID groupId) {
        State st = STATES.get(groupId);
        return st == null ? 0 : st.slots.size();
    }

    /** レベルが変わったとき・接続のとき */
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

    // ================= 毎tick =================

    public static void refresh(ClientLevel level) {
        int stopped = NpcGroups.takeNotice();   // 数が多すぎて止めた Fill を、チャットで知らせる
        net.minecraft.client.player.LocalPlayer me = net.minecraft.client.Minecraft.getInstance().player;
        if (stopped > 0 && me != null) {
            me.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    net.kztmc.mc.cinema.ui.core.Tr.get("cinema.ui.group.fill.notice", NpcGroups.FILL_LIMIT, stopped)));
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
            if (g.mode() != NpcGroups.Mode.FILL || NpcGroups.isIgnored(g.id()) || g.isFillSuspended()) continue;   // Fill・Ride のグループの中のグループは、無視(Normal の中なら、そのまま)
            List<NpcData> members = membersOf(g.id());
            if (members.isEmpty()) continue;
            NpcData base = members.getLast();   // 一覧のいちばん後ろ(下)が基準
            if (!base.dimension().equals(dim)) continue;

            alive.add(g.id());
            if (NpcData.BLOCK.equals(base.kind())) HIDDEN_BLOCKS.add(base.id());   // ブロックの基準も、描かない(複製が入る)
            Entity baseEntity = NpcManager.entityOf(base.id());
            if (baseEntity != null) {   // 基準の本体は、描かない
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
                st.slots = layout(g.id(), f, members, base);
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
        // 選んでいるクローン・本物のNPCの、実体(描画の輪郭用)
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
            if (selectedEntity == null) {   // 消えた(削除・しきい値などで)
                selectedGroup = null;
                selectedCell = null;
                selectedMember = null;
            }
        }
        // 2体目以降の位置が変わった(または、並びから外れた)NPCに、反映し直す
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

    // ================= 一人ずつ違うスキン =================

    /** スキンがまだ決まっていないプレイヤーの複製の分を、探し始める。決まったものは、グループの設定に保存する */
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
        if (name == null) {   // 通信できない: 少し待ってから、もう一度探す
            st.searchAfter = System.currentTimeMillis() + 60_000;
            return;
        }
        NpcGroups.Group g = NpcGroups.find(groupId);
        if (g == null || !g.fill().randomSkins) return;
        NpcGroups.Fill f = g.fill();
        if (f.skins.containsValue(name) || f.chosen.containsValue(name)) return;   // かぶった: 次の tick で、探し直す
        f.skins.put(cell, name);   // 自動の割り当てなので、「元に戻す」の履歴には入れない
        NpcManager.markDirty();
    }

    /** スキンを探している残りの人数 */
    public static int searchingSkins(UUID groupId) {
        State st = STATES.get(groupId);
        return st == null ? 0 : st.searches.size();
    }

    /** 自動で割り当てたスキンを、全員分選び直す(個別に選んだものは、そのまま) */
    public static void rerollSkins(UUID groupId) {
        State st = STATES.get(groupId);
        if (st != null) st.searchAfter = 0;
        NpcGroups.updateFill(groupId, f -> f.skins.clear());
    }

    /** 選んでいる1人のスキンのユーザー名(なければ空)。プレイヤーを選んでいなければ null */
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

    /** 選んでいる1人のスキンを決める。空なら、個別の指定をやめる */
    public static void setSelectedSkin(UUID groupId, String name) {
        if (selectedSkin(groupId) == null) return;
        if (selectedMember != null) NpcManager.setSkin(selectedMember, name);
        else setChosen(groupId, selectedCell, name);
    }

    /** 選んでいる1人だけ、ランダムに選び直す。見つかったら(null なら見つからない)、after を呼ぶ */
    public static void rerollSelected(UUID groupId, java.util.function.Consumer<String> after) {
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

    // ================= 複製の出し入れ =================

    private static void sync(ClientLevel level, State st, List<NpcData> members, NpcData base, String dim,
                             Map<UUID, double[]> arranged, NpcGroups.Fill f) {
        Map<UUID, NpcData> byId = new HashMap<>();
        for (NpcData m : members) byId.put(m.id(), m);

        Set<UUID> wanted = new HashSet<>();
        Set<UUID> wantedBlocks = new HashSet<>();
        for (Slot s : st.slots) {
            if (s.memberId() != null) {   // 本物のNPC: 位置を決める。削除した位置では、描かない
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

            if (NpcData.BLOCK.equals(tpl.kind())) {   // ブロック: エンティティを作らず、描画だけ(毎tick、位置と元の編集に追従)
                Clone old = st.clones.remove(s.cloneId());   // 前は、別の種類だった
                if (old != null) remove(old);
                wantedBlocks.add(s.cloneId());
                SOURCE.put(s.cloneId(), s.templateId());
                BlockProps.sync(level, def);
                continue;
            }

            Clone c = st.clones.get(s.cloneId());
            if (c != null && (!c.slot.templateId().equals(s.templateId()) || c.entity.isRemoved()
                    || !c.applied.skin().equals(def.skin()))) {
                remove(c);                      // 種類・スキンが変わった: 作り直す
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
                NpcManager.own(e, s.templateId());   // 透明度・非表示・リムライトは、元のNPCのものを使う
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

    /** 位置だけ、スロットのもの。向きは、一点を向くときだけ、注視点のほう。それ以外は、元のNPC固有 */
    private static NpcData defOf(NpcData tpl, double y, Slot s, String dim, Float yaw) {
        float rot = yaw != null ? yaw : tpl.yRot();
        float head = yaw != null ? yaw : tpl.headYRot();
        float body = yaw != null ? yaw : tpl.bodyYRot();
        return tpl.withId(s.cloneId()).withDimension(dim)
                .withTransform(s.x(), y, s.z(), rot, tpl.xRot(), head, body);
    }

    /** (x, z) から注視点を見たときの、横の向き。一点を向かない・注視点と同じ位置なら null */
    private static Float lookYaw(NpcGroups.Fill f, double x, double z) {
        if (!f.lookAt) return null;
        double dx = f.lookX - x;
        double dz = f.lookZ - z;
        if (dx * dx + dz * dz < 1.0E-6) return null;
        return net.minecraft.util.Mth.wrapDegrees(
                (float) (net.minecraft.util.Mth.atan2(dz, dx) * 57.29577951308232) - 90.0f);
    }

    // ================= 配置の計算 =================
    private static List<Slot> layout(UUID groupId, NpcGroups.Fill f, List<NpcData> members, NpcData base) {
        List<Local> local = shape(f);
        double yaw = Math.toRadians(base.yRot());
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);

        // 2体目以降: 基準の1つ上から、上へ
        List<UUID> others = new ArrayList<>();
        for (int i = members.size() - 2; i >= 0; i--) {
            if (members.get(i).dimension().equals(base.dimension())) others.add(members.get(i).id());
        }

        // mob ごとの出現確率(重み)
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
            boolean baseSpot = i == 0 && Math.hypot(p.x(), p.z()) < 0.05;   // 基準の位置(複製が入る)
            double x = base.x() + p.x() * cos - p.z() * sin;
            double z = base.z() + p.x() * sin + p.z() * cos;
            if (f.snap) {   // 近くの .5(ブロックの中心)へ
                int bx = (int) Math.floor(x);
                int bz = (int) Math.floor(z);
                if (!used.add(((long) bx << 32) ^ (bz & 0xFFFFFFFFL))) continue;   // 同じブロックは、1つだけ
                x = bx + 0.5;
                z = bz + 0.5;
            }

            UUID member = !baseSpot && next < others.size() ? others.get(next++) : null;
            boolean gone = f.removed.contains(p.cell());   // 個別に削除した位置
            UUID template;
            if (member != null) {
                template = member;   // 本物のNPCは、確率・非表示に関係なく出る。削除した位置では、描かないだけ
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

    // ================= クローンの個別削除 =================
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
            if (c.entity == null) continue;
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
        for (Slot s : st.slots) {   // 本物のNPC(2体目以降)。削除済みの位置は、選べない
            if (s.memberId() == null || s.removed()) continue;
            Entity e = NpcManager.entityOf(s.memberId());
            if (e == null) continue;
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

    /** 画面に出していないエンティティか(Fill の基準の本体・削除した位置・非表示) */
    static boolean isNotDrawn(Entity e) {
        return HIDDEN.containsKey(e) || REMOVED.contains(e) || NpcManager.isHiddenEntity(e);
    }

    /** 視線に当たった複製。distance は、始点からの距離の2乗 */
    record CloneHit(UUID groupId, double distance) {}

    /** すべての Fill の複製から、視線にいちばん近いものを探す。なければ null */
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

    /** 選んでいるのが本物のNPC(2体目以降)なら、そのID。クローンなら null(削除は、確認ダイアログを通す) */
    public static UUID selectedMember() {
        return selectedMember;
    }

    /** 選んでいるクローンの輪郭を出すか(編集中の、選んでいるグループのものだけ) */
    public static boolean isSelectedClone(Entity e) {
        return e == selectedEntity && selectedGroup != null && selectedGroup.equals(NpcGroups.selectedId());
    }

    /** 選んでいるクローンを削除する(保存される)。選んでいなければ false */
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

    /** スロットごとに決まる、0 以上 1 未満の乱数(シードと番号で固定) */
    private static double rand01(long seed, int index, int salt) {
        return (hash(seed, index, salt) >>> 11) * 0x1.0p-53;
    }
    /** 基準を (0, 0) とした、形ごとのスロットの座標。先頭(0番)が、基準の位置 */
    private static List<Local> shape(NpcGroups.Fill f) {
        List<Local> out = new ArrayList<>();
        double sx = f.spacingX;
        double sz = f.spacingZ;
        int nx = Math.max(1, f.count);
        int nz = Math.max(1, f.countZ);
        switch (f.shape) {
            case LINE -> {   // 基準が端
                for (int i = 0; i < nx; i++) out.add(new Local(i * sx, 0, i));
            }
            case RECT -> {   // 基準が角
                for (int j = 0; j < nz; j++) {
                    for (int i = 0; i < nx; i++) {
                        if (f.hollow && i != 0 && j != 0 && i != nx - 1 && j != nz - 1) continue;
                        out.add(new Local(i * sx, j * sz, ((long) j << 32) | i));
                    }
                }
            }
            case CIRCLE -> {   // 基準が中心
                double r0 = Math.max(0.1, f.radius);
                int n = Math.max(1, f.count);
                if (!f.hollow) out.add(new Local(0, 0, -1L));   // 中空のときは、中心のスロットがない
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

    /** 2体目以降で、位置をスロットが決めているNPCか(位置の欄を無効にする) */
    public static boolean isArranged(UUID npc) {
        return ARRANGED.containsKey(npc) && !CameraNpc.isCamera(npc);
    }
}