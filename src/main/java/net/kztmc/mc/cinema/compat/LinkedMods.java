package net.kztmc.mc.cinema.compat;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/**
 * 連携するMod(Sodium・Iris・Sodium Extra)が、入っているか。どれも無くても動く。
 * Mixin を選ぶとき(LinkedMixins)にも使うので、ここから Minecraft のクラスに触れないこと。
 */
public final class LinkedMods {
    private LinkedMods() {}

    public static final boolean SODIUM = loaded("sodium");
    public static final boolean IRIS = loaded("iris");
    public static final boolean SODIUM_EXTRA = loaded("sodium-extra");

    /** 入れておくことをすすめるMod。id は Modrinth のページの名前と同じ */
    public enum Recommended {
        SODIUM("sodium", "Sodium"), IRIS("iris", "Iris"), SODIUM_EXTRA("sodium-extra", "Sodium Extra");

        public final String id;
        public final String label;

        Recommended(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private static boolean loaded(String id) {
        return FabricLoader.getInstance().isModLoaded(id);
    }

    /** すすめるMod のうち、入っていないもの */
    public static List<Recommended> missing() {
        List<Recommended> list = new ArrayList<>();
        for (Recommended r : Recommended.values()) if (!loaded(r.id)) list.add(r);
        return list;
    }
}
