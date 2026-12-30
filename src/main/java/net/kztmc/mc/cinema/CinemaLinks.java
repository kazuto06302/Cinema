package net.kztmc.mc.cinema;

import net.fabricmc.loader.api.FabricLoader;

/** 画面に出すリンクとバージョン。書き換える所は、ここだけ */
public final class CinemaLinks {
    private CinemaLinks() {}

    /** Discord の招待リンク(https://...)。空の間は、押しても何も起きない */
    public static final String DISCORD = "https://dsc.gg/kazut0";

    /** Modrinth のページ(https://...)。空の間は、押しても何も起きない */
    public static final String MODRINTH = "https://modrinth.com/mod/cinema-kazut0";

    /** 利用規約のページ(https://...)。空の間は、押しても何も起きない */
    public static final String TERMS = "";

    /** 画面に出すバージョン。gradle.properties の mod_version が、fabric.mod.json を通して入る */
    public static final String VERSION = FabricLoader.getInstance().getModContainer(Cinema.MOD_ID)
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
}
