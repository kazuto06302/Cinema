package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.data.AtlasIds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;

/**
 * Applies an opacity to everything that is submitted: NPCs with their equipment, blocks and items on GUI panels.
 * Switches to translucent render types and lowers the alpha. Name tags are left alone.
 */
public final class FadedCollector {
    private FadedCollector() {}

    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Map<RenderType, RenderType> TRANSLUCENT = new IdentityHashMap<>();
    private static boolean warned;

    public static SubmitNodeCollector of(SubmitNodeCollector base, float opacity) {
        return SubmitWrapper.wrap(base, (to, name, args) -> handle(to, name, args, opacity));
    }

    @SuppressWarnings("unchecked")
    private static boolean handle(OrderedSubmitNodeCollector to, String name, Object[] a, float opacity) {
        // Submit nothing, or the invisible NPC would still write depth and hide water behind it
        if (opacity < 0.004f && !name.equals("submitNameTag") && !name.equals("submitLeash")) return true;
        switch (name) {
            case "submitModel" -> {   // model, state, pose, type, light, overlay, color, uv, outline
                RenderType type = (RenderType) a[3];
                a[3] = translucent(type);
                a[6] = fade((Integer) a[6], opacity, additive(type));
            }
            case "submitItem" -> fadeItem(a, opacity);
            case "submitBlockModel" -> {
                if (a.length == 7) {
                    submitParts(to, (PoseStack) a[0], (List<BlockStateModelPart>) a[2], (int[]) a[3], (Integer) a[4], (Integer) a[5], opacity);
                } else {   // Fabric API version: pose, type function, translucent, parts, mesh, tints, light, overlay, outline
                    submitParts(to, (PoseStack) a[0], (List<BlockStateModelPart>) a[3], (int[]) a[5], (Integer) a[6], (Integer) a[7], opacity);
                }
                return true;
            }
            case "submitMovingBlock" -> {
                submitMovingBlock(to, (PoseStack) a[0], (MovingBlockRenderState) a[1], opacity);
                return true;
            }
            case "submitCustomGeometry" -> {
                RenderType type = (RenderType) a[1];
                RenderType faded = translucent(type);
                if (!faded.hasBlending()) return false;   // Cannot be made translucent, such as lines
                SubmitNodeCollector.CustomGeometryRenderer inner = (SubmitNodeCollector.CustomGeometryRenderer) a[2];
                boolean additive = additive(type);
                a[1] = faded;
                a[2] = (SubmitNodeCollector.CustomGeometryRenderer) (pose, vc) -> inner.render(pose, new FadedVertices(vc, opacity, additive));
            }
            case "submitText" -> {   // Signs and so on. 7: text color, 8: background, 9: outline
                for (int i = 7; i <= 9; i++) a[i] = fade((Integer) a[i], opacity, false);
                if ((Integer) a[7] >>> 24 == 0) return true;
            }
            case "submitShadow" -> {
                List<EntityRenderState.ShadowPiece> pieces = new ArrayList<>();
                for (EntityRenderState.ShadowPiece p : (List<EntityRenderState.ShadowPiece>) a[2]) {
                    pieces.add(new EntityRenderState.ShadowPiece(p.relativeX(), p.relativeY(), p.relativeZ(), p.shapeBelow(), p.alpha() * opacity));
                }
                a[2] = pieces;
            }
            default -> { }
        }
        return false;
    }

    /** Alpha has no effect on additive types, so lower their brightness instead */
    private static int fade(int argb, float opacity, boolean additive) {
        int alpha = Math.round((argb >>> 24) * opacity) << 24;
        if (!additive) return alpha | argb & 0xFFFFFF;
        return alpha | Math.round((argb >> 16 & 255) * opacity) << 16 | Math.round((argb >> 8 & 255) * opacity) << 8 | Math.round((argb & 255) * opacity);
    }

    private static boolean additive(RenderType type) {
        for (var state : type.pipeline().getColorTargetStates()) {
            if (state == null || state.blendFunction().isEmpty()) continue;
            BlendFunction blend = state.blendFunction().get();
            return blend.equals(BlendFunction.ADDITIVE) || blend.equals(BlendFunction.GLINT);
        }
        return false;
    }

