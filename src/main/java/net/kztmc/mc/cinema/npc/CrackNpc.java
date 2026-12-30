package net.kztmc.mc.cinema.npc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * ワールドのブロックに付ける、ひび割れ(破壊アニメーションの、止まった1コマ)。
 * バニラの破壊の途中経過(destroyBlockProgress)を、毎tick入れ直して出す。
 * バニラの仕様で、カメラから32ブロックより遠いものは、描かれない(カメラの撮影だけ、CrackDistanceMixin で広げる)。
 * cut の書き出しでは、地形の画像に入る。
 */
public final class CrackNpc {
    private CrackNpc() {}

    /** 段階の設定(1〜10)。ブロックのNPCでは、0 = なし */
    public static final String STAGE = "crack";
    public static final int DEFAULT_STAGE = 5;
    public static final int MAX_STAGE = 10;
    public static final String TYPE = "minecraft:crack";

    /** 付けられる距離。バニラが、ひび割れを描く距離と同じ */
    private static final double PICK_RANGE = 32.0;

    /** cycle・erase の結果: ロック中で、変えられない */
    public static final int LOCKED = -2;
    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;

    private record Live(ClientLevel level, int breaker) {}

    private static final Map<UUID, Live> LIVE = new HashMap<>();
    private static int nextBreaker = -1000;   // 実在するエンティティのIDと重ならないように、負の番号を使う

    public static boolean is(NpcData d) {
        return NpcData.CRACK.equals(d.kind());
    }

    public static BlockPos posOf(NpcData d) {
        return BlockPos.containing(d.x(), d.y(), d.z());
    }

    static void sync(ClientLevel level, NpcData d) {
        if (d.option(NpcManager.HIDE, 0) == 1) {
            remove(d.id());
            return;
        }
        Live live = LIVE.get(d.id());
        if (live == null || live.level() != level) {
            live = new Live(level, nextBreaker--);
            LIVE.put(d.id(), live);
        }
        int stage = Math.max(1, Math.min(MAX_STAGE, d.option(STAGE, DEFAULT_STAGE)));
        level.destroyBlockProgress(live.breaker(), posOf(d), stage - 1);
    }

    static void remove(UUID id) {
        Live live = LIVE.remove(id);
        if (live != null) live.level().destroyBlockProgress(live.breaker(), BlockPos.ZERO, -1);
    }

    static void reset() {
        for (UUID id : LIVE.keySet().toArray(new UUID[0])) remove(id);
    }

    public static AABB bounds(NpcData d) {
        return new AABB(posOf(d));
    }

    /** 視線の先のブロック。なければ null */
    public static BlockPos lookedAt() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        HitResult hit = mc.player.pick(PICK_RANGE, 1.0f, false);
        if (!(hit instanceof BlockHitResult b) || b.getType() != HitResult.Type.BLOCK) return null;
        // 描かれるかどうかは、ブロックの中心までの距離で決まる
        return b.getBlockPos().distToCenterSqr(mc.player.getEyePosition()) <= PICK_RANGE * PICK_RANGE ? b.getBlockPos() : null;
    }

    /** そのブロックに付いている、ひび割れ。なければ null */
    private static NpcData at(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        String dimension = mc.level.dimension().identifier().toString();
        for (NpcData d : NpcManager.defs()) {
            if (is(d) && d.dimension().equals(dimension) && posOf(d).equals(pos)) return d;
        }
        return null;
    }

    private static NpcData create(BlockPos pos, int stage) {
        String dimension = Minecraft.getInstance().level.dimension().identifier().toString();
        return NpcData.create(NpcData.CRACK, TYPE, null, dimension, pos.getX(), pos.getY(), pos.getZ(), 0f)
                .withOption(STAGE, stage);
    }

    /** 一覧に足す: 見ているブロックに(なければ、足元のブロックに)付ける */
    public static void spawn() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        BlockPos pos = lookedAt();
        if (pos == null) pos = mc.player.blockPosition().below();
        NpcData existing = at(pos);
        if (existing != null) NpcManager.select(existing.id());   // 同じブロックには、重ねない
        else NpcManager.add(create(pos, DEFAULT_STAGE));
    }

    /** ひび割れの道具: 見ているブロックに付ける。付いていれば段階を1つ進め、最後の次は1に戻る。戻り値は新しい段階(-1 = 何もしない、LOCKED = ロック中) */
    public static int cycle() {
        BlockPos pos = lookedAt();
        if (pos == null) return -1;
        NpcData d = at(pos);
        if (d == null) {
            NpcManager.add(create(pos, 1));
            return 1;
        }
        if (NpcManager.isLocked(d)) return LOCKED;
        int next = d.option(STAGE, DEFAULT_STAGE) % MAX_STAGE + 1;
        NpcManager.replace(d.withOption(STAGE, next));
        NpcManager.select(d.id());
        return next;
    }

    /** ひび割れの道具(シフト): 見ているブロックのひび割れを外す。戻り値は 0 = 外した、-1 = ひび割れがない、LOCKED = ロック中 */
    public static int erase() {
        BlockPos pos = lookedAt();
        NpcData d = pos == null ? null : at(pos);
        if (d == null) return -1;
        if (NpcManager.isLocked(d)) return LOCKED;
        NpcManager.remove(d.id());
        return 0;
    }

    /** ブロックの枠線。GUI画面の枠と同じ色で、画面を閉じていても出す */
    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        UUID selected = NpcManager.highlightedId();
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            int color = d.id().equals(selected) ? SELECTED_COLOR : COLOR;
            AABB box = bounds(d).inflate(0.01);
            Vec3[] c = new Vec3[8];
            for (int i = 0; i < 8; i++) {
                c[i] = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY,
                        (i & 4) == 0 ? box.minZ : box.maxZ);
            }
            for (int i = 0; i < 8; i++) {
                for (int bit = 1; bit <= 4; bit <<= 1) {
                    if ((i & bit) == 0) Gizmos.line(c[i], c[i | bit], color, 2f);
                }
            }
        }
    }
}
