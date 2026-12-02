package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.ui.core.Tr;

/** ブリーズ。アイドル・滑空・滑空から戻る・ロングジャンプ・発射・息を吸う。時間スライダーで動かす。 */
public final class BreezeProfile extends AnimationModeProfile {
    public BreezeProfile() {
        super("state", Tr.get("cinema.entity.breeze.state.label"),
                new String[] {Tr.get("cinema.entity.breeze.state.value_0"), Tr.get("cinema.entity.breeze.state.value_1"), Tr.get("cinema.entity.breeze.state.value_2"), Tr.get("cinema.entity.breeze.state.value_3"), Tr.get("cinema.entity.breeze.state.value_4"), Tr.get("cinema.entity.breeze.state.value_5")},
                new String[] {"idle", "slide", "slideBack", "longJump", "shoot", "inhale"},
                "minecraft:breeze");
    }
}