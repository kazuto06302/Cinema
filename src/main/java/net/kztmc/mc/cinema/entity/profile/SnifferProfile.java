package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.ui.core.Tr;

/** スニッファー。待機・喜ぶ・匂いを探る・嗅ぐ・掘る・出てくる。 */
public final class SnifferProfile extends AnimationModeProfile {
    public SnifferProfile() {
        super("state", Tr.get("cinema.entity.sniffer.state.label"),
                new String[] {Tr.get("cinema.entity.sniffer.state.value_0"), Tr.get("cinema.entity.sniffer.state.value_1"), Tr.get("cinema.entity.sniffer.state.value_2"), Tr.get("cinema.entity.sniffer.state.value_3"), Tr.get("cinema.entity.sniffer.state.value_4"), Tr.get("cinema.entity.sniffer.state.value_5")},
                new String[] {null, "feelingHappyAnimationState", "scentingAnimationState",
                        "sniffingAnimationState", "diggingAnimationState", "risingAnimationState"},
                "minecraft:sniffer");
        // 歩行は、キーフレームのアニメーション。1周期は約2秒、animateWalk の係数は9.0(どちらも推測値)
        walkKeyframe(2.0f, 9.0f);
    }
}