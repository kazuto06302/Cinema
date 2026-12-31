package net.kztmc.mc.cinema.npc;

import com.mojang.authlib.GameProfile;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.*;
import net.kztmc.mc.cinema.ui.panel.world.WorldSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/**
 * NPC定義(NpcData)を保持し、クライアントのレベルに偽エンティティとして出し入れする。
 * 定義が本体、エンティティは使い捨て。チャンクのアンロード/ディメンション移動で消えても
 * 条件が揃えば tick で再スポーンする。
 */
public final class NpcManager {
    private static final List<NpcData> DEFS = new ArrayList<>();
    private static final Map<UUID, Entity> LIVE = new HashMap<>();
    /** エンティティ(と、その部品) → NPCのID。Fill の複製は、元のNPCのID。描画のたびに全NPCを調べずに済むように持つ */
    private static final Map<Entity, UUID> OWNERS = Collections.synchronizedMap(new IdentityHashMap<>());
    /** NPCのID → DEFS の中の位置の控え。ずれていたら、find が探し直す */
    private static final Map<UUID, Integer> INDEX = new java.util.concurrent.ConcurrentHashMap<>();

    private static ClientLevel liveLevel;
    private static HolderLookup.Provider registries;
    private static String worldKey;
    private static boolean dirty;
    private static int saveCooldown;
    private static UUID selected;
    public static final String LOCK = "locked";
    public static final String RIM_ON = "rimon";   // リムライトを使うか(1 = 使う)
    public static final String RIM = "rim";   // リムライトの白さ(0〜100。0 = 出ない。無いときは 100)
    public static final String RIM_RANGE = "rimrange";   // リムライトの範囲(0〜100)
    public static final String RIM_TAPER = "rimtaper";   // リムライトの先細り(0〜200。端へいくほど細くする量。100 を超えると、途中で消える)
    public static final String RIM_BLUR = "rimblur";   // リムライトのぼかし量(0〜100)
    public static final String RIM_COLOR = "rimcolor";   // リムライトの色(0xRRGGBB。無いときは白)
    public static final String RIM_GLOW = "rimglow";   // リムライトの光の広がりの強さ(0〜100。0 は、なし。初期値 15)
    public static final String RIM_GLOW_WIDTH = "rimglowwidth";   // 広がる幅(0〜100)
    public static final String RIM_ANGLE = "rimangle";   // リムライトの向き(度。画面で、右 = 0、上 = 90)
    public static final String OPACITY = "opacity";   // 透明度(0〜100。100 = 不透明。無いときも 100)
    public static final String HIDE = "hidden";   // 非表示(1 = 描かない・出さない)

    private static int nextEntityId = 0x40000000;
    private static boolean transientApply;   // 複製の反映中は、Ride の積み直しをしない

    private static final Set<EntityRenderState> NPC_STATES = Collections.newSetFromMap(new IdentityHashMap<>());

