package net.kztmc.mc.cinema.ui.panel.world;

/**
 * 面の選択(段階1): カーソルの下の面と、同じ向きの面を、画面全体で光らせる。
 * 保存はしない(起動のたびに、切れた状態から始める)。光らせるのは FaceOverlay。
 */
public final class FaceSelect {
    private FaceSelect() {}

    /** 面の選択のモード(切っている間は、何もしない) */
    public static boolean active;

    /**
     * 同じ向きかどうかを、深度ではなく、NMS(法線マップのシェーダー)が画面に描いた色で判定する。
     * NMS を使っているときだけ意味がある(色が、向きそのものになる)。切っている間は、深度から向きを出す。
     */
    public static boolean byColor;

    /**
     * 同じ向きかどうかを、もう一度、地形とエンティティを描いて(NormalBuffer)、ポリゴンの本当の向きで判定する。
     * 深度や NMS の色より、正確。選択中は、描画が少し重くなる。シェーダーパックを使っているときは、使えない(深度に戻る)。
     */
    public static boolean exact = true;

    /** 同じ向きと見なす角度(度) */
    public static float tolerance = 10f;

    /** 境目をぼかす幅(度)。許容角度の外側に、この幅で薄くなっていく */
    public static final float SOFT = 4f;

    /** 東西・南北・上下の軸に、これより近いとき(度)は、軸にぴったり揃える(シェーダーの 8.0 と同じ) */
    public static final float SNAP = 8f;
}
