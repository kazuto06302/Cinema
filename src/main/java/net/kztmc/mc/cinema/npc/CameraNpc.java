package net.kztmc.mc.cinema.npc;

import java.util.UUID;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 定点カメラ(NPCの一種)。エンティティは作らず、定義の位置をレンズの位置、yRot / xRot を向き、
 * オプションの rotz を傾き、fov を画角(縦)として扱う。ワールドには線で描く。
 */
public final class CameraNpc {
    private CameraNpc() {}

    public static final String TYPE = "cinema:camera";
    public static final String FOV = "fov";
    public static final int DEFAULT_FOV = 70;
    public static final String RATIO = "ratio";
    public static final String RES = "res";
    // 「カスタム」(比率も解像度も、ふたつ同時にカスタム)のときの、映像の横・縦(ピクセル)
    public static final String CUSTOM_W = "cw";
    public static final String CUSTOM_H = "ch";
    public static final int MIN_PIXELS = 16;
    public static final int MAX_PIXELS = 7680;
    public static final String GRID = "grid";   // 3分割のグリッドを出すか(1 = 出す)
    // 背景ぼかし(DoF)。距離と幅は、0.1ブロック単位で保存する
    public static final String DOF = "dof";               // 使うか(1 = 使う)
    public static final String DOF_FOCUS = "doffocus";    // ピントの距離
    public static final String DOF_RANGE = "dofrange";    // くっきり見える幅(前後)
    public static final String DOF_BLUR = "dofblur";      // ぼけの強さ(%)
    public static final int DEFAULT_DOF_FOCUS = 50;
    public static final int DEFAULT_DOF_RANGE = 10;
    public static final int DEFAULT_DOF_BLUR = 50;
    // 比率(横:縦)と、解像度(長辺のピクセル数)の選択肢。番号をオプションに保存する
    public static final String[] RATIO_NAMES = {"16:9", "16:10", "4:3", "3:2", "1:1", "9:16", "21:9"};
    private static final int[][] RATIOS = {{16, 9}, {16, 10}, {4, 3}, {3, 2}, {1, 1}, {9, 16}, {21, 9}};
    public static final int[] RES_LONG_SIDE = {640, 960, 1280, 1920, 2560, 3840};
    public static final int DEFAULT_RATIO = 0;
    public static final int DEFAULT_RES = 3;   // 1920 px

    private static final int COLOR = 0xFFE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;
    private static final double HALF_BOUNDS = 0.25;
    private static final double HIDE_DISTANCE = 0.75;   // 自分の目がこれより近いカメラは、線を出さない(視界をふさぐ)
    private static final float VIEW_DEPTH = 0.8f;       // 視界を示す四角すいの長さ

    public static boolean isCamera(NpcData d) {
        return NpcData.CAMERA.equals(d.kind());
    }

    public static boolean isCamera(UUID id) {
        return NpcManager.get(id).map(CameraNpc::isCamera).orElse(false);
    }

    /** 3分割のグリッド(映像・カメラの視点の上に重ねる線)を出すか */
    public static boolean grid(NpcData d) {
        return d.option(GRID, 0) == 1;
    }

    public static boolean dof(NpcData d) {
        return d.option(DOF, 0) == 1;
    }

    /** ピントの距離(ブロック) */
    public static float dofFocus(NpcData d) {
        return Math.clamp(d.option(DOF_FOCUS, DEFAULT_DOF_FOCUS), 5, 640) / 10f;
    }

    /** ピントの前後で、くっきり見える幅(ブロック) */
    public static float dofRange(NpcData d) {
        return Math.clamp(d.option(DOF_RANGE, DEFAULT_DOF_RANGE), 0, 100) / 10f;
    }

    /** ぼけの強さ(0〜100) */
    public static int dofBlur(NpcData d) {
        return Math.clamp(d.option(DOF_BLUR, DEFAULT_DOF_BLUR), 0, 100);
    }

    /** 画角(度) */
    public static int fov(NpcData d) {
        return Math.clamp(d.option(FOV, DEFAULT_FOV), 10, 110);
    }

    /** 比率か解像度の、どちらかがカスタム = ふたつとも、カスタム(映像の横・縦を、ピクセル数で決める) */
    public static boolean custom(NpcData d) {
        return d.option(RATIO, DEFAULT_RATIO) >= RATIOS.length || d.option(RES, DEFAULT_RES) >= RES_LONG_SIDE.length;
    }

    /** 比率の番号。RATIOS.length は「カスタム」 */
    public static int ratio(NpcData d) {
        return custom(d) ? RATIOS.length : Math.clamp(d.option(RATIO, DEFAULT_RATIO), 0, RATIOS.length - 1);
    }

    /** 解像度の番号。RES_LONG_SIDE.length は「カスタム」 */
    public static int resolution(NpcData d) {
        return custom(d) ? RES_LONG_SIDE.length : Math.clamp(d.option(RES, DEFAULT_RES), 0, RES_LONG_SIDE.length - 1);
    }

    /** カスタムの映像の大きさ { 横, 縦 }(ピクセル。偶数) */
    public static int[] customSize(NpcData d) {
        return new int[] {Math.clamp(d.option(CUSTOM_W, 1920) & ~1, MIN_PIXELS, MAX_PIXELS),
                Math.clamp(d.option(CUSTOM_H, 1080) & ~1, MIN_PIXELS, MAX_PIXELS)};
    }

