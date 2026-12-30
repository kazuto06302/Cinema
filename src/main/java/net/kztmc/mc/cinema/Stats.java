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
 * 利用データの送信。起動ごとに1回、Cinema のバージョンと、Minecraft のアカウントの UUID を送る
 * (国と時刻は、サーバーの側で付く。サーバーは stats-worker/)。
 * 最初はオンで、設定の「その他」でいつでも切れる。初回のお知らせを見せるまでは、何も送らない。
 * アカウントの UUID がないとき(オフラインの起動など)は、送らない。
 */
public final class Stats {
    private Stats() {}

    /** お知らせの版。送る項目を増やしたら上げる(もう一度お知らせを出すまで、送らなくなる) */
    private static final int NOTICE = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/stats.json");

    private static class Data {
        boolean enabled = true;
        int notice;   // 見せたお知らせの版。0 = まだ
    }

    private static Data data = new Data();
    private static boolean sent;      // この起動で、もう送ったか
    private static boolean titleSeen;

    /** 送り先が決まっているか。開発環境からは、送らない(試すときは、JVM の引数に -Dcinema.stats.dev=true) */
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
            data.enabled = false;   // オフにしていたかもしれないので、送らない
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

    /** 毎tick呼ぶ。最初にタイトル画面が出たときに、お知らせを見せるか、送る */
    public static void tick(Minecraft mc) {
        if (titleSeen || mc.gui.overlay() != null || !(mc.gui.screen() instanceof TitleScreen title)) return;
        titleSeen = true;
        if (!available() || !data.enabled) return;
        if (data.notice < NOTICE) mc.gui.setScreen(new StatsNoticeScreen(title));
        else send();
    }

    /** お知らせの返事(閉じただけなら、オンのまま) */
    public static void answered(boolean on) {
        data.notice = NOTICE;
        setEnabled(on);
        if (on) send();
    }

    private static void send() {
        if (sent || !available() || !data.enabled || data.notice < NOTICE) return;
        sent = true;
        UUID id = Minecraft.getInstance().getUser().getProfileId();
        if (id.version() != 4) return;   // 正規のアカウントは、必ず版4。オフラインの起動では、名前から作った版3になる
        JsonObject body = new JsonObject();
        body.addProperty("id", id.toString());
        body.addProperty("mod", CinemaLinks.VERSION);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(CinemaLinks.STATS))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Cinema/" + CinemaLinks.VERSION)   // Java の標準のままだと、Cloudflare に止められることがある
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                    .build();
            // 裏で送る。失敗しても、ゲームには影響させない(送り直しもしない)
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                    .sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, error) -> {
                        if (error != null) Cinema.LOGGER.debug("[Cinema] could not send usage data", error);
                        else if (response.statusCode() >= 300) Cinema.LOGGER.debug("[Cinema] usage data was refused: {}", response.statusCode());
                    });
        } catch (RuntimeException e) {   // 送り先の書き間違いなど
            Cinema.LOGGER.warn("[Cinema] could not send usage data", e);
        }
    }
}
