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
 * バイオームの見た目の上書き(ワールドパネルの「バイオーム」)。クライアントだけ。
 * 場所のバイオーム(地形・降水・スポーン)は、そのまま。草・葉・水の色、空・霧の色、環境音、パーティクルだけを、選んだバイオームのものにする。
 * 実際の差し替えは、mixin/world/BiomeOverrideMixin が、Biome の色・属性の取得で、current() を返す。
 */
public final class BiomeOverride {
    private static ClientLevel cachedLevel;
    private static String cachedId;
    private static Biome cached;
    private static Kind cachedKind = Kind.OTHER;

    /** バイオームの種類(パネルの分類。エンド・ネザーは、空・霧の見た目も、それらしく変える) */
    public enum Kind {
        OVERWORLD("overworld"), NETHER("nether"), END("end"), OTHER("other");

        public final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    private BiomeOverride() {}

    /** 見た目を借りるバイオーム。上書きがオフ・ワールドの外・見つからないときは null */
    private static boolean suspended;

    /** 音(環境音・BGM)は、元のバイオームのままにする。その値を取る間だけ、上書きを止める */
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
     * 描画のスレッドか。バイオームの属性には、モブの自然スポーンなど、ゲームの挙動も入っている。
     * シングルプレイのサーバー(と、その地形生成)は、別のスレッドで同じクラスを使うので、そちらは上書きしない。
     */
    public static boolean onClientThread() {
        return Minecraft.getInstance().isSameThread();
    }

    /** 選んだ種類(上書きがオフ・止めている間は null) */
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

    /** タグ(is_end・is_nether・is_overworld)で分ける。タグが空のときは、名前で分ける */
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

    /** idの、種類(ワールドの外では OTHER) */
    public static Kind categoryOf(String id) {
        ClientLevel level = Minecraft.getInstance().level;
        Identifier loc = Identifier.tryParse(id);
        if (level == null || loc == null) return Kind.OTHER;
        return level.registryAccess().lookupOrThrow(Registries.BIOME).get(ResourceKey.create(Registries.BIOME, loc))
                .map(h -> kindOf(h, loc)).orElse(Kind.OTHER);
    }

    /** 選んだバイオームが、エンド・ネザーのとき、空の種類(skybox)を、それに合わせる。それ以外は null(そのまま) */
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
     * エンド・ネザーの空気感のうち、バイオームの属性にはなく、ディメンション側にある値。
     * エンド: 空は黒、霧は暗い紫。ネザー: 霧は、近くから濃い。それ以外・対象でない属性は null。
     */
    public static Object dimensionValue(EnvironmentAttribute<?> attribute) {
        // バイオームの環境パーティクル(灰・胞子・雪など)を出さない設定。上書きがオフでも効く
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

    /** 選べるバイオームの id(並び順は、id の順)。kind が null なら、全て */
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

    /** 表示名(言語ファイルの名前。なければ id) */
    public static String displayName(String id) {
        Identifier loc = Identifier.tryParse(id);
        if (loc == null) return id;
        String name = Component.translatable("biome." + loc.getNamespace() + "." + loc.getPath().replace('/', '.')).getString();
        return name.startsWith("biome.") ? id : name;
    }

    /** 設定を変えたあとに、色の記憶・属性の記憶・描画済みの地形を、作り直させる */
    public static void apply() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        try {
            level.environmentAttributes().invalidateTickCache();
            // F3+A と同じ作り直し(色の記憶も消える)。levelRenderer.invalidateCompiledGeometry を直接呼ぶと、バニラでは地形が
            // 消えるだけで「作り直しが必要」の印が付かず、地形も、その中のエンティティも、出なくなる
            mc.levelExtractor.allChanged();
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not refresh the biome override", ex);
        }
    }
}