    /** pose, context, light, overlay, outline, tints, quads, foil */
    private static void fadeItem(Object[] a, float opacity) {
        int[] tints = (int[]) a[5];
        ItemQuads quads = (ItemQuads) a[6];
        int count = tints.length;
        Identifier blocks = blockAtlas();
        List<BakedQuad> out = new ArrayList<>(quads.all().size());
        for (BakedQuad q : quads.all()) {
            BakedQuad.MaterialInfo m = q.materialInfo();
            count = Math.max(count, m.tintIndex() + 1);
            boolean block = m.sprite().atlasLocation().equals(blocks);
            // Quads without a tint use index 0 (white), the others are shifted by one
            BakedQuad.MaterialInfo faded = new BakedQuad.MaterialInfo(m.sprite(), m.layer(),
                    block ? Sheets.translucentBlockItemSheet() : Sheets.translucentItemSheet(),
                    block ? Sheets.translucentBlockItemGlintSheet() : Sheets.translucentItemGlintSheet(),
                    block ? Sheets.translucentBlockItemGlintSpecialSheet() : Sheets.translucentItemGlintSpecialSheet(),
                    m.tintIndex() + 1, m.shadeDirectionOverride(), m.lightEmission());
            out.add(new BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
                    q.packedUV0(), q.packedUV1(), q.packedUV2(), q.packedUV3(), q.direction(), faded));
        }
        int[] colors = new int[count + 1];
        for (int i = 0; i <= count; i++) colors[i] = fade(i == 0 || i > tints.length ? -1 : tints[i - 1], opacity, false);
        a[5] = colors;
        a[6] = new ItemQuads(out, List.of(), out);
    }

    private static Identifier blockAtlas() {
        return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).location();
    }

    private static void submitParts(OrderedSubmitNodeCollector to, PoseStack ps, List<BlockStateModelPart> source, int[] tints,
                                    int light, int overlay, float opacity) {
        List<BlockStateModelPart> parts = List.copyOf(source);   // It is drawn later, so make a copy
        to.submitCustomGeometry(ps, RenderTypes.entityTranslucentCull(blockAtlas()), (pose, vc) -> {
            QuadInstance instance = new QuadInstance();
            instance.setLightCoords(light);
            instance.setOverlayCoords(overlay);
            for (BlockStateModelPart part : parts) {
                for (int i = 0; i <= DIRECTIONS.length; i++) {
                    for (BakedQuad quad : part.getQuads(i < DIRECTIONS.length ? DIRECTIONS[i] : null)) {
                        int tint = quad.materialInfo().tintIndex();
                        instance.setColor(fade(tint >= 0 && tint < tints.length ? tints[tint] : -1, opacity, false));
                        vc.putBakedQuad(pose, quad, instance);
                    }
                }
            }
        });
    }

    private static void submitMovingBlock(OrderedSubmitNodeCollector to, PoseStack ps, MovingBlockRenderState moving, float opacity) {
        Minecraft mc = Minecraft.getInstance();
        var model = mc.getModelManager().getBlockStateModelSet().get(moving.blockState);
        ModelBlockRenderer renderer = new ModelBlockRenderer(mc.options.ambientOcclusion().get(), false, mc.getBlockColors());
        long seed = moving.blockState.getSeed(moving.randomSeedPos);
        to.submitCustomGeometry(ps, RenderTypes.translucentMovingBlock(), (pose, vc) ->
                renderer.tesselateBlock((x, y, z, quad, instance) -> {
                    for (int i = 0; i < 4; i++) instance.setColor(i, fade(instance.getColor(i), opacity, false));
                    PoseStack.Pose at = pose.copy();
                    at.translate(x, y, z);
                    vc.putBakedQuad(at, quad, instance);
                }, 0f, 0f, 0f, moving, moving.blockPos, moving.blockState, model, seed));
    }

    /** Types that already blend, or have no translucent version, are returned as they are */
    private static RenderType translucent(RenderType type) {
        return TRANSLUCENT.computeIfAbsent(type, t -> {
            if (t.isOutline() || t.hasBlending()) return t;
            Identifier texture = textureOf(t);
            if (texture == null) return t;
            RenderType faded = t.pipeline().isCull() ? RenderTypes.entityTranslucentCull(texture) : RenderTypes.entityTranslucent(texture);
            return t.format().equals(faded.format()) && t.primitiveTopology() == faded.primitiveTopology() ? faded : t;
        });
    }

    /** Reads Sampler0 of the private RenderSetup. Null if there is none */
    private static Identifier textureOf(RenderType type) {
        try {
            for (Object setup : values(type)) {
                if (setup == null || !setup.getClass().getSimpleName().equals("RenderSetup")) continue;
                for (Object v : values(setup)) {
                    if (!(v instanceof Map<?, ?> textures) || textures.get("Sampler0") == null) continue;
                    for (Object part : values(textures.get("Sampler0"))) {
                        if (part instanceof Identifier id) return id;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            if (!warned) {
                warned = true;
                Cinema.LOGGER.warn("[Cinema] could not read the texture of a render type", ex);
            }
        }
        return null;
    }

    private static List<Object> values(Object o) throws ReflectiveOperationException {
        List<Object> out = new ArrayList<>();
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                out.add(f.get(o));
            }
        }
        return out;
    }

    private record FadedVertices(VertexConsumer to, float opacity, boolean additive) implements VertexConsumer {
        @Override public VertexConsumer addVertex(float x, float y, float z) { to.addVertex(x, y, z); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setColor(int color) { to.setColor(fade(color, opacity, additive)); return this; }
        @Override public VertexConsumer setUv(float u, float v) { to.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { to.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { to.setUv2(u, v); return this; }
        @Override public VertexConsumer setUv3(float u, float v) { to.setUv3(u, v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { to.setNormal(x, y, z); return this; }
        @Override public VertexConsumer setLineWidth(float width) { to.setLineWidth(width); return this; }
    }
}
