package net.kztmc.mc.cinema.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.core.Tr;

/**
 * NPCのグループ(一覧で、まとめて開閉できる入れ物)。
 * NpcData の保存形式は変えずに、別のファイル(config/cinema/<ワールド名>.groups.json)へ保存する。
 * 一覧の並びは、グループ(作った順)→ グループに入っていないNPC。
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
        private boolean fillSuspended;   // 数が多すぎるので、Fill を生成していない
        private boolean fillApproved;    // 解除した(次からは、止めない)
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

        /** Fill の複製を生成していないか(数が上限を超えていて、止めている) */
        public boolean isFillSuspended() { return fillSuspended; }

        /** 一覧・パネルに出す名前(空なら「グループ」) */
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
        Map<String, String> members = new HashMap<>();   // NPCのID -> グループのID
        Map<String, String> parents = new HashMap<>();   // 入れ子のグループのID -> 親のグループのID
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<Group> GROUPS = new ArrayList<>();
    private static final Map<UUID, UUID> MEMBER_OF = new HashMap<>();
    private static final Map<UUID, UUID> PARENT_OF = new HashMap<>();   // グループ → 親のグループ(入れ子)

    public static final int MAX_DEPTH = 1;

    // ---- 読み取り ----

    public static List<Group> groups() {
        return List.copyOf(GROUPS);
    }

    public static Group find(UUID id) {
        for (Group g : GROUPS) {
            if (g.id.equals(id)) return g;
        }
        return null;
    }

    /** NPCが入っているグループ。入っていなければ null */
    public static Group groupOf(UUID npc) {
        UUID group = MEMBER_OF.get(npc);
        return group == null ? null : find(group);
    }

    /** 親のグループ。入れ子でなければ null */
    public static Group parentOf(UUID group) {
        UUID p = PARENT_OF.get(group);
        return p == null ? null : find(p);
    }

    /** 入れ子の深さ(いちばん外 = 0) */
    public static int depthOf(UUID group) {
        int d = 0;
        UUID cur = PARENT_OF.get(group);
        while (cur != null && d < 16) {
            d++;
            cur = PARENT_OF.get(cur);
        }
        return d;
    }

    /** 直下の子グループ(並びは、グループの並び) */
    public static List<Group> childrenOf(UUID parent) {
        List<Group> out = new ArrayList<>();
        for (Group g : GROUPS) {
            if (parent.equals(PARENT_OF.get(g.id))) out.add(g);
        }
        return out;
    }

    /** 子・孫すべて(浅い順) */
    public static List<Group> descendantsOf(UUID parent) {
        List<Group> out = new ArrayList<>();
        for (Group c : childrenOf(parent)) {
            out.add(c);
            out.addAll(descendantsOf(c.id));
        }
        return out;
    }

    /** group は、ancestor の子孫か */
    public static boolean isDescendant(UUID group, UUID ancestor) {
        UUID cur = PARENT_OF.get(group);
        int guard = 0;
        while (cur != null && guard++ < 16) {
            if (cur.equals(ancestor)) return true;
            cur = PARENT_OF.get(cur);
        }
        return false;
    }

    /** 外側(親・祖先)に、モードが NORMAL 以外(Fill・Ride)のグループがあるか。あれば、このグループのモードは、無視される */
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

    /** child を parent の中へ入れられるか(null は、いちばん外へ出す = 常に可)。深さの上限・自分や子孫の中への入れ子は不可 */
    public static boolean canNest(UUID child, UUID parent) {
        if (find(child) == null) return false;
        if (parent == null) return true;
        if (find(parent) == null || child.equals(parent) || isDescendant(parent, child)) return false;
        return depthOf(parent) + 1 + height(child) <= MAX_DEPTH;
    }

    /** child を、parent の子にする(null で、いちばん外へ)。できなければ false */
    public static boolean setParent(UUID child, UUID parent) {
        if (!canNest(child, parent)) return false;
        if (java.util.Objects.equals(PARENT_OF.get(child), parent)) return true;   // 変わらない
        NpcManager.recordChange();
        if (parent == null) PARENT_OF.remove(child);
        else PARENT_OF.put(child, parent);
        NpcManager.markDirty();
        return true;
    }

    public static String nextDefaultName() {
        return Tr.get("cinema.ui.npc.group") + " " + (GROUPS.size() + 1);
    }

    // ---- 変更(どれも、保存の対象にする) ----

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
        NpcManager.recordText(id, "groupname");   // 1文字ごとではなく、同じ欄への入力は、ひとまとまり
        g.name = next;
        NpcManager.markDirty();
    }

    public static void setOpen(UUID id, boolean open) {
        Group g = find(id);
        if (g == null) return;
        g.open = open;
        NpcManager.markDirty();
    }

    /** グループを消す。入っていたNPCは、消さずに、グループの外へ出る */
    public static void remove(UUID id) {
        if (find(id) != null) NpcManager.recordChange();
        UUID grand = PARENT_OF.get(id);
        for (Map.Entry<UUID, UUID> en : PARENT_OF.entrySet()) {   // 子グループは、ひとつ外へ出る
            if (id.equals(en.getValue())) en.setValue(grand);
        }
        PARENT_OF.values().removeIf(java.util.Objects::isNull);
        PARENT_OF.remove(id);
        GROUPS.removeIf(g -> g.id.equals(id));
        MEMBER_OF.values().removeIf(id::equals);
        if (id.equals(selectedGroup)) selectedGroup = null;
        NpcManager.markDirty();
    }

    /** NPCを、グループへ入れる。group が null(または存在しない)なら、グループの外へ出す */
    public static void assign(UUID npc, UUID group) {
        UUID next = group == null || find(group) == null ? null : group;
        if (java.util.Objects.equals(MEMBER_OF.get(npc), next)) return;
        NpcManager.recordChange();
        if (next == null) MEMBER_OF.remove(npc);
        else MEMBER_OF.put(npc, group);
        NpcManager.markDirty();
    }

    public static void forgetNpc(UUID npc) {
        for (Group g : GROUPS) g.fill.mobs.remove(npc);
        if (MEMBER_OF.remove(npc) != null) NpcManager.markDirty();
    }

    /** 複製: 同じグループへ入れる */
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

    // ---- 元に戻す用の写し ----

    /** ある時点の、全グループの設定・所属・入れ子 */
    record Memento(List<GroupData> groups, Map<UUID, UUID> members, Map<UUID, UUID> parents) {}

    static Memento snapshot() {
        List<GroupData> groups = new ArrayList<>();
        for (Group g : GROUPS) groups.add(toData(g));
        return new Memento(groups, Map.copyOf(MEMBER_OF), Map.copyOf(PARENT_OF));
    }

    /** 写しの状態に戻す。一覧での開閉は、編集ではないので、いまのまま */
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

    // ---- 保存と読み込み ----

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
                    // 壊れたIDは、飛ばす
                }
            }
            if (data.parents != null) {
                data.parents.forEach((child, parent) -> {
                    try {
                        UUID c = UUID.fromString(child);
                        UUID p = UUID.fromString(parent);
                        if (find(c) != null && find(p) != null && !c.equals(p)) PARENT_OF.put(c, p);
                    } catch (IllegalArgumentException ignored) {
                        // 壊れたIDは、飛ばす
                    }
                });
            }
            data.members.forEach((npc, group) -> {
                try {
                    MEMBER_OF.put(UUID.fromString(npc), UUID.fromString(group));
                } catch (IllegalArgumentException ignored) {
                    // 壊れたIDは、飛ばす
                }
            });
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", path, ex);
            NpcStorage.keepBroken(path);
        }
    }

    /** 保存形式(GroupData)から、グループを作る。idMap があれば、NPCのIDを付け替える(読み込み用) */
    private static Group readGroup(GroupData gd, UUID id, Map<UUID, UUID> idMap) {
        Group g = new Group(id, gd.name == null ? "" : gd.name);
        g.open = gd.open;
        g.fillSuspended = gd.suspended;
        g.fillApproved = gd.approved;
        try {
            if (gd.mode != null) g.mode = Mode.valueOf(gd.mode);
        } catch (IllegalArgumentException ignored) {
            // 知らないモードは、NORMAL のまま
        }

        if (gd.fill != null) {
            Fill f = g.fill;
            try {
                f.shape = FillShape.valueOf(gd.fill.shape);
            } catch (IllegalArgumentException | NullPointerException ignored) {
                // 知らない形は、線のまま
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
                        if (idMap != null) npc = idMap.get(npc);   // 読み込み: 新しいIDへ付け替える
                        if (npc != null) f.mobs.put(npc, m);
                    } catch (IllegalArgumentException ignored) {
                        // 壊れたIDは、飛ばす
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

    /** 書き出し用: グループの設定(名前・モード・複製の設定)。メンバーは含まない */
    public static com.google.gson.JsonElement toJson(UUID groupId) {
        Group g = find(groupId);
        return g == null ? null : GSON.toJsonTree(toData(g));
    }

    /** 読み込み・複製用: 新しいグループを足す。trusted でなければ(ほかの人のファイルなど)、上限の「解除済み」の印は引き継がない。idMap(元のNPCのID → 新しいID)で、複製の設定のNPCを付け替える。メンバーは、呼び出し側が assign する */
    public static Group importJson(com.google.gson.JsonElement json, Map<UUID, UUID> idMap, boolean trusted) {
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
        if (GROUPS.isEmpty() && !Files.exists(path)) return;   // グループを使っていないワールドには、ファイルを作らない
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


    /** 選択中のグループ。なければ null */
    public static Group selected() {
        Group g = selectedGroup == null ? null : find(selectedGroup);
        if (g == null) selectedGroup = null;
        return g;
    }

    public static UUID selectedId() {
        Group g = selected();
        return g == null ? null : g.id;
    }

    /** グループを選ぶ(null で外す)。NPCの選択は、外れる */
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

    /** グループの並び順を変える。target の前(before = true)または後ろへ。target が null なら、いちばん後ろ */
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


    /** Fill の複製の数の上限。これを超える Fill は、ワールドに入るとき・読み込むときに、生成しない */
    public static final int FILL_LIMIT = 500;

    private static int notice;   // 止めたグループの数(チャットで知らせるまで)

    /** 上限を超える Fill のグループを、生成しない状態にする(まだ解除していないものだけ) */
    private static void checkOversized(Group g) {
        if (g.mode == Mode.FILL && !g.fillApproved && !g.fillSuspended && g.fill.estimate() > FILL_LIMIT) {
            g.fillSuspended = true;
            notice++;
        }
    }

    /** ワールドに入るとき: 全グループを調べる */
    public static void suspendOversized() {
        for (Group g : GROUPS) checkOversized(g);
    }

    static void requeueNotice(int n) {
        notice += n;
    }

    /** 止めたことを知らせる数を取り出す(取り出すと 0 に戻る) */
    public static int takeNotice() {
        int n = notice;
        notice = 0;
        return n;
    }

    /** Fill の生成を、止める・解除する。解除したものは、次からは止めない */
    public static void setFillSuspended(UUID id, boolean suspended) {
        Group g = find(id);
        if (g == null) return;
        NpcManager.recordChange();
        g.fillSuspended = suspended;
        if (!suspended) g.fillApproved = true;
        NpcManager.markDirty();
    }

    /** Fill モードの設定 */
    public static final class Fill {
        /** 生成される複製の数のおおよそ(生成せずに、数だけ求める) */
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
        public boolean linked = true;   // 間隔 X・Z のロック
        public int count = 5;           // 線・円: 数 / 四角: 横
        public int countZ = 5;          // 四角: 縦
        public double radius = 3.0;     // 円: 半径
        public boolean hollow;
        public boolean snap;
        public long seed = 1L;
        public int hidden;   // 非表示の割合(%)。複製のスロットのうち、何も出さない割合
        public double jitterX;        // ズレ(X)
        public double jitterZ;        // ズレ(Z)
        public final Map<UUID, MobFill> mobs = new HashMap<>();
        /** 設定がなければ、初期値(保存はしない) */
        public MobFill mobOf(UUID npc) {
            MobFill m = mobs.get(npc);
            return m != null ? m : new MobFill();
        }
        public final java.util.Set<Long> removed = new java.util.HashSet<>();   // 個別に削除したクローンの位置(cell)
        public boolean randomSkins;   // プレイヤーの複製を、一人ずつ違うスキンにする
        public final Map<Long, String> skins = new HashMap<>();    // 位置(cell)→ 自動で割り当てたスキンのユーザー名
        public final Map<Long, String> chosen = new HashMap<>();   // 位置(cell)→ 個別に選んだスキン(自動より優先)

        /** この位置のプレイヤーのスキン。null なら、元のNPCと同じ */
        public String skinAt(long cell) {
            String name = chosen.get(cell);
            return name != null || !randomSkins ? name : skins.get(cell);
        }

        public boolean lookAt;      // 一点を向く
        public double lookX;        // 注視点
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

    /** フィルでの、mob(メンバー)ごとの設定 */
    public static final class MobFill {
        public int weight = 100;      // 出現確率(メンバー間の比率
    }

    private static class MobData {
        int weight = 100;
    }

    public static void updateMob(UUID groupId, UUID npc, java.util.function.Consumer<MobFill> change) {
        Group g = find(groupId);
        if (g == null) return;
        NpcManager.recordChange();
        change.accept(g.fill.mobs.computeIfAbsent(npc, k -> new MobFill()));
        NpcManager.markDirty();
    }

    public static void updateFill(UUID id, java.util.function.Consumer<Fill> change) {
        Group g = find(id);
        if (g == null) return;
        NpcManager.recordChange();
        change.accept(g.fill);
        NpcManager.markDirty();
    }

    public static double clampSpacing(double v) {
        return Math.clamp(v, -100, 100);
    }

    /** 間隔の変更(axis: 0=X, 1=Z)。ロック中は、変えた軸の変化の割合を、もう一方にもかける */
    public static void setSpacing(UUID id, int axis, double value) {
        updateFill(id, f -> {
            double v = clampSpacing(value);
            double old = axis == 0 ? f.spacingX : f.spacingZ;
            if (f.linked && old != 0 && v != 0 && (old < 0) == (v < 0)) {
                double ratio = v / old;
                f.spacingX = clampSpacing(f.spacingX * ratio);
                f.spacingZ = clampSpacing(f.spacingZ * ratio);
            } else {
                f.linked = false;   // 割合が決まらない(0・符号の反転): ロックを外して、その軸だけ変える
                if (axis == 0) f.spacingX = v;
                else f.spacingZ = v;
            }
        });
    }
}