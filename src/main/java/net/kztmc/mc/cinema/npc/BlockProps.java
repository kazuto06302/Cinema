package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityFlags;
import net.kztmc.mc.cinema.entity.EntityOption;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * ブロックエンティティ(チェスト・シュルカーボックス・鐘など)のNPC。ワールドには置かず、偽の BlockEntity を作って、
 * 毎フレーム、描画だけ行う。位置はブロックの底面の中心。向き・傾き・大きさは、描画のときの変換で行う。
 */
public final class BlockProps {
    private BlockProps() {}

    private enum Kind { NONE, LID, SHULKER, BELL }

    private static final class Prop {
        final String blockId;
        final Block block;
        final BlockState state;
        final BlockEntity be;   // 持たないブロックは null(ブロックの形で描く)
        final BlockPos pos;
        final ClientLevel level;
        final Kind kind;
        NpcData def;

        Prop(String blockId, Block block, BlockState state, BlockEntity be, BlockPos pos, ClientLevel level,
             Kind kind, NpcData def) {
            this.blockId = blockId;
            this.block = block;
            this.state = state;
            this.be = be;
            this.pos = pos;
            this.level = level;
            this.kind = kind;
            this.def = def;
        }
    }

    private static final Map<UUID, Prop> PROPS = new HashMap<>();
    private static final Map<String, List<EntityOption>> OPTIONS = new HashMap<>();
    private static BlockEntityRenderDispatcher dispatcher;
    private static Method extractMethod;
    private static boolean warnedDispatcher;
    private static boolean warnedExtract;
    private static boolean warnedRender;

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final int NO_OVERLAY = 0xA0000;

    private static final int[] TINTS = {-1, -1, -1, -1, -1, -1, -1, -1};   // 色の指定なし(白)
    private static BlockStateModelSet modelSet;
    private static boolean warnedModelSet;

    // ================= カタログ =================

    public static Block blockOf(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? null : BuiltInRegistries.BLOCK.getOptional(key).orElse(null);
    }

    public static String nameOf(String id) {
        Block b = blockOf(id);
        return b == null ? id : b.getName().getString();
    }

    /** このNPCが表すブロックのID。メインハンドのスロットに入れたブロックのアイテムが優先。空なら、保存の種類(初期はチェスト) */
    public static String idOf(NpcData d) {
        ItemStack held = d.equipment().get(EquipmentSlot.MAINHAND.getName());
        if (held != null && held.getItem() instanceof BlockItem bi) {
            return BuiltInRegistries.BLOCK.getKey(bi.getBlock()).toString();
        }
        return d.entityType();
    }

    /** アイコン(アイテムの絵)を、x, y から size 四方に描く */
    public static void paintIcon(GuiGraphicsExtractor g, String id, int x, int y, int size) {
        Block b = blockOf(id);
        if (b == null) return;
        ItemStack stack = new ItemStack(b.asItem());
        if (stack.isEmpty()) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        float s = size / 16f;
        pose.scale(s, s);
        g.item(stack, 0, 0);
        pose.popMatrix();
    }

    // ================= 出し入れ =================

    /** 毎tickと、編集のたびに呼ぶ(何度呼んでも同じ結果になる) */
    static void sync(ClientLevel level, NpcData raw) {
        NpcData def = NpcFill.arrange(raw);   // Fill の2体目以降は、スロットの位置
        BlockPos pos = BlockPos.containing(def.x(), def.y(), def.z());
        String blockId = idOf(def);
        Prop p = PROPS.get(def.id());
        if (p != null && (!p.pos.equals(pos) || p.level != level || !p.blockId.equals(blockId))) {
            PROPS.remove(def.id());
            p = null;
        }
        if (p == null) {
            Block block = blockOf(blockId);
            if (block == null) return;
            BlockEntity be = createBlockEntity(level, block, pos);
            p = new Prop(blockId, block, block.defaultBlockState(), be, pos, level,
                    be == null ? Kind.NONE : kindOf(be), def);
            PROPS.put(def.id(), p);
        }
        p.def = def;
    }

    /** ブロックエンティティを持たないブロックは、null */
    private static BlockEntity createBlockEntity(ClientLevel level, Block block, BlockPos pos) {
        if (!(block instanceof EntityBlock entityBlock)) return null;
        BlockEntity be = entityBlock.newBlockEntity(pos, block.defaultBlockState());
        if (be != null) be.setLevel(level);
        return be;
    }

    static void remove(UUID id) {
        PROPS.remove(id);
    }

    public static void reset() {
        PROPS.clear();
        OPTIONS.clear();
    }

