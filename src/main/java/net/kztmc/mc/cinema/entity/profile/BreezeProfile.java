package net.kztmc.mc.cinema.entity.profile;


public final class BreezeProfile extends AnimationModeProfile {
    public BreezeProfile() {
        super("state", "cinema.entity.breeze.state.label",
                new String[] {"cinema.entity.breeze.state.value_0", "cinema.entity.breeze.state.value_1", "cinema.entity.breeze.state.value_2", "cinema.entity.breeze.state.value_3", "cinema.entity.breeze.state.value_4", "cinema.entity.breeze.state.value_5"},
                new String[] {"idle", "slide", "slideBack", "longJump", "shoot", "inhale"},
                "minecraft:breeze");
    }
}