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
 * Cracks on a block of the world, one still frame of the breaking animation.
 * The vanilla progress (destroyBlockProgress) is set again on every tick. Vanilla draws it only within 32 blocks, extended by
 * CrackDistanceMixin for captures.
 * With cut, they are part of the terrain image.
 */
public final class CrackNpc {
    private CrackNpc() {}

    /** Stage from 1 to 10. For block NPCs, 0 = none */
    public static final String STAGE = "crack";
    public static final int DEFAULT_STAGE = 5;
    public static final int MAX_STAGE = 10;
    public static final String TYPE = "minecraft:crack";

    /** Same as the distance at which vanilla draws cracks */
    private static final double PICK_RANGE = 32.0;

    /** Returned by cycle and erase if it is locked */
    public static final int LOCKED = -2;
    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;

    private record Live(ClientLevel level, int breaker) {}

    private static final Map<UUID, Live> LIVE = new HashMap<>();
    private static int nextBreaker = -1000;   // Negative, to stay clear of real entity ids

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

    public static BlockPos lookedAt() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        HitResult hit = mc.player.pick(PICK_RANGE, 1.0f, false);
        if (!(hit instanceof BlockHitResult b) || b.getType() != HitResult.Type.BLOCK) return null;
        // Whether it is drawn depends on the distance to the block center
        return b.getBlockPos().distToCenterSqr(mc.player.getEyePosition()) <= PICK_RANGE * PICK_RANGE ? b.getBlockPos() : null;
    }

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

    /** Uses the block at the crosshair, or the one below the player */
    public static void spawn() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        BlockPos pos = lookedAt();
        if (pos == null) pos = mc.player.blockPosition().below();
        NpcData existing = at(pos);
        if (existing != null) NpcManager.select(existing.id());
        else NpcManager.add(create(pos, DEFAULT_STAGE));
    }

    /** Adds cracks or advances them, going back to 1 after the last stage. Returns the new stage, -1 if nothing happened, or LOCKED */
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

    /** Returns 0 if removed, -1 if there were none, or LOCKED */
    public static int erase() {
        BlockPos pos = lookedAt();
        NpcData d = pos == null ? null : at(pos);
        if (d == null) return -1;
        if (NpcManager.isLocked(d)) return LOCKED;
        NpcManager.remove(d.id());
        return 0;
    }

    /** Same color as the frames of GUI panels, also shown while the editor is closed */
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
