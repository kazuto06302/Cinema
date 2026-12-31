package net.kztmc.mc.cinema.entity;

import java.util.Arrays;
import java.util.List;
import net.kztmc.mc.cinema.npc.NpcData;

/**
 * Player pose presets. They set the position and rotation of parts (PartEdits), not the scale or visibility.
 * Angles are in degrees. For arms, negative rx raises them forward, and rz opens them outward (positive for right, negative for
 * left). Positive py is down.
 */
public final class PosePresets {
    private PosePresets() {}

    static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};

    /**
     * offsets {px, py, pz} in pixels and angles {rx, ry, rz}, in the order of PARTS, null = 0.
     * name: name of a saved pose, null for built-in ones
     */
    public record Preset(String id, String name, float[][] offsets, float[][] angles) {
        public String labelKey() {
            return "cinema.ui.parts.preset." + id;
        }

        public NpcData apply(NpcData d) {
            NpcData out = d;
            for (int i = 0; i < PARTS.length; i++) {
                float[] a = angles[i];
                float[] o = offsets[i];
                for (int axis = 0; axis < 3; axis++) {
                    out = out.withOption(PartEdits.key(PARTS[i], PartEdits.Channel.rotation(axis)),
                            PartEdits.encode(a == null ? 0 : a[axis]));
                    out = out.withOption(PartEdits.key(PARTS[i], PartEdits.Channel.position(axis)),
                            PartEdits.encode(o == null ? 0 : o[axis]));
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
        float[][] offsets = new float[PARTS.length][];
        if (drop != 0) Arrays.setAll(offsets, i -> r(0, drop, 0));   // Lower the whole body
        return new Preset(id, null, offsets, new float[][] {head, body, rightArm, leftArm, rightLeg, leftLeg});
    }

    public static Preset of(NpcData d, String name) {
        float[][] offsets = new float[PARTS.length][3];
        float[][] angles = new float[PARTS.length][3];
        for (int i = 0; i < PARTS.length; i++) {
            for (int axis = 0; axis < 3; axis++) {
                offsets[i][axis] = (float) PartEdits.get(d, PARTS[i], PartEdits.Channel.position(axis));
                angles[i][axis] = (float) PartEdits.get(d, PARTS[i], PartEdits.Channel.rotation(axis));
            }
        }
        return custom(name, offsets, angles);
    }

    /** The id comes from the content, since the preview image is cached per id */
    static Preset custom(String name, float[][] offsets, float[][] angles) {
        String id = "user_" + Integer.toHexString(Arrays.deepHashCode(offsets))
                + "_" + Integer.toHexString(Arrays.deepHashCode(angles));
        return new Preset(id, name, offsets, angles);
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
