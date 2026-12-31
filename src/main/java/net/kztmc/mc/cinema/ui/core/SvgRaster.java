package net.kztmc.mc.cinema.ui.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns an SVG into coverage values. A minimal version for icons: only viewBox and the d of paths, filled with the nonzero rule. */
public final class SvgRaster {
    private SvgRaster() {}

    private static final Pattern VIEW_BOX = Pattern.compile("viewBox\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern PATH = Pattern.compile("<path\\b[^>]*?\\sd\\s*=\\s*\"([^\"]+)\"");
    /** Scan lines per pixel */
    private static final int SUB = 8;
    /** Straight lines per curve */
    private static final int STEPS = 24;

    /** size x size values from 0 to 255, centered with the ratio kept. Throws if it cannot be read */
    public static int[] alpha(String svg, int size) {
        Matcher box = VIEW_BOX.matcher(svg);
        if (!box.find()) throw new IllegalArgumentException("no viewBox");
        String[] b = box.group(1).trim().split("[\\s,]+");
        double minX = Double.parseDouble(b[0]), minY = Double.parseDouble(b[1]);
        double w = Double.parseDouble(b[2]), h = Double.parseDouble(b[3]);
        double scale = size / Math.max(w, h);
        double ox = (size - w * scale) / 2 - minX * scale;
        double oy = (size - h * scale) / 2 - minY * scale;

        List<double[]> edges = new ArrayList<>();   // {x0, y0, x1, y1} in pixels
        Matcher path = PATH.matcher(svg);
        while (path.find()) new Reader(path.group(1), edges, scale, ox, oy).run();

        float[] cover = new float[size * size];
        List<double[]> hits = new ArrayList<>();     // {x, direction}
        for (int row = 0; row < size * SUB; row++) {
            double y = (row + 0.5) / SUB;
            hits.clear();
            for (double[] e : edges) {
                if ((e[1] <= y && e[3] > y) || (e[3] <= y && e[1] > y)) {
                    double x = e[0] + (y - e[1]) / (e[3] - e[1]) * (e[2] - e[0]);
                    hits.add(new double[] {x, e[3] > e[1] ? 1 : -1});
                }
            }
            hits.sort((p, q) -> Double.compare(p[0], q[0]));
            int wind = 0;
            double start = 0;
            for (double[] hit : hits) {
                int before = wind;
                wind += (int) hit[1];
                if (before == 0 && wind != 0) start = hit[0];
                else if (before != 0 && wind == 0) span(cover, size, row / SUB, start, hit[0]);
            }
        }
        int[] out = new int[size * size];
        for (int i = 0; i < out.length; i++) out[i] = Math.min(255, Math.round(cover[i] * 255f / SUB));
        return out;
    }

    private static void span(float[] cover, int size, int py, double from, double to) {
        from = Math.max(0, from);
        to = Math.min(size, to);
        for (int px = (int) from; px < to; px++) {
            cover[py * size + px] += (float) (Math.min(to, px + 1) - Math.max(from, px));
        }
    }

    /** Turns path data into straight lines */
    private static final class Reader {
        private final String d;
        private final List<double[]> edges;
        private final double scale, ox, oy;
        private int i;
        private double x, y, startX, startY;
        private double ctrlX, ctrlY;   // Last control point, for S and T
        private char last = ' ';

        Reader(String d, List<double[]> edges, double scale, double ox, double oy) {
            this.d = d;
            this.edges = edges;
            this.scale = scale;
            this.ox = ox;
            this.oy = oy;
        }

        void run() {
            char cmd = ' ';
            while (true) {
                skip();
                if (i >= d.length()) break;
                if (Character.isLetter(d.charAt(i))) cmd = d.charAt(i++);
                else if (cmd == ' ' || cmd == 'Z' || cmd == 'z') throw new IllegalArgumentException("bad path");
                boolean rel = Character.isLowerCase(cmd);
                double bx = rel ? x : 0, by = rel ? y : 0;
                char up = Character.toUpperCase(cmd);
                switch (up) {
                    case 'M' -> {
                        close();
                        x = bx + num();
                        y = by + num();
                        startX = x;
                        startY = y;
                        cmd = rel ? 'l' : 'L';   // More coordinates after a move are lines
                    }
                    case 'L' -> line(bx + num(), by + num());
                    case 'H' -> line(bx + num(), y);
                    case 'V' -> line(x, by + num());
                    case 'C' -> cubic(bx + num(), by + num(), bx + num(), by + num(), bx + num(), by + num());
                    case 'S' -> {
                        boolean smooth = last == 'C' || last == 'S';
                        double c1x = smooth ? 2 * x - ctrlX : x, c1y = smooth ? 2 * y - ctrlY : y;
                        cubic(c1x, c1y, bx + num(), by + num(), bx + num(), by + num());
                    }
                    case 'Q' -> quad(bx + num(), by + num(), bx + num(), by + num());
                    case 'T' -> {
                        boolean smooth = last == 'Q' || last == 'T';
                        quad(smooth ? 2 * x - ctrlX : x, smooth ? 2 * y - ctrlY : y, bx + num(), by + num());
                    }
                    case 'A' -> {
                        double rx = num(), ry = num(), rot = num();
                        boolean large = flag(), sweep = flag();
                        arc(rx, ry, rot, large, sweep, bx + num(), by + num());
                    }
                    case 'Z' -> close();
                    default -> throw new IllegalArgumentException("unsupported command " + cmd);
                }
                last = up;
            }
            close();
        }

