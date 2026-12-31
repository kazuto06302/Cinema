package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;

/** Cape images in config/cinema/capes/<name>.png. Capes listed in capes.csv are downloaded if they have a hash. */
public final class CapeLibrary {
    private CapeLibrary() {}

    /** preview: colors of the back face (10x16) for the selection screen */
    public record Loaded(Object asset, Identifier id, int[] preview) {}

    /** searchKey is in lowercase */
    public record Item(String id, String label, String searchKey) {}

    /** Set it to true if red and blue are swapped in the selection screen */
    private static final boolean PIXEL_IS_ABGR = false;
    private static final long RETRY_MS = 30_000;

    private static final Map<String, Loaded> LOADED = new HashMap<>();                       // Render thread only
    private static final Map<String, Long> UNAVAILABLE = new ConcurrentHashMap<>();          // When it failed or was missing
    private static final Set<String> BUSY = ConcurrentHashMap.newKeySet();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public static Path folder() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve("capes");
    }

    /** Without the extension */
    public static List<String> names() {
        Path dir = folder();
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            files.map(p -> p.getFileName().toString())
                    .filter(n -> n.toLowerCase(Locale.ROOT).endsWith(".png"))
                    .map(n -> n.substring(0, n.length() - 4))
                    .sorted()
                    .forEach(out::add);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list {}", dir, ex);
        }
        return out;
    }

    /** Listed capes in the order of the table, then images the player added */
    public static List<Item> items() {
        List<Item> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (CapeCatalog.Entry e : CapeCatalog.all()) {
            out.add(new Item(e.id(), e.name(), (e.id() + " " + e.name()).toLowerCase(Locale.ROOT)));
            seen.add(e.id());
        }
        for (String name : names()) {
            if (seen.add(name)) out.add(new Item(name, name, name.toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    public static String labelOf(String id) {
        if (id == null || id.isEmpty()) return Tr.get("cinema.ui.cape.none");
        return CapeCatalog.find(id).map(CapeCatalog.Entry::name).orElse(id);
    }

    /** Null if it is not available. Starts a download if there is a hash */
    public static Loaded get(String name) {
        if (name == null || name.isEmpty()) return null;
        Loaded loaded = LOADED.get(name);
        if (loaded != null) return loaded;
        Long since = UNAVAILABLE.get(name);
        if (since != null && System.currentTimeMillis() - since < RETRY_MS) return null;

        Path file = folder().resolve(name + ".png");
        if (Files.exists(file)) {
            loaded = load(name, file);
            if (loaded != null) {
                LOADED.put(name, loaded);
                UNAVAILABLE.remove(name);
                return loaded;
            }
        } else {
            CapeCatalog.find(name).filter(e -> !e.hash().isEmpty())
                    .ifPresent(e -> download(name, "https://textures.minecraft.net/texture/" + e.hash()));
        }
        UNAVAILABLE.put(name, System.currentTimeMillis());
        return null;
    }

    /** A ClientAsset.Texture, or null */
    public static Object assetOf(String name) {
        Loaded loaded = get(name);
        return loaded == null ? null : loaded.asset();
    }

    /** Forgets failures, so they are tried again at once */
    public static void retryFailed() {
        UNAVAILABLE.clear();
    }

    /** Listed capes without an image or a hash */
    public static List<String> missing() {
        return CapeCatalog.all().stream()
                .filter(e -> e.hash().isEmpty() && !Files.exists(folder().resolve(e.id() + ".png")))
                .map(CapeCatalog.Entry::id)
                .toList();
    }

    private static Loaded load(String name, Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            int[] preview = previewOf(image);

            Identifier id = Identifier.fromNamespaceAndPath(
                    "cinema",
                    "capes/" + idName(name)
            );

            AbstractTexture texture = newTexture(id, image);
            if (texture == null) return null;

            Object asset = newAsset(id);
            if (!(asset instanceof ClientAsset.Texture capeAsset)) {
                texture.close();
                return null;
            }

            // Must match the texture path that rendering looks up
            Identifier texturePath = capeAsset.texturePath();
            Minecraft.getInstance().getTextureManager().register(texturePath, texture);
            return new Loaded(asset, texturePath, preview);
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not load cape {}", file, ex);
            return null;
        }
    }

    /** Replaced characters could make names clash, so append a hash of the original name */
    private static String idName(String name) {
        String safe = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        if (safe.equals(name)) return safe;
        return safe + "_" + UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /** The back is the 10x16 area at (1, 1) of a 64x32 image, scaled for higher resolutions */
    private static int[] previewOf(NativeImage image) {
        int scale = Math.max(1, image.getWidth() / 64);
        int[] out = new int[10 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 10; x++) {
                int sx = Math.min(image.getWidth() - 1, (1 + x) * scale);
                int sy = Math.min(image.getHeight() - 1, (1 + y) * scale);
                int p = image.getPixel(sx, sy);
                if (PIXEL_IS_ABGR) {
                    p = (p & 0xFF00FF00) | ((p & 0xFF) << 16) | ((p >> 16) & 0xFF);
                }
                out[y * 10 + x] = p;
            }
        }
        return out;
    }

    private static void download(String name, String url) {
        if (!BUSY.add(name)) return;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).whenComplete((res, err) -> {
            try {
                if (err != null || res.statusCode() != 200) {
                    Cinema.LOGGER.warn("[Cinema] could not download cape {} ({})", name,
                            err != null ? err.toString() : "HTTP " + res.statusCode());
                    return;
                }
                Files.createDirectories(folder());
                Path tmp = folder().resolve(name + ".png.tmp");
                Files.write(tmp, res.body());
                Files.move(tmp, folder().resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
                UNAVAILABLE.remove(name);
                Minecraft.getInstance().execute(() -> LOADED.remove(name));   // Reload after overwriting
                Dev.log("Cape", "downloaded cape {}", name);
            } catch (IOException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save cape {}", name, ex);
            } finally {
                BUSY.remove(name);
            }
        });
    }

    /** Tries both constructors: with a Supplier, and with only the image */
    @SuppressWarnings("unchecked")
    private static AbstractTexture newTexture(Identifier id, NativeImage image) {
        for (Constructor<?> c : DynamicTexture.class.getConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            try {
                if (types.length == 2 && types[0] == Supplier.class && types[1] == NativeImage.class) {
                    return (AbstractTexture) c.newInstance((Supplier<String>) id::toString, image);
                }
                if (types.length == 1 && types[0] == NativeImage.class) {
                    return (AbstractTexture) c.newInstance(image);
                }
            } catch (ReflectiveOperationException ex) {
                Cinema.LOGGER.warn("[Cinema] could not create DynamicTexture", ex);
            }
        }
        Cinema.LOGGER.warn("[Cinema] no usable DynamicTexture constructor was found");
        return null;
    }

    /** Tries both constructors of ResourceTexture: (id, path) and (id) */
    private static Object newAsset(Identifier id) {
        for (String className : List.of("net.minecraft.core.ClientAsset$ResourceTexture",
                "net.minecraft.client.resources.ClientAsset$ResourceTexture")) {
            try {
                Class<?> cls = Class.forName(className);
                for (Constructor<?> c : cls.getConstructors()) {
                    Class<?>[] types = c.getParameterTypes();
                    if (types.length == 2 && types[0] == Identifier.class && types[1] == Identifier.class) {
                        return c.newInstance(id, id);
                    }
                    if (types.length == 1 && types[0] == Identifier.class) {
                        return c.newInstance(id);
                    }
                }
            } catch (ClassNotFoundException ignored) {
                // Try the next class name
            } catch (ReflectiveOperationException ex) {
                Cinema.LOGGER.warn("[Cinema] could not create selection_outline.json ClientAsset", ex);
            }
        }
        Cinema.LOGGER.warn("[Cinema] ClientAsset$ResourceTexture was not found");
        return null;
    }
}