package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.RegistryHolders;
import net.kztmc.mc.cinema.entity.profile.animation.NeutralMobs;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.kztmc.mc.cinema.ui.core.Tr;

/** オオカミ。種類(9種)、飼い犬(首輪の色つき)、攻撃モード(怒っている)。 */
public final class WolfProfile extends EntityProfile {
    private static final String[] VARIANTS =
            {"pale", "spotted", "snowy", "black", "ashen", "rusty", "woods", "chestnut", "striped"};

    public WolfProfile() {
        super("minecraft:wolf");
        choice("variant", Tr.get("cinema.entity.wolf.variant.label"), 0,
                Tr.get("cinema.entity.wolf.variant.value_0"), Tr.get("cinema.entity.wolf.variant.value_1"), Tr.get("cinema.entity.wolf.variant.value_2"), Tr.get("cinema.entity.wolf.variant.value_3"), Tr.get("cinema.entity.wolf.variant.value_4"), Tr.get("cinema.entity.wolf.variant.value_5"), Tr.get("cinema.entity.wolf.variant.value_6"), Tr.get("cinema.entity.wolf.variant.value_7"), Tr.get("cinema.entity.wolf.variant.value_8"));
        toggle("tame", Tr.get("cinema.entity.wolf.tame.label"), false);
        option("collar", Tr.get("cinema.entity.wolf.collar.label"), 0, 15, 14);   // 14 = 赤
        toggle("attack", Tr.get("cinema.entity.wolf.attack.label"), false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int v = Math.max(0, Math.min(VARIANTS.length - 1, options.getOrDefault("variant", 0)));
        Holder<?> variant = RegistryHolders.get(e, Registries.WOLF_VARIANT, VARIANTS[v]);
        if (variant != null) {
            EntityReflect.invokeFirst(e, List.of("setVariant"), variant);
        }

        boolean tame = options.getOrDefault("tame", 0) == 1;
        EntityReflect.invokeFirst(e, List.of("setTame"), tame, false);
        if (tame) {
            EntityReflect.invokeFirst(e, List.of("setCollarColor"), DyeColor.byId(options.getOrDefault("collar", 14)));
        }
        NeutralMobs.setAngry(e, options.getOrDefault("attack", 0) == 1);
    }
}