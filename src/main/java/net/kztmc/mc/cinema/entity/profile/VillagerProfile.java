package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.RegistryHolders;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;

/**
 * VillagerData holds the profession, type and level together, so they are replaced one by one.
 * It is used through reflection, since the class moved between versions.
 */
public final class VillagerProfile extends EntityProfile {
    private static final String[] PROFESSIONS = {"none", "armorer", "butcher", "cartographer", "cleric", "farmer",
            "fisherman", "fletcher", "leatherworker", "librarian", "mason", "nitwit", "shepherd", "toolsmith",
            "weaponsmith"};
    private static final String[] TYPES = {"desert", "jungle", "plains", "savanna", "snow", "swamp", "taiga"};

    public VillagerProfile() {
        super("minecraft:villager", "minecraft:zombie_villager");
        dropdownChoice("profession", "cinema.entity.villager.profession.label", 0, "cinema.entity.villager.profession.value_0", "cinema.entity.villager.profession.value_1", "cinema.entity.villager.profession.value_2", "cinema.entity.villager.profession.value_3", "cinema.entity.villager.profession.value_4", "cinema.entity.villager.profession.value_5", "cinema.entity.villager.profession.value_6", "cinema.entity.villager.profession.value_7",
                "cinema.entity.villager.profession.value_8", "cinema.entity.villager.profession.value_9", "cinema.entity.villager.profession.value_10", "cinema.entity.villager.profession.value_11", "cinema.entity.villager.profession.value_12", "cinema.entity.villager.profession.value_13", "cinema.entity.villager.profession.value_14");
        dropdownChoice("biome", "cinema.entity.villager.biome.label", 2, "cinema.entity.villager.biome.value_0", "cinema.entity.villager.biome.value_1", "cinema.entity.villager.biome.value_2", "cinema.entity.villager.biome.value_3", "cinema.entity.villager.biome.value_4", "cinema.entity.villager.biome.value_5", "cinema.entity.villager.biome.value_6");
        choice("level", "cinema.entity.villager.level.label", 0, "cinema.entity.villager.level.value_0", "cinema.entity.villager.level.value_1", "cinema.entity.villager.level.value_2", "cinema.entity.villager.level.value_3", "cinema.entity.villager.level.value_4");
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int p = Math.max(0, Math.min(PROFESSIONS.length - 1, options.getOrDefault("profession", 0)));
        int t = Math.max(0, Math.min(TYPES.length - 1, options.getOrDefault("biome", 2)));
        int level = Math.max(0, Math.min(4, options.getOrDefault("level", 0))) + 1;   // 1 to 5

        Holder<?> profession = RegistryHolders.get(e, Registries.VILLAGER_PROFESSION, PROFESSIONS[p]);
        Holder<?> type = RegistryHolders.get(e, Registries.VILLAGER_TYPE, TYPES[t]);
        Object data = EntityReflect.call(e, "getVillagerData");
        if (profession == null || type == null || data == null) return;

        data = with(data, "withProfession", profession);
        data = with(data, "withType", type);
        data = with(data, "withLevel", level);
        EntityReflect.invokeFirst(e, List.of("setVillagerData"), data);
    }

    /** Calls one of the with... methods of VillagerData. Returns the data unchanged if that fails */
    private static Object with(Object data, String method, Object value) {
        Object next = EntityReflect.call(data, method, value);
        return next != null ? next : data;
    }
}