    private NpcManager() {}

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            leave();   // 前のワールドの片付けが、まだなら、先に済ませる(未保存の変更も、ここで書く)
            registries = handler.registryAccess();
            worldKey = NpcStorage.worldKey(client);
            SkinResolver.retryAll();   // あきらめたスキンを、もう一度試す
            DEFS.clear();
            DEFS.addAll(NpcStorage.load(worldKey, registries));
            NpcTexts.load(worldKey);
            NpcGroups.load(worldKey);
            net.kztmc.mc.cinema.ui.panel.world.RenderToggles.loadWorld(worldKey);   // 描画のオン/オフは、ワールドごと
            net.kztmc.mc.cinema.ui.panel.world.FaceLines.loadWorld(worldKey);   // 面の上の線も、ワールドごと
            WorldSettings.resetHistory();
            clearHistory();   // 前のワールドの、元に戻す・やり直すは、持ち越さない
            NpcGroups.suspendOversized();   // 数が多すぎる Fill は、生成しない
            LIVE.clear();
            OWNERS.clear();
            NpcFill.reset();
            BlockProps.reset();
            CrackNpc.reset();
            ParticleNpc.reset();
            net.kztmc.mc.cinema.CinemaTools.reset();
            SceneFreeze.clearRegistry();
            liveLevel = null;
            selected = null;
            Cinema.LOGGER.info("Loaded {} NPC(s) for {}", DEFS.size(), worldKey);
            net.kztmc.mc.cinema.ui.panel.MissingModsScreen.joined(hasNpc());   // Sodium・Iris がなければ、警告を出す
        });
        // 切断のイベント(DISCONNECT)は、通信のスレッドから呼ばれるので、使わない。片付けは、tick でワールドが無くなったのを見て行う
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {   // ワールドに入ったまま、ゲームを終わるとき
            if (dirty) saveNow();
            net.kztmc.mc.cinema.ui.panel.world.WorldSettings.saveIfDirty();   // ワールド設定・面の線も
        });
        ClientTickEvents.END_CLIENT_TICK.register(NpcManager::tick);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                SceneFreeze.isFrozenNpc(entity) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    /** ワールドを出たときの片付け(描画のスレッドで呼ぶ)。変更があれば、保存してから空にする */
    private static void leave() {
        if (worldKey == null) return;
        if (dirty) saveNow();
        net.kztmc.mc.cinema.ui.panel.world.WorldSettings.saveIfDirty();
        LIVE.clear();
        OWNERS.clear();
        NpcFill.reset();
        BlockProps.reset();
        CrackNpc.reset();
        ParticleNpc.reset();
        net.kztmc.mc.cinema.CinemaTools.reset();
        SceneFreeze.clearRegistry();
        DEFS.clear();
        clearHistory();
        NpcTexts.clear();
        NpcGroups.clear();
        net.kztmc.mc.cinema.ui.panel.world.RenderToggles.leaveWorld();
        net.kztmc.mc.cinema.ui.panel.world.FaceLines.leaveWorld();
        liveLevel = null;
        worldKey = null;
        selected = null;
    }

    // ---- public API ----

    /** レジストリ(NPC の読み書きのコーデックに使う)。ワールドに入っていなければ null */
    public static HolderLookup.Provider registries() {
        return registries;
    }

    public static List<NpcData> defs() {
        return List.copyOf(DEFS);
    }

    public static Optional<NpcData> get(UUID id) {
        return Optional.ofNullable(find(id));
    }

    private static NpcData find(UUID id) {
        if (id == null) return null;
        Integer at = INDEX.get(id);
        if (at != null && at < DEFS.size()) {
            NpcData d = DEFS.get(at);
            if (d.id().equals(id)) return d;
        }
        for (int i = 0; i < DEFS.size(); i++) {   // 並びが変わった: 探し直して、控える
            NpcData d = DEFS.get(i);
            if (!d.id().equals(id)) continue;
            INDEX.put(id, i);
            return d;
        }
        INDEX.remove(id);
        return null;
    }

    /** このエンティティ(と部品)は、id のNPCのもの(Fill の複製なら、元のNPCのID) */
    static void own(Entity e, UUID id) {
        OWNERS.put(e, id);
        for (Entity part : EntityIds.subEntities(e)) OWNERS.put(part, id);
    }

    static void disown(Entity e) {
        OWNERS.remove(e);
        for (Entity part : EntityIds.subEntities(e)) OWNERS.remove(part);
    }

    /** このエンティティ(と部品)の、NPCの定義。NPCでなければ null */
    private static NpcData dataOf(Entity e) {
        return find(OWNERS.get(e));
    }

    public static UUID selectedId() {
        return selected;
    }

    /** 枠線を「選択中」の色にするNPC。Cinemaの画面を開いている間だけ(閉じても選択自体は残るので、selectedId とは分ける) */
    public static UUID highlightedId() {
        return Minecraft.getInstance().gui.screen() instanceof net.kztmc.mc.cinema.ui.CinemaScreen ? selected : null;
    }

    public static Optional<NpcData> selectedData() {
        return selected == null ? Optional.empty() : get(selected);
    }

    public static void select(UUID id) {
        selected = id;
        if (id != null) NpcGroups.select(null);
    }

    /** 定点カメラではないNPCが、いるか */
    private static boolean hasNpc() {
        for (NpcData d : DEFS) if (!CameraNpc.isCamera(d)) return true;
        return false;
    }

    public static void add(NpcData data) {
        if (!CameraNpc.isCamera(data) && !hasNpc()) net.kztmc.mc.cinema.ui.panel.MissingModsScreen.request();   // 1体目
        record(null);
        DEFS.add(data);
        selected = data.id();
        NpcGroups.select(null);   // 追加
        dirty = true;
    }

    /** プレイヤーの足元・向かい合う向きにNPCを追加する */
    public static NpcData spawnAtPlayer(String kind, String entityType, String skin) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return null;
        float faceYaw = p.getYRot() + 180f; // プレイヤーの方を向かせる
        NpcData data = NpcData.create(kind, entityType, skin,
                mc.level.dimension().identifier().toString(),
                p.getX(), p.getY(), p.getZ(), faceYaw);
        add(data);
        return data;
    }

    /** 定義を差し替え、生きているエンティティにも即反映する(スライダー操作など) */
    public static void replace(NpcData data) {
        replace(data, null);
    }

    /** 道具で続けて動かすときの差し替え。session が同じあいだは、まとめて1回で元に戻る */
    public static void replace(NpcData data, Object session) {
        for (int i = 0; i < DEFS.size(); i++) {
            if (DEFS.get(i).id().equals(data.id())) {
                NpcData old = DEFS.get(i);
                if (isLocked(old) && isLocked(data) && !old.equals(data)) return;
                if (!old.equals(data)) record(session);
                DEFS.set(i, data);
                if (NpcData.BLOCK.equals(data.kind()) && liveLevel != null) BlockProps.sync(liveLevel, data);
                if (CrackNpc.is(data) && liveLevel != null) CrackNpc.sync(liveLevel, data);
                if (ParticleNpc.is(data) && liveLevel != null) ParticleNpc.sync(liveLevel, data);
                Entity e = LIVE.get(data.id());
                if (e != null && !e.isRemoved()) applyState(e, data);
                dirty = true;
                return;
            }
        }
    }

    /** プレイヤーのスキンを変える(空なら、既定のスキン) */
    public static void setSkin(UUID id, String name) {
        NpcData old = get(id).orElse(null);
        if (old == null || !NpcData.PLAYER.equals(old.kind()) || isLocked(old)) return;
        NpcData data = old.withSkin(name);
        if (data.equals(old)) return;
        replace(data);
        respawn(id);
    }

    /** エンティティ自体を作り直す(種類やスキンを変えたとき用) */
    public static void respawn(UUID id) {
        despawn(id);
    }

    public static void remove(UUID id) {
        if (isLocked(id)) return;
        forceRemove(id);
    }

    /** グループを消す。中のNPCも、すべて消す(ロック中でも) */
    public static void removeGroup(UUID groupId) {
        List<NpcGroups.Group> subs = NpcGroups.descendantsOf(groupId);   // 入れ子のグループ(と、その中のNPC)も、いっしょに消す
        java.util.Set<UUID> ids = new java.util.HashSet<>();
        ids.add(groupId);
        for (NpcGroups.Group s : subs) ids.add(s.id());
        for (NpcData d : List.copyOf(DEFS)) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && ids.contains(g.id())) forceRemove(d.id());
        }
        for (int i = subs.size() - 1; i >= 0; i--) NpcGroups.remove(subs.get(i).id());
        NpcGroups.remove(groupId);
    }

    private static void forceRemove(UUID id) {
        if (get(id).isPresent()) record(null);
        DEFS.removeIf(d -> d.id().equals(id));
        NpcTexts.remove(id);
        NpcGroups.forgetNpc(id);
        despawn(id);
        if (id.equals(selected)) selected = null;
        dirty = true;
        NpcRides.refresh();
    }

    /** 定義の状態を、生きているエンティティへかけ直す(Ride から降りたNPCを、元の座標へ戻す) */
    static void reapply(UUID id) {
        NpcData d = get(id).orElse(null);
        Entity e = LIVE.get(id);
        if (d != null && e != null && !e.isRemoved()) applyState(e, d);
    }

    // ---- 元に戻す・やり直す(NPCの追加・削除・並べ替え・設定の変更と、描画パネルの変更。ワールドごとに、20回まで) ----

    private static final int UNDO_MAX = 20;

    /** ある時点の、NPCの定義・選択・グループ(設定・所属・入れ子)・文字の設定・描画パネルの設定 */
    private record Snapshot(List<NpcData> defs, UUID selected, NpcGroups.Memento groups, Map<UUID, Map<String, String>> texts,
                            WorldSettings.State world) {}

    private static final ArrayDeque<Snapshot> UNDO = new ArrayDeque<>();
    private static final ArrayDeque<Snapshot> REDO = new ArrayDeque<>();
    // 「1回の操作」の区切り。ボタンやキーを押すたびに進める(UndoInput の mixin から)。同じ操作のあいだの変更は、ひとつにまとめる
    private static long operation;
    private static long recordedOperation = -1;
    private static Object recordedSession;   // 続けて動かす道具(持ち上げ・追従)で記録したときの目印
    private static boolean restoring;

    private static void clearHistory() {
        UNDO.clear();
        REDO.clear();
        forgetMerge();
    }

    private static void forgetMerge() {
        recordedOperation = -1;
        recordedSession = null;
    }

    /** 新しい操作が始まった。このあとの変更は、前の変更とは別に、元に戻せるようにする */
    public static void beginOperation() {
        operation++;
    }

    /** いまの状態を控えてから変える。このあと文字の設定なども変えるとき、まとめて1回で戻せるように、先に呼ぶ */
    public static void recordOperation() {
        record(null);
    }

    /** 遅れて届いた結果(ランダムなスキンなど)での変更。待っている間の操作とは別に、元に戻せるようにする */
    public static void separately(Runnable change) {
        beginOperation();
        try {
            change.run();
        } finally {
            beginOperation();
        }
    }

    private static int heldButtons;   // いま押されているマウスのボタン(ビットの集まり)
    private static long presses;   // マウスを押した回数

    /** マウスのボタンを押した・離した。押したときは、新しい操作にする */
    public static void mouseButton(int button, boolean down) {
        int bit = 1 << (button & 31);
        if (down) {
            heldButtons |= bit;
            presses++;
            beginOperation();
        } else {
            heldButtons &= ~bit;
        }
    }

    /** キーを押した。ドラッグ中(マウスを押している間)の修飾キーなどでは、ドラッグを分けない */
    public static void keyOperation() {
        if (heldButtons == 0) beginOperation();
    }

    private static Snapshot snapshot() {
        Map<UUID, Map<String, String>> texts = new HashMap<>();
        for (NpcData d : DEFS) {
            Map<String, String> t = NpcTexts.snapshot(d.id());
            if (!t.isEmpty()) texts.put(d.id(), t);
        }
        return new Snapshot(List.copyOf(DEFS), selected, NpcGroups.snapshot(), texts, WorldSettings.state());
    }

    /**
     * 変更の直前に呼ぶ。同じ操作(押してから、次に押すまで)の中の2回目以降は、記録しない。
     * session は、途中でキーを押しても(歩いても)ひとまとまりにする道具用。ふつうの変更は null
     */
    private static void record(Object session) {
        if (restoring || worldKey == null) return;
        if (recordedSession == null && operation == recordedOperation) return;
        if (session != null && session.equals(recordedSession)) return;
        UNDO.addLast(snapshot());
        while (UNDO.size() > UNDO_MAX) UNDO.removeFirst();
        REDO.clear();   // 新しい操作をしたら、やり直しは使えなくなる
        recordedOperation = operation;
        recordedSession = session;
    }

    /** グループの変更の直前に呼ぶ(NPCの変更と同じく、1回の操作は、ひとつにまとめる) */
    static void recordChange() {
        record(null);
    }

    /**
     * 文字の設定(名前・ケープなど)を変える直前に呼ぶ。同じ欄への入力は、マウスで別の所を押すまで、ひとまとまり
     * (キーを1文字打つたびに、1回分にしない)
     */
    static void recordText(UUID id, String key) {
        record(id + ":" + key + ":" + presses);
    }

    public static boolean canUndo() {
        return !UNDO.isEmpty();
    }

    public static boolean canRedo() {
        return !REDO.isEmpty();
    }

    /** ひとつ前の状態に戻す。戻せたら true */
    public static boolean undo() {
        if (UNDO.isEmpty() || worldKey == null) return false;
        REDO.addLast(snapshot());
        while (REDO.size() > UNDO_MAX) REDO.removeFirst();
        restore(UNDO.removeLast());
        return true;
    }

    /** 戻したものを、やり直す。やり直せたら true */
    public static boolean redo() {
        if (REDO.isEmpty() || worldKey == null) return false;
        UNDO.addLast(snapshot());
        while (UNDO.size() > UNDO_MAX) UNDO.removeFirst();
        restore(REDO.removeLast());
        return true;
    }

    private static void restore(Snapshot s) {
        restoring = true;
        try {
            Map<UUID, NpcData> before = new HashMap<>();
            for (NpcData d : DEFS) before.put(d.id(), d);
            Set<UUID> next = new HashSet<>();
            for (NpcData d : s.defs()) next.add(d.id());
            for (UUID id : before.keySet()) {
                if (next.contains(id)) continue;
                despawn(id);   // 戻したことで無くなるNPC
                NpcTexts.remove(id);
            }
            DEFS.clear();
            DEFS.addAll(s.defs());
            for (NpcData d : s.defs()) {
                NpcData old = before.get(d.id());
                if (old == null) {   // 戻ってきたNPC: 文字の設定も戻す(エンティティは、tick で出す)
                    NpcTexts.restore(d.id(), s.texts().getOrDefault(d.id(), Map.of()));
                    continue;
                }
                Map<String, String> texts = s.texts().getOrDefault(d.id(), Map.of());
                boolean textsChanged = !NpcTexts.snapshot(d.id()).equals(texts);
                if (textsChanged) NpcTexts.replaceAll(d.id(), texts);   // ケープ・名前などの文字の設定も戻す
                if (old.equals(d) && !textsChanged) continue;
                if (!old.kind().equals(d.kind()) || !old.entityType().equals(d.entityType()) || !old.skin().equals(d.skin())) {
                    despawn(d.id());   // 種類やスキンが違う: 作り直す(tick で出す)
                    continue;
                }
                if (NpcData.BLOCK.equals(d.kind()) && liveLevel != null) BlockProps.sync(liveLevel, d);
                if (CrackNpc.is(d) && liveLevel != null) CrackNpc.sync(liveLevel, d);
                if (ParticleNpc.is(d) && liveLevel != null) ParticleNpc.sync(liveLevel, d);
                Entity e = LIVE.get(d.id());
                if (e != null && !e.isRemoved()) applyState(e, d);
            }
            NpcGroups.restore(s.groups());   // グループの設定・所属・入れ子(消したグループも戻る)
            selected = s.selected() != null && next.contains(s.selected()) ? s.selected() : null;
            if (selected != null) NpcGroups.select(null);
            NpcRides.refresh();
            WorldSettings.restore(s.world());   // 描画パネルの設定(変わっていなければ、何もしない)
            dirty = true;
        } finally {
            restoring = false;
            forgetMerge();   // このあとの変更は、新しい操作にする
        }
    }

    // ---- tick ----

    private static void tick(Minecraft mc) {
        Cinema.level = mc.level;
        ClientLevel level = Cinema.level;
        if (level == null) {
            leave();
            return;
        }
        if (mc.player == null || worldKey == null) return;

        if (level != liveLevel) { // ディメンション移動/再接続でレベルが別物になった
            LIVE.clear();
            OWNERS.clear();
            NpcFill.reset();
            BlockProps.reset();
            CrackNpc.reset();
            ParticleNpc.reset();
            liveLevel = level;
            SceneFreeze.clearRegistry();
        }

        String dim = level.dimension().identifier().toString();
        for (NpcData def : DEFS) {
            if (NpcData.BLOCK.equals(def.kind())) {   // ブロックは、エンティティにせず、描画だけ
                if (def.dimension().equals(dim)) BlockProps.sync(level, def);
                else BlockProps.remove(def.id());
                continue;
            }
            if (CrackNpc.is(def)) {   // ひび割れは、毎tick入れ直す(入れ直さないと、時間で消える)
                if (def.dimension().equals(dim)) CrackNpc.sync(level, def);
                else CrackNpc.remove(def.id());
                continue;
            }
            if (CameraNpc.isCamera(def) || ImageNpc.is(def) || ModelNpc.is(def) || GuiNpc.is(def)) continue;   // 定点カメラと画像は、エンティティを作らない
            if (ParticleNpc.is(def)) {   // パーティクルも、エンティティにせず、パーティクルを置くだけ
                if (def.dimension().equals(dim)) ParticleNpc.sync(level, def);
                else ParticleNpc.remove(def.id());
                continue;
            }
            if (!def.dimension().equals(dim)) {
                despawn(def.id());
                continue;
            }
            Entity e = LIVE.get(def.id());
            if (e != null && !e.isRemoved()) continue;

            int cx = SectionPos.blockToSectionCoord(def.x());
            int cz = SectionPos.blockToSectionCoord(def.z());
            if (!level.hasChunk(cx, cz)) continue; // チャンクが来たら出す
            spawn(level, def);
        }

        NpcRides.refresh();
        NpcFill.refresh(level);

        if (dirty) {   // 2秒デバウンス: 最初の変更から40tick後にまとめて保存する
            if (saveCooldown <= 0) saveCooldown = 40;
            if (--saveCooldown <= 0) saveNow();
        }
    }

    private static void saveNow() {
        if (worldKey != null && registries != null) {
            NpcStorage.save(worldKey, registries, DEFS);
            NpcTexts.save(worldKey);
            NpcGroups.save(worldKey);
        }
        dirty = false;
        saveCooldown = 0;
    }

    // ---- spawn / despawn ----

    private static void spawn(ClientLevel level, NpcData def) {
        Entity e = createEntity(level, def);
        if (e == null) return;
        nextEntityId = EntityIds.assign(e, nextEntityId);
        SceneFreeze.register(e);   // 先に登録する(時刻の補間値の保存先)
        EntityTweaks.prepare(e);   // 牙など、そのままだと見えないものの対応
        applyState(e, def);        // 時刻などの保存値は、これで上書きされる
        level.addEntity(e);
        Entity old = LIVE.put(def.id(), e);
        if (old != null) disown(old);
        own(e, def.id());
        NpcRides.refresh();
    }

    private static void despawn(UUID id) {
        BlockProps.remove(id);
        CrackNpc.remove(id);
        ParticleNpc.remove(id);
        Entity e = LIVE.remove(id);
        if (e != null) disown(e);
        if (e != null) SceneFreeze.unregister(e);
        if (e != null && liveLevel != null) {
            liveLevel.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
        }
    }

    /** 複製用: LIVE には入れずに、エンティティを出す */
    static Entity spawnTransient(ClientLevel level, NpcData def) {
        Entity e = createEntity(level, def);
        if (e == null) return null;
        nextEntityId = EntityIds.assign(e, nextEntityId);
        SceneFreeze.register(e);
        EntityTweaks.prepare(e);
        applyTransient(e, def);
        level.addEntity(e);
        return e;
    }

    static void applyTransient(Entity e, NpcData d) {
        transientApply = true;
        try {
            applyState(e, d);
        } finally {
            transientApply = false;
        }
    }

    static void despawnTransient(Entity e) {
        SceneFreeze.unregister(e);
        if (liveLevel != null) liveLevel.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
    }

    private static Entity createEntity(ClientLevel level, NpcData def) {
        if (NpcData.BLOCK.equals(def.kind()) || CrackNpc.is(def) || CameraNpc.isCamera(def) || ParticleNpc.is(def) || ImageNpc.is(def) || ModelNpc.is(def) || GuiNpc.is(def)) return null;
        if (NpcData.PLAYER.equals(def.kind())) {
            String name = def.skin().orElse("");
            GameProfile profile = new GameProfile(def.id(), name.isBlank() ? "NPC" : name);
            return new NpcPlayer(level, profile, SkinResolver.forName(name));
        }
        Identifier typeId = Identifier.tryParse(def.entityType());
        Optional<EntityType<?>> type = typeId == null
                ? Optional.empty()
                : BuiltInRegistries.ENTITY_TYPE.getOptional(typeId);
        if (type.isEmpty()) {
            Cinema.LOGGER.warn("Unknown entity type: {}", def.entityType());
            return null;
        }
        return type.get().create(level, EntitySpawnReason.LOAD);
    }

    /** 何度呼んでも同じ結果になる(冪等)ようにしてある。生成時と編集時の両方で使う。 */
    private static void applyState(Entity e, NpcData d) {
        d = NpcFill.arrange(d);
        EntityProfiles.of(e).applyOptions(e, d.options());
        EntityFlags.apply(e, d.options());
        e.setPos(d.x(), d.y(), d.z());
        for (Entity part : EntityIds.subEntities(e)) {
            part.setPos(e.getX(), e.getY(), e.getZ());
            part.setOldPosAndRot();
        }
        e.noPhysics = true;
        e.xo = e.xOld = e.getX();
        e.yo = e.yOld = e.getY();
        e.zo = e.zOld = e.getZ();
        e.setYRot(d.yRot());
        e.setXRot(d.xRot());
        e.yRotO = d.yRot();
        e.xRotO = d.xRot();
        e.setNoGravity(true);

        NpcPose pose = d.npcPose();
        pose.apply(e, EntityProfiles.of(e).poses().contains(NpcPose.SITTING));

        if (e instanceof NpcPlayer player) {
            player.setModelName(d.model().orElse(null));
        }
        if (e instanceof Mob mob) {
            mob.setNoAi(true);
        }
        if (e instanceof LivingEntity living) {
            living.yHeadRot = d.headYRot();
            living.yHeadRotO = d.headYRot();
            living.yBodyRot = d.bodyYRot();
            living.yBodyRotO = d.bodyYRot();
            boolean animalGear = EntityProfiles.of(e).hasAnimalGear();
            var animalLayout = net.kztmc.mc.cinema.entity.AnimalSlots.of(d.entityType());   // 馬・豚・狼など: 動物ごとのスロット
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                living.setItemSlot(slot, animalLayout != null
                        ? net.kztmc.mc.cinema.entity.AnimalSlots.stackFor(d, animalLayout, slot)
                        : stackFor(d, slot, animalGear));
            }
            if (animalLayout != null) net.kztmc.mc.cinema.entity.AnimalSlots.applyChest(e, d, animalLayout);
        }
        EntityProfiles.of(e).applyTransform(e);
        EntityTweaks.applyAnim(e, d.animTickOrDefault(), d.options());
        EntityMotion.apply(e, d.options(), SceneFreeze.partialTickOf(e));
        EntityProfiles.of(e).applyData(e, d);
        EntityRotation.set(e, d.option(EntityRotation.X, 0), d.option(EntityRotation.Z, 0));
        PartEdits.set(e, d);
        if (!transientApply) NpcRides.refresh();
        NpcRides.refresh();
    }

    public static Entity entityOf(UUID id) {
        return LIVE.get(id);
    }

    /**
     * スロットに入れる装備。動物の装備があるモブでは、右パネルの「胴」を動物の胴(BODY)に、「脚」を鞍(SADDLE)に割り当てる。
     * その場合、本物の胴・脚のスロットは使わない。
     */
    private static ItemStack stackFor(NpcData d, EquipmentSlot slot, boolean animalGear) {
        EquipmentSlot source = slot;
        if (animalGear) {
            switch (slot) {
                case BODY -> source = EquipmentSlot.CHEST;
                case SADDLE -> source = EquipmentSlot.LEGS;
                case CHEST, LEGS -> {
                    return ItemStack.EMPTY;
                }
                default -> { }
            }
        }
        ItemStack stack = d.equipment().get(source.getName());
        return stack == null ? ItemStack.EMPTY : stack.copy();
    }

    public static void duplicate(UUID id) {
        get(id).ifPresent(src -> {
            record(null);
            UUID newId = UUID.randomUUID();
            NpcData copy = src.withId(newId).withOption(LOCK, 0).withTransform(src.x() + 1.0, src.y(), src.z(),
                    src.yRot(), src.xRot(), src.headYRot(), src.bodyYRot());
            NpcTexts.copy(id, newId);
            NpcGroups.copyMembership(id, newId);
            add(copy);   // 定義に追加して、選択して、保存対象にする。エンティティは、次の tick で自動で出る
        });
    }

    /** グループを、中のNPC・入れ子のグループごと複製する(位置は、そのまま。名前は「元の名前_copied」)。新しいグループを返す。元の、すぐ後ろに並ぶ */
    public static NpcGroups.Group duplicateGroup(UUID groupId) {
        NpcGroups.Group g = duplicateGroupInner(groupId);
        if (g == null) return null;
        NpcGroups.Group parent = NpcGroups.parentOf(groupId);
        NpcGroups.setParent(g.id(), parent == null ? null : parent.id());
        NpcGroups.move(g.id(), groupId, false);
        return g;
    }

    private static NpcGroups.Group duplicateGroupInner(UUID groupId) {
        NpcGroups.Group src = NpcGroups.find(groupId);
        if (src == null) return null;
        List<NpcData> members = new java.util.ArrayList<>();
        java.util.Map<UUID, UUID> idMap = new java.util.HashMap<>();
        for (NpcData d : DEFS) {
            NpcGroups.Group mg = NpcGroups.groupOf(d.id());
            if (mg != null && mg.id().equals(groupId)) {
                members.add(d);
                idMap.put(d.id(), UUID.randomUUID());
            }
        }
        NpcGroups.Group g = NpcGroups.importJson(NpcGroups.toJson(groupId), idMap, true);
        if (g == null) return null;
        NpcGroups.rename(g.id(), src.displayName() + "_copied");
        for (NpcData d : members) {
            UUID newId = idMap.get(d.id());
            NpcData copy = d.withId(newId).withOption(LOCK, 0);   // 位置は、元と同じ(重ねる)
            NpcTexts.copy(d.id(), newId);
            add(copy);
            NpcGroups.assign(newId, g.id());
        }
        for (NpcGroups.Group child : NpcGroups.childrenOf(groupId)) {
            NpcGroups.Group sub = duplicateGroupInner(child.id());
            if (sub != null) NpcGroups.setParent(sub.id(), g.id());
        }
        NpcGroups.select(g.id());
        return g;
    }

    /** コピーしたNPCを、指定の場所へ貼る(向きは、元のまま。ロックは外す。グループには入れない) */
    public static void paste(NpcData src, Map<String, String> texts, String dimension, double x, double y, double z) {
        record(null);
        UUID newId = UUID.randomUUID();
        NpcData copy = new NpcData(newId, src.kind(), src.entityType(), src.skin(), dimension, x, y, z,
                src.yRot(), src.xRot(), src.headYRot(), src.bodyYRot(), src.equipment(), src.style())
                .withOption(LOCK, 0);
        NpcTexts.restore(newId, texts);
        add(copy);
    }

    public static void markDirty() {
        dirty = true;
        NpcRides.refresh();
    }

    public static boolean isNpc(net.minecraft.world.entity.Entity entity) {
        return OWNERS.containsKey(entity);
    }

    /** 位置を、グループ(Ride の土台・Fill のスロット)が決めているNPCか */
    public static boolean isPositionLocked(UUID id) {
        if (CameraNpc.isCamera(id)) return false;
        return NpcRides.isRider(id) || NpcFill.isArranged(id);
    }

    public static void registerState(net.minecraft.client.renderer.entity.state.EntityRenderState state) {
        NPC_STATES.add(state);
    }

    public static boolean isNpcState(net.minecraft.client.renderer.entity.state.EntityRenderState state) {
        return NPC_STATES.contains(state);
    }

    public static void clearStates() {
        NPC_STATES.clear();
    }

    /** NPCを、自分(プレイヤー)の位置へ移す。向きは変えない。ディメンションも、自分に合わせる */
    public static void moveToPlayer(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (NpcRides.isRider(id)) return;
        if (isPositionLocked(id)) return;
        if (p == null || mc.level == null) return;
        String dimension = mc.level.dimension().identifier().toString();
        get(id).ifPresent(cur -> replace(CameraNpc.isCamera(cur)
                ? atEyes(cur.withDimension(dimension), p)   // カメラは、自分の視点に合わせる
                : cur.withDimension(dimension).withTransform(p.getX(), p.getY(), p.getZ(),
                        cur.yRot(), cur.xRot(), cur.headYRot(), cur.bodyYRot())));
    }

    /** 自分の目の位置と向きにする */
    private static NpcData atEyes(NpcData d, LocalPlayer p) {
        float yaw = net.minecraft.util.Mth.wrapDegrees(p.getYRot());
        return d.withTransform(p.getX(), p.getEyeY(), p.getZ(), yaw, p.getXRot(), yaw, yaw);
    }

    /** 定点カメラを、いまの自分の視点の位置と向きに足す */
    public static void spawnCamera() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        add(atEyes(NpcData.create(NpcData.CAMERA, CameraNpc.TYPE, null,
                mc.level.dimension().identifier().toString(), 0, 0, 0, 0f), p));
    }

    /** パーティクルのNPCを、自分の少し前に足す(範囲の中心は、目の高さ) */
    public static void spawnParticle() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        add(NpcData.create(NpcData.PARTICLE, ParticleNpc.DEFAULT_TYPE, null,
                mc.level.dimension().identifier().toString(), p.getX(), p.getY() + 1.0, p.getZ(), 0f)
                .withOption(ParticleNpc.COUNT, ParticleNpc.DEFAULT_COUNT)
                .withOption(ParticleNpc.SIZE_X, ParticleNpc.DEFAULT_SIZE)
                .withOption(ParticleNpc.SIZE_Y, ParticleNpc.DEFAULT_SIZE)
                .withOption(ParticleNpc.SIZE_Z, ParticleNpc.DEFAULT_SIZE));
    }

    /** GUI画面のNPCを足す。最初は、インベントリの画面。自分の2ブロック前の、目の高さに、こちらを向けて置く */
    public static void spawnGui() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.GUI, GuiNpc.DEFAULT_TEXTURE, null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.5, p.getEyeY(), p.getZ() + Math.cos(yaw) * 2.5, p.getYRot() + 180f)
                .withOption(GuiNpc.WIDTH, GuiNpc.DEFAULT_WIDTH));
    }

    /** ゲーム画面の部品(ホットバー・ハートなど)を足す。GUI画面のNPCの、特別な画像として出す。ホットバー・体力・満腹度・経験値などを、1つにまとめたもの */
    public static void spawnHud() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.GUI, HudTextures.preset(), null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.5, p.getEyeY(), p.getZ() + Math.cos(yaw) * 2.5, p.getYRot() + 180f)
                .withOption(GuiNpc.WIDTH, 18));
    }

    /** JSONモデルのNPCを足す。最初は、バニラのかまど。右のパネルで、IDやファイルを変える */
    public static void spawnModel() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.MODEL, ModelNpc.DEFAULT_REF, null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.0, p.getY(), p.getZ() + Math.cos(yaw) * 2.0, p.getYRot() + 180f));
    }

    /** 画像のNPCを足す。OSの画面で画像を選び、自分の2ブロック前の、目の高さに、こちらを向けて置く。キャンセルなら何もしない */
    public static void spawnImage() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        String file = ImageNpc.choose();
        if (file == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.IMAGE, file, null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.0, p.getEyeY(), p.getZ() + Math.cos(yaw) * 2.0, p.getYRot() + 180f)
                .withOption(ImageNpc.WIDTH, ImageNpc.DEFAULT_WIDTH));
    }

    public static void faceToPlayer(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        get(id).ifPresent(cur -> {
            double dx = p.getX() - cur.x();
            double dz = p.getZ() - cur.z();
            if (dx * dx + dz * dz < 1.0E-6) return;   // 真上・真下: 向きが決まらない
            float yaw = net.minecraft.util.Mth.wrapDegrees(
                    (float) (net.minecraft.util.Mth.atan2(dz, dx) * 57.29577951308232) - 90.0f);
            // カメラは、上下の向きも合わせる
            float pitch = CameraNpc.isCamera(cur)
                    ? (float) (-net.minecraft.util.Mth.atan2(p.getEyeY() - cur.y(), Math.sqrt(dx * dx + dz * dz)) * 57.29577951308232)
                    : cur.xRot();
            replace(cur.withTransform(cur.x(), cur.y(), cur.z(), yaw, pitch, yaw, yaw));
        });
    }

    /**
     * 自分を、NPCの位置へ移す。クライアントの位置を直接書き換えて、
     * サーバーには、ふだんの位置の送信(毎tick)で伝わる。別のディメンションのNPCへは、移動できない。
     */
    public static void teleportPlayerTo(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        get(id).ifPresent(d -> {
            if (!d.dimension().equals(mc.level.dimension().identifier().toString())) {
                p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                        "[Cinema] " + net.kztmc.mc.cinema.ui.core.Tr.get("cinema.message.teleport.dimension")));
                return;
            }
            if (CameraNpc.isCamera(d)) {   // カメラは、目の位置と向きが合うように移る
                p.setPos(d.x(), d.y() - p.getEyeHeight(), d.z());
                p.setYRot(d.yRot());
                p.setXRot(d.xRot());
            } else {
                p.setPos(d.x(), d.y(), d.z());
            }
            p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);   // 落下の勢いなどを、止める
            p.setOldPosAndRot();   // 前回の位置も揃える(画面が、間をすべるように動かないように)
        });
    }

    /** グループのいちばん下のNPCの x・z を、近くの .5 に合わせる(スナップをオンにしたときに1回だけ) */
    public static void snapBase(UUID groupId) {
        NpcData base = null;
        for (NpcData d : DEFS) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(groupId)) base = d;   // 一覧のいちばん後ろ
        }
        if (base == null) return;
        replace(base.withCoords(Math.floor(base.x()) + 0.5, base.y(), Math.floor(base.z()) + 0.5));
    }

    /** NPCの並び順を変える。target の前(before = true)または後ろへ。target が null なら、いちばん後ろ */
    public static void move(UUID id, UUID target, boolean before) {
        NpcData moving = get(id).orElse(null);
        if (moving == null) return;
        record(null);
        DEFS.remove(moving);
        int index = DEFS.size();
        if (target != null) {
            for (int i = 0; i < DEFS.size(); i++) {
                if (DEFS.get(i).id().equals(target)) {
                    index = before ? i : i + 1;
                    break;
                }
            }
        }
        DEFS.add(index, moving);
        dirty = true;
    }

    /** ロック中のNPCか(編集・削除を受け付けない) */
    public static boolean isLocked(NpcData d) {
        return d.option(LOCK, 0) == 1;
    }

    public static boolean isLocked(UUID id) {
        return get(id).map(NpcManager::isLocked).orElse(false);
    }

    /** 不透明度(0〜1)。cut のNPCだけの撮影では、不透明で描いて、あとから画像のアルファに掛ける(背景の色が混ざらないように) */
    public static float opacity(NpcData d) {
        if (net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingNpc()) return 1f;
        return savedOpacity(d);
    }

    /** 設定されている不透明度(0〜1) */
    public static float savedOpacity(NpcData d) {
        return Math.clamp(d.option(OPACITY, 100), 0, 100) / 100f;
    }

    /** 不透明度を掛けた、白(ARGB)。頂点の色に使う */
    public static int whiteAlpha(NpcData d) {
        return (Math.round(opacity(d) * 255f) << 24) | 0xFFFFFF;
    }

    /**
     * リムライトの設定を、色(RGB の24ビット)に詰めたもの。A は常に 255(形の中)。なければ 0。
     * 下のビットから: 白さ 6、向き 7、範囲 4、ぼかし 4、先細り 3。シェーダー(rim_edge.fsh)が同じ並びで読む。
     * 不透明度が低いときは、白さにも掛ける。
     */
    public static int rimTint(NpcData d) {
        if (!rimOn(d)) return 0;
        int strength = Math.clamp(d.option(RIM, 60), 0, 100);
        if (strength <= 0) return 0;
        int s = Math.round(31f * strength / 100f * opacity(d));
        if (s <= 0) return 0;
        int angle = Math.round(127f * Math.floorMod(d.option(RIM_ANGLE, 0), 360) / 360f) & 127;
        int range = Math.round(15f * Math.clamp(d.option(RIM_RANGE, 40), 0, 100) / 100f);
        int blur = Math.round(15f * Math.clamp(d.option(RIM_BLUR, 10), 0, 100) / 100f);
        int taper = Math.round(15f * Math.clamp(d.option(RIM_TAPER, 100), 0, 200) / 200f);   // 100 を超えると、辺の途中で消える
        int bits = s | angle << 5 | range << 12 | blur << 16 | taper << 20;
        return 0xFF000000 | bits;
    }

    /** 光の広がりを使うか */
    public static boolean rimGlowOn(NpcData d) {
        return rimOn(d) && d.option(RIM_GLOW, 15) > 0;
    }

    /** 光の広がりの設定を詰めた色(R = 強さ、G = 幅、B = 向き)。RimPass が、NPCの形を塗るのに使う */
    public static int rimGlowTint(NpcData d) {
        int strength = Math.round(255f * Math.clamp(d.option(RIM_GLOW, 15), 0, 100) / 100f * opacity(d));
        int width = Math.round(255f * Math.clamp(d.option(RIM_GLOW_WIDTH, 50), 0, 100) / 100f);
        int angle = Math.round(255f * Math.floorMod(d.option(RIM_ANGLE, 0), 360) / 360f) & 255;
        return 0xFF000000 | strength << 16 | width << 8 | angle;
    }

    /** リムライトの色(0xRRGGBB)。無いときは白 */
    public static int rimColor(NpcData d) {
        return d.option(RIM_COLOR, 0xFFFFFF) & 0xFFFFFF;
    }

    /** リムライトを使っているか。切り替えを入れる前に白さを上げていたNPCは、使っている扱い */
    public static boolean rimOn(NpcData d) {
        return d.option(RIM_ON, d.option(RIM, 0) > 0 ? 1 : 0) == 1;
    }

    /** リムライトを付けているNPCを、定義と、色(rimTint)で渡す。非表示のものは除く */
    public static void forEachRim(java.util.function.BiConsumer<NpcData, Integer> action) {
        for (NpcData d : DEFS) {
            if (!rimOn(d) || isHidden(d)) continue;
            int tint = rimTint(d);
            if (tint != 0) action.accept(d, tint);
        }
    }

    /** このエンティティ(または、その部品)の、NPCの不透明度。NPCでなければ 1 */
    static float opacityOfEntity(Entity entity) {
        NpcData d = dataOf(entity);
        return d == null ? 1f : opacity(d);
    }

    /** 非表示のNPCか(グループは対象外) */
    public static boolean isHidden(NpcData d) {
        // cut の撮影中: 地形だけなら、NPCは全部描かない。NPCだけなら、そのNPC以外は描かない
        if (net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingNoNpc()) return true;
        if (net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingNpc()) return !NpcFill.sourceOf(d.id()).equals(net.kztmc.mc.cinema.ui.panel.CameraPreview.cutNpc());   // 複製は、元のNPCと一緒に撮る
        return d.option(HIDE, 0) == 1;
    }

    public static boolean isHidden(UUID id) {
        return get(id).map(NpcManager::isHidden).orElse(false);
    }

    /** 非表示の切り替え。ロック中でも、切り替えられる(編集ではなく、表示の設定) */
    public static void setHidden(UUID id, boolean hidden) {
        for (int i = 0; i < DEFS.size(); i++) {
            NpcData old = DEFS.get(i);
            if (!old.id().equals(id)) continue;
            NpcData next = old.withOption(HIDE, hidden ? 1 : 0);
            if (!old.equals(next)) record(null);
            DEFS.set(i, next);
            if (NpcData.BLOCK.equals(next.kind()) && liveLevel != null) BlockProps.sync(liveLevel, next);
            if (CrackNpc.is(next) && liveLevel != null) CrackNpc.sync(liveLevel, next);
            if (ParticleNpc.is(next) && liveLevel != null) ParticleNpc.sync(liveLevel, next);
            dirty = true;
            return;
        }
    }

    /** このエンティティ(または、その部品)が、非表示のNPCのものか */
    static boolean isHiddenEntity(Entity entity) {
        NpcData d = dataOf(entity);
        return d != null && isHidden(d);
    }

    /** 当たり判定の範囲。エンティティなら、その範囲。ブロックなら、大きさに合わせた範囲。なければ null */
    public static net.minecraft.world.phys.AABB boundsOf(UUID id) {
        Entity e = LIVE.get(id);
        if (e != null) return e.getBoundingBox();
        NpcData d = get(id).orElse(null);
        if (d != null && CrackNpc.is(d)) return CrackNpc.bounds(d);
        if (d != null && CameraNpc.isCamera(d)) return CameraNpc.bounds(d);
        if (d != null && ParticleNpc.is(d)) return ParticleNpc.bounds(d);
        if (d != null && ImageNpc.is(d)) return ImageNpc.bounds(d);
        if (d != null && ModelNpc.is(d)) return ModelNpc.bounds(d);
        if (d != null && GuiNpc.is(d)) return GuiNpc.bounds(d);
        return BlockProps.bounds(id);
    }
}
