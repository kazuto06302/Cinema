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
import net.minecraft.world.level.biome.Biome;

/**
 * バイオームの見た目の上書き(ワールドパネルの「バイオーム」)。クライアントだけ。
 * 場所のバイオーム(地形・降水・スポーン)は、そのまま。草・葉・水の色、空・霧の色、環境音、パーティクルだけを、選んだバイオームのものにする。
 * 実際の差し替えは、mixin/world/BiomeOverrideMixin が、Biome の色・属性の取得で、current() を返す。
 */
public final class BiomeOverride {
    private static ClientLevel cachedLevel;
    private static String cachedId;
    private static Biome cached;

    private BiomeOverride() {}

    /** 見た目を借りるバイオーム。上書きがオフ・ワールドの外・見つからないときは null */
    public static Biome current() {
        if (!ClientOverrides.biomeOn) return null;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return null;
        String id = ClientOverrides.biomeId;
        if (level == cachedLevel && id.equals(cachedId)) return cached;
        cachedLevel = level;
        cachedId = id;
        cached = null;
        Identifier loc = Identifier.tryParse(id);
        if (loc != null) {
            cached = level.registryAccess().lookupOrThrow(Registries.BIOME)
                    .get(ResourceKey.create(Registries.BIOME, loc))
                    .map(Holder.Reference::value).orElse(null);
        }
        return cached;
    }

    /** 選べるバイオームの id(並び順は、id の順) */
    public static List<String> ids() {
        ClientLevel level = Minecraft.getInstance().level;
        List<String> out = new ArrayList<>();
        if (level == null) return out;
        level.registryAccess().lookupOrThrow(Registries.BIOME).listElementIds().forEach(k -> out.add(k.identifier().toString()));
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
            level.clearTintCaches();
            level.environmentAttributes().invalidateTickCache();
            mc.levelRenderer.invalidateCompiledGeometry(level, mc.options, mc.gameRenderer.mainCamera(), mc.getBlockColors());
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not refresh the biome override", ex);
        }
    }
}
