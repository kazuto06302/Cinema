package net.kztmc.mc.cinema.entity;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;

// Rotation of a whole NPC around X and Z. The yaw uses the vanilla one
public final class EntityRotation {
    private EntityRotation() {}

    // Option keys. The values are integers in 1/100 degree
    public static final String X = "rotx";
    public static final String Z = "rotz";

    // { around X, around Z } in radians
    public static final RenderStateDataKey<float[]> KEY = RenderStateDataKey.create(() -> "cinema:rotation");

    private static final Map<Entity, float[]> BY_ENTITY = Collections.synchronizedMap(new WeakHashMap<>());

    // The values are in 1/100 degree
    public static void set(Entity entity, int xCenti, int zCenti) {
        if (xCenti == 0 && zCenti == 0) {
            BY_ENTITY.remove(entity);
            return;
        }
        BY_ENTITY.put(entity, new float[] {
                (float) Math.toRadians(xCenti / 100.0), (float) Math.toRadians(zCenti / 100.0)});
    }

    public static void attach(Entity entity, EntityRenderState state) {
        float[] rotation = BY_ENTITY.get(entity);
        if (rotation != null) state.setData(KEY, rotation);
    }

    public static float[] of(EntityRenderState state) {
        return state.getData(KEY);
    }
}