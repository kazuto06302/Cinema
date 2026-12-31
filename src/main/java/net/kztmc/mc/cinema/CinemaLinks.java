package net.kztmc.mc.cinema;

import net.fabricmc.loader.api.FabricLoader;

public final class CinemaLinks {
    private CinemaLinks() {}

    /** While empty, the button does nothing */
    public static final String DISCORD = "https://dsc.gg/kazut0";

    /** While empty, the button does nothing */
    public static final String MODRINTH = "https://modrinth.com/mod/cinema-kazut0";

    /** While empty, nothing is sent and the notice is not shown. The server is in stats-worker */
    public static final String STATS = "https://cinema-stats.kztmc.workers.dev/v1/launch";

    /** mod_version in gradle.properties, passed through fabric.mod.json */
    public static final String VERSION = FabricLoader.getInstance().getModContainer(Cinema.MOD_ID)
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
}
