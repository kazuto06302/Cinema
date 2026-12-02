package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.RegistryHolders;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.kztmc.mc.cinema.ui.core.Tr;

/**
 * 村人・ゾンビ村人。職業・種類(バイオーム)・レベルを選べる。
 * 村人のデータ(VillagerData)は、この3つで1組なので、いまの値に、順に差し替えて書き戻す。
 * クラスの場所が版で違うので、VillagerData は、リフレクションで扱う。
 */
public final class VillagerProfile extends EntityProfile {
    private static final String[] PROFESSIONS = {"none", "armorer", "butcher", "cartographer", "cleric", "farmer",
            "fisherman", "fletcher", "leatherworker", "librarian", "mason", "nitwit", "shepherd", "toolsmith",
            "weaponsmith"};
    private static final String[] TYPES = {"desert", "jungle", "plains", "savanna", "snow", "swamp", "taiga"};

    public VillagerProfile() {
        super("minecraft:villager", "minecraft:zombie_villager");
        dropdownChoice("profession", Tr.get("cinema.entity.villager.profession.label"), 0, Tr.get("cinema.entity.villager.profession.value_0"), Tr.get("cinema.entity.villager.profession.value_1"), Tr.get("cinema.entity.villager.profession.value_2"), Tr.get("cinema.entity.villager.profession.value_3"), Tr.get("cinema.entity.villager.profession.value_4"), Tr.get("cinema.entity.villager.profession.value_5"), Tr.get("cinema.entity.villager.profession.value_6"), Tr.get("cinema.entity.villager.profession.value_7"),
                Tr.get("cinema.entity.villager.profession.value_8"), Tr.get("cinema.entity.villager.profession.value_9"), Tr.get("cinema.entity.villager.profession.value_10"), Tr.get("cinema.entity.villager.profession.value_11"), Tr.get("cinema.entity.villager.profession.value_12"), Tr.get("cinema.entity.villager.profession.value_13"), Tr.get("cinema.entity.villager.profession.value_14"));
        dropdownChoice("biome", Tr.get("cinema.entity.villager.biome.label"), 2, Tr.get("cinema.entity.villager.biome.value_0"), Tr.get("cinema.entity.villager.biome.value_1"), Tr.get("cinema.entity.villager.biome.value_2"), Tr.get("cinema.entity.villager.biome.value_3"), Tr.get("cinema.entity.villager.biome.value_4"), Tr.get("cinema.entity.villager.biome.value_5"), Tr.get("cinema.entity.villager.biome.value_6"));
        choice("level", Tr.get("cinema.entity.villager.level.label"), 0, Tr.get("cinema.entity.villager.level.value_0"), Tr.get("cinema.entity.villager.level.value_1"), Tr.get("cinema.entity.villager.level.value_2"), Tr.get("cinema.entity.villager.level.value_3"), Tr.get("cinema.entity.villager.level.value_4"));
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int p = Math.max(0, Math.min(PROFESSIONS.length - 1, options.getOrDefault("profession", 0)));
        int t = Math.max(0, Math.min(TYPES.length - 1, options.getOrDefault("biome", 2)));
        int level = Math.max(0, Math.min(4, options.getOrDefault("level", 0))) + 1;   // 1〜5

        Holder<?> profession = RegistryHolders.get(e, Registries.VILLAGER_PROFESSION, PROFESSIONS[p]);
        Holder<?> type = RegistryHolders.get(e, Registries.VILLAGER_TYPE, TYPES[t]);
        Object data = EntityReflect.call(e, "getVillagerData");
        if (profession == null || type == null || data == null) return;

        data = with(data, "withProfession", profession);
        data = with(data, "withType", type);
        data = with(data, "withLevel", level);
        EntityReflect.invokeFirst(e, List.of("setVillagerData"), data);
    }

    /** VillagerData の with○○ を呼ぶ。呼べなければ、元のまま */
    private static Object with(Object data, String method, Object value) {
        Object next = EntityReflect.call(data, method, value);
        return next != null ? next : data;
    }
}