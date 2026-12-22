package net.kztmc.mc.cinema.ui.panel.world;

import net.minecraft.core.Direction;

/**
 * 面ごとに、上から重ねる黒の濃さ(0 = そのまま、1 = 真っ黒)。上・下・北・南・西・東の6面。
 * 実際に重ねるのは FaceOverlay。描き終わった画面の深度から、各画素の面の向きを割り出して、向きごとの濃さで黒を重ねる
 * (Iris のパックが描いたあとの画面に重ねるので、パックには関係なく効く)。
 */
public final class FaceLight {
    private FaceLight() {}

    // Direction.ordinal() の順: DOWN, UP, NORTH, SOUTH, WEST, EAST
    private static final float[] alpha = new float[6];

    public static float alpha(Direction d) {
        return alpha[d.ordinal()];
    }

    /** 面に重ねる黒の濃さを決める(0..1) */
    public static void setAlpha(Direction d, float value) {
        alpha[d.ordinal()] = Math.clamp(value, 0f, 1f);
    }

    public static boolean isDefault() {
        for (float a : alpha) if (a > 0f) return false;
        return true;
    }

    public static float[] all() {
        return alpha.clone();
    }

    public static void setAll(float[] values) {
        for (int i = 0; i < 6; i++) alpha[i] = Math.clamp(values[i], 0f, 1f);
    }

    public static void reset() {
        java.util.Arrays.fill(alpha, 0f);
    }
}
