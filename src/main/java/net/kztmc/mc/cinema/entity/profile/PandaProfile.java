package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/**
 * Rolling follows rollCounter (0 to 32), one turn per 32 ticks. Sneezing uses sneezeCounter (0 to 20), eating eatCounter.
 * The main and the hidden gene are set to the same value, since brown only shows if both are brown.
 */
public final class PandaProfile extends EntityProfile {
    private static final String[] GENES = {"NORMAL", "LAZY", "WORRIED", "PLAYFUL", "BROWN", "WEAK", "AGGRESSIVE"};

    public PandaProfile() {
        super("minecraft:panda");
        choice("pose", "cinema.entity.panda.pose.label", 0, "cinema.entity.panda.pose.value_0", "cinema.entity.panda.pose.value_1", "cinema.entity.panda.pose.value_2", "cinema.entity.panda.pose.value_3", "cinema.entity.panda.pose.value_4", "cinema.entity.panda.pose.value_5");
        dropdownChoice("gene", "cinema.entity.panda.gene.label", 0, "cinema.entity.panda.gene.value_0", "cinema.entity.panda.gene.value_1", "cinema.entity.panda.gene.value_2", "cinema.entity.panda.gene.value_3", "cinema.entity.panda.gene.value_4", "cinema.entity.panda.gene.value_5", "cinema.entity.panda.gene.value_6");
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int pose = options.getOrDefault("pose", 0);
        int n = (int) Math.floor(time);

        flag(e, List.of("sit", "setSitting"), "sitAmount", pose == 1 || pose == 5);   // Pandas also sit while eating
        flag(e, List.of("setOnBack"), "onBackAmount", pose == 2);
        flag(e, List.of("roll", "setRolling"), "rollAmount", pose == 3);
        EntityReflect.setInt(e, "rollCounter", pose == 3 ? Math.min(n, 32) : 0);

        flag(e, List.of("sneeze", "setSneezing"), null, pose == 4);
        EntityReflect.invokeFirst(e, List.of("setSneezeCounter"), pose == 4 ? Math.min(n, 20) : 0);

        flag(e, List.of("eat", "setEating"), null, pose == 5);
        EntityReflect.invokeFirst(e, List.of("setEatCounter"), pose == 5 ? Math.max(1, n) : 0);

        String gene = GENES[Math.max(0, Math.min(GENES.length - 1, options.getOrDefault("gene", 0)))];
        EntityReflect.invokeWithEnumArg(e, "setMainGene", gene);
        EntityReflect.invokeWithEnumArg(e, "setHiddenGene", gene);
    }

    private static void flag(Entity e, List<String> methods, String amountField, boolean on) {
        EntityReflect.invokeFirst(e, methods, on);
        if (amountField != null) {
            float v = on ? 1f : 0f;
            EntityReflect.setFloat(e, amountField, v);
            EntityReflect.setFloat(e, amountField + "O", v);
        }
    }
}