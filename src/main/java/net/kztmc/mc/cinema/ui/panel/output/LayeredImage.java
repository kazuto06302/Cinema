package net.kztmc.mc.cinema.ui.panel.output;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * レイヤーつきの画像(PSD・XCF)を書く。Minecraft に依存しない。
 * 画像は1枚ずつ開いて、書いたら閉じる(大きな画像を、全部同時にメモリに置かないため)。
 */
final class LayeredImage {
    private LayeredImage() {}

    /** 開いた画像。at(x, y) は ARGB(アルファを掛けていない色) */
    interface Pixels extends AutoCloseable {
        int width();
        int height();
        int at(int x, int y);
        @Override void close();
    }

    interface Source {
        Pixels open() throws IOException;
    }

    /** name はレイヤー名、visible が false なら、非表示のレイヤーにする */
    record Layer(String name, boolean visible, Source source) {}

    /** 透明でない所を囲む範囲 { 左, 上, 幅, 高さ }。全部透明なら、左上の1画素 */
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

    /** 書き込みをためて、まとめて出す RandomAccessFile(あとから、長さや位置を書き戻すため) */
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

        /** 前に書いた所(at)の 4 バイトを、書き直す */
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

    // ================= PSD =================

    /** PSD を書く。layers は、奥から手前の順。merged は、レイヤーを読めないソフト用の、全部重ねた絵 */
    static void writePsd(Path path, int width, int height, List<Layer> layers, Source merged) throws IOException {
        if (width > 30000 || height > 30000) throw new IOException("too large for PSD: " + width + "x" + height);
        try (Out out = new Out(path)) {
            out.text("8BPS");
            out.u16(1);
            out.zeros(6);
            out.u16(3);   // 全部重ねた絵は、R・G・B だけ
            out.u32(height);
            out.u32(width);
            out.u16(8);
            out.u16(3);   // RGB
            out.u32(0);   // パレット
            out.u32(0);   // 画像の付属情報
            long sectionAt = out.position();
            out.u32(0);
            long layersAt = out.position();
            out.u32(0);

            // レイヤーの一覧(大きさは、先に調べる。中身の長さは、書いたあとで入れる)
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
                    out.u16(c - 1);   // -1 = アルファ、0〜2 = R・G・B
                    out.u32(0);
                }
                out.text("8BIM");
                out.text("norm");
                out.u8(255);   // 不透明度
                out.u8(0);
                out.u8(layer.visible() ? 0 : 2);
                out.u8(0);
                byte[] ascii = asciiName(layer.name());
                int nameSize = (1 + ascii.length + 3) / 4 * 4;
                byte[] unicode = layer.name().getBytes(StandardCharsets.UTF_16BE);
                int uniSize = (4 + unicode.length + 3) / 4 * 4;
                out.u32(4 + 4 + nameSize + 12 + uniSize);
                out.u32(0);   // マスク
                out.u32(0);   // 合成の範囲
                out.u8(ascii.length);
                out.bytes(ascii, ascii.length);
                out.zeros(nameSize - 1 - ascii.length);
                out.text("8BIMluni");   // 日本語の名前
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
                        out.u16(1);   // 圧縮あり(PackBits)
                        packed(out, r[2], r[3], 1, (x, y) -> p.at(r[0] + x, r[1] + y) >>> shift & 255);
                        lengths[c] = out.position() - from;
                    }
                }
                for (int c = 0; c < 4; c++) out.patch32(lengthsAt[i] + c * 6L + 2, lengths[c]);
            }
            if ((out.position() - layersAt) % 2 != 0) out.u8(0);
            out.patch32(layersAt, out.position() - layersAt - 4);
            out.u32(0);   // 全体のマスク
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

    /** PackBits。先に全部の行の長さ、続けて中身。planes 枚ぶんを縦につないで書く(at の y は、つないだ中の行) */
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

    // 古い形の名前(英数字だけ・31文字まで)
    private static byte[] asciiName(String name) {
        String s = name.replaceAll("[^\\x20-\\x7e]", "_");
        return (s.length() > 31 ? s.substring(0, 31) : s).getBytes(StandardCharsets.US_ASCII);
    }

    // ================= XCF(GIMP) =================

    private static final int TILE = 64;

    /** XCF を書く。layers は、奥から手前の順 */
    static void writeXcf(Path path, int width, int height, List<Layer> layers) throws IOException {
        try (Out out = new Out(path)) {
            out.text("gimp xcf file");
            out.u8(0);
            out.u32(width);
            out.u32(height);
            out.u32(0);   // RGB
            property(out, 17, 1);   // 圧縮: RLE
            out.u8(1);
            property(out, 0, 0);
            long pointers = out.position();
            for (int i = 0; i < layers.size(); i++) out.u32(0);
            out.u32(0);   // レイヤーの終わり
            out.u32(0);   // チャンネルなし
            for (int i = 0; i < layers.size(); i++) {
                Layer layer = layers.get(layers.size() - 1 - i);   // XCF は、手前から順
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
                    if (i == 0) property(out, 2, 0);   // 選択中のレイヤー
                    property(out, 6, 4);
                    out.u32(255);   // 不透明度
                    property(out, 8, 4);
                    out.u32(layer.visible() ? 1 : 0);
                    property(out, 15, 8);
                    out.u32(r[0]);
                    out.u32(r[1]);
                    property(out, 7, 4);
                    out.u32(0);   // 通常
                    property(out, 0, 0);
                    long hierarchy = out.position();
                    out.u32(0);
                    out.u32(0);   // マスクなし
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

    /** at の位置に、いまの位置を書き戻す */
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
        out.zeros(at.length + 4);   // 終わりの 0 も
        byte[] raw = new byte[TILE * TILE];
        for (int t = 0; t < columns * rows; t++) {
            long here = out.position();
            for (int b = 0; b < 4; b++) at[t * 4 + b] = (byte) (here >> 24 - b * 8);
            int x0 = t % columns * TILE, y0 = t / columns * TILE;
            int tw = Math.min(TILE, w - x0), th = Math.min(TILE, h - y0);
            for (int c = 0; c < 4; c++) {   // R・G・B・A の順に、まとめて
                int shift = c == 3 ? 24 : 16 - c * 8;
                for (int i = 0; i < tw * th; i++) {
                    raw[i] = (byte) (p.at(r[0] + x0 + i % tw, r[1] + y0 + i / tw) >>> shift);
                }
                tileRle(out, raw, tw * th);
            }
        }
        out.patch(pointers, at);
    }

    /** XCF の RLE: 0〜126 = 次の1バイトを n+1 回、127 = 長いくり返し、128 = 長い並び、129〜255 = 256-n バイトの並び */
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
