package net.kztmc.mc.cinema.entity.profile;


public final class SnifferProfile extends AnimationModeProfile {
    public SnifferProfile() {
        super("state", "cinema.entity.sniffer.state.label",
                new String[] {"cinema.entity.sniffer.state.value_0", "cinema.entity.sniffer.state.value_1", "cinema.entity.sniffer.state.value_2", "cinema.entity.sniffer.state.value_3", "cinema.entity.sniffer.state.value_4", "cinema.entity.sniffer.state.value_5"},
                new String[] {null, "feelingHappyAnimationState", "scentingAnimationState",
                        "sniffingAnimationState", "diggingAnimationState", "risingAnimationState"},
                "minecraft:sniffer");
        // About 2 s per cycle, with a factor of 9.0. Both are estimates
        walkKeyframe(2.0f, 9.0f);
    }
}