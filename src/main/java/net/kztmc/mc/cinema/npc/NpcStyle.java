package net.kztmc.mc.cinema.npc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** The look of an NPC, saved in the same json object as NpcData. */
public record NpcStyle(
        Optional<String> model,       // Arm width of players, "slim" or "wide". Empty = automatic
        Optional<String> pose,        // Name of a NpcPose
        Optional<Float> animTick,     // In steps of 0.1. Empty = default of the type
        Map<String, Integer> options  // Values that depend on the type, such as the size of a slime
) {
    public static final NpcStyle EMPTY = new NpcStyle(Optional.empty(), Optional.empty(), Optional.empty(), Map.of());

    public static final MapCodec<NpcStyle> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.optionalFieldOf("model").forGetter(NpcStyle::model),
            Codec.STRING.optionalFieldOf("pose").forGetter(NpcStyle::pose),
            Codec.FLOAT.optionalFieldOf("anim_tick").forGetter(NpcStyle::animTick),
            Codec.unboundedMap(Codec.STRING, Codec.INT)
                    .optionalFieldOf("options", Map.of()).forGetter(NpcStyle::options)
    ).apply(i, NpcStyle::new));

    public NpcStyle withModel(Optional<String> v) {
        return new NpcStyle(v, pose, animTick, options);
    }

    public NpcStyle withPose(String v) {
        return new NpcStyle(model, Optional.of(v), animTick, options);
    }

    public NpcStyle withAnimTick(float v) {
        return new NpcStyle(model, pose, Optional.of(v), options);
    }

    public NpcStyle withOption(String key, int value) {
        Map<String, Integer> copy = new HashMap<>(options);
        copy.put(key, value);
        return new NpcStyle(model, pose, animTick, Map.copyOf(copy));
    }
}