package net.kztmc.mc.cinema.entity;

import java.util.List;
import net.kztmc.mc.cinema.npc.NpcData;

/**
 * プレイヤーのポーズのプリセット。パーツの位置と回転(PartEdits)を、まとめて入れる。大きさと表示は、変えない。
 * 回転は、度。腕は rx がマイナスで前へ上がり、rz は右腕がプラス・左腕がマイナスで外へ開く。py はプラスが下。
 */
public final class PosePresets {
    private PosePresets() {}

    private static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};

    /** angles は PARTS の順の {rx, ry, rz}。null は 0。drop は、体全体を下げる量(ピクセル) */
    public record Preset(String id, float drop, float[][] angles) {
        public String labelKey() {
            return "cinema.ui.parts.preset." + id;
        }

        public NpcData apply(NpcData d) {
            NpcData out = d;
            for (int i = 0; i < PARTS.length; i++) {
                float[] a = angles[i];
                for (int axis = 0; axis < 3; axis++) {
                    out = out.withOption(PartEdits.key(PARTS[i], PartEdits.Channel.rotation(axis)),
                            PartEdits.encode(a == null ? 0 : a[axis]));
                    out = out.withOption(PartEdits.key(PARTS[i], PartEdits.Channel.position(axis)),
                            PartEdits.encode(axis == 1 ? drop : 0));
                }
            }
            return out;
        }
    }

    private static float[] r(float x, float y, float z) {
        return new float[] {x, y, z};
    }

    private static Preset preset(String id, float drop, float[] head, float[] body,
                                 float[] rightArm, float[] leftArm, float[] rightLeg, float[] leftLeg) {
        return new Preset(id, drop, new float[][] {head, body, rightArm, leftArm, rightLeg, leftLeg});
    }

    public static final List<Preset> ALL = List.of(
            preset("default", 0, null, null, null, null, null, null),
            preset("wave", 0, r(0, 0, 8), null, r(0, 0, 145), r(0, 0, -8), null, null),
            preset("cheer", 0, r(-12, 0, 0), null, r(0, 0, 155), r(0, 0, -155), r(0, 0, 5), r(0, 0, -5)),
            preset("point", 0, null, null, r(-90, -5, 0), r(0, 0, -6), null, null),
            preset("guts", 0, r(-8, 0, 0), null, r(-165, 0, 12), r(-25, 0, -18), r(-8, 0, 6), r(8, 0, -6)),
            preset("tpose", 0, null, null, r(0, 0, 90), r(0, 0, -90), null, null),
            preset("sit", 10, null, null, r(-36, 0, 0), r(-36, 0, 0), r(-81, 18, 4.5f), r(-81, -18, -4.5f)),
            preset("run", 0, r(-5, 0, 0), null, r(60, 0, 8), r(-70, 0, -8), r(-55, 0, 0), r(55, 0, 0)),
            preset("jump", -4, r(-10, 0, 0), null, r(-20, 0, 130), r(-20, 0, -130), r(-45, 0, 5), r(20, 0, -5)),
            preset("fight", 0, r(5, 0, 0), null, r(-75, -20, 0), r(-55, 35, 0), r(18, 0, 6), r(-22, 0, -6)),
            preset("aim", 0, null, null, r(-90, -6, 0), r(-90, 30, 0), r(12, 0, 3), r(-12, 0, -3)),
            preset("think", 0, r(10, 0, -10), null, r(-115, -38, 0), r(-10, 15, 0), null, null),
            preset("sad", 0, r(35, 0, 0), null, r(-8, 0, 3), r(-8, 0, -3), null, null),
            preset("walk", 0, null, null, r(28, 0, 0), r(-28, 0, 0), r(-28, 0, 0), r(28, 0, 0)),
            preset("victory", 0, r(-15, 0, 0), null, r(0, 0, 170), r(0, 0, -18), r(0, 0, 6), r(0, 0, -6)),
            preset("hero", 0, r(-6, 0, 0), null, r(8, 0, 28), r(8, 0, -28), r(0, 0, 9), r(0, 0, -9)),
            preset("salute", 0, null, null, r(-128, -42, 0), r(0, 0, -4), null, null),
            preset("clap", 0, r(5, 0, 0), null, r(-72, -32, 0), r(-72, 32, 0), null, null),
            preset("cross", 0, null, null, r(-48, -52, 0), r(-40, 52, 0), r(0, 0, 4), r(0, 0, -4)),
            preset("pray", 0, r(24, 0, 0), null, r(-62, -34, 0), r(-62, 34, 0), null, null),
            preset("shrug", 0, r(0, 0, 13), null, r(-22, 0, 48), r(-22, 0, -48), null, null),
            preset("surprise", 0, r(-14, 0, 0), null, r(-45, 0, 75), r(-45, 0, -75), r(0, 0, 11), r(0, 0, -11)),
            preset("headache", 0, r(22, 0, 0), null, r(-152, -28, 0), r(-152, 28, 0), null, null),
            preset("punch", 0, r(4, 0, 0), null, r(-92, -8, 0), r(-40, 30, 0), r(22, 0, 5), r(-28, 0, -5)),
            preset("kick", 0, null, null, r(25, 0, 48), r(-35, 0, -48), r(-82, 0, 0), r(6, 0, -4)),
            preset("zombie", 0, null, null, r(-90, 0, 0), r(-90, 0, 0), null, null),
            preset("fly", -6, r(-20, 0, 0), null, r(-178, 0, 4), r(14, 0, -10), r(12, 0, 2), r(28, 0, -2)),
            preset("crouchback", 0, r(-4, 0, 0), null, r(32, -22, 0), r(32, 22, 0), null, null),
            preset("lookback", 0, r(0, 68, 0), null, r(6, 0, 6), r(-6, 0, -6), null, null),
            preset("relax", 10, r(-6, 0, 0), null, r(28, 0, 10), r(28, 0, -10), r(-88, 9, 0), r(-88, -9, 0)),
            preset("cute", 0, r(0, 0, 18), null, r(-12, 0, 18), r(-12, 0, -18), r(0, 0, -2), r(0, 0, 2)));
}
