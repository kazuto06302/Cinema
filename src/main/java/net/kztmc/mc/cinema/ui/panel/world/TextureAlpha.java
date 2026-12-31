package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * Remembers the alpha of textures, to leave transparent pixels out of outlines. Textures that cannot be read as resources, such
 * as skins, return null.
 */
public final class TextureAlpha {
    private TextureAlpha() {}

    /** u, v: 0 to 1 */
    public static final class Sampler {
        private final int w;
        private final int h;
        private final byte[] data;

        private Sampler(int w, int h, byte[] data) {
            this.w = w;
            this.h = h;
            this.data = data;
        }

        /** At least MIN_ALPHA */
        public boolean opaque(float u, float v) {
            int x = Math.max(0, Math.min(w - 1, (int) Math.floor(u * w)));
            int y = Math.max(0, Math.min(h - 1, (int) Math.floor(v * h)));
            return (data[y * w + x] & 0xFF) >= MIN_ALPHA;
        }
    }

    /** Below this counts as transparent */
    private static final int MIN_ALPHA = 12;

    private static final Sampler UNKNOWN = new Sampler(1, 1, new byte[] {(byte) 0xFF});

    private static final Map<Identifier, Sampler> CACHE = new HashMap<>();

    /** Null if it cannot be read or the id is null */
    public static Sampler sampler(Identifier texture) {
        if (texture == null) return null;
        Sampler sampler = CACHE.computeIfAbsent(texture, TextureAlpha::load);
        return sampler == UNKNOWN ? null : sampler;
    }

    private static Sampler load(Identifier id) {
        try {
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(id);
            if (resource.isEmpty()) return UNKNOWN;
            try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
                int w = image.getWidth();
                int h = image.getHeight();
                byte[] data = new byte[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        data[y * w + x] = (byte) (image.getPixel(x, y) >>> 24);
                    }
                }
                return new Sampler(w, h, data);
            }
        } catch (IOException | RuntimeException ex) {
            return UNKNOWN;
        }
    }

    /** For resource reloads */
    public static void clear() {
        CACHE.clear();
    }
}