package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;

/**
 * 熱帯魚。水中の設定は、ほかの魚と同じ(常に水中)。種類(模様12種)と、体の色・模様の色(染料の16色)を選べる。
 * 種類の大小(大きい型・小さい型)は、模様で決まる。
 */
public final class TropicalFishProfile extends WaterProfile {
    private static final String[] PATTERNS = {"KOB", "SUNSTREAK", "SNOOPER", "DASHER", "BRINELY", "SPOTTY",
            "FLOPPER", "STRIPEY", "GLITTER", "BLOCKFISH", "BETTY", "CLAYFISH"};

    public TropicalFishProfile() {
        super(true, false, "minecraft:tropical_fish");
        dropdownChoice("pattern", "cinema.entity.tropical_fish.pattern.label", 0, keys("cinema.entity.tropical_fish.pattern.value_", PATTERNS.length));
        dropdownChoice("base_color", "cinema.entity.tropical_fish.base_color.label", 0, keys("cinema.entity.dye.value_", 16));
        dropdownChoice("pattern_color", "cinema.entity.tropical_fish.pattern_color.label", 0, keys("cinema.entity.dye.value_", 16));
    }

    private static String[] keys(String prefix, int count) {
        String[] k = new String[count];
        for (int i = 0; i < count; i++) k[i] = prefix + i;
        return k;
    }

    @Override
    protected void applyExtra(Entity e, float time, Map<String, Integer> options) {
        int pattern = Math.clamp(options.getOrDefault("pattern", 0), 0, PATTERNS.length - 1);
        DyeColor base = DyeColor.byId(Math.clamp(options.getOrDefault("base_color", 0), 0, 15));
        DyeColor accent = DyeColor.byId(Math.clamp(options.getOrDefault("pattern_color", 0), 0, 15));
        EntityReflect.invokeWithEnumArg(e, "setPattern", PATTERNS[pattern]);
        EntityReflect.invokeWithEnumArg(e, "setBaseColor", base.name());
        EntityReflect.invokeWithEnumArg(e, "setPatternColor", accent.name());
    }
}