    /** いまの大きさのまま、カスタムにする(入力欄が、いまの値から始まる) */
    public static NpcData toCustom(NpcData d) {
        int[] size = size(d);
        return d.withOption(CUSTOM_W, size[0]).withOption(CUSTOM_H, size[1])
                .withOption(RATIO, RATIOS.length).withOption(RES, RES_LONG_SIDE.length);
    }

    /** カスタムから、プリセットへ戻す。選ばなかったほうは、初期値になる */
    public static NpcData fromCustom(NpcData d, String key, int index) {
        return d.withOption(RATIO, DEFAULT_RATIO).withOption(RES, DEFAULT_RES).withOption(key, index);
    }

    /** 映像の大きさ { 横, 縦 }(ピクセル)。カスタムならその値。そうでなければ、長辺が解像度で、短辺は比率から決める */
    public static int[] size(NpcData d) {
        if (custom(d)) return customSize(d);
        int[] r = RATIOS[ratio(d)];
        int longSide = RES_LONG_SIDE[resolution(d)];
        int w = r[0] >= r[1] ? longSide : Math.round(longSide * (float) r[0] / r[1]);
        int h = r[0] >= r[1] ? Math.round(longSide * (float) r[1] / r[0]) : longSide;
        return new int[] {Math.max(2, w & ~1), Math.max(2, h & ~1)};
    }

    /** 傾き(度) */
    public static float roll(NpcData d) {
        return d.option(EntityRotation.Z, 0) / 100f;
    }

    /** ワンドの判定と、ギズモの位置に使う範囲 */
    static AABB bounds(NpcData d) {
        return new AABB(d.x() - HALF_BOUNDS, d.y() - HALF_BOUNDS, d.z() - HALF_BOUNDS,
                d.x() + HALF_BOUNDS, d.y() + HALF_BOUNDS, d.z() + HALF_BOUNDS);
    }

    /** 毎フレーム、レベルの描画の Gizmos の収集中に呼ぶ。HUDを隠している(F1)間は、出さない */
    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        UUID selected = NpcManager.selectedId();
        for (NpcData d : NpcManager.defs()) {
            if (!isCamera(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            if (eye.distanceTo(new Vec3(d.x(), d.y(), d.z())) < HIDE_DISTANCE) continue;
            draw(d, d.id().equals(selected) ? SELECTED_COLOR : COLOR);
        }
    }

    // ローカル座標は、前が -Z、右が +X、上が +Y(原点はレンズ)
    private static void draw(NpcData d, int color) {
        Quaternionf q = new Quaternionf()
                .rotationYXZ((float) (Math.PI - Math.toRadians(d.yRot())), (float) -Math.toRadians(d.xRot()), 0f)
                .rotateZ((float) Math.toRadians(roll(d)));

        // 本体の箱(レンズの後ろ側)と、レンズ
        Vec3[] front = rect(d, q, 0.14f, 0.11f, 0.08f);
        Vec3[] back = rect(d, q, 0.14f, 0.11f, 0.48f);
        Vec3[] lens = rect(d, q, 0.07f, 0.07f, 0f);
        loop(front, color);
        loop(back, color);
        loop(lens, color);
        for (int i = 0; i < 4; i++) {
            line(front[i], back[i], color);
            line(lens[i], front[i], color);
        }

        // 視界(画角と、カメラごとの映像の比率に合わせた四角すい)と、上を示す三角
        float hh = (float) Math.tan(Math.toRadians(fov(d)) / 2.0) * VIEW_DEPTH;
        int[] size = size(d);
        float hw = hh * size[0] / size[1];
        Vec3[] view = rect(d, q, hw, hh, -VIEW_DEPTH);
        loop(view, color);
        Vec3 origin = new Vec3(d.x(), d.y(), d.z());
        for (Vec3 corner : view) line(origin, corner, color);
        Vec3 left = point(d, q, -hw * 0.3f, hh * 1.1f, -VIEW_DEPTH);
        Vec3 right = point(d, q, hw * 0.3f, hh * 1.1f, -VIEW_DEPTH);
        Vec3 top = point(d, q, 0f, hh * 1.4f, -VIEW_DEPTH);
        line(left, right, color);
        line(right, top, color);
        line(top, left, color);

        // 名前: 枠(視界の四角)の上の、三角のさらに上。名前をつけたカメラだけ。編集用の表示なので、プレビューには映らない
        String name = NpcTexts.get(d.id(), NpcTexts.NAME);
        if (!name.isBlank()) {
            Vec3 above = point(d, q, 0f, hh * 1.4f + 0.25f, -VIEW_DEPTH);
            Gizmos.billboardText(name, above, TextGizmo.Style.forColorAndCentered(color));
        }
    }

    private static Vec3 point(NpcData d, Quaternionf q, float x, float y, float z) {
        Vector3f v = q.transform(new Vector3f(x, y, z));
        return new Vec3(d.x() + v.x, d.y() + v.y, d.z() + v.z);
    }

    private static Vec3[] rect(NpcData d, Quaternionf q, float hw, float hh, float z) {
        return new Vec3[] {point(d, q, -hw, -hh, z), point(d, q, hw, -hh, z), point(d, q, hw, hh, z), point(d, q, -hw, hh, z)};
    }

    private static void loop(Vec3[] p, int color) {
        for (int i = 0; i < p.length; i++) line(p[i], p[(i + 1) % p.length], color);
    }

    private static void line(Vec3 a, Vec3 b, int color) {
        Gizmos.line(a, b, color, 2f);
    }
}
