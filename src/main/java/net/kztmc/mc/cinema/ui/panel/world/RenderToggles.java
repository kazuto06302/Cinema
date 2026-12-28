package net.kztmc.mc.cinema.ui.panel.world;

/** 描画のオン/オフ(クライアント側)。最初は全部オン */
public final class RenderToggles {
    private RenderToggles() {}

    public enum Item {
        SCOREBOARD("スコアボード"),
        ACTION_BAR("アクションバー"),
        TITLE("タイトルテキスト"),
        BOSS_BAR("ボスバー"),
        CHAT("チャット"),
        BLOCKS("ブロック"),
        ENTITIES("エンティティ(NPC・プレイヤー以外)"),
        PARTICLES("パーティクル"),
        NAME_TAGS("ネームタグ"),
        PLAYERS("プレイヤー"),
        BEACON_BEAMS("ビーコンのビーム");

        public final String label;
        private boolean on = true;

        Item(String label) {
            this.label = label;
        }

        public boolean on() {
            return on;
        }

        public void set(boolean value) {
            on = value;
        }
    }

    public static boolean isOn(Item item) {
        // cut の撮影中: NPCだけ・地形だけに絞る(普段の設定は、そのまま残す)
        if (net.kztmc.mc.cinema.ui.panel.CameraPreview.cutting()) {
            return switch (item) {
                case BLOCKS -> net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingTerrain();
                case ENTITIES, PLAYERS -> false;
                // パーティクルのNPCは、1体ずつ切り抜けないので、地形の画像に入れる
                case PARTICLES -> item.on && net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingTerrain()
                        && net.kztmc.mc.cinema.npc.NpcManager.hasShownParticles();
                default -> item.on;
            };
        }
        return item.on;
    }

    // ---- ワールドごとの保存 ----
    private static final com.google.gson.Gson GSON = new com.google.gson.GsonBuilder().setPrettyPrinting().create();
    private static String world;   // いま入っているワールド(なければ null)
    /** 前から、全ワールド共通で保存していた設定。ワールド別のファイルがまだないワールドには、これを写す */
    private static java.util.Map<String, Boolean> seed = new java.util.HashMap<>();

    private static java.nio.file.Path file(String worldKey) {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(worldKey + ".render.json");
    }

    /** 共通の設定(world_panel.json)から読んだ値。ワールド別のファイルがないワールドの、最初の値になる */
    public static void setSeed(java.util.Map<String, Boolean> values) {
        seed = values == null ? new java.util.HashMap<>() : new java.util.HashMap<>(values);
        // ワールドに入っていない間(タイトル画面など)は、全部オン
    }

    public static java.util.Map<String, Boolean> seed() {
        return seed;
    }

    /** ワールドに入ったとき: そのワールドの設定を読む。まだなければ、前からの設定を写して、保存する */
    public static void loadWorld(String worldKey) {
        world = worldKey;
        resetAll();
        java.nio.file.Path path = file(worldKey);
        java.util.Map<String, Boolean> values = null;
        net.kztmc.mc.cinema.npc.NpcStorage.unprotect(path);
        try {
            if (java.nio.file.Files.exists(path)) {
                values = GSON.fromJson(java.nio.file.Files.readString(path),
                        new com.google.gson.reflect.TypeToken<java.util.Map<String, Boolean>>() {}.getType());
            }
        } catch (java.io.IOException | RuntimeException e) {
            net.kztmc.mc.cinema.Cinema.LOGGER.warn("[Cinema] could not read {}", path, e);
            net.kztmc.mc.cinema.npc.NpcStorage.keepBroken(path);
        }
        boolean copied = values == null;
        if (copied) values = seed;
        for (Item item : Item.values()) {
            Boolean v = values.get(item.name());
            if (v != null) item.on = v;
        }
        if (copied) saveWorld();
    }

    /** いまのワールドの設定を、保存する */
    public static void saveWorld() {
        if (world == null) return;
        java.util.Map<String, Boolean> values = new java.util.LinkedHashMap<>();
        for (Item item : Item.values()) values.put(item.name(), item.on);
        try {
            java.nio.file.Path path = file(world);
            if (!net.kztmc.mc.cinema.npc.NpcStorage.isProtected(path)) net.kztmc.mc.cinema.npc.NpcStorage.write(path, GSON.toJson(values));
        } catch (java.io.IOException e) {
            net.kztmc.mc.cinema.Cinema.LOGGER.warn("[Cinema] could not write the render settings", e);
        }
    }

    /** ワールドを出たとき: 保存して、全部オンに戻す(次のワールドへ、持ち越さない) */
    public static void leaveWorld() {
        if (world == null) return;
        saveWorld();
        world = null;
        resetAll();
    }

    public static void resetAll() {
        for (Item item : Item.values()) item.on = true;
    }
}