    /** 当たり判定の代わりの範囲(選択の軸の位置と、ワンドの判定に使う) */
    public static AABB bounds(UUID id) {
        Prop p = PROPS.get(id);
        if (p == null) return null;
        NpcData d = p.def;
        double s = Math.max(0.01, d.option(EntityFlags.SCALE, 100) / 100.0);
        return new AABB(d.x() - 0.5 * s, d.y(), d.z() - 0.5 * s, d.x() + 0.5 * s, d.y() + s, d.z() + 0.5 * s);
    }

    // ================= 設定項目とアニメーション =================

    private static Kind kindOf(BlockEntity be) {
        if (EntityReflect.getObjectQuiet(be, "chestLidController") != null) return Kind.LID;   // チェスト系(銅も含む)
        if (be instanceof ShulkerBoxBlockEntity) return Kind.SHULKER;
        if (be instanceof BellBlockEntity) return Kind.BELL;
        return Kind.NONE;
    }

    /** ブロックごとの、アニメーションの設定項目(右パネルに出る) */
    public static List<EntityOption> optionsOf(String blockId) {
        List<EntityOption> cached = OPTIONS.get(blockId);
        if (cached != null) return cached;
        ClientLevel level = Minecraft.getInstance().level;
        Block block = blockOf(blockId);
        if (level == null || block == null) return List.of();
        BlockEntity sample = createBlockEntity(level, block, BlockPos.ZERO);
        List<EntityOption> out = new ArrayList<>();
        if (sample != null) {
            switch (kindOf(sample)) {
                case LID, SHULKER -> out.add(new EntityOption("open", "cinema.block.open", 0, 100, 0));
                case BELL -> out.add(new EntityOption("swing", "cinema.block.swing", 0, 50, 0));
                default -> { }
            }
        }
        OPTIONS.put(blockId, out);
        return out;
    }

    /** 開き具合などを、偽の BlockEntity に書く(ティックされないので、毎フレーム、直接) */
    private static void animate(Prop p, Map<String, Integer> o) {
        if (p.be == null) return;
        switch (p.kind) {
            case LID -> {
                float v = o.getOrDefault("open", 0) / 100f;
                Object controller = EntityReflect.getObjectQuiet(p.be, "chestLidController");
                if (controller == null) return;
                EntityReflect.setFloat(controller, "openness", v);
                EntityReflect.setFloat(controller, "oOpenness", v);
                EntityReflect.setBoolean(controller, "shouldBeOpen", v > 0f);
            }
            case SHULKER -> {
                float v = o.getOrDefault("open", 0) / 100f;
                EntityReflect.setFloat(p.be, "progress", v);
                EntityReflect.setFloat(p.be, "progressOld", v);
            }
            case BELL -> {
                int n = o.getOrDefault("swing", 0);
                EntityReflect.setInt(p.be, "ticks", n);
                EntityReflect.setBoolean(p.be, "shaking", n > 0);
                EntityReflect.setObject(p.be, "clickDirection", Direction.NORTH);   // null だと、描画で落ちる
            }
            default -> { }
        }
    }

    // ================= 描画 =================

    /** レベルの描画の、エンティティを出し終えたあとに呼ぶ(カメラからの相対座標で出す) */
    public static void submit(LevelRenderer renderer, PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        if (PROPS.isEmpty()) return;
        BlockEntityRenderDispatcher disp = dispatcherOf(renderer);
        if (disp == null) return;
        Vec3 cam = levelState.cameraRenderState.pos;
        float partial = levelState.worldPartialTicks;

        for (Prop p : PROPS.values()) {
            try {
                NpcData d = p.def;
                animate(p, d.options());
                Object extracted = p.be == null ? null : extract(disp, p.be, partial, levelState);

                float scale = Math.max(0.01f, d.option(EntityFlags.SCALE, 100) / 100f);
                float rx = (float) Math.toRadians(d.option(EntityRotation.X, 0) / 100.0);
                float rz = (float) Math.toRadians(d.option(EntityRotation.Z, 0) / 100.0);

                ps.pushPose();
                try {
                    ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
                    ps.rotate(new Quaternionf().rotateY((float) Math.toRadians(180.0 - d.bodyYRot())));
                    ps.scale(scale, scale, scale);
                    if (rx != 0f || rz != 0f) {
                        ps.translate(0.0, 0.5, 0.0);
                        ps.rotate(new Quaternionf().rotateX(rx).rotateZ(rz));
                        ps.translate(0.0, -0.5, 0.0);
                    }
                    ps.translate(-0.5, 0.0, -0.5);   // 底面の中心 → ブロックの角

                    // ブロックの形を持つもの(石・ビーコンなど)と、描画を持たないものは、ブロックの形で出す
                    if (p.state.getRenderShape() == RenderShape.MODEL || extracted == null) {
                        submitPlain(out, ps, p.state);
                    }
                    if (extracted instanceof BlockEntityRenderState state) {   // チェスト・鐘などの、専用の描画
                        disp.submit(state, ps, out, levelState.cameraRenderState);
                    }
                } finally {
                    ps.popPose();
                }
            } catch (RuntimeException ex) {
                if (!warnedRender) {
                    warnedRender = true;
                    Cinema.LOGGER.warn("[Cinema] could not render a block entity", ex);
                }
            }
        }
    }

