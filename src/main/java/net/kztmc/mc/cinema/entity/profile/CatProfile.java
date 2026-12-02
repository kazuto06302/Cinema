package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.RegistryHolders;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.kztmc.mc.cinema.ui.core.Tr;

/** ネコ。種類(11種)と、飼い猫(首輪の色つき)。 */
public final class CatProfile extends EntityProfile {
    private static final String[] VARIANTS = {"tabby", "black", "red", "siamese", "british_shorthair", "calico",
            "persian", "ragdoll", "white", "jellie", "all_black"};

    public CatProfile() {
        super("minecraft:cat");
        choice("variant", Tr.get("cinema.entity.cat.variant.label"), 0, Tr.get("cinema.entity.cat.variant.value_0"), Tr.get("cinema.entity.cat.variant.value_1"), Tr.get("cinema.entity.cat.variant.value_2"), Tr.get("cinema.entity.cat.variant.value_3"), Tr.get("cinema.entity.cat.variant.value_4"), Tr.get("cinema.entity.cat.variant.value_5"),
                Tr.get("cinema.entity.cat.variant.value_6"), Tr.get("cinema.entity.cat.variant.value_7"), Tr.get("cinema.entity.cat.variant.value_8"), Tr.get("cinema.entity.cat.variant.value_9"), Tr.get("cinema.entity.cat.variant.value_10"));
        toggle("tame", Tr.get("cinema.entity.cat.tame.label"), false);
        option("collar", Tr.get("cinema.entity.cat.collar.label"), 0, 15, 14);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int v = Math.max(0, Math.min(VARIANTS.length - 1, options.getOrDefault("variant", 0)));
        Holder<?> variant = RegistryHolders.get(e, Registries.CAT_VARIANT, VARIANTS[v]);
        if (variant != null) {
            EntityReflect.invokeFirst(e, List.of("setVariant"), variant);
        }

        boolean tame = options.getOrDefault("tame", 0) == 1;
        EntityReflect.invokeFirst(e, List.of("setTame"), tame, false);
        if (tame) {
            EntityReflect.invokeFirst(e, List.of("setCollarColor"), DyeColor.byId(options.getOrDefault("collar", 14)));
        }
    }
}