package net.kztmc.mc.cinema.ui.panel.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.NpcStorage;

/** ワールド設定パネルの、保存する設定(テクスチャ固定と、時間・天候のクライアント上書き) */
public final class WorldSettings {
    private WorldSettings() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/world_panel.json");
    private static final long FLUSH_INTERVAL_MS = 500;

    private static class Data {
        boolean textureFixed;
        int textureTick;
        boolean timeOn;
        int timeTicks;
        boolean weatherOn;
        int weather;
        Map<String, Boolean> render = new HashMap<>();
        boolean moonOn;
        int moonPhase;
        boolean skyOn;
        boolean skySolid;
        int skyColor = 0x00FF00;
        String skyFile = "";
        float skyYaw;
        float skyPitch;
        int skySize = 100;
        boolean skyBright = true;
        boolean biomeOn;
        boolean biomeParticles = true;
        String biomeId = "minecraft:plains";
        boolean fogOn = true;   // Sodium Extra と連動していないときの、フォグ
        Map<String, Integer> extraFog = new HashMap<>();   // Sodium Extra の、オフにする前のフォグの距離(ディメンションごと)
        java.util.List<FaceRules.Rule> faceRules = new java.util.ArrayList<>();   // 面の黒のルール(向きと濃さ)
        float colorBrightness, colorSaturation, colorLuminance, colorHue;   // 画面全体の色の調整
        float[] curveRgb, curveR, curveG, curveB;   // トーンカーブ(x, y, x, y, ...)。なければ、何も変えない
    }

    public static boolean textureFixed;
    public static int textureTick;

    private static boolean dirty;
    private static long lastWrite;

    public static void load() {
        NpcStorage.unprotect(FILE);
        try {
            if (!Files.exists(FILE)) return;
            Data d = GSON.fromJson(Files.readString(FILE), Data.class);
            if (d == null) return;
            textureFixed = d.textureFixed;
            textureTick = Math.max(0, Math.min(20, d.textureTick));
            ClientOverrides.timeOn = d.timeOn;
            ClientOverrides.timeTicks = Math.floorMod(d.timeTicks, 24000);
            ClientOverrides.weatherOn = d.weatherOn;
            ClientOverrides.weather = Math.max(0, Math.min(2, d.weather));
            ClientOverrides.moonOn = d.moonOn;
            ClientOverrides.moonPhase = Math.max(0, Math.min(7, d.moonPhase));
            ClientOverrides.skyOn = d.skyOn;
            ClientOverrides.skySolid = d.skySolid;
            ClientOverrides.skyColor = d.skyColor & 0xFFFFFF;
            ClientOverrides.skyBright = d.skyBright;
            ClientOverrides.biomeOn = d.biomeOn;
            ClientOverrides.biomeParticles = d.biomeParticles;
            ClientOverrides.biomeId = d.biomeId == null || d.biomeId.isBlank() ? "minecraft:plains" : d.biomeId;
            ClientOverrides.skyFile = d.skyFile == null ? "" : d.skyFile;
            ClientOverrides.skyYaw = Math.max(-100f, Math.min(100f, d.skyYaw));
            ClientOverrides.skyPitch = Math.max(-90f, Math.min(90f, d.skyPitch));
            ClientOverrides.skySize = Math.max(CustomSky.MIN_SIZE, Math.min(CustomSky.MAX_SIZE, d.skySize));
            FaceRules.setAll(d.faceRules);
            ColorGrade.brightness = Math.max(-1f, Math.min(1f, d.colorBrightness));
            ColorGrade.saturation = Math.max(-1f, Math.min(1f, d.colorSaturation));
            ColorGrade.luminance = Math.max(-1f, Math.min(1f, d.colorLuminance));
            ColorGrade.hue = Math.max(-180f, Math.min(180f, d.colorHue));
            ToneCurve.setFlat(0, d.curveRgb);
            ToneCurve.setFlat(1, d.curveR);
            ToneCurve.setFlat(2, d.curveG);
            ToneCurve.setFlat(3, d.curveB);
            RenderSync.ownFogOn = d.fogOn;
            RenderSync.extraFog.clear();
            if (d.extraFog != null) RenderSync.extraFog.putAll(d.extraFog);
            RenderToggles.setSeed(d.render);   // 描画のオン/オフは、ワールドごとに保存する。ここのは、まだ設定のないワールドへ写す元
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read world_panel.json", e);
            NpcStorage.keepBroken(FILE);   // このあとの保存で、中身が失われないように
        }
    }

    public static void save() {
        try {
            Data d = new Data();
            d.textureFixed = textureFixed;
            d.textureTick = textureTick;
            d.timeOn = ClientOverrides.timeOn;
            d.timeTicks = ClientOverrides.timeTicks;
            d.weatherOn = ClientOverrides.weatherOn;
            d.weather = ClientOverrides.weather;
            d.moonOn = ClientOverrides.moonOn;
            d.moonPhase = ClientOverrides.moonPhase;
            d.skyOn = ClientOverrides.skyOn;
            d.skySolid = ClientOverrides.skySolid;
            d.skyColor = ClientOverrides.skyColor;
            d.skyFile = ClientOverrides.skyFile;
            d.skyYaw = ClientOverrides.skyYaw;
            d.skyPitch = ClientOverrides.skyPitch;
            d.skySize = ClientOverrides.skySize;
            d.skyBright = ClientOverrides.skyBright;
            d.biomeOn = ClientOverrides.biomeOn;
            d.biomeParticles = ClientOverrides.biomeParticles;
            d.biomeId = ClientOverrides.biomeId;
            d.faceRules = new java.util.ArrayList<>(FaceRules.all());
            d.colorBrightness = ColorGrade.brightness;
            d.colorSaturation = ColorGrade.saturation;
            d.colorLuminance = ColorGrade.luminance;
            d.colorHue = ColorGrade.hue;
            if (!ToneCurve.isDefault(0)) d.curveRgb = ToneCurve.flat(0);
            if (!ToneCurve.isDefault(1)) d.curveR = ToneCurve.flat(1);
            if (!ToneCurve.isDefault(2)) d.curveG = ToneCurve.flat(2);
            if (!ToneCurve.isDefault(3)) d.curveB = ToneCurve.flat(3);
            d.fogOn = RenderSync.ownFogOn;
            d.extraFog.putAll(RenderSync.extraFog);
            d.render.putAll(RenderToggles.seed());   // 共通の値は、そのまま残す(描画のオン/オフは、ワールド別のファイルへ)
            RenderToggles.saveWorld();
            if (!NpcStorage.isProtected(FILE)) NpcStorage.write(FILE, GSON.toJson(d));
            dirty = false;
            lastWrite = System.currentTimeMillis();
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write world_panel.json", e);
        }
    }

    /** スライダーなど、頻繁に変わる値用。あとで flush() がまとめて書く */
    public static void markDirty() {
        dirty = true;
    }

    /** 印があれば、すぐに書く(画面を閉じたとき・ワールドを出るとき・ゲームを終わるとき) */
    public static void saveIfDirty() {
        FaceLines.saveIfDirty();
        if (dirty) save();
    }

    /** 毎フレーム呼んでよい。印があり、前回の書き込みから間があいていれば、書く */
    public static void flush() {
        FaceLines.flush();
        if (dirty && System.currentTimeMillis() - lastWrite >= FLUSH_INTERVAL_MS) save();
    }

    /** ワールドに入ったとき: 保存した固定を、かけ直す(時間・天候は、Mixin が毎フレーム見るので、何もしなくてよい) */
    public static void applyOnJoin() {
        if (textureFixed) TextureAnimations.fix(textureTick);
    }
}