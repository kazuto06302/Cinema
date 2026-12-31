package net.kztmc.mc.cinema.entity;

import java.util.*;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

// Per-part edits of an NPC: position, rotation, scale and visibility.
// Stored in the options as "part.<path>.<channel>", as integers in 1/100. Applied after the model is posed, right before it is
// drawn.
public final class PartEdits {
    private PartEdits() {}

    // Set on outline states: draw only this part
    public static final RenderStateDataKey<String> GLOW_KEY = RenderStateDataKey.create(() -> "cinema:part_glow");

    private static String currentGlow;

    // Original flags of parts changed while drawing
    private record Saved(ModelPart part, boolean visible, boolean skipDraw) {}
    private static final List<Saved> saved = new ArrayList<>();

    // Held items are not model parts, so they get special paths
    public static final String ITEM_MAIN = "@item_main";
    public static final String ITEM_OFF = "@item_off";

    private static final String PREFIX = "part.";

    // Marks the state of the selected NPC, the one that gets the axes
    public static final RenderStateDataKey<Boolean> SELECTED_KEY = RenderStateDataKey.create(() -> "cinema:part_selected");

    private static boolean currentSelected;

    public enum Channel {
        PX("px", 0), PY("py", 0), PZ("pz", 0),            // Offset in pixels, 16 = one block
        RX("rx", 0), RY("ry", 0), RZ("rz", 0),            // Added rotation in degrees
        SX("sx", 100), SY("sy", 100), SZ("sz", 100),      // Percent
        VISIBLE("vis", 1);                                // 1 = visible, 0 = hidden

        public final String id;
        public final double def;

        Channel(String id, double def) {
            this.id = id;
            this.def = def;
        }

        public static Channel position(int axis) {
            return values()[axis];
        }

        public static Channel rotation(int axis) {
            return values()[3 + axis];
        }

        public static Channel scale(int axis) {
            return values()[6 + axis];
        }

        public static Channel byId(String id) {
            for (Channel c : values()) {
                if (c.id.equals(id)) return c;
            }
            return null;
        }
    }

    public record PartTransform(float px, float py, float pz, float rx, float ry, float rz,
                                float sx, float sy, float sz, boolean visible) {
        boolean isIdentity() {
            return px == 0 && py == 0 && pz == 0 && rx == 0 && ry == 0 && rz == 0
                    && sx == 100 && sy == 100 && sz == 100 && visible;
        }
    }

    public static final RenderStateDataKey<Map<String, PartTransform>> KEY =
            RenderStateDataKey.create(() -> "cinema:parts");

    private static final Map<Entity, Map<String, PartTransform>> BY_ENTITY =
            Collections.synchronizedMap(new WeakHashMap<>());

    public static String key(String path, Channel channel) {
        return PREFIX + path + "." + channel.id;
    }

    public static int encode(double value) {
        return (int) Math.round(value * 100);
    }

    public static double decode(int stored) {
        return stored / 100.0;
    }

    public static double get(NpcData d, String path, Channel channel) {
        return decode(d.option(key(path, channel), encode(channel.def)));
    }

    public static boolean isEdited(NpcData d, String path) {
        for (Channel c : Channel.values()) {
            if (Math.abs(get(d, path, c) - c.def) > 1e-9) return true;
        }
        return false;
    }

    public static boolean hasAnyEdit(NpcData d) {
        return !parse(d).isEmpty();
    }

    // path: the part to reset, or null for all
    public static NpcData reset(NpcData d, String path) {
        NpcData result = d;
        for (String key : new ArrayList<>(d.style().options().keySet())) {
            if (!key.startsWith(PREFIX)) continue;
            if (path != null && !key.startsWith(PREFIX + path + ".")) continue;
            Channel channel = Channel.byId(key.substring(key.lastIndexOf('.') + 1));
            if (channel != null) result = result.withOption(key, encode(channel.def));
        }
        return result;
    }

