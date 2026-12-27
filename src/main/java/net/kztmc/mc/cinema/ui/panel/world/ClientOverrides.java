package net.kztmc.mc.cinema.ui.panel.world;

/** 時間・天候のクライアント側上書き。サーバーやゲームルールには触れない */
public final class ClientOverrides {
    private ClientOverrides() {}

    public static boolean timeOn;
    public static int timeTicks;       // 1日の中の時刻 0〜23999(0 = 6:00)
    public static boolean weatherOn;
    public static int weather;         // 0 晴れ / 1 雨 / 2 雷雨
    public static boolean moonOn;
    public static int moonPhase;       // 0 満月 / 1〜3 欠けていく / 4 新月 / 5〜7 満ちていく

    // 空を、自分の画像に差し替える(CustomSky)
    public static boolean skyOn;
    public static boolean skySolid;            // 空を、1色で塗る(グリーンバック用)。画像の差し替えとは、どちらか一方
    public static int skyColor = 0x00FF00;     // そのときの色(0xRRGGBB)
    public static String skyFile = "";   // config/cinema/images/ の中のファイル名
    public static float skyYaw;           // 左右の位置 -100〜100(画面の幅に対する%)
    public static float skyPitch;          // 上下の位置 -90〜90(画面の高さに対する%。プラスが上)
    public static boolean skyBright = true;   // true なら、画像の明るさを、ワールドの明るさ(昼夜・天気)に合わせる
    public static boolean biomeOn;
    public static boolean biomeParticles = true;   // false なら、バイオームの環境パーティクル(灰・胞子など)を出さない
    public static String biomeId = "minecraft:plains";   // 見た目(色・空・霧・環境音・パーティクル)を借りるバイオーム
    public static int skySize = 100;      // 大きさ(画面の幅に対する%) CustomSky.MIN_SIZE〜MAX_SIZE

    /** 上書き前の、実際の時刻(Mixin が毎回更新する。表示用) */
    public static long realTime;

    public static float rain() {
        return weather >= 1 ? 1f : 0f;
    }

    public static float thunder() {
        return weather >= 2 ? 1f : 0f;
    }
}