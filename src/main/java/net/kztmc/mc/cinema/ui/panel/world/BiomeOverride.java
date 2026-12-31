package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;

/**
 * Makes the world look like another biome, on the client only.
 * Terrain, weather and spawning stay the same. Only the colors of grass, leaves and water, the sky, fog and particles change.
 * BiomeOverrideMixin applies it by returning current() when colors and attributes are read.
 */
public final class BiomeOverride {
    private static ClientLevel cachedLevel;
    private static String cachedId;
    private static Biome cached;
    private static Kind cachedKind = Kind.OTHER;

    /** Groups in the panel. End and Nether biomes also change the look of the sky and fog */
    public enum Kind {
        OVERWORLD("overworld"), NETHER("nether"), END("end"), OTHER("other");

        public final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    private BiomeOverride() {}

    /** The biome to borrow from, or null if it is off, not found or outside of a world */
    private static boolean suspended;

    /** Sounds and music stay those of the real biome, so pause the override while they are read */
    public static boolean keepsOriginal(EnvironmentAttribute<?> attribute) {
        return attribute == EnvironmentAttributes.AMBIENT_SOUNDS || attribute == EnvironmentAttributes.BACKGROUND_MUSIC;
    }

    public static boolean isSuspended() {
        return suspended;
    }

    public static void setSuspended(boolean value) {
        suspended = value;
    }

    /**
     * Attributes also contain gameplay such as mob spawning. The integrated server uses the same classes on another thread and
     * must not be affected.
     */
    public static boolean onClientThread() {
        return Minecraft.getInstance().isSameThread();
    }

    /** Null if it is off or paused */
    public static Kind activeKind() {
        return current() == null ? null : cachedKind;
    }

    public static Biome current() {
        if (suspended || !ClientOverrides.biomeOn) return null;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return null;
        String id = ClientOverrides.biomeId;
        if (level == cachedLevel && id.equals(cachedId)) return cached;
        cachedLevel = level;
        cachedId = id;
        cached = null;
        cachedKind = Kind.OTHER;
        Identifier loc = Identifier.tryParse(id);
        if (loc != null) {
            Holder.Reference<Biome> holder = level.registryAccess().lookupOrThrow(Registries.BIOME)
                    .get(ResourceKey.create(Registries.BIOME, loc)).orElse(null);
            if (holder != null) {
                cached = holder.value();
                cachedKind = kindOf(holder, loc);
            }
        }
        return cached;
    }

    /** By tag, or by name if the tags are empty */
    private static Kind kindOf(Holder<Biome> holder, Identifier id) {
        if (holder.is(BiomeTags.IS_END)) return Kind.END;
        if (holder.is(BiomeTags.IS_NETHER)) return Kind.NETHER;
        if (holder.is(BiomeTags.IS_OVERWORLD)) return Kind.OVERWORLD;
        String p = id.getPath();
        if (p.equals("the_end") || p.startsWith("end_") || p.endsWith("_end_islands")) return Kind.END;
        if (p.equals("nether_wastes") || p.equals("soul_sand_valley") || p.equals("crimson_forest")
                || p.equals("warped_forest") || p.equals("basalt_deltas")) return Kind.NETHER;
        return Kind.OTHER;
    }

    /** OTHER outside of a world */
    public static Kind categoryOf(String id) {
        ClientLevel level = Minecraft.getInstance().level;
        Identifier loc = Identifier.tryParse(id);
        if (level == null || loc == null) return Kind.OTHER;
        return level.registryAccess().lookupOrThrow(Registries.BIOME).get(ResourceKey.create(Registries.BIOME, loc))
                .map(h -> kindOf(h, loc)).orElse(Kind.OTHER);
    }

    /** The sky type of End and Nether biomes, null for others */
    public static DimensionType.Skybox skybox() {
        if (current() == null) return null;
        return switch (cachedKind) {
            case END -> DimensionType.Skybox.END;
            case NETHER -> DimensionType.Skybox.NONE;
            default -> null;
        };
    }

    private static final Vector3f END_SKY = new Vector3f(0f, 0f, 0f);
    private static final Vector3f END_FOG = new Vector3f(0x18 / 255f, 0x13 / 255f, 0x18 / 255f);

    /**
     * Values that come from the dimension and not from the biome. End: black sky and dark purple fog. Nether: fog starts close.
     * Otherwise null.
     */
    public static Object dimensionValue(EnvironmentAttribute<?> attribute) {
        // Hiding biome particles works even if the override is off
        if (!ClientOverrides.biomeParticles && attribute == EnvironmentAttributes.AMBIENT_PARTICLES) return List.of();
        if (current() == null) return null;
        if (cachedKind == Kind.END) {
            if (attribute == EnvironmentAttributes.SKY_COLOR) return END_SKY;
            if (attribute == EnvironmentAttributes.FOG_COLOR) return END_FOG;
        } else if (cachedKind == Kind.NETHER) {
            if (attribute == EnvironmentAttributes.FOG_START_DISTANCE) return 10f;
            if (attribute == EnvironmentAttributes.FOG_END_DISTANCE) return 96f;
        }
        return null;
    }

    /** Sorted by id. kind = null returns all */
    public static List<String> ids(Kind kind) {
        ClientLevel level = Minecraft.getInstance().level;
        List<String> out = new ArrayList<>();
        if (level == null) return out;
        var lookup = level.registryAccess().lookupOrThrow(Registries.BIOME);
        lookup.listElements().forEach(h -> {
            if (kind == null || kindOf(h, h.key().identifier()) == kind) out.add(h.key().identifier().toString());
        });
        out.sort(String::compareTo);
        return out;
    }

    /** The translated name, or the id */
    public static String displayName(String id) {
        Identifier loc = Identifier.tryParse(id);
        if (loc == null) return id;
        String name = Component.translatable("biome." + loc.getNamespace() + "." + loc.getPath().replace('/', '.')).getString();
        return name.startsWith("biome.") ? id : name;
    }

    /** Clears cached colors, attributes and terrain after a change */
    public static void apply() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        try {
            level.environmentAttributes().invalidateTickCache();
            // Same as F3+A. Calling levelRenderer.invalidateCompiledGeometry directly only removes the terrain in vanilla without
            // marking it for a rebuild, so the terrain and its entities would vanish
            mc.levelExtractor.allChanged();
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not refresh the biome override", ex);
        }
    }
}
