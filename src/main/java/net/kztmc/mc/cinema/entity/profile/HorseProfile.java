package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;
import net.kztmc.mc.cinema.ui.core.Tr;

/** 馬。毛色(7種)と模様(5種)。防具は「胴(防具)」、鞍は「脚(鞍)」の装備スロットに入れる。 */
public final class HorseProfile extends EntityProfile {
    private static final String[] COLORS = {"WHITE", "CREAMY", "CHESTNUT", "BROWN", "BLACK", "GRAY", "DARK_BROWN"};
    private static final String[] MARKINGS = {"NONE", "WHITE", "WHITE_FIELD", "WHITE_DOTS", "BLACK_DOTS"};

    public HorseProfile() {
        super("minecraft:horse");
        dropdownChoice("color", Tr.get("cinema.entity.horse.color.label"), 0, Tr.get("cinema.entity.horse.color.value_0"), Tr.get("cinema.entity.horse.color.value_1"), Tr.get("cinema.entity.horse.color.value_2"), Tr.get("cinema.entity.horse.color.value_3"), Tr.get("cinema.entity.horse.color.value_4"), Tr.get("cinema.entity.horse.color.value_5"), Tr.get("cinema.entity.horse.color.value_6"));
        dropdownChoice("markings", Tr.get("cinema.entity.horse.markings.label"), 0, Tr.get("cinema.entity.horse.markings.value_0"), Tr.get("cinema.entity.horse.markings.value_1"), Tr.get("cinema.entity.horse.markings.value_2"), Tr.get("cinema.entity.horse.markings.value_3"), Tr.get("cinema.entity.horse.markings.value_4"));
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int c = Math.max(0, Math.min(COLORS.length - 1, options.getOrDefault("color", 0)));
        int m = Math.max(0, Math.min(MARKINGS.length - 1, options.getOrDefault("markings", 0)));
        EntityReflect.invokeWithEnumArgs(e, "setVariantAndMarkings", COLORS[c], MARKINGS[m]);
    }
}