package net.kztmc.mc.cinema.entity;

// 光らせるパーツの選択
public final class PartGlow {
    private PartGlow() {}

    // 全体(NPC本体)の軸の、仮のパス
    public static final String BODY = "@body";
    private static volatile boolean bodyActive;   // 基本タブを開いているか
    private static volatile String path;     // 選んでいるパーツ(null なら、なし)
    private static volatile boolean active;  // パーツのタブを開いているか

    public static void select(String p) {
        path = p;
    }
    public static String selected() {
        return path;
    }
    public static void setActive(boolean value) {
        active = value;
    }

    // 光らせる対象(モデルのパーツでも、持っているアイテムでも)。なければ null
    public static String target() {
        String p = path;
        return active ? p : null;
    }

    // モデルのパーツだけ(アイテムは除く)
    public static String current() {
        String p = path;
        return active && p != null && !p.startsWith("@") ? p : null;
    }

    public static void setBodyActive(boolean value) {
        bodyActive = value;
    }

    // 軸を出す対象: パーツ・アイテム。なければ、基本タブでは全体(BODY)。光らせる対象(target)とは、別
    public static String axisTarget() {
        String t = target();
        return t != null ? t : bodyActive ? BODY : null;
    }
}