    private static Object extract(BlockEntityRenderDispatcher disp, BlockEntity be, float partial, LevelRenderState levelState) {
        try {
            if (extractMethod == null) {
                for (Method m : BlockEntityRenderDispatcher.class.getDeclaredMethods()) {
                    if (m.getName().equals("tryExtractRenderState")
                            && BlockEntityRenderState.class.isAssignableFrom(m.getReturnType())) {
                        m.setAccessible(true);
                        extractMethod = m;
                        Cinema.LOGGER.info("[Cinema] tryExtractRenderState params: {}",
                                java.util.Arrays.toString(m.getParameterTypes()));
                        break;
                    }
                }
                if (extractMethod == null) {
                    if (!warnedExtract) {
                        warnedExtract = true;
                        Cinema.LOGGER.warn("[Cinema] tryExtractRenderState was not found");
                    }
                    return null;
                }
            }
            Class<?>[] t = extractMethod.getParameterTypes();
            Object[] args = new Object[t.length];
            for (int i = 0; i < t.length; i++) {
                Class<?> c = t[i];
                if (BlockEntity.class.isAssignableFrom(c)) args[i] = be;
                else if (c == float.class) args[i] = partial;
                else if (c == Vec3.class) args[i] = levelState.cameraRenderState.pos;
                else if (c.isInstance(levelState.cameraRenderState)) args[i] = levelState.cameraRenderState;
                else if (c.isInstance(levelState)) args[i] = levelState;
                else if (c == boolean.class) args[i] = false;
                else if (c.isPrimitive()) args[i] = c == boolean.class ? (Object) false : (c == float.class ? (Object) 0f : (Object) 0);
                else args[i] = null;
            }
            return extractMethod.invoke(disp, args);
        } catch (ReflectiveOperationException ex) {
            if (!warnedExtract) {
                warnedExtract = true;
                Cinema.LOGGER.warn("[Cinema] could not extract a block entity render state", ex);
            }
            return null;
        }
    }

    // --- 描画状態の取り出し(直接呼ぶ) ---
    private static BlockEntityRenderState extract(BlockEntityRenderDispatcher disp, BlockEntity be, float partial) {
        return disp.tryExtractRenderState(be, partial, null, false);
    }

    private static BlockEntityRenderDispatcher dispatcherOf(LevelRenderer renderer) {
        if (dispatcher != null) return dispatcher;
        for (Class<?> c = renderer.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() != BlockEntityRenderDispatcher.class) continue;
                try {
                    f.setAccessible(true);
                    dispatcher = (BlockEntityRenderDispatcher) f.get(renderer);
                    return dispatcher;
                } catch (ReflectiveOperationException ignored) {
                    // 次のフィールドへ
                }
            }
        }
        if (!warnedDispatcher) {
            warnedDispatcher = true;
            Cinema.LOGGER.warn("[Cinema] no BlockEntityRenderDispatcher field was found on LevelRenderer");
        }
        return null;
    }

    // --- ブロックの形をそのまま描く(直接呼ぶ) ---
    private static void submitPlain(SubmitNodeCollector out, PoseStack ps, BlockState state) {
        BlockStateModelSet set = modelSet();
        if (set == null) return;
        BlockStateModel model = set.get(state);
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(42L), parts);
        out.submitBlockModel(ps, RenderTypes.cutoutMovingBlock(), parts, TINTS, FULL_BRIGHT, NO_OVERLAY, 0);
    }

    /** BlockStateModelSet を持っている場所のアクセサ名は不明なので、型で探す(見つけたら保持) */
    private static BlockStateModelSet modelSet() {
        if (modelSet != null) return modelSet;
        java.util.Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.ArrayDeque<Object[]> queue = new java.util.ArrayDeque<>();
        Minecraft mc = Minecraft.getInstance();
        queue.add(new Object[] {mc, 0});
        seen.add(mc);
        while (!queue.isEmpty()) {
            Object[] cur = queue.poll();
            Object o = cur[0];
            int depth = (Integer) cur[1];
            if (o instanceof BlockStateModelSet s) {
                modelSet = s;
                return s;
            }
            if (depth >= 3) continue;
            for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType().isPrimitive() || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if (!f.getType().getName().startsWith("net.minecraft.client")) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        if (v != null && seen.add(v)) queue.add(new Object[] {v, depth + 1});
                    } catch (ReflectiveOperationException | RuntimeException ignored) { }
                }
            }
        }
        if (!warnedModelSet) {
            warnedModelSet = true;
            Cinema.LOGGER.warn("[Cinema] no BlockStateModelSet was found");
        }
        return null;
    }
}