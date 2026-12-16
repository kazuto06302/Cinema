package net.kztmc.mc.cinema.ui.widget;

/**
 * スクロールバーの出し引き。スクロールの位置が動いたときだけ出して、止まって少したつと、フェードアウトする。
 * 描くたびに alpha(位置) を呼んで、返った値(0〜1)を、バーの色の透明度に掛ける。
 */
public final class ScrollFade {
    private static final long HOLD_MS = 700;   // 動きが止まってから、そのまま出しておく時間
    private static final long FADE_MS = 300;   // 消えるまでの時間

    private double last = Double.NaN;
    private long movedAt = Long.MIN_VALUE / 2;   // 最初は、出さない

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

    /** 色の透明度に k(0〜1)を掛ける */
    public static int scale(int argb, float k) {
        int a = Math.round((argb >>> 24) * k);
        return (a << 24) | (argb & 0xFFFFFF);
    }
}
