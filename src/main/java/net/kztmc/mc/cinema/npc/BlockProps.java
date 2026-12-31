package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.entity.EntityFlags;
import net.kztmc.mc.cinema.entity.EntityOption;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.util.RandomSource;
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
 * Block NPCs. No block is placed. A detached BlockEntity is drawn every frame, with rotation and scale applied while drawing.
 * The position is the center of the bottom face.
 */
public final class BlockProps {
    private BlockProps() {}

    private enum Kind { NONE, LID, SHULKER, BELL }

    private static final class Prop {
        final String blockId;
        final Block block;
        final BlockState state;
        final BlockEntity be;   // Null for blocks without one, which are drawn as plain blocks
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

    private static final String LIGHT_KEY = "light";   // 1 = lights up its surroundings
    private static final Map<UUID, Prop> PROPS = new HashMap<>();
    private static final Map<String, List<EntityOption>> OPTIONS = new HashMap<>();
    private static BlockEntityRenderDispatcher dispatcher;
    private static Method extractMethod;
    private static boolean warnedDispatcher;
    private static boolean warnedExtract;
    private static boolean warnedRender;

    public static Block blockOf(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? null : BuiltInRegistries.BLOCK.getOptional(key).orElse(null);
    }

    public static String nameOf(String id) {
        Block b = blockOf(id);
        return b == null ? id : b.getName().getString();
    }

    /** The block item in the main hand wins over the stored type */
    public static String idOf(NpcData d) {
        ItemStack held = d.equipment().get(EquipmentSlot.MAINHAND.getName());
        if (held != null && held.getItem() instanceof BlockItem bi) {
            return BuiltInRegistries.BLOCK.getKey(bi.getBlock()).toString();
        }
        return d.entityType();
    }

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

    /** Called every tick and on every edit. Calling it again changes nothing */
    static void sync(ClientLevel level, NpcData raw) {
        NpcData def = NpcFill.arrange(raw);   // Position in the Fill slots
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

    private static void updateLight(Prop p) {
        NpcData d = p.def;
        double scale = Math.max(0.01, d.option(EntityFlags.SCALE, 100) / 100.0);
        int emission = d.option(LIGHT_KEY, 1) == 1 ? p.state.getLightEmission() : 0;
        BlockLights.set(d.id(), p.level, BlockPos.containing(d.x(), d.y() + 0.5 * scale, d.z()), emission);
    }

    /** Null if the block has none */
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

    /** Used in place of a hitbox, for the axes and for picking */
    public static AABB bounds(UUID id) {
        Prop p = PROPS.get(id);
        if (p == null) return null;
        NpcData d = p.def;
        double s = Math.max(0.01, d.option(EntityFlags.SCALE, 100) / 100.0);
        return new AABB(d.x() - 0.5 * s, d.y(), d.z() - 0.5 * s, d.x() + 0.5 * s, d.y() + s, d.z() + 0.5 * s);
    }

    private static Kind kindOf(BlockEntity be) {
        if (EntityReflect.getObjectQuiet(be, "chestLidController") != null) return Kind.LID;   // Chests, including copper ones
        if (be instanceof ShulkerBoxBlockEntity) return Kind.SHULKER;
        if (be instanceof BellBlockEntity) return Kind.BELL;
        return Kind.NONE;
    }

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
        if (block.defaultBlockState().getLightEmission() > 0) {
            out.add(new EntityOption(LIGHT_KEY, "cinema.block.light", 0, 1, 1, List.of(), EntityOption.Kind.CHECKBOX));
        }
        OPTIONS.put(blockId, out);
        return out;
    }