    // Leaves out parts that are still at their defaults
    public static Map<String, PartTransform> parse(NpcData d) {
        Map<String, double[]> values = new HashMap<>();
        for (Map.Entry<String, Integer> e : d.style().options().entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(PREFIX)) continue;
            int dot = key.lastIndexOf('.');
            if (dot <= PREFIX.length()) continue;
            Channel channel = Channel.byId(key.substring(dot + 1));
            if (channel == null) continue;
            String path = key.substring(PREFIX.length(), dot);
            values.computeIfAbsent(path, p -> defaults())[channel.ordinal()] = decode(e.getValue());
        }
        Map<String, PartTransform> out = new HashMap<>();
        for (Map.Entry<String, double[]> e : values.entrySet()) {
            double[] v = e.getValue();
            PartTransform t = new PartTransform((float) v[0], (float) v[1], (float) v[2],
                    (float) v[3], (float) v[4], (float) v[5], (float) v[6], (float) v[7], (float) v[8], v[9] >= 0.5);
            if (!t.isIdentity()) out.put(e.getKey(), t);
        }
        return out;
    }

    private static double[] defaults() {
        Channel[] channels = Channel.values();
        double[] out = new double[channels.length];
        for (int i = 0; i < channels.length; i++) out[i] = channels[i].def;
        return out;
    }

    public static void set(Entity entity, NpcData d) {
        Map<String, PartTransform> edits = parse(d);
        if (edits.isEmpty()) BY_ENTITY.remove(entity);
        else BY_ENTITY.put(entity, edits);
    }

    public static void attach(Entity entity, EntityRenderState state) {
        Map<String, PartTransform> edits = BY_ENTITY.get(entity);
        if (edits == null) return;
        state.setData(KEY, edits);
        freeArm(state, edits.get("right_arm"), "rightArmPose");
        freeArm(state, edits.get("left_arm"), "leftArmPose");
    }

    // The game raises an arm slightly when it holds an item. Turn that off for arms with an edited rotation, so the angle is
    // exact
    private static void freeArm(EntityRenderState state, PartTransform t, String field) {
        if (t == null || (t.rx() == 0 && t.ry() == 0 && t.rz() == 0)) return;
        if (!(EntityReflect.getObjectQuiet(state, field) instanceof Enum<?> pose)) return;
        if (!pose.name().equals("ITEM")) return;   // Keep poses for bows, shields and so on
        for (Object k : pose.getDeclaringClass().getEnumConstants()) {
            if (((Enum<?>) k).name().equals("EMPTY")) {
                EntityReflect.setObject(state, field, k);
                return;
            }
        }
    }

    // Render thread only
    private static Map<String, PartTransform> current;

    // Original pose of parts moved while placing a held item
    private record Posed(ModelPart part, float x, float y, float z, float xRot, float yRot, float zRot,
                         float sx, float sy, float sz) {}
    private static final List<Posed> posed = new ArrayList<>();

    // Held items are placed from the arm pose before the model is drawn, so apply the edits just for that (ItemInHandEditMixin)
    public static void poseForItem(Model model, EntityRenderState state) {
        unposeForItem();
        Map<String, PartTransform> edits = state.getData(KEY);
        if (edits == null) return;
        ModelPart root = model.root();
        for (Map.Entry<String, PartTransform> e : edits.entrySet()) {
            if (e.getKey().startsWith("@")) continue;
            ModelPart part = find(root, e.getKey());
            if (part == null) continue;
            posed.add(new Posed(part, part.x, part.y, part.z, part.xRot, part.yRot, part.zRot,
                    part.xScale, part.yScale, part.zScale));
            transform(part, e.getValue());
        }
    }

    public static void unposeForItem() {
        for (Posed p : posed) {
            ModelPart part = p.part();
            part.x = p.x();
            part.y = p.y();
            part.z = p.z();
            part.xRot = p.xRot();
            part.yRot = p.yRot();
            part.zRot = p.zRot();
            part.xScale = p.sx();
            part.yScale = p.sy();
            part.zScale = p.sz();
        }
        posed.clear();
    }

    private static void transform(ModelPart part, PartTransform t) {
        part.x += t.px();
        part.y += t.py();
        part.z += t.pz();
        part.xRot += (float) Math.toRadians(t.rx());
        part.yRot += (float) Math.toRadians(t.ry());
        part.zRot += (float) Math.toRadians(t.rz());
        part.xScale *= t.sx() / 100f;
        part.yScale *= t.sy() / 100f;
        part.zScale *= t.sz() / 100f;
    }

    // Right before the model is posed
    public static void beginModel(Object state) {
        if (state instanceof EntityRenderState es) {
            current = es.getData(KEY);
            currentGlow = es.getData(GLOW_KEY);
            currentSelected = es.getData(SELECTED_KEY) != null;
        } else {
            current = null;
            currentGlow = null;
            currentSelected = false;
        }
    }

    // Restores the changed parts after drawing
    public static void endModel() {
        for (Saved s : saved) {
            s.part().visible = s.visible();
            s.part().skipDraw = s.skipDraw();
        }
        saved.clear();
        current = null;
        currentGlow = null;
        currentSelected = false;
    }

    private static void remember(ModelPart part) {
        saved.add(new Saved(part, part.visible, part.skipDraw));
    }

    public static void applyCurrent(Model model, PoseStack pose) {
        String axisPath = currentSelected ? PartGlow.current() : null;
        if (current == null && currentGlow == null) return;
        ModelPart root = model.root();

        if (current != null) {
            for (Map.Entry<String, PartTransform> e : current.entrySet()) {
                if (e.getKey().startsWith("@")) continue;   // Items are handled in applyItem
                ModelPart part = find(root, e.getKey());
                if (part == null) continue;                 // This model, such as armor, does not have the part
                PartTransform t = e.getValue();
                transform(part, t);
                if (!t.visible()) {
                    remember(part);
                    part.visible = false;
                }
            }
        }

        if (currentGlow != null) isolate(root, currentGlow.split("/"), 0);
        if (axisPath != null) captureAxes(root, axisPath, pose);
    }

    // Leaves only the selected part and its children. Parts on the way are skipped, but their children are not
    private static void isolate(ModelPart part, String[] names, int index) {
        if (index >= names.length) return;   // The selected part and everything below it are drawn as they are
        remember(part);
        part.skipDraw = true;
        if (!(EntityReflect.getObjectQuiet(part, "children") instanceof Map<?, ?> children)) return;
        for (Map.Entry<?, ?> e : children.entrySet()) {
            if (!(e.getValue() instanceof ModelPart child)) continue;
            if (String.valueOf(e.getKey()).equals(names[index])) {
                isolate(child, names, index + 1);
            } else {
                remember(child);
                child.visible = false;
            }
        }
    }

    public static ModelPart find(ModelPart root, String path) {
        ModelPart current = root;
        for (String name : path.split("/")) {
            if (!current.hasChild(name)) return null;
            current = current.getChild(name);
        }
        return current;
    }


    // World position and axes of the selected part.
    // Applies the full pose of its parents but only the offset of the part itself, because offsets move along the parent axes.
    private static void captureAxes(ModelPart root, String path, PoseStack pose) {
        Matrix4f m = new Matrix4f(pose.last().pose());
        compose(m, root, true);
        ModelPart part = root;
        String[] names = path.split("/");
        for (int i = 0; i < names.length; i++) {
            if (!part.hasChild(names[i])) return;
            part = part.getChild(names[i]);
            compose(m, part, i < names.length - 1);
        }
        Vec3 cam = Minecraft.getInstance().gameRenderer.mainCamera().position();   // The pose is relative to the camera
        Vector3f o = m.transformPosition(0, 0, 0, new Vector3f());

        UUID id = NpcManager.selectedId();
        Entity e = id == null ? null : NpcManager.entityOf(id);
        if (e == null) return;
        double distance = Minecraft.getInstance().gameRenderer.mainCamera().position().distanceTo(e.getBoundingBox().getCenter());
        double size = Math.clamp(0.1 * distance, 0.3, 0.8);

        PartAxes.store(path, new Vec3(o.x + cam.x, o.y + cam.y, o.z + cam.z),
                axis(m, 1, 0, 0), axis(m, 0, 1, 0), axis(m, 0, 0, 1), size);
    }

    // withChildren: also apply the rotation and scale that children inherit
    private static void compose(Matrix4f m, ModelPart p, boolean withChildren) {
        m.translate(p.x / 16f, p.y / 16f, p.z / 16f);
        if (!withChildren) return;
        if (p.xRot != 0 || p.yRot != 0 || p.zRot != 0) m.rotateZYX(p.zRot, p.yRot, p.xRot);
        m.scale(p.xScale, p.yScale, p.zScale);
    }

    // Not normalized: gives the direction and length of one model block in the world
    private static Vec3 axis(Matrix4f m, float x, float y, float z) {
        Vector3f d = m.transformDirection(x, y, z, new Vector3f());
        return new Vec3(d.x, d.y, d.z);
    }

    public static void markSelected(EntityRenderState state) {
        state.setData(SELECTED_KEY, Boolean.TRUE);
    }

    // Called right before a held item is drawn (ItemInHandEditMixin). Returns false to skip the item.
    public static boolean applyItem(EntityRenderState state, boolean mainHand, PoseStack pose) {
        String path = mainHand ? ITEM_MAIN : ITEM_OFF;

        // Another part is being outlined, and the item would get an outline as well
        String glow = state.getData(GLOW_KEY);
        if (glow != null && !glow.equals(path)) return false;

        Map<String, PartTransform> edits = state.getData(KEY);
        PartTransform t = edits == null ? null : edits.get(path);

        if (t != null) pose.translate(t.px() / 16f, t.py() / 16f, t.pz() / 16f);
        // The axes come after the offset but before the rotation and scale, as for model parts
        if (state.getData(SELECTED_KEY) != null && path.equals(PartGlow.target())) captureItemAxes(path, pose);

        if (t == null) return true;
        if (!t.visible()) return false;
        pose.rotate(new Quaternionf().rotationZYX(
                (float) Math.toRadians(t.rz()), (float) Math.toRadians(t.ry()), (float) Math.toRadians(t.rx())));
        pose.scale(t.sx() / 100f, t.sy() / 100f, t.sz() / 100f);
        return true;
    }

    private static void captureItemAxes(String path, PoseStack pose) {
        Matrix4f m = pose.last().pose();
        Vec3 cam = Minecraft.getInstance().gameRenderer.mainCamera().position();
        Vector3f o = m.transformPosition(0, 0, 0, new Vector3f());

        UUID id = NpcManager.selectedId();
        Entity e = id == null ? null : NpcManager.entityOf(id);
        if (e == null) return;
        double distance = Minecraft.getInstance().gameRenderer.mainCamera().position().distanceTo(e.getBoundingBox().getCenter());
        double size = Math.clamp(0.2 * distance, 0.4, 1);

        PartAxes.store(path, new Vec3(o.x + cam.x, o.y + cam.y, o.z + cam.z),
                axis(m, 1, 0, 0), axis(m, 0, 1, 0), axis(m, 0, 0, 1), size);
    }
}