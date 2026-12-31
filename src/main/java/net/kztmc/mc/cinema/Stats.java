package net.kztmc.mc.cinema;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.npc.NpcStorage;
import net.kztmc.mc.cinema.ui.panel.StatsNoticeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Sends the Cinema version and the account UUID once per launch. The server adds the country and the time.
 * On by default, can be turned off in the settings. Nothing is sent before the first notice or without an online account.
 */
public final class Stats {
    private Stats() {}

    /** Raise it when more data is sent. Nothing is sent until the new notice is shown */
    private static final int NOTICE = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/stats.json");

    private static class Data {
        boolean enabled = true;
        int notice;   // Version of the notice that was shown, 0 = none
    }

    private static Data data = new Data();
    private static boolean sent;
    private static boolean titleSeen;

    /** To test in a development environment, use -Dcinema.stats.dev=true */
    public static boolean available() {
        return !CinemaLinks.STATS.isEmpty()
                && (!FabricLoader.getInstance().isDevelopmentEnvironment() || Boolean.getBoolean("cinema.stats.dev"));
    }

    public static boolean enabled() {
        return data.enabled;
    }

    public static void setEnabled(boolean on) {
        data.enabled = on;
        save();
    }

    public static void load() {
        try {
            if (!Files.exists(FILE)) return;
            Data d = GSON.fromJson(Files.readString(FILE), Data.class);
            if (d == null) throw new IOException("empty file");
            data = d;
        } catch (IOException | RuntimeException e) {
            data = new Data();
            data.enabled = false;   // It may have been off, so do not send
            Cinema.LOGGER.warn("[Cinema] could not read stats.json; usage data is not sent", e);
        }
    }

    private static void save() {
        try {
            NpcStorage.write(FILE, GSON.toJson(data));
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not write stats.json", e);
        }
    }

    public static void tick(Minecraft mc) {
        if (titleSeen || mc.gui.overlay() != null || !(mc.gui.screen() instanceof TitleScreen title)) return;
        titleSeen = true;
        if (!available() || !data.enabled) return;
        if (data.notice < NOTICE) mc.gui.setScreen(new StatsNoticeScreen(title));
        else send();
    }

    public static void answered(boolean on) {
        data.notice = NOTICE;
        setEnabled(on);
        if (on) send();
    }

    private static void send() {
        if (sent || !available() || !data.enabled || data.notice < NOTICE) return;
        sent = true;
        UUID id = Minecraft.getInstance().getUser().getProfileId();
        if (id.version() != 4) return;   // Online accounts are always version 4. Offline launches use version 3, made from the name
        JsonObject body = new JsonObject();
        body.addProperty("id", id.toString());
        body.addProperty("mod", CinemaLinks.VERSION);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(CinemaLinks.STATS))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Cinema/" + CinemaLinks.VERSION)   // Cloudflare may block the default Java user agent
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                    .build();
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                    .sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, error) -> {
                        if (error != null) Cinema.LOGGER.debug("[Cinema] could not send usage data", error);
                        else if (response.statusCode() >= 300) Cinema.LOGGER.debug("[Cinema] usage data was refused: {}", response.statusCode());
                    });
        } catch (RuntimeException e) {   // Such as a mistyped address
            Cinema.LOGGER.warn("[Cinema] could not send usage data", e);
        }
    }
}
