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
    public static String skyFile = "";   // config/cinema/images/ の中のファイル名
    public static float skyYaw;           // 向き -180〜180(0 = 南、90 = 西)
    public static float skyPitch = 20f;   // 高さ -90〜90(プラスが上)
    public static boolean skyFollow;      // true なら、カメラの向きに追従(画面に貼り付く)
    public static int skySize = 60;       // 大きさ(画像の幅の角度) CustomSky.MIN_SIZE〜MAX_SIZE

    /** 上書き前の、実際の時刻(Mixin が毎回更新する。表示用) */
    public static long realTime;

    public static float rain() {
        return weather >= 1 ? 1f : 0f;
    }

    public static float thunder() {
        return weather >= 2 ? 1f : 0f;
    }
}