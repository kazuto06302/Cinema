package net.kztmc.mc.cinema.ui.panel;

import java.util.Locale;
import net.kztmc.mc.cinema.Cinema;

/** Logs the frame time with the preview open and closed to debug.log, every 5 seconds and up to 20 lines per session. */
final class PreviewStats {
    private PreviewStats() {}

    private static final long PERIOD = 5_000_000_000L;
    private static int lines;
    private static boolean open;
    private static long start, last;
    private static int frames, captures;
    private static double closedMs;             // Last frame time measured while closed
    private static long extractNanos, renderNanos, totalNanos;
    private static int width, height;
    private static boolean own;

    /** Called every frame after the level */
    static void frame(boolean previewOpen) {
        if (lines >= 20) return;
        long now = System.nanoTime();
        // Start over after opening, closing or a pause such as loading
        if (previewOpen != open || last == 0 || now - last > 500_000_000L) reset(previewOpen, now);
        else frames++;
        last = now;
        if (now - start < PERIOD || frames == 0) return;
        double ms = (now - start) / 1.0e6 / frames;
        if (!open) {
            closedMs = ms;
        } else if (captures > 0) {
            lines++;
            Cinema.LOGGER.debug(String.format(Locale.ROOT,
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
