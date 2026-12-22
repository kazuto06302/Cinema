package net.kztmc.mc.cinema.ui.widget;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.components.AbstractWidget;

/**
 * 部品の動き(アニメーション)の途中の状態を、覚えておく。
 * 切り替えると、画面の部品がまるごと作り直される(新しい部品になる)ので、部品の中に持つと、動きが途切れる。
 * 同じ種類・同じ名前・同じ位置の部品を「同じもの」として、直前の状態を引き継ぐ。
 */
final class AnimMemory {
    private AnimMemory() {}

    static final class State {
        float value;   // 0..1 の度合い(チェック・選択)
        long at;       // 押した・切り替えた時刻(ミリ秒)
        long seen;     // 最後に描いた時刻(ミリ秒)
    }

    private static final long ALIVE_MS = 400;   // これより長く描かれていなければ、別のもの
    private static final Map<String, State> MAP = new HashMap<>();

    static String key(AbstractWidget w, String label) {
        return w.getClass().getSimpleName() + "|" + label + "|" + w.getX() + "|" + w.getY();
    }

    /** 直前まで描かれていた同じ部品の状態。なければ null */
    static State recall(String key) {
        State s = MAP.get(key);
        return s != null && System.currentTimeMillis() - s.seen < ALIVE_MS ? s : null;
    }

    /** 状態を取り出す(なければ作る) */
    static State state(String key) {
        long now = System.currentTimeMillis();
        if (MAP.size() > 512) MAP.values().removeIf(s -> now - s.seen > 10_000);
        return MAP.computeIfAbsent(key, k -> new State());
    }
}
