package net.kztmc.mc.cinema.ui.widget;

import java.util.Arrays;

/**
 * Draws a gray body from pose angles. Independent of Minecraft.
 * The body has 6 boxes with the size of the player model, seen from the front at an angle and drawn with a depth buffer.
 */
final class PoseRaster {
    private PoseRaster() {}

    // Head, body, right arm, left arm, right leg, left leg: pivot, start and size of the box
    private static final double[][] PIVOT = {{0, 0, 0}, {0, 0, 0}, {-5, 2, 0}, {5, 2, 0}, {-1.9, 12, 0}, {1.9, 12, 0}};
    private static final double[][] FROM = {{-4, -8, -4}, {-4, 0, -2}, {-3, -2, -2}, {-1, -2, -2}, {-2, 0, -2}, {-2, 0, -2}};
    private static final double[][] SIZE = {{8, 8, 8}, {8, 12, 4}, {4, 12, 4}, {4, 12, 4}, {4, 12, 4}, {4, 12, 4}};
    // Faces: 4 corners (x*4 + y*2 + z) and the outward direction
    private static final int[][] FACES = {{0, 1, 3, 2}, {4, 6, 7, 5}, {0, 4, 5, 1}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 5, 7, 3}};
    private static final double[][] NORMALS = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};

    private static final double YAW = Math.toRadians(32);
    private static final double PITCH = Math.toRadians(-10);
    private static final int SS = 3;   // Drawn 3 times larger and scaled down for smooth edges
    private static final int OUTLINE = 0xFF37373A;

    /** angles: {rx, ry, rz} in degrees for the 6 parts, offsets: {px, py, pz} in pixels. Null = 0. Returns ARGB */
    static int[] render(float[][] angles, float[][] offsets, int width, int height) {
        int w = width * SS, h = height * SS;
        double[] depth = new double[w * h];
        Arrays.fill(depth, Double.POSITIVE_INFINITY);
        int[] color = new int[w * h];
        byte[] part = new byte[w * h];
        double scale = w / 34.0;
        double[] light = {-0.35, -0.6, -0.72};
        double length = Math.sqrt(light[0] * light[0] + light[1] * light[1] + light[2] * light[2]);

        for (int p = 0; p < PIVOT.length; p++) {
            float[] a = angles[p];
            float[] o = offsets[p] == null ? new float[3] : offsets[p];
            double[][] corners = new double[8][];
            for (int c = 0; c < 8; c++) {
                double[] v = {FROM[p][0] + SIZE[p][0] * (c >> 2 & 1), FROM[p][1] + SIZE[p][1] * (c >> 1 & 1),
                        FROM[p][2] + SIZE[p][2] * (c & 1)};
                turn(v, a);
                v[0] += PIVOT[p][0] + o[0];
                v[1] += PIVOT[p][1] + o[1] - 8;
                v[2] += PIVOT[p][2] + o[2];
                view(v);
                corners[c] = new double[] {v[0] * scale + w / 2.0, v[1] * scale + h * 0.52, v[2]};
            }
            for (int f = 0; f < FACES.length; f++) {
                double[] n = NORMALS[f].clone();
                turn(n, a);
                view(n);
                if (n[2] >= 0) continue;   // Facing away
                double lit = Math.max(0, (n[0] * light[0] + n[1] * light[1] + n[2] * light[2]) / length);
                int s = (int) (100 + 105 * lit);
                int argb = 0xFF000000 | s << 16 | s << 8 | s;
                int[] q = FACES[f];
                triangle(corners[q[0]], corners[q[1]], corners[q[2]], w, h, depth, color, part, argb, p + 1);
                triangle(corners[q[0]], corners[q[2]], corners[q[3]], w, h, depth, color, part, argb, p + 1);
            }
        }
        outline(w, h, depth, color, part, Math.max(1, Math.round(w / 192f)));
        return shrink(color, width, height);
    }

    private static void turn(double[] v, float[] degrees) {
        if (degrees == null) return;
        rotate(v, 1, 2, Math.toRadians(degrees[0]));
        rotate(v, 2, 0, Math.toRadians(degrees[1]));
        rotate(v, 0, 1, Math.toRadians(degrees[2]));
    }

    private static void view(double[] v) {
        rotate(v, 2, 0, YAW);
        rotate(v, 1, 2, PITCH);
    }

    private static void rotate(double[] v, int i, int j, double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        double a = v[i], b = v[j];
        v[i] = a * c - b * s;
        v[j] = a * s + b * c;
    }

    private static void triangle(double[] a, double[] b, double[] c, int w, int h, double[] depth, int[] color,
                                 byte[] part, int argb, int id) {
        double den = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1]);
        if (Math.abs(den) < 1e-9) return;
        int x0 = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        int x1 = Math.min(w - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int y0 = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        int y1 = Math.min(h - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double px = x + 0.5 - c[0], py = y + 0.5 - c[1];
                double l1 = ((b[1] - c[1]) * px + (c[0] - b[0]) * py) / den;
                double l2 = ((c[1] - a[1]) * px + (a[0] - c[0]) * py) / den;
                double l3 = 1 - l1 - l2;
                if (l1 < -1e-6 || l2 < -1e-6 || l3 < -1e-6) continue;
                double z = l1 * a[2] + l2 * b[2] + l3 * c[2];
                int i = y * w + x;
                if (z >= depth[i]) continue;
                depth[i] = z;
                color[i] = argb;
                part[i] = (byte) id;
            }
        }
    }

    // Dark lines between parts and at large steps in depth, so an arm in front of the body stays visible
    private static void outline(int w, int h, double[] depth, int[] color, byte[] part, int step) {
        boolean[] edge = new boolean[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (part[i] == 0) continue;
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? step : d == 1 ? -step : 0);
                    int ny = y + (d == 2 ? step : d == 3 ? -step : 0);
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int j = ny * w + nx;
                    if (part[j] == 0) continue;
                    // For depth, only the closer side. Between parts, only one of the two sides
                    if (depth[j] - depth[i] > 0.9 || (part[j] != part[i] && (d == 1 || d == 3))) {
                        edge[i] = true;
                        break;
                    }
                }
            }
        }
        for (int i = 0; i < edge.length; i++) {
            if (edge[i]) color[i] = OUTLINE;
        }
    }

    private static int[] shrink(int[] big, int width, int height) {
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int n = 0, r = 0, g = 0, b = 0;
                for (int j = 0; j < SS; j++) {
                    for (int i = 0; i < SS; i++) {
                        int c = big[(y * SS + j) * width * SS + x * SS + i];
                        if (c >>> 24 == 0) continue;
                        n++;
                        r += c >> 16 & 0xFF;
                        g += c >> 8 & 0xFF;
                        b += c & 0xFF;
                    }
                }
                if (n > 0) out[y * width + x] = n * 255 / (SS * SS) << 24 | r / n << 16 | g / n << 8 | b / n;
            }
        }
        return out;
    }
}
