package net.kztmc.mc.cinema.ui.widget;

/**
 * Shows a scroll bar while the position changes and fades it out afterwards.
 * Call alpha(position) on every draw and multiply the color of the bar with the result (0 to 1).
 */
public final class ScrollFade {
    private static final long HOLD_MS = 700;   // How long it stays after the last movement
    private static final long FADE_MS = 300;   // How long it takes to fade out

    private double last = Double.NaN;
    private long movedAt = Long.MIN_VALUE / 2;   // Hidden at first

    public float alpha(double position) {
        long now = System.currentTimeMillis();
        if (position != last) {
            if (!Double.isNaN(last)) movedAt = now;
            last = position;
        }
        long idle = now - movedAt;
        if (idle < HOLD_MS) return 1f;
        return Math.max(0f, 1f - (idle - HOLD_MS) / (float) FADE_MS);
    }

    /** Multiplies the alpha of the color with k (0 to 1) */
    public static int scale(int argb, float k) {
        int a = Math.round((argb >>> 24) * k);
        return (a << 24) | (argb & 0xFFFFFF);
    }
}
