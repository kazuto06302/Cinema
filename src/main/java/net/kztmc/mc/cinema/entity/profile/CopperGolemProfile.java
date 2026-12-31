package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

public final class CopperGolemProfile extends AnimationModeProfile {
    private static final String[] WEATHER = {"UNAFFECTED", "EXPOSED", "WEATHERED", "OXIDIZED"};
    private static final String[] STATES = {"IDLE", "GETTING_ITEM", "GETTING_NO_ITEM", "DROPPING_ITEM", "DROPPING_NO_ITEM"};

    public CopperGolemProfile() {
        super("state", "cinema.entity.copper_golem.state.label",
                new String[] {"cinema.entity.copper_golem.state.value_0", "cinema.entity.copper_golem.state.value_1", "cinema.entity.copper_golem.state.value_2", "cinema.entity.copper_golem.state.value_3", "cinema.entity.copper_golem.state.value_4"},
                new String[] {"idleAnimationState", "interactionGetItemAnimationState",
                        "interactionGetNoItemAnimationState", "interactionDropItemAnimationState",
                        "interactionDropNoItemAnimationState"},
                new float[] {0f, 0f, 0f, 0f, 0f},
                "minecraft:copper_golem");
        dropdownChoice("weather", "cinema.entity.copper_golem.weather.label", 0, "cinema.entity.copper_golem.weather.value_0", "cinema.entity.copper_golem.weather.value_1", "cinema.entity.copper_golem.weather.value_2", "cinema.entity.copper_golem.weather.value_3");
    }

    @Override
    protected void onMode(Entity e, int mode, float time) {
        // Decides, among other things, whether the held item is shown
        EntityReflect.invokeWithEnumArg(e, "setState", STATES[mode]);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        super.applyAnim(e, time, options);
        int w = Math.max(0, Math.min(WEATHER.length - 1, options.getOrDefault("weather", 0)));
        EntityReflect.invokeWithEnumArg(e, "setWeatherState", WEATHER[w]);
    }
}