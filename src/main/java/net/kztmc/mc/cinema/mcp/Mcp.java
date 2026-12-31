package net.kztmc.mc.cinema.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.stream.Collectors;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.CinemaLinks;
import net.kztmc.mc.cinema.npc.NpcStorage;

/** AI連携(MCP)のオン/オフと、つなぎ方。最初はオフ。設定と合言葉は config/cinema/mcp.json */
public final class Mcp {
    private Mcp() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/mcp.json");
    /** デスクトップアプリ用の中継(Node.js で動く)。mcp.json の隣に置く */
    private static final Path BRIDGE = FILE.resolveSibling("mcp-bridge.mjs");
    private static final int DEFAULT_PORT = 25586;

    private static class Data {
        boolean enabled;
        int port = DEFAULT_PORT;
        String token = "";   // 初めてオンにしたときに作る
    }

    private static Data data = new Data();
    private static McpServer server;

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                Data d = GSON.fromJson(Files.readString(FILE), Data.class);
                if (d != null) data = d;
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read mcp.json", e);
        }
        if (data.port < 1024 || data.port > 65535) data.port = DEFAULT_PORT;
        if (data.token == null) data.token = "";
        if (data.enabled) start();
    }

    public static boolean enabled() {
        return data.enabled;
    }

    /** 待ち受けているか。オンなのに false なら、ポートをほかのもの(もう1つのゲームなど)が使っている */
    public static boolean running() {
        return server != null;
    }

    public static void setEnabled(boolean on) {
        data.enabled = on;
        if (on) start();
        else stop();
        save();
    }

    private static void start() {
        if (server != null) return;
        if (data.token.length() < 32) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            data.token = HexFormat.of().formatHex(random);
            save();
        }
        McpTools tools = new McpTools();
        writeBridge(tools);
        try {
            server = new McpServer(data.port, data.token, CinemaLinks.VERSION, McpTools.INSTRUCTIONS, tools);
            Cinema.LOGGER.info("[Cinema] MCP server is listening on 127.0.0.1:{}", data.port);
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not start the MCP server on port {}", data.port, e);
        }
    }

    /** 中継を書き出す。道具の一覧を中に入れるので、Mod を更新したときも、起動のたびに書き直す */
    private static void writeBridge(McpTools tools) {
        JsonObject about = new JsonObject();
        about.addProperty("version", CinemaLinks.VERSION);
        about.addProperty("instructions", McpTools.INSTRUCTIONS);
        about.add("tools", tools.list());
        try (InputStream in = Mcp.class.getResourceAsStream("/assets/cinema/mcp/bridge.mjs")) {
            if (in == null) throw new IOException("bridge.mjs is missing");
            NpcStorage.write(BRIDGE, new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("__SERVER__", about.toString()));
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not write {}", BRIDGE, e);
        }
    }

    private static void stop() {
        if (server != null) server.close();
        server = null;
    }

    private static void save() {
        try {
            NpcStorage.write(FILE, GSON.toJson(data));
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not write mcp.json", e);
        }
    }

    private static String url() {
        return "http://127.0.0.1:" + data.port + "/mcp";
    }

    /** Claude Code に登録するコマンド */
    public static String command() {
        return "claude mcp add --transport http cinema " + url() + " --header \"Authorization: Bearer " + data.token + "\"";
    }

    /** 中継の場所(フルパス) */
    public static String bridgePath() {
        return BRIDGE.toAbsolutePath().normalize().toString();
    }

    /** Codex CLI(ChatGPT のデスクトップアプリと設定が共通)に登録するコマンド。合言葉は入らない */
    public static String codexCommand() {
        return "codex mcp add cinema -- node \"" + bridgePath() + "\"";
    }

    /** 設定ファイルに書く形(Claude のデスクトップアプリなど)。中継を通してつなぐ。合言葉は入らない */
    public static String json() {
        JsonArray args = new JsonArray();
        args.add(bridgePath());
        JsonObject cinema = new JsonObject();
        cinema.addProperty("command", "node");
        cinema.add("args", args);
        JsonObject servers = new JsonObject();
        servers.add("cinema", cinema);
        JsonObject root = new JsonObject();
        root.add("mcpServers", servers);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root);
    }

    /** json() のうち、"cinema" の部分だけ(すでに mcpServers がある設定ファイルに足す用) */
    public static String jsonEntry() {
        return json().lines().filter(line -> line.startsWith("    ")).map(line -> line.substring(4))
                .collect(Collectors.joining("\n"));
    }
}
