package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** Pouncing and faceplanting set the body pitch, overriding the head pitch slider */
public final class FoxProfile extends EntityProfile {
    private static final String[] COLORS = {"RED", "SNOW"};

    public FoxProfile() {
        super("minecraft:fox");
        choice("state", "cinema.entity.fox.state.label", 0, "cinema.entity.fox.state.value_0", "cinema.entity.fox.state.value_1", "cinema.entity.fox.state.value_2", "cinema.entity.fox.state.value_3", "cinema.entity.fox.state.value_4", "cinema.entity.fox.state.value_5");
        toggle("interested", "cinema.entity.fox.interested.label", false);
        toggle("snow", "cinema.entity.fox.snow.label", false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        // Clear every state first, then set the chosen one
        EntityReflect.invokeFirst(e, List.of("clearStates"));

        int s = options.getOrDefault("state", 0);
        if (s == 1) EntityReflect.invokeFirst(e, List.of("setSitting"), true);
        if (s == 2) EntityReflect.invokeFirst(e, List.of("setSleeping"), true);
        if (s == 3 || s == 4) EntityReflect.invokeFirst(e, List.of("setIsCrouching"), true);
        if (s == 4) EntityReflect.invokeFirst(e, List.of("setIsPouncing"), true);
        if (s == 5) EntityReflect.invokeFirst(e, List.of("setFaceplanted"), true);

        // Amount of the crouch, with its previous value
        float crouch = (s == 3 || s == 4) ? 1f : 0f;
        EntityReflect.setFloat(e, "crouchAmount", crouch);
        EntityReflect.setFloat(e, "crouchAmountO", crouch);

        if (s == 4 || s == 5) {
            float pitch = s == 4 ? -35f : 60f;
            e.setXRot(pitch);
            e.xRotO = pitch;
        }

        boolean interested = options.getOrDefault("interested", 0) == 1;
        EntityReflect.invokeFirst(e, List.of("setIsInterested"), interested);
        float tilt = interested ? 1f : 0f;
        EntityReflect.setFloat(e, "interestedAngle", tilt);
        EntityReflect.setFloat(e, "interestedAngleO", tilt);

        int c = Math.max(0, Math.min(COLORS.length - 1, options.getOrDefault("snow", 0)));
        EntityReflect.invokeWithEnumArg(e, "setVariant", COLORS[c]);
    }
}