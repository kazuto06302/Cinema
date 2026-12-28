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
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.CardinalLighting;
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
import org.joml.Vector3f;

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

    private static final String LIGHT_KEY = "light";   // 周りを照らすか(1 = オン)
    private static final Map<UUID, Prop> PROPS = new HashMap<>();
    private static final Map<String, List<EntityOption>> OPTIONS = new HashMap<>();
    private static BlockEntityRenderDispatcher dispatcher;
    private static Method extractMethod;
    private static boolean warnedDispatcher;
    private static boolean warnedExtract;
    private static boolean warnedRender;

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
            if (block == null) {
                BlockLights.remove(def.id());
                return;
            }
            BlockEntity be = createBlockEntity(level, block, pos);
            p = new Prop(blockId, block, block.defaultBlockState(), be, pos, level,
                    be == null ? Kind.NONE : kindOf(be), def);
            PROPS.put(def.id(), p);
        }
        p.def = def;
        updateLight(p);
    }

    /** 光るブロックで「周りを照らす」がオンなら、ブロックの中心を光源にする */
    private static void updateLight(Prop p) {
        NpcData d = p.def;
        double scale = Math.max(0.01, d.option(EntityFlags.SCALE, 100) / 100.0);
        int emission = d.option(LIGHT_KEY, 1) == 1 ? p.state.getLightEmission() : 0;
        BlockLights.set(d.id(), p.level, BlockPos.containing(d.x(), d.y() + 0.5 * scale, d.z()), emission);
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
        BlockLights.remove(id);
    }

    public static void reset() {
        PROPS.clear();
        OPTIONS.clear();
        BlockLights.reset();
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
        if (block.defaultBlockState().getLightEmission() > 0) {   // 光るブロックだけ
            out.add(new EntityOption(LIGHT_KEY, "cinema.block.light", 0, 1, 1, List.of(), EntityOption.Kind.CHECKBOX));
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
        for (Prop p : PROPS.values()) {
            if (NpcManager.isHidden(p.def)) continue;   // 非表示
            if (NpcFill.isHiddenBlock(p.def.id())) continue;   // Fill の基準・削除した位置は、描かない
            draw(disp, p, ps, levelState, out, 0);
            drawShadow(p, ps, levelState, out);
        }
    }

    /** 選択中のブロックを、輪郭の専用の描画に出す(エンティティの輪郭と同じ経路。color は ARGB) */
    public static void submitOutline(LevelRenderer renderer, PoseStack ps, LevelRenderState levelState,
                                     SubmitNodeCollector storage, UUID id, int color) {
        Prop p = PROPS.get(id);
        if (p == null || NpcManager.isHidden(p.def)) return;
        BlockEntityRenderDispatcher disp = dispatcherOf(renderer);
        if (disp == null) return;
        draw(disp, p, ps, levelState, tinted(storage, color), color);
    }

    /** 画面を開いていて、選んでいるNPCがブロックなら、その id。なければ null */
    public static UUID selectedBlock() {
        if (!(Minecraft.getInstance().gui.screen() instanceof net.kztmc.mc.cinema.ui.CinemaScreen)) return null;
        UUID id = NpcManager.selectedId();
        return id != null && PROPS.containsKey(id) ? id : null;
    }

    /** 輪郭の色(最後の int の引数)を、指定の色に差し替える入れ物。チェストなどの専用の描画は色を持たないので、ここで足す */
    private static SubmitNodeCollector tinted(SubmitNodeCollector base, int color) {
        return (SubmitNodeCollector) java.lang.reflect.Proxy.newProxyInstance(
                SubmitNodeCollector.class.getClassLoader(), new Class<?>[] {SubmitNodeCollector.class},
                (proxy, m, args) -> {
                    try {
                        String n = m.getName();
                        if (args != null && (n.startsWith("submitModel") || n.equals("submitBlockModel"))) {
                            Class<?>[] t = m.getParameterTypes();
                            for (int i = t.length - 1; i >= 0; i--) {
                                if (t[i] == int.class) {
                                    args = args.clone();
                                    args[i] = color;
                                    break;
                                }
                            }
                        }
                        Object r = m.invoke(base, args);
                        if (n.equals("order") && r instanceof SubmitNodeCollector c) return tinted(c, color);
                        return r;
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
    }

    private static void draw(BlockEntityRenderDispatcher disp, Prop p, PoseStack ps, LevelRenderState levelState,
                             SubmitNodeCollector out, int outline) {
        Vec3 cam = levelState.cameraRenderState.pos;
        float partial = levelState.worldPartialTicks;
        try {
            NpcData d = p.def;
            animate(p, d.options());
            Object extracted = p.be == null ? null : extract(disp, p.be, partial, levelState);

            float scale = Math.max(0.01f, d.option(EntityFlags.SCALE, 100) / 100f);
            float rx = (float) Math.toRadians(d.option(EntityRotation.X, 0) / 100.0);
            float rz = (float) Math.toRadians(d.option(EntityRotation.Z, 0) / 100.0);

            Quaternionf yaw = new Quaternionf().rotateY((float) Math.toRadians(180.0 - d.bodyYRot()));
            Quaternionf tilt = new Quaternionf().rotateX(rx).rotateZ(rz);

            ps.pushPose();
            try {
                ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
                ps.rotate(yaw);
                ps.scale(scale, scale, scale);
                if (rx != 0f || rz != 0f) {
                    ps.translate(0.0, 0.5, 0.0);
                    ps.rotate(tilt);
                    ps.translate(0.0, -0.5, 0.0);
                }
                ps.translate(-0.5, 0.0, -0.5);

                if (p.state.getRenderShape() == RenderShape.MODEL || extracted == null) {
                    submitPlain(out, ps, p, scale, new Quaternionf(yaw).mul(tilt), outline);
                }
                if (extracted instanceof BlockEntityRenderState state) {
                    float opacity = NpcManager.opacity(d);   // チェストなど、専用の描画のブロックにも、透明度を掛ける
                    SubmitNodeCollector to = outline == 0 && opacity < 1f ? FadedCollector.of(out, opacity) : out;
                    disp.submit(state, ps, to, levelState.cameraRenderState);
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

    // --- ブロックの形を描く(バニラの落下ブロックと同じ経路。明るさ・面の陰影・バイオームの色が付く) ---
    private static void submitPlain(SubmitNodeCollector out, PoseStack ps, Prop p, float scale,
                                    Quaternionf rotation, int outline) {
        NpcData d = p.def;
        // 明るさを取る位置は、ブロックの上の端(床に埋まった位置だと、真っ暗になる)
        BlockPos lightPos = BlockPos.containing(d.x(), d.y() + 0.98 * scale, d.z());
        float opacity = NpcManager.opacity(d);

        MovingBlockRenderState moving = new MovingBlockRenderState();   // 描くのは後なので、ブロックごとに作る
        moving.randomSeedPos = p.pos;
        moving.blockPos = lightPos;
        moving.blockState = p.state;
        moving.biome = p.level.getBiome(lightPos);
        moving.cardinalLighting = rotated(p.level.cardinalLighting(), rotation);
        moving.lightEngine = p.level.getLightEngine();
        if (opacity < 1f && outline == 0) {   // 透明度: 半透明の描画の種類で、色のアルファを下げて描く
            submitFaded(out, ps, moving, p, lightPos, opacity);
            return;
        }
        out.submitMovingBlock(ps, moving, outline);
    }

    private static void submitFaded(SubmitNodeCollector out, PoseStack ps, MovingBlockRenderState moving, Prop p,
                                    BlockPos lightPos, float opacity) {
        Minecraft mc = Minecraft.getInstance();
        var model = mc.getModelManager().getBlockStateModelSet().get(p.state);
        var renderer = new net.minecraft.client.renderer.block.ModelBlockRenderer(
                mc.options.ambientOcclusion().get(), mc.options.cutoutLeaves().get(), mc.getBlockColors());
        long seed = p.state.getSeed(p.pos);
        out.submitCustomGeometry(ps, net.minecraft.client.renderer.rendertype.RenderTypes.translucentMovingBlock(), (pose, vc) ->
                renderer.tesselateBlock((x, y, z, quad, qi) -> {
                    for (int i = 0; i < 4; i++) {
                        int c = qi.getColor(i);
                        qi.setColor(i, (Math.round((c >>> 24) * opacity) << 24) | (c & 0xFFFFFF));
                    }
                    var pp = pose.copy();
                    pp.translate(x, y, z);
                    vc.putBakedQuad(pp, quad, qi);
                }, 0f, 0f, 0f, moving, lightPos, p.state, model, seed));
    }

    /** 面の陰影は、ブロック側の面の向きで決まるので、回転後のワールドの向きに合わせて作り直す */
    private static CardinalLighting rotated(CardinalLighting world, Quaternionf rotation) {
        return new CardinalLighting(
                shadeOf(world, rotation, Direction.DOWN), shadeOf(world, rotation, Direction.UP),
                shadeOf(world, rotation, Direction.NORTH), shadeOf(world, rotation, Direction.SOUTH),
                shadeOf(world, rotation, Direction.WEST), shadeOf(world, rotation, Direction.EAST));
    }

    private static float shadeOf(CardinalLighting world, Quaternionf rotation, Direction face) {
        Vector3f n = rotation.transform(new Vector3f(face.getStepX(), face.getStepY(), face.getStepZ()));
        return n.x * n.x * (n.x > 0 ? world.east() : world.west())
                + n.y * n.y * (n.y > 0 ? world.up() : world.down())
                + n.z * n.z * (n.z > 0 ? world.south() : world.north());
    }

    // --- 足元の丸影(バニラのエンティティの影と同じ計算。ビデオ設定の「影」に従う) ---
    private static void drawShadow(Prop p, PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        if (!Minecraft.getInstance().options.entityShadows().get()) return;
        NpcData d = p.def;
        Vec3 cam = levelState.cameraRenderState.pos;
        double x = d.x();
        double y = d.y();
        double z = d.z();
        float strength = (float) (1.0 - cam.distanceToSqr(x, y, z) / 256.0);
        float radius = Math.min(0.5f * Math.max(0.01f, d.option(EntityFlags.SCALE, 100) / 100f), 32f);
        if (strength <= 0f) return;

        float depth = Math.min(strength / 0.5f - 1f, radius);
        List<EntityRenderState.ShadowPiece> pieces = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int bz = (int) Math.floor(z - radius); bz <= (int) Math.floor(z + radius); bz++) {
            for (int bx = (int) Math.floor(x - radius); bx <= (int) Math.floor(x + radius); bx++) {
                for (int by = (int) Math.floor(y - depth); by <= (int) Math.floor(y); by++) {
                    pos.set(bx, by, bz);
                    BlockPos below = pos.below();
                    BlockState ground = p.level.getBlockState(below);
                    if (ground.getRenderShape() == RenderShape.INVISIBLE) continue;
                    int brightness = p.level.getMaxLocalRawBrightness(pos);
                    if (brightness <= 3 || !ground.isCollisionShapeFullBlock(p.level, below)) continue;
                    var shape = ground.getShape(p.level, below);
                    if (shape.isEmpty()) continue;
                    float alpha = (strength - (float) (y - by) * 0.5f) * 0.5f
                            * Lightmap.getBrightness(p.level.dimensionType(), brightness);
                    pieces.add(new EntityRenderState.ShadowPiece((float) (bx - x), (float) (by - y), (float) (bz - z),
                            shape, Math.max(0f, Math.min(1f, alpha))));
                }
            }
        }
        if (pieces.isEmpty()) return;

        ps.pushPose();
        try {
            ps.translate(x - cam.x(), y - cam.y(), z - cam.z());
            out.submitShadow(ps, radius, pieces);
        } finally {
            ps.popPose();
        }
    }
}
