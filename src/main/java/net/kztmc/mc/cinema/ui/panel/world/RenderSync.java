package net.kztmc.mc.cinema.ui.panel.world;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;

/**
 * 描画設定(エンティティの影・雲・フォグ)を、Sodium・Sodium Extra の設定と、同じものとして読み書きする。
 * <ul>
 *   <li>影・雲: Sodium の設定画面も、バニラの設定(Options)を直接読み書きしているので、バニラの設定を触れば、そのまま連動する。</li>
 *   <li>フォグ: Sodium Extra の「フォグの距離」(atmospheric.distanceChunks: -1 = なし、0 = バニラ、1以上 = チャンク数)を読み書きする。
 *       Sodium Extra がない(または、読み書きできない)ときは、こちらの Mixin(FogOverrideMixin)で、同じ見た目にする。</li>
 * </ul>
 * Sodium Extra は、コンパイル時には使わず、リフレクションで触る(26.3 用の全バージョンで、構造は同じだが、変わっても落ちないように)。
 */
public final class RenderSync {
    private RenderSync() {}

    public static final float FOG_MIN = 0.1f;
    public static final float FOG_MAX = 4f;
    private static final long FLUSH_INTERVAL_MS = 500;

    // ================= 影 =================

    public static boolean shadows() {
        return Minecraft.getInstance().options.entityShadows().get();
    }

    public static void setShadows(boolean on) {
        WorldSettings.beforeShared();
        Options options = Minecraft.getInstance().options;
        options.entityShadows().set(on);
        options.save();
        WorldSettings.afterShared();
    }

    // ================= 雲 =================

    private static CloudStatus lastCloud = CloudStatus.FANCY;   // 雲を切ったあと、入れ直すときの種類

    public static CloudStatus clouds() {
        return Minecraft.getInstance().options.cloudStatus().get();
    }

    public static boolean cloudsOn() {
        return clouds() != CloudStatus.OFF;
    }

    /** 入れているときは、いまの種類。切っているときは、最後に使っていた種類 */
    public static CloudStatus cloudQuality() {
        CloudStatus now = clouds();
        return now != CloudStatus.OFF ? now : lastCloud;
    }

    public static void setClouds(CloudStatus status) {
        WorldSettings.beforeShared();
        if (status != CloudStatus.OFF) lastCloud = status;
        Options options = Minecraft.getInstance().options;
        options.cloudStatus().set(status);
        options.save();
        WorldSettings.afterShared();
    }

    // ================= フォグ =================

    // Sodium Extra がないときの、こちらの設定(WorldSettings が読み書きする)
    public static boolean ownFogOn = true;
    public static float ownFogScale = 1f;

    private static float lastScale = 1f;   // フォグを切っているあいだも、倍率は覚えておく
    private static boolean linkedDirty;
    private static long linkedWrite;

    /**
     * Sodium Extra のフォグの距離と連動するか。オーバーワールドだけ。
     * ネザー・エンド(と、そのバイオームを選んだとき)は、フォグの主役が「環境のフォグ」で、Sodium Extra の距離を変えると、その見た目が置き換わってしまい、
     * 倍率が x1.0 のときだけ見た目が違うことになる。そのため、こちらの設定だけで、全てのフォグを変える。
     */
    private static boolean linkActive() {
        if (!ExtraLink.available()) return false;
        var level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return false;
        var kind = BiomeOverride.activeKind();
        return kind != BiomeOverride.Kind.NETHER && kind != BiomeOverride.Kind.END;
    }

    /** Sodium Extra の設定を読み書きできるか */
    public static boolean fogLinked() {
        return linkActive();
    }

    /** Mixin 用: こちらで、フォグを変えるか(Sodium Extra と連動しているときは、あちらが変えるので、しない) */
    public static boolean ownFogActive() {
        return !linkActive() && (!ownFogOn || ownFogScale != 1f);
    }

    public static boolean fogOn() {
        if (linkActive()) {
            Integer d = ExtraLink.distance();
            if (d != null) return d != ExtraLink.OFF;
        }
        return ownFogOn;
    }

    public static float fogScale() {
        if (linkActive()) {
            Integer d = ExtraLink.distance();
            if (d != null) {
                if (d == ExtraLink.OFF) return lastScale;
                float scale = d == ExtraLink.VANILLA ? 1f : Mth.clamp(d / (float) renderDistance(), FOG_MIN, FOG_MAX);
                lastScale = scale;
                return scale;
            }
        }
        return ownFogScale;
    }

    /** Sodium Extra の、オフにする前のフォグの距離(ディメンションごと)。オンに戻すときに使う。WorldSettings が読み書きする */
    public static final java.util.Map<String, Integer> extraFog = new java.util.HashMap<>();

    /** 連動しているときの、Sodium Extra のフォグの距離。連動していなければ null */
    static Integer linkedDistance() {
        return linkActive() ? ExtraLink.distance() : null;
    }

    /** 元に戻す用: フォグの距離を、控えておいた値にする */
    static void setLinkedDistance(Integer distance) {
        if (distance == null || !linkActive() || !ExtraLink.setDistance(distance)) return;
        linkedDirty = true;
        flush(true);
    }

    /** フォグのオン・オフだけを切り替える。Sodium Extra で決めた距離は、オンに戻したときに、元へ戻す */
    public static void setFogOn(boolean on) {
        ClientLevel level = Minecraft.getInstance().level;
        Integer now = linkActive() ? ExtraLink.distance() : null;
        if (level == null || now == null) {
            setFog(on, ownFogScale, true);
            return;
        }
        if (on == (now != ExtraLink.OFF)) return;   // もう、その状態
        WorldSettings.beforeShared();
        String key = level.dimension().identifier().toString();
        if (!on) extraFog.put(key, now);
        Integer kept = on ? extraFog.remove(key) : null;
        int next = !on ? ExtraLink.OFF
                : kept == null || kept < 0 ? ExtraLink.VANILLA : Math.min(kept, ExtraLink.maxDistance());
        if (!ExtraLink.setDistance(next)) {
            setFog(on, ownFogScale, true);
            return;
        }
        linkedDirty = true;
        flush(true);
        WorldSettings.save();   // オフの間にゲームを閉じても、元の距離を忘れないように
        WorldSettings.afterShared();
    }

    /** 切り替え(on)と倍率を、いっしょに設定する。immediate: すぐ保存する(スライダーの途中は、false にして、あとでまとめて書く) */
    public static void setFog(boolean on, float scale, boolean immediate) {
        scale = Mth.clamp(scale, FOG_MIN, FOG_MAX);
        lastScale = scale;
        if (linkActive()) {
            int distance;
            if (!on) {
                distance = ExtraLink.OFF;
            } else if (Math.abs(scale - 1f) < 0.001f) {
                distance = ExtraLink.VANILLA;
            } else {
                distance = Mth.clamp(Math.round(renderDistance() * scale), 1, ExtraLink.maxDistance());
            }
            WorldSettings.beforeShared();
            if (ExtraLink.setDistance(distance)) {
                linkedDirty = true;
                if (immediate) flush(true);
                WorldSettings.afterShared();
                return;
            }
        }
        ownFogOn = on;
        ownFogScale = scale;
        if (immediate) WorldSettings.save();
        else WorldSettings.markDirty();
    }

    /** 毎フレーム呼んでよい。Sodium Extra の設定ファイルは、前回の書き込みから間があいたときに、まとめて書く */
    public static void flush(boolean force) {
        if (!linkedDirty) return;
        long now = System.currentTimeMillis();
        if (!force && now - linkedWrite < FLUSH_INTERVAL_MS) return;
        linkedDirty = false;
        linkedWrite = now;
        ExtraLink.write();
    }

    private static int renderDistance() {
        return Math.max(2, Minecraft.getInstance().options.getEffectiveRenderDistance());
    }

    // ================= 連動している Mod =================

    /** 入っている、Sodium 系の Mod の名前(パネルの表示用)。なければ空 */
    public static String linkedNames() {
        FabricLoader loader = FabricLoader.getInstance();
        List<String> names = new ArrayList<>();
        if (loader.isModLoaded("sodium")) names.add("Sodium");
        if (loader.isModLoaded("sodium-extra")) names.add("Sodium Extra");
        return String.join(" / ", names);
    }

    /** Sodium Extra の、フォグの距離(atmospheric.distanceChunks)を、リフレクションで読み書きする */
    private static final class ExtraLink {
        static final int OFF = -1;
        static final int VANILLA = 0;

        private static boolean tried;
        private static boolean ok;
        private static Method atmospheric;    // FogDistanceHelper.getAtmosphericSettings(ClientLevel)
        private static Method maxDistance;    // FogDistanceHelper.getMaxFogDistance()
        private static Method options;        // SodiumExtraClientMod.options()
        private static Method writeChanges;   // SodiumExtraGameOptions.writeChanges()
        private static Field distanceChunks;  // AtmosphericFogSettings.distanceChunks

        static boolean available() {
            if (!tried) {
                tried = true;
                if (FabricLoader.getInstance().isModLoaded("sodium-extra")) init();
            }
            return ok;
        }

        private static void init() {
            try {
                Class<?> helper = Class.forName("me.flashyreese.mods.sodiumextra.client.fog.FogDistanceHelper");
                Class<?> mod = Class.forName("me.flashyreese.mods.sodiumextra.client.SodiumExtraClientMod");
                Class<?> gameOptions = Class.forName("me.flashyreese.mods.sodiumextra.client.config.SodiumExtraGameOptions");
                Class<?> fogSettings = Class.forName("me.flashyreese.mods.sodiumextra.client.config.SodiumExtraGameOptions$AtmosphericFogSettings");
                atmospheric = helper.getMethod("getAtmosphericSettings", ClientLevel.class);
                maxDistance = helper.getMethod("getMaxFogDistance");
                options = mod.getMethod("options");
                writeChanges = gameOptions.getMethod("writeChanges");
                distanceChunks = fogSettings.getField("distanceChunks");
                ok = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ok = false;
                Cinema.LOGGER.warn("[Cinema] could not link with Sodium Extra (fog falls back to Cinema's own setting)", e);
            }
        }

        private static void fail(Throwable e) {
            ok = false;
            Cinema.LOGGER.warn("[Cinema] lost the link with Sodium Extra (fog falls back to Cinema's own setting)", e);
        }

        /** 現在のディメンションの、フォグの距離。読めないときは null */
        static Integer distance() {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return null;
            try {
                return distanceChunks.getInt(atmospheric.invoke(null, level));
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
                return null;
            }
        }

        static boolean setDistance(int value) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return false;
            try {
                distanceChunks.setInt(atmospheric.invoke(null, level), value);
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
                return false;
            }
        }

        static int maxDistance() {
            try {
                return Math.max(1, (Integer) maxDistance.invoke(null));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return 32;
            }
        }

        static void write() {
            try {
                writeChanges.invoke(options.invoke(null));
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
            }
        }
    }
}
