package net.kztmc.mc.cinema.ui.panel.output;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * Writes images with layers (PSD and XCF). Independent of Minecraft.
 * Images are opened one at a time, so large ones do not fill the memory.
 */
final class LayeredImage {
    private LayeredImage() {}

    /** An opened image. at(x, y) is ARGB, not multiplied with alpha */
    interface Pixels extends AutoCloseable {
        int width();
        int height();
        int at(int x, int y);
        @Override void close();
    }

    interface Source {
        Pixels open() throws IOException;
    }

    /** visible = false hides the layer in the file */
    record Layer(String name, boolean visible, Source source) {}

    /** {left, top, width, height} of the part that is not transparent, or one pixel if there is none */
    private static int[] bounds(Pixels p, int width, int height) {
        int x0 = width, y0 = height, x1 = -1, y1 = -1;
        int w = Math.min(width, p.width()), h = Math.min(height, p.height());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (p.at(x, y) >>> 24 == 0) continue;
                if (x < x0) x0 = x;
                if (x > x1) x1 = x;
                if (y < y0) y0 = y;
                y1 = y;
            }
        }
        return x1 < 0 ? new int[] {0, 0, 1, 1} : new int[] {x0, y0, x1 - x0 + 1, y1 - y0 + 1};
    }

    /** A buffered RandomAccessFile that can go back to fill in lengths and offsets */
    private static final class Out implements AutoCloseable {
        private final RandomAccessFile file;
        private final byte[] buffer = new byte[1 << 16];
        private int used;
        private long flushed;

        Out(Path path) throws IOException {
            file = new RandomAccessFile(path.toFile(), "rw");
            file.setLength(0);
        }

        long position() {
            return flushed + used;
        }

        void u8(int v) throws IOException {
            if (used == buffer.length) flush();
            buffer[used++] = (byte) v;
        }

        void u16(int v) throws IOException {
            u8(v >> 8);
            u8(v);
        }

        void u32(long v) throws IOException {
            u16((int) (v >> 16));
            u16((int) v);
        }

        void bytes(byte[] b, int length) throws IOException {
            for (int i = 0; i < length; i++) u8(b[i]);
        }

        void text(String s) throws IOException {
            byte[] b = s.getBytes(StandardCharsets.US_ASCII);
            bytes(b, b.length);
        }

        void zeros(int n) throws IOException {
            for (int i = 0; i < n; i++) u8(0);
        }

        /** Overwrites 4 bytes written earlier */
        void patch32(long at, long v) throws IOException {
            flush();
            file.seek(at);
            file.writeInt((int) v);
            file.seek(flushed);
        }

        void patch(long at, byte[] b) throws IOException {
            flush();
            file.seek(at);
            file.write(b);
            file.seek(flushed);
        }

        private void flush() throws IOException {
            file.write(buffer, 0, used);
            flushed += used;
            used = 0;
        }

        @Override
        public void close() throws IOException {
            try (file) {
                flush();
            }
        }
    }

    /** layers are ordered from back to front. merged is the flattened image for software that cannot read layers */
    static void writePsd(Path path, int width, int height, List<Layer> layers, Source merged) throws IOException {
        if (width > 30000 || height > 30000) throw new IOException("too large for PSD: " + width + "x" + height);
        try (Out out = new Out(path)) {
            out.text("8BPS");
            out.u16(1);
            out.zeros(6);
            out.u16(3);   // The flattened image only has R, G and B
            out.u32(height);
            out.u32(width);
            out.u16(8);
            out.u16(3);   // RGB
            out.u32(0);   // Palette
            out.u32(0);   // Image resources
            long sectionAt = out.position();
            out.u32(0);
            long layersAt = out.position();
            out.u32(0);

            // Layer records. The bounds are known now, the data lengths are filled in later
            out.u16(layers.size());
            int[][] rects = new int[layers.size()][];
            long[] lengthsAt = new long[layers.size()];
            for (int i = 0; i < layers.size(); i++) {
                Layer layer = layers.get(i);
                try (Pixels p = layer.source().open()) {
                    rects[i] = bounds(p, width, height);
                }
                int[] r = rects[i];
                out.u32(r[1]);
                out.u32(r[0]);
                out.u32(r[1] + r[3]);
                out.u32(r[0] + r[2]);
                out.u16(4);
                lengthsAt[i] = out.position();
                for (int c = 0; c < 4; c++) {
                    out.u16(c - 1);   // -1 = alpha, 0 to 2 = R, G, B
                    out.u32(0);
                }
                out.text("8BIM");
                out.text("norm");
                out.u8(255);   // Opacity
                out.u8(0);
                out.u8(layer.visible() ? 0 : 2);
                out.u8(0);
                byte[] ascii = asciiName(layer.name());
                int nameSize = (1 + ascii.length + 3) / 4 * 4;
                byte[] unicode = layer.name().getBytes(StandardCharsets.UTF_16BE);
                int uniSize = (4 + unicode.length + 3) / 4 * 4;
                out.u32(4 + 4 + nameSize + 12 + uniSize);
                out.u32(0);   // Mask
                out.u32(0);   // Blending ranges
                out.u8(ascii.length);
                out.bytes(ascii, ascii.length);
                out.zeros(nameSize - 1 - ascii.length);
                out.text("8BIMluni");   // Unicode name
                out.u32(uniSize);
                out.u32(unicode.length / 2);
                out.bytes(unicode, unicode.length);
                out.zeros(uniSize - 4 - unicode.length);
            }
            for (int i = 0; i < layers.size(); i++) {
                int[] r = rects[i];
                long[] lengths = new long[4];
                try (Pixels p = layers.get(i).source().open()) {
                    for (int c = 0; c < 4; c++) {
                        long from = out.position();
                        int shift = c == 0 ? 24 : 24 - c * 8;
                        out.u16(1);   // PackBits compression
                        packed(out, r[2], r[3], 1, (x, y) -> p.at(r[0] + x, r[1] + y) >>> shift & 255);
                        lengths[c] = out.position() - from;
                    }
                }
                for (int c = 0; c < 4; c++) out.patch32(lengthsAt[i] + c * 6L + 2, lengths[c]);
            }
            if ((out.position() - layersAt) % 2 != 0) out.u8(0);
            out.patch32(layersAt, out.position() - layersAt - 4);
            out.u32(0);   // Global mask
            out.patch32(sectionAt, out.position() - sectionAt - 4);

            out.u16(1);
            try (Pixels p = merged.open()) {
                packed(out, width, height, 3, (x, y) -> {
                    int row = y % height;
                    if (x >= p.width() || row >= p.height()) return 0;
                    return p.at(x, row) >>> 16 - y / height * 8 & 255;
                });
            }
        }
    }

    /** PackBits: the lengths of all rows, then the data. The planes are stacked vertically, so y in at counts through all of them */
    private static void packed(Out out, int width, int height, int planes, IntBinaryOperator at) throws IOException {
        int rows = height * planes;
        byte[] lengths = new byte[rows * 2];
        long lengthsAt = out.position();
        out.zeros(lengths.length);
        byte[] raw = new byte[width];
        byte[] coded = new byte[width + width / 128 + 2];
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < width; x++) raw[x] = (byte) at.applyAsInt(x, y);
            int n = packBits(raw, coded);
            lengths[y * 2] = (byte) (n >> 8);
            lengths[y * 2 + 1] = (byte) n;
            out.bytes(coded, n);
        }
        out.patch(lengthsAt, lengths);
    }

    private static int packBits(byte[] in, byte[] out) {
        int n = 0, i = 0;
        while (i < in.length) {
            int run = 1;
            while (i + run < in.length && run < 128 && in[i + run] == in[i]) run++;
            if (run >= 3) {
                out[n++] = (byte) (1 - run);
                out[n++] = in[i];
                i += run;
                continue;
            }
            int from = i;
            while (i < in.length && i - from < 128) {
                if (i + 2 < in.length && in[i] == in[i + 1] && in[i] == in[i + 2]) break;
                i++;
            }
            out[n++] = (byte) (i - from - 1);
            System.arraycopy(in, from, out, n, i - from);
            n += i - from;
        }
        return n;
    }

    // The old name field: ASCII only, up to 31 characters
    private static byte[] asciiName(String name) {
        String s = name.replaceAll("[^\\x20-\\x7e]", "_");
        return (s.length() > 31 ? s.substring(0, 31) : s).getBytes(StandardCharsets.US_ASCII);
    }

    private static final int TILE = 64;

    /** layers are ordered from back to front */
    static void writeXcf(Path path, int width, int height, List<Layer> layers) throws IOException {
        try (Out out = new Out(path)) {
            out.text("gimp xcf file");
            out.u8(0);
            out.u32(width);
            out.u32(height);
            out.u32(0);   // RGB
            property(out, 17, 1);   // RLE compression
            out.u8(1);
            property(out, 0, 0);
            long pointers = out.position();
            for (int i = 0; i < layers.size(); i++) out.u32(0);
            out.u32(0);   // End of the layers
            out.u32(0);   // No channels
            for (int i = 0; i < layers.size(); i++) {
                Layer layer = layers.get(layers.size() - 1 - i);   // XCF starts with the front layer
                pointer(out, pointers + i * 4L);
                try (Pixels p = layer.source().open()) {
                    int[] r = bounds(p, width, height);
                    out.u32(r[2]);
                    out.u32(r[3]);
                    out.u32(1);   // RGBA
                    byte[] name = layer.name().getBytes(StandardCharsets.UTF_8);
                    out.u32(name.length + 1);
                    out.bytes(name, name.length);
                    out.u8(0);
                    if (i == 0) property(out, 2, 0);   // Active layer
                    property(out, 6, 4);
                    out.u32(255);   // Opacity
                    property(out, 8, 4);
                    out.u32(layer.visible() ? 1 : 0);
                    property(out, 15, 8);
                    out.u32(r[0]);
                    out.u32(r[1]);
                    property(out, 7, 4);
                    out.u32(0);   // Normal
                    property(out, 0, 0);
                    long hierarchy = out.position();
                    out.u32(0);
                    out.u32(0);   // No mask
                    pointer(out, hierarchy);
                    out.u32(r[2]);
                    out.u32(r[3]);
                    out.u32(4);
                    long level = out.position();
                    out.u32(0);
                    out.u32(0);
                    pointer(out, level);
                    tiles(out, p, r);
                }
            }
            if (out.position() > 0xFFFFFFFFL) throw new IOException("too large for XCF");
        }
    }

    private static void property(Out out, int type, int length) throws IOException {
        out.u32(type);
        out.u32(length);
    }

    /** Writes the current position to at */
    private static void pointer(Out out, long at) throws IOException {
        out.patch32(at, out.position());
    }

    private static void tiles(Out out, Pixels p, int[] r) throws IOException {
        int w = r[2], h = r[3];
        int columns = (w + TILE - 1) / TILE, rows = (h + TILE - 1) / TILE;
        out.u32(w);
        out.u32(h);
        byte[] at = new byte[columns * rows * 4];
        long pointers = out.position();
        out.zeros(at.length + 4);   // Including the 0 at the end
        byte[] raw = new byte[TILE * TILE];
        for (int t = 0; t < columns * rows; t++) {
            long here = out.position();
            for (int b = 0; b < 4; b++) at[t * 4 + b] = (byte) (here >> 24 - b * 8);
            int x0 = t % columns * TILE, y0 = t / columns * TILE;
            int tw = Math.min(TILE, w - x0), th = Math.min(TILE, h - y0);
            for (int c = 0; c < 4; c++) {   // R, G, B and A one after another
                int shift = c == 3 ? 24 : 16 - c * 8;
                for (int i = 0; i < tw * th; i++) {
                    raw[i] = (byte) (p.at(r[0] + x0 + i % tw, r[1] + y0 + i / tw) >>> shift);
                }
                tileRle(out, raw, tw * th);
            }
        }
        out.patch(pointers, at);
    }

    /**
     * XCF RLE: 0 to 126 = repeat the next byte n+1 times, 127 = long repeat, 128 = long run of different bytes, 129 to 255 =
     * 256-n different bytes
     */
    private static void tileRle(Out out, byte[] in, int size) throws IOException {
        int i = 0;
        while (i < size) {
            int run = 1;
            while (i + run < size && in[i + run] == in[i]) run++;
            if (run >= 3) {
                if (run <= 127) {
                    out.u8(run - 1);
                } else {
                    out.u8(127);
                    out.u16(run);
                }
                out.u8(in[i]);
                i += run;
                continue;
            }
            int from = i;
            while (i < size && !(i + 2 < size && in[i] == in[i + 1] && in[i] == in[i + 2])) i++;
            int n = i - from;
            if (n <= 127) {
                out.u8(256 - n);
            } else {
                out.u8(128);
                out.u16(n);
            }
            for (int k = from; k < i; k++) out.u8(in[k]);
        }
    }
}
