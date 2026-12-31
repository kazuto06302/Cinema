package net.kztmc.mc.cinema.npc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.item.ItemStack;

/**
 * The definition of one NPC. Entities are created from it whenever the world is entered.
 * Settings of the look are in NpcStyle, because a codec group holds at most 16 fields. Add new ones there with optionalFieldOf,
 * so that older files can still be read.
 */
public record NpcData(
        UUID id,
        String kind,              // "player", "mob" and so on
        String entityType,        // Such as "minecraft:zombie", or "minecraft:player" for players
        Optional<String> skin,    // User name of the skin
        String dimension,
        double x, double y, double z,
        float yRot, float xRot, float headYRot, float bodyYRot,
        Map<String, ItemStack> equipment, // By EquipmentSlot#getName()
        NpcStyle style
) {
    public static final String PLAYER = "player";
    public static final String MOB = "mob";
    public static final String BLOCK = "block";
    public static final String CAMERA = "camera";
    public static final String PARTICLE = "particle";
    public static final String IMAGE = "image";
    public static final String MODEL = "model";
    public static final String GUI = "gui";
    public static final String CRACK = "crack";   // Cracks on a block of the world

    public static final Codec<NpcData> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(NpcData::id),
            Codec.STRING.fieldOf("kind").forGetter(NpcData::kind),
            Codec.STRING.fieldOf("entity_type").forGetter(NpcData::entityType),
            Codec.STRING.optionalFieldOf("skin").forGetter(NpcData::skin),
            Codec.STRING.fieldOf("dimension").forGetter(NpcData::dimension),
            Codec.DOUBLE.fieldOf("x").forGetter(NpcData::x),
            Codec.DOUBLE.fieldOf("y").forGetter(NpcData::y),
            Codec.DOUBLE.fieldOf("z").forGetter(NpcData::z),
            Codec.FLOAT.fieldOf("y_rot").forGetter(NpcData::yRot),
            Codec.FLOAT.fieldOf("x_rot").forGetter(NpcData::xRot),
            Codec.FLOAT.fieldOf("head_y_rot").forGetter(NpcData::headYRot),
            Codec.FLOAT.fieldOf("body_y_rot").forGetter(NpcData::bodyYRot),
            Codec.unboundedMap(Codec.STRING, ItemStack.OPTIONAL_CODEC)
                    .optionalFieldOf("equipment", Map.of()).forGetter(NpcData::equipment),
            NpcStyle.CODEC.forGetter(NpcData::style)
    ).apply(i, NpcData::new));

    public static NpcData create(String kind, String entityType, String skin,
                                 String dimension, double x, double y, double z, float yaw) {
        return new NpcData(UUID.randomUUID(), kind, entityType, Optional.ofNullable(skin), dimension,
                x, y, z, yaw, 0f, yaw, yaw, Map.of(), NpcStyle.EMPTY);
    }

    public Optional<String> model() {
        return style.model();
    }

    public Optional<String> pose() {
        return style.pose();
    }

    public Optional<Float> animTick() {
        return style.animTick();
    }

    public Map<String, Integer> options() {
        return style.options();
    }

    public NpcPose npcPose() {
        return NpcPose.of(style.pose().orElse(null));
    }

    /** Default of the entity type if nothing is saved */
    public float animTickOrDefault() {
        return style.animTick().orElse((float) EntityTweaks.defaultAnimTick(entityType));
    }

    public int option(String key, int def) {
        return style.options().getOrDefault(key, def);
    }

    private NpcData withStyle(NpcStyle s) {
        return new NpcData(id, kind, entityType, skin, dimension, x, y, z, yRot, xRot, headYRot, bodyYRot,
                equipment, s);
    }

    public NpcData withTransform(double x, double y, double z, float yRot, float xRot, float headYRot, float bodyYRot) {
        return new NpcData(id, kind, entityType, skin, dimension, x, y, z, yRot, xRot, headYRot, bodyYRot,
                equipment, style);
    }

    public NpcData withEquipment(Map<String, ItemStack> eq) {
        return new NpcData(id, kind, entityType, skin, dimension, x, y, z, yRot, xRot, headYRot, bodyYRot,
                Map.copyOf(eq), style);
    }

    public NpcData withPose(NpcPose p) {
        return withStyle(style.withPose(p.name()));
    }

    public NpcData withModel(Optional<String> m) {
        return withStyle(style.withModel(m));
    }

    public NpcData withAnimTick(float tick) {
        return withStyle(style.withAnimTick(Math.round(tick * 10f) / 10f));
    }

    public NpcData withOption(String key, int value) {
        return withStyle(style.withOption(key, value));
    }

    /** Blank removes it */
    public NpcData withSkin(String name) {
        return new NpcData(id, kind, entityType, Optional.ofNullable(name == null || name.isBlank() ? null : name),
                dimension, x, y, z, yRot, xRot, headYRot, bodyYRot, equipment, style);
    }

    public NpcData withEntityType(String type) {
        return new NpcData(id, kind, type, skin, dimension, x, y, z, yRot, xRot, headYRot, bodyYRot, equipment, style);
    }

    public NpcData withCoords(double x, double y, double z) {
        return new NpcData(id, kind, entityType, skin, dimension, x, y, z, yRot, xRot, headYRot, bodyYRot, equipment, style);
    }

    public NpcData withId(UUID newId) {
        return new NpcData(newId, kind, entityType, skin, dimension, x, y, z, yRot, xRot, headYRot, bodyYRot, equipment, style);
    }

    public NpcData withDimension(String dim) {
        return new NpcData(id, kind, entityType, skin, dim, x, y, z, yRot, xRot, headYRot, bodyYRot, equipment, style);
    }
}