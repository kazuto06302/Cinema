package net.kztmc.mc.cinema.npc;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;

/**
 * Tells whether a skin is one of the default skins, such as Steve or Alex.
 * Accounts that picked one get a normal skin URL, so the pixels are compared. Older versions and slightly edited copies count as
 * default too.
 * Arms are left out, since their layout depends on their width.
 */
final class DefaultSkins {
    private DefaultSkins() {}

    private static final String[] NAMES = {"alex", "ari", "efe", "kai", "makena", "noor", "steve", "sunny", "zuri"};
    /** {x0, y0, x1, y1}: the head, then the legs and body */
    private static final int[][] AREAS = {{0, 0, 32, 16}, {0, 16, 40, 32}};
    private static final int TOLERANCE = 24;      // Largest difference per channel that counts as equal
    private static final float SAME = 0.8f;       // Above this share it is a default skin. Different default skins only reach 0.25

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final Map<String, Boolean> KNOWN = new ConcurrentHashMap<>();
    private static List<int[]> samples;

    /** Throws IOException if the image cannot be downloaded */
    static boolean isDefault(String url) throws IOException {
        Boolean known = KNOWN.get(url);
        if (known != null) return known;
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(download(url)));
        if (image == null || image.getWidth() < 64 || image.getHeight() < 32) return false;
        int[] pixels = pixels(image);
        boolean same = false;
        for (int[] sample : samples()) same |= similarity(sample, pixels) > SAME;
        KNOWN.put(url, same);
        return same;
    }

    private static byte[] download(String url) throws IOException {
        URI uri = URI.create(url.replaceFirst("^http:", "https:"));
        try {
            HttpResponse<byte[]> response = HTTP.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** Uses the original images, even if a resource pack replaces them */
    private static synchronized List<int[]> samples() throws IOException {
        if (samples != null) return samples;
        List<int[]> list = new ArrayList<>();
        for (String name : NAMES) {
            try (InputStream in = Minecraft.class.getResourceAsStream(
                    "/assets/minecraft/textures/entity/player/wide/" + name + ".png")) {
                BufferedImage image = in == null ? null : ImageIO.read(in);
                if (image != null) list.add(pixels(image));
            }
        }
        samples = list;
        return list;
    }

    private static int[] pixels(BufferedImage image) {
        int count = 0;
        for (int[] a : AREAS) count += (a[2] - a[0]) * (a[3] - a[1]);
        int[] out = new int[count];
        int i = 0;
        for (int[] a : AREAS) {
            for (int y = a[1]; y < a[3]; y++) {
                for (int x = a[0]; x < a[2]; x++) out[i++] = image.getRGB(x, y);
            }
        }
        return out;
    }

    /** Share of equal colors (0 to 1) where the default skin has a color */
    private static float similarity(int[] sample, int[] other) {
        int all = 0, same = 0;
        for (int i = 0; i < sample.length; i++) {
            if (sample[i] >>> 24 < 128) continue;
            all++;
            if (near(sample[i], other[i], 16) && near(sample[i], other[i], 8) && near(sample[i], other[i], 0)) same++;
        }
        return all == 0 ? 0f : same / (float) all;
    }

    private static boolean near(int a, int b, int shift) {
        return Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)) <= TOLERANCE;
    }
}