        private void close() {
            if (x != startX || y != startY) line(startX, startY);
        }

        private void line(double nx, double ny) {
            edges.add(new double[] {x * scale + ox, y * scale + oy, nx * scale + ox, ny * scale + oy});
            x = nx;
            y = ny;
        }

        private void cubic(double x1, double y1, double x2, double y2, double x3, double y3) {
            double x0 = x, y0 = y;
            for (int s = 1; s <= STEPS; s++) {
                double t = s / (double) STEPS, u = 1 - t;
                line(u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3,
                        u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3);
            }
            ctrlX = x2;
            ctrlY = y2;
        }

        private void quad(double x1, double y1, double x2, double y2) {
            double x0 = x, y0 = y;
            for (int s = 1; s <= STEPS; s++) {
                double t = s / (double) STEPS, u = 1 - t;
                line(u * u * x0 + 2 * u * t * x1 + t * t * x2, u * u * y0 + 2 * u * t * y1 + t * t * y2);
            }
            ctrlX = x1;
            ctrlY = y1;
        }

        /** Converts the arc from endpoints to its center and splits it into lines, see the appendix of the SVG specification */
        private void arc(double rx, double ry, double degrees, boolean large, boolean sweep, double ex, double ey) {
            rx = Math.abs(rx);
            ry = Math.abs(ry);
            if (rx == 0 || ry == 0 || (ex == x && ey == y)) {
                line(ex, ey);
                return;
            }
            double phi = Math.toRadians(degrees), cos = Math.cos(phi), sin = Math.sin(phi);
            double dx = (x - ex) / 2, dy = (y - ey) / 2;
            double px = cos * dx + sin * dy, py = -sin * dx + cos * dy;
            double over = px * px / (rx * rx) + py * py / (ry * ry);
            if (over > 1) {   // The radius is too small, so enlarge it
                rx *= Math.sqrt(over);
                ry *= Math.sqrt(over);
            }
            double den = rx * rx * py * py + ry * ry * px * px;
            double k = Math.sqrt(Math.max(0, (rx * rx * ry * ry - den) / den)) * (large == sweep ? -1 : 1);
            double cxp = k * rx * py / ry, cyp = -k * ry * px / rx;
            double cx = cos * cxp - sin * cyp + (x + ex) / 2, cy = sin * cxp + cos * cyp + (y + ey) / 2;
            double from = Math.atan2((py - cyp) / ry, (px - cxp) / rx);
            double sweepAngle = Math.atan2((-py - cyp) / ry, (-px - cxp) / rx) - from;
            if (sweep && sweepAngle < 0) sweepAngle += Math.PI * 2;
            if (!sweep && sweepAngle > 0) sweepAngle -= Math.PI * 2;
            for (int s = 1; s < STEPS; s++) {
                double a = from + sweepAngle * s / STEPS;
                line(cx + rx * Math.cos(a) * cos - ry * Math.sin(a) * sin,
                        cy + rx * Math.cos(a) * sin + ry * Math.sin(a) * cos);
            }
            line(ex, ey);
        }

        private void skip() {
            while (i < d.length() && (Character.isWhitespace(d.charAt(i)) || d.charAt(i) == ',')) i++;
        }

        /** Arc flags are a single 0 or 1 and may have no separator */
        private boolean flag() {
            skip();
            return d.charAt(i++) == '1';
        }

        private double num() {
            skip();
            int from = i;
            if (i < d.length() && (d.charAt(i) == '-' || d.charAt(i) == '+')) i++;
            boolean dot = false;
            while (i < d.length()) {
                char c = d.charAt(i);
                if (c >= '0' && c <= '9') i++;
                else if (c == '.' && !dot) {
                    dot = true;
                    i++;
                } else if (c == 'e' || c == 'E') {
                    i += 2;
                } else break;
            }
            return Double.parseDouble(d.substring(from, i));
        }
    }
}