    /** Written directly every frame, since it is not ticked */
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
                EntityReflect.setObject(p.be, "clickDirection", Direction.NORTH);   // Rendering crashes if it is null
            }
            default -> { }
        }
    }

    /** Called after entities are submitted, relative to the camera */
    public static void submit(LevelRenderer renderer, PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        if (PROPS.isEmpty()) return;
        BlockEntityRenderDispatcher disp = dispatcherOf(renderer);
        if (disp == null) return;
        for (Prop p : PROPS.values()) {
            if (NpcManager.isHidden(p.def)) continue;
            if (NpcFill.isHiddenBlock(p.def.id())) continue;   // Hidden by Fill
            draw(disp, p, ps, levelState, out, 0);
            float opacity = NpcManager.opacity(p.def);
            drawShadow(p, ps, levelState, opacity < 1f ? FadedCollector.of(out, opacity) : out);
        }
    }

    /** Uses the same path as entity outlines. The color is ARGB */
    public static void submitOutline(LevelRenderer renderer, PoseStack ps, LevelRenderState levelState,
                                     SubmitNodeCollector storage, UUID id, int color) {
        Prop p = PROPS.get(id);
        if (p == null || NpcManager.isHidden(p.def)) return;
        BlockEntityRenderDispatcher disp = dispatcherOf(renderer);
        if (disp == null) return;
        draw(disp, p, ps, levelState, SubmitWrapper.outlined(storage, color), color);
    }

    public static UUID selectedBlock() {
        if (!(Minecraft.getInstance().gui.screen() instanceof CinemaScreen)) return null;
        UUID id = NpcManager.selectedId();
        return id != null && PROPS.containsKey(id) ? id : null;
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

                float opacity = NpcManager.opacity(d);
                SubmitNodeCollector to = outline == 0 && opacity < 1f ? FadedCollector.of(out, opacity) : out;
                // Not in outlines or masks
                int crack = outline == 0 ? Math.min(CrackNpc.MAX_STAGE, d.option(CrackNpc.STAGE, 0)) : 0;
                if (p.state.getRenderShape() == RenderShape.MODEL || extracted == null) {
                    submitPlain(to, ps, p, scale, new Quaternionf(yaw).mul(tilt), outline);
                    if (crack > 0 && p.state.getRenderShape() == RenderShape.MODEL) submitCrack(to, ps, p, crack);
                }
                if (extracted instanceof BlockEntityRenderState state) {
                    if (crack > 0) state.breakProgress = new ModelFeatureRenderer.CrumblingOverlay(crack - 1, ps.last().copy());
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
                        Dev.log("Block", "tryExtractRenderState params: {}",
                                Arrays.toString(m.getParameterTypes()));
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
                    // Try the next field
                }
            }
        }
        if (!warnedDispatcher) {
            warnedDispatcher = true;
            Cinema.LOGGER.warn("[Cinema] no BlockEntityRenderDispatcher field was found on LevelRenderer");
        }
        return null;
    }

    // ---- Plain blocks, drawn like falling blocks, with light, shading and biome tint ----
    private static void submitPlain(SubmitNodeCollector out, PoseStack ps, Prop p, float scale,
                                    Quaternionf rotation, int outline) {
        NpcData d = p.def;
        // Sampled at the top edge, since a position inside the floor would be pitch black
        BlockPos lightPos = BlockPos.containing(d.x(), d.y() + 0.98 * scale, d.z());

        MovingBlockRenderState moving = new MovingBlockRenderState();   // It is drawn later, so every block needs its own
        moving.randomSeedPos = p.pos;
        moving.blockPos = lightPos;
        moving.blockState = p.state;
        moving.biome = p.level.getBiome(lightPos);
        moving.cardinalLighting = rotated(p.level.cardinalLighting(), rotation);
        moving.lightEngine = p.level.getLightEngine();
        out.submitMovingBlock(ps, moving, outline);
    }

    /** Drawn like the vanilla breaking animation */
    private static void submitCrack(SubmitNodeCollector out, PoseStack ps, Prop p, int stage) {
        BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(p.state);
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(p.state.getSeed(p.pos)), parts);
        ps.pushPose();
        try {
            ps.translate(p.state.getOffset(p.pos));
            out.submitBreakingBlockModel(ps, List.copyOf(parts), stage - 1, model.hasMaterialFlag(1));
        } finally {
            ps.popPose();
        }
    }

    /** Shading depends on the block's own faces, so rebuild it for the rotated directions */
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

    // ---- Round shadow, computed as for vanilla entities and following the video setting ----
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
