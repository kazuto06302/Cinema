package net.kztmc.mc.cinema.npc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.lighting.LevelLightEngine;

/**
 * 光るブロックのNPCで、周りを照らす。ワールドにはブロックを置かず、クライアントの明るさの計算にだけ
 * 「この位置は光源」と教える(BlockLightEngineMixin)。描画スレッドからだけ呼ぶ。
 */
public final class BlockLights {
    private BlockLights() {}

    private record Source(BlockPos pos, int level) {}

    private static final Map<UUID, Source> SOURCES = new HashMap<>();
    private static final Map<Long, Integer> EMISSIONS = new HashMap<>();   // 位置 → 明るさ(重なりは強い方)
    private static final int REFRESH_INTERVAL = 5;   // 計算し直しの最短の間隔(tick)

    private static boolean stale;
    private static int cooldown;

    /** その位置の光源の明るさ(0 = 光源なし) */
    public static int emissionAt(long pos) {
        if (EMISSIONS.isEmpty()) return 0;
        Integer v = EMISSIONS.get(pos);
        return v == null ? 0 : v;
    }

    /** 光源を登録する。emission が 0 なら消す。同じ内容なら何もしない */
    static void set(UUID id, ClientLevel level, BlockPos pos, int emission) {
        Source next = emission > 0 ? new Source(pos.immutable(), emission) : null;
        Source old = next == null ? SOURCES.remove(id) : SOURCES.put(id, next);
        if (java.util.Objects.equals(old, next)) return;
        rebuild();
        LevelLightEngine engine = level.getLightEngine();
        if (old != null) engine.checkBlock(old.pos());
        if (next != null) engine.checkBlock(next.pos());
    }

    static void remove(UUID id) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) set(id, level, BlockPos.ZERO, 0);
        else if (SOURCES.remove(id) != null) rebuild();
    }

    /** ワールドが変わるときに呼ぶ(古いレベルの明るさは、捨てられるので計算し直さない) */
    static void reset() {
        SOURCES.clear();
        EMISSIONS.clear();
        stale = false;
    }

    /** サーバーの明るさのデータで、チャンクが上書きされたときに呼ぶ。近くに光源があれば、計算し直す */
    public static void onLightData(int chunkX, int chunkZ) {
        for (Source s : SOURCES.values()) {
            if (Math.abs((s.pos().getX() >> 4) - chunkX) <= 1 && Math.abs((s.pos().getZ() >> 4) - chunkZ) <= 1) {
                stale = true;
                return;
            }
        }
    }

    public static void tick(Minecraft mc) {
        if (cooldown > 0) cooldown--;
        if (!stale || cooldown > 0 || mc.level == null) return;
        stale = false;
        cooldown = REFRESH_INTERVAL;

        // 上書きされた所へ光が広がり直さないので、一度そろえてから消して、付け直す
        LevelLightEngine engine = mc.level.getLightEngine();
        recheck(engine);
        EMISSIONS.clear();
        recheck(engine);
        rebuild();
        recheck(engine);
    }

    private static void recheck(LevelLightEngine engine) {
        for (Source s : SOURCES.values()) engine.checkBlock(s.pos());
        engine.runLightUpdates();
    }

    private static void rebuild() {
        EMISSIONS.clear();
        for (Source s : SOURCES.values()) EMISSIONS.merge(s.pos().asLong(), s.level(), Math::max);
    }
}
