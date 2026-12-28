package net.kztmc.mc.cinema.ui.panel;

import net.kztmc.mc.cinema.Cinema;

/**
 * カメラのプレビューの重さの記録。閉じているときと開いているときの、1フレームの時間を比べて、debug.log に出す。
 * 5秒ごとに1行、ゲームを起動してから 20 行まで。
 */
final class PreviewStats {
    private PreviewStats() {}

    private static final long PERIOD = 5_000_000_000L;
    private static int lines;
    private static boolean open;
    private static long start, last;
    private static int frames, captures;
    private static double closedMs;             // 最後に測った、閉じているときの1フレームの時間
    private static long extractNanos, renderNanos, totalNanos;
    private static int width, height;
    private static boolean own;

    /** 毎フレーム(レベルを描いたあと)呼ぶ */
    static void frame(boolean previewOpen) {
        if (lines >= 20) return;
        long now = System.nanoTime();
        // 開け閉めした・止まっていた(読み込みなど)ときは、測り直す
        if (previewOpen != open || last == 0 || now - last > 500_000_000L) reset(previewOpen, now);
        else frames++;
        last = now;
        if (now - start < PERIOD || frames == 0) return;
        double ms = (now - start) / 1.0e6 / frames;
        if (!open) {
            closedMs = ms;
        } else if (captures > 0) {
            lines++;
            Cinema.LOGGER.debug(String.format(java.util.Locale.ROOT,
                    "[Cinema][Preview] frame %.2f ms (closed %.2f ms), %.1f captures/s at %dx%d%s, cpu per capture: extract %.2f + render %.2f, all %.2f ms",
                    ms, closedMs, captures / ((now - start) / 1.0e9), width, height, own ? " (own shader pipeline)" : "",
                    extractNanos / 1.0e6 / captures, renderNanos / 1.0e6 / captures, totalNanos / 1.0e6 / captures));
        }
        reset(open, now);
    }

    static void captured(long extract, long render, long total, int w, int h, boolean ownPipeline) {
        captures++;
        extractNanos += extract;
        renderNanos += render;
        totalNanos += total;
        width = w;
        height = h;
        own = ownPipeline;
    }

    private static void reset(boolean previewOpen, long now) {
        open = previewOpen;
        start = now;
        frames = captures = 0;
        extractNanos = renderNanos = totalNanos = 0;
    }
}
