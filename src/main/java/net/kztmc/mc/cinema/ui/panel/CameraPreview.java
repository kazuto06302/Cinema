package net.kztmc.mc.cinema.ui.panel;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.IrisPreview;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.compat.SodiumIsolation;
import net.kztmc.mc.cinema.mixin.ui.GameRendererAccessor;
import net.kztmc.mc.cinema.mixin.ui.GuiBlitInvoker;
import net.kztmc.mc.cinema.mixin.ui.SkyRendererAccessor;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * 定点カメラの視点を出すウィンドウ。dock のボタンで開閉し、何を選んでいても出し続ける。
 * バニラのパノラマ撮影と同じく、tick の中で、カメラを差し替えてレベルを描き、できた画面を別のテクスチャへ写しておく
 * (差し替えは CameraViewMixin)。
 */
public final class CameraPreview {
    private CameraPreview() {}

    /** 更新速度(回/秒)の選択肢。0 = 自動 */
    public static final List<Integer> RATES = List.of(0, 10, 20, 30, 60);
    /** 更新速度。全部のカメラで共通(設定画面で変える。UiSettings に保存される) */
    public static int rate;
    private static final int AUTO_MAX = 60;      // 自動: 1秒あたりの上限
    private static final int AUTO_FRAMES = 3;    // 自動: 本来の画面の、何フレームに1回撮るか(1回の撮影は、本来の画面の1フレームと同じくらい重い)
    private static int framesSince;              // 最後に撮ってからの、本来の画面のフレーム数
    private static boolean drawnThisFrame;       // このフレームの GUI に、映像の枠があるか(見えていないときは、撮らない)

    private static boolean open;             // ウィンドウを開いているか
    private static boolean pinned;           // 編集画面を閉じている間も出すか
    private static UUID shown;               // 映すカメラ
    private static UUID lastSelected;        // 選択が変わったことを知るための控え

    private static NpcData capturing;        // 撮影中だけ、撮っているカメラ
    private static RenderTarget target;
    private static float shownAspect = 9f / 16f;   // 表示する枠の 高さ/幅(描画先の大きさとは限らない)
    private static UUID captured;            // target に写っているカメラ
    private static long lastCapture;         // 最後に撮った時刻(ナノ秒)
    private static FogRenderer previewFog;   // プレビュー専用の fog のバッファ
    private static int[] rect;               // 最後に描いた場所 { x, y, w, h }
    private static long drawnAt;
    private static int[] prevRect, nextRect, pinRect, closeRect;
    private static int[] headRect, gripRect;
    private static final long APPEAR_MS = 180;   // 出現の動きの長さ(パネルと同じ)
    private static long appearStart;
    private static int backdrop = 0xFF000000;      // 映像の下に敷く色(撮影時の fog の色)
    private static boolean placed;               // 動かした・大きさを変えたあとは、自分で決めた位置と大きさ
    private static double winX, winY, winW;
    private static int mode;                     // 0 = なし、1 = 動かしている、2 = 大きさを変えている
    private static int lastW, lastH;             // 最後に描いた、映像の大きさ

    // ---- 1枚撮り(出力画面の、まとめてスクリーンショット用) ----
    private static NpcData shotCamera;
    private static java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> shotSink;
    private static int shotFrames;   // 描いたフレーム数
    private static long shotWarmMs;  // 最低限、描き続ける時間(地形が揃うのを待つ)
    private static boolean shotSkipMin;   // true: 最低時間を待たず、地形が揃ったらすぐ撮る
    private static long shotStart;   // 描き始めた時刻(ナノ秒)
    private static final long SHOT_EXTRA_MS = 10_000;   // 地形の組み立てが終わらないときの、追加の待ちの上限

    /** いまのディメンションにある、定点カメラの一覧(プレビューの「カメラ n/m」と同じ順) */
    public static List<NpcData> cameraList() {
        return cameras();
    }

    /**
     * 定点カメラ d の映像を、カメラごとの解像度で1枚撮る。プレビューを開いていなくても撮れる。
     * 撮れた画像(NativeImage、受け取った側が close する)を sink に渡す。撮れなかったときは null。
     * warmMs ミリ秒は、最低でも描き続けてから撮る(地形の読み込み待ち)。そのあと、地形の組み立てが
     * 終わるまで(最大 10 秒)、さらに待つ。
     */
    public static void requestShot(NpcData d, long warmMs, boolean skipMinWait,
                                   java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> sink) {
        shotCamera = d;
        shotSink = sink;
        shotFrames = 0;
        shotStart = 0;
        shotWarmMs = Math.max(0, warmMs);
        shotSkipMin = skipMinWait;
        releaseIn = RELEASE_TICKS;
    }

    /** 頼んだ1枚撮りを、取り消す(まだ撮っていなければ、撮らない。sink は呼ばない) */
    public static void cancelShot() {
        shotCamera = null;
        shotSink = null;
        cutMaskSink = null;
        cutKind = 0;
        cutNpc = null;
    }

    // ---- cut(NPCごと・地形だけの撮影) ----
    /** 0 = 通常、1 = 1体のNPCだけ(地形・空・ほかのものは描かない)、2 = 地形だけ(NPC・雲は描かない。空の所は、型で透明にする)、4 = 空だけ(雲・雨・雪も) */
    private static int cutKind;
    private static UUID cutNpc;

    private static boolean shotSoft;   // 直前の cut の撮影が、ぼかした型か

    /** 直前の cut のNPCの撮影で、型がぼかしてあるか(色には、不透明度がかかっている) */
    public static boolean softMask() {
        return shotSoft;
    }

    // NPCだけ・地形だけの撮影のとき、本画像と一緒に読み出す、形(白)。null なら読まない
    private static java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> cutMaskSink;

    /** 次の1枚撮りで、NPC(地形だけの撮影なら、地形)のある画素が白の型も、一緒に読み出して渡す。requestShot の前に呼ぶ */
    public static void setMaskSink(java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> sink) {
        cutMaskSink = sink;
    }

    /** 次の1枚撮り(requestShot)の、cut の設定。requestShot の前に呼ぶ。kind 3 = 何も描かない(地形もNPCも。NPCの切り抜きの比べ元) */
    public static void setCut(int kind, UUID npc) {
        cutKind = kind;
        cutNpc = npc;
    }

    /** 1枚撮りの描画中で、cut が有効か */
    public static boolean cutting() {
        return capturing != null && shotCamera != null && cutKind != 0;
    }

    /** 地形を描かない撮影中か(NPCだけ・何もなし) */
    public static boolean cuttingNoTerrain() {
        return cutting() && (cutKind == 1 || cutKind == 3);
    }

    /** 雲を描かない撮影中か(空だけの撮影でなければ、描かない) */
    public static boolean cuttingNoClouds() {
        return cutting() && cutKind != 4;
    }

    /** NPCを1体も描かない撮影中か(地形だけ・空だけ・何もなし) */
    public static boolean cuttingNoNpc() {
        return cutting() && cutKind != 1;
    }

    /** 1体のNPCだけを描く撮影中か */
    public static boolean cuttingNpc() {
        return cutting() && cutKind == 1;
    }

    /** 地形だけを描く撮影中か */
    public static boolean cuttingTerrain() {
        return cutting() && cutKind == 2;
    }

    /** 1体のNPCだけを描く撮影中に描くNPC */
    public static UUID cutNpc() {
        return cutNpc;
    }

    /** いまの描画が、1枚撮り(書き出し用)か。プレビューなら false */
    public static boolean shooting() {
        return capturing != null && shotCamera != null;
    }

    /** 撮影中のカメラ。撮影中でなければ null */
    public static NpcData capturing() {
        return capturing;
    }

    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "camera_preview"),
                (g, delta) -> drawHud(g));
    }

    public static boolean isOpen() {
        return open;
    }

    public static void setOpen(boolean value) {
        open = value;
        lastCapture = 0;
    }

    // いまのディメンションにある、定点カメラ
    private static List<NpcData> cameras() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        String dimension = mc.level.dimension().identifier().toString();
        return NpcManager.defs().stream()
                .filter(d -> CameraNpc.isCamera(d) && d.dimension().equals(dimension))
                .toList();
    }

    // list の中で、映すカメラの番号。なくなっていたら、最初のもの
    private static int indexIn(List<NpcData> list) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(shown)) return i;
        }
        if (!list.isEmpty()) shown = list.get(0).id();
        return 0;
    }

    // カメラを選び直したら、映すカメラも合わせる
    private static void followSelection() {
        UUID selected = NpcManager.selectedId();
        if (Objects.equals(selected, lastSelected)) return;
        lastSelected = selected;
        if (NpcManager.selectedData().filter(CameraNpc::isCamera).isPresent()) {
            shown = selected;
            lastCapture = 0;
        }
    }

    /** キー操作: 前(-1)・次(+1)のカメラへ。プレビューを開いているときだけ */
    public static void stepByKey(int direction) {
        if (open) step(direction);
    }

    /** キー操作: カメラのプレビューを、ゲーム画面の上に出す・閉じる(編集画面を閉じていても出る) */
    public static void togglePreviewByKey() {
        if (open && pinned) {
            setOpen(false);
        } else {
            setOpen(true);
            pinned = true;
        }
    }

    // 前後のカメラへ。右パネルでカメラを編集中なら、選択も一緒に移す
    private static void step(int direction) {
        List<NpcData> list = cameras();
        if (list.size() < 2) return;
        shown = list.get(Math.floorMod(indexIn(list) + direction, list.size())).id();
        lastCapture = 0;
        if (NpcManager.selectedData().filter(CameraNpc::isCamera).isPresent()) {
            NpcManager.select(shown);
            lastSelected = shown;
        }
    }

    private static final int RELEASE_TICKS = 100;
    private static int releaseIn;   // 撮影が終わってから、描画先を手放すまでの tick 数(0 = 手放すものがない)

    // 書き出しの大きさ(4K など)の描画先を、持ち続けない。手放したものは、次に使うときに、そのときの大きさで作り直される
    private static void releaseAfterShot() {
        if (releaseIn == 0 || shotCamera != null || net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch.running()) return;
        if (--releaseIn > 0) return;
        if (!open && target != null) {   // 開いている間は、次の描画で、表示の大きさに戻る
            target.destroyBuffers();
            target = null;
            captured = null;
        }
        DofPass.release();
        TerrainMask.release();
        net.kztmc.mc.cinema.ui.panel.world.GlassLayer.release();
        net.kztmc.mc.cinema.ui.panel.world.NormalBuffer.release();
        net.kztmc.mc.cinema.ui.panel.world.SkyKey.release();
        net.kztmc.mc.cinema.ui.panel.world.ColorGrade.release();
        net.kztmc.mc.cinema.entity.RimPass.close();
    }

    // 毎tick、選択に合わせる。撮影そのものは、フレームの中(captureInFrame)で行う
    public static void tick(Minecraft mc) {
        releaseAfterShot();
        followSelection();
        if (activeCamera(mc) == null) {
            captured = null;
            net.kztmc.mc.cinema.compat.PreviewTerrain.forget();
        }
    }

    private static NpcData activeCamera(Minecraft mc) {
        boolean active = open && mc.level != null && (mc.gui.screen() instanceof CinemaScreen
                || pinned && mc.gui.screen() == null && !mc.gui.hud.isHidden());
        List<NpcData> list = active ? cameras() : List.of();
        return list.isEmpty() ? null : list.get(indexIn(list));
    }

    /**
     * GameRenderer#render の中で、本来のレベルを描いたあと、GUI を描く前に呼ぶ(PreviewFrameMixin)。
     * フレームの外で描くと、1フレームのあいだに使う GPU のバッファを、本来の描画と取り合って、地形がちらつく。
     * 描画先・空・fog は、プレビュー専用のものに差し替える(本来の画面を上書きしないため)。
     */
    public static void captureInFrame(Minecraft mc) {
        boolean shot = shotCamera != null && mc.level != null;
        NpcData d = shot ? shotCamera : activeCamera(mc);
        if (!shot) PreviewStats.frame(d != null);
        if (d == null) {
            if (shotCamera != null) failShot();   // ワールドを出た
            return;
        }
        if (!shot) {
            boolean visible = drawnThisFrame;   // GUI の情報は、このフレームの描画の前に、もう作られている
            drawnThisFrame = false;
            framesSince++;
            if (!visible) return;
            boolean auto = rate <= 0;
            long now = System.nanoTime();
            long interval = 1_000_000_000L / (auto ? AUTO_MAX : rate);
            if (target != null && now - lastCapture < interval) return;
            if (auto && target != null && lastCapture != 0 && framesSince < AUTO_FRAMES) return;
            framesSince = 0;
            // 間隔を積み上げて、平均が設定の fps になるようにする(遅れすぎたときだけ、いまに合わせ直す)
            lastCapture = now - lastCapture > interval * 2 ? now : lastCapture + interval;
        }
        GameRenderer renderer = mc.gameRenderer;
        RenderTarget main = renderer.mainRenderTarget();
        if (main.width <= 0 || main.height <= 0 || !main.hasDepth()) return;
        long begun = System.nanoTime();
        boolean ownShaders = IrisPreview.start(shot);   // シェーダーの処理一式を、プレビュー専用に持てるか
        boolean sharedShaders = !ownShaders && ShaderControl.inUse();
        int[] size = CameraNpc.size(d);   // カメラごとの、解像度と比率
        if (!shot) {
            // プレビューは、表示する大きさまでで足りる(撮影は、カメラの解像度のまま)。
            // 大きさを変えている間は、描画先を毎フレーム作り直さないように、いまの大きさのまま描いて、離したときに合わせる
            size = mode == 2 && target != null && d.id().equals(captured) && !sharedShaders
                    ? new int[] {target.width, target.height} : previewSize(size, main, sharedShaders);
        }
        int[] winSize = size;   // 投影の比率を決める、ウィンドウの大きさ(カメラの比率)
        // シェーダー(Iris)は、描画先の大きさが変わるたびにバッファを作り直す。専用の処理一式(IrisPreview)を使えないときは、
        // 本画面と同じものを使うので、プレビューの描画先は本画面と同じ大きさのまま。
        // 比率は、ウィンドウの大きさ(投影)だけで合わせる。描画先には縦横に伸びて入るが、カメラの比率の枠に貼れば、元に戻る
        if (!shot && sharedShaders) size = new int[] {main.width, main.height};
        shownAspect = (float) winSize[1] / winSize[0];
        Object viewBefore = target == null ? null : target.getColorTextureView();
        UUID capturedBefore = captured;
        if (target == null) {
            target = new TextureTarget("Cinema camera preview", size[0], size[1],
                    main.getColorTexture().getFormat(), main.getDepthTexture().getFormat());
        } else if (target.width != size[0] || target.height != size[1]) {
            target.resize(size[0], size[1]);
        }
        if (previewFog == null) previewFog = new FogRenderer();

        GameRendererAccessor access = (GameRendererAccessor) renderer;
        SkyRendererAccessor sky = (SkyRendererAccessor) (Object) mc.levelRenderer.skyRenderer();
        FogRenderer mainFog = access.cinema$fogRenderer();
        RenderTarget skyTarget = sky.cinema$renderTarget();
        // 見える区画の一覧は、撮影で書き換わるので、控えておく
        LevelRenderer level = mc.levelRenderer;
        List<SectionRenderDispatcher.RenderSection> visible = new ArrayList<>(level.visibleSections());
        List<SectionRenderDispatcher.RenderSection> nearby = new ArrayList<>(level.nearbyVisibleSections());
        Window window = mc.getWindow();
        int windowW = window.getWidth();
        int windowH = window.getHeight();
        capturing = d;
        // Sodium が地形を描いているとき、本来の画面の側の状態(視点・一覧・動きの判定)を、撮影のあとで戻すために控える
        SodiumIsolation.Snapshot sodium = SodiumIsolation.begin(mc, shot);
        renderer.mainCamera().enablePanoramicMode();   // 手に持った物などを出さない
        renderer.setRenderBlockOutline(false);
        try {
            window.setWidth(winSize[0]);    // 画面の比率(投影)は、ウィンドウの大きさから決まる
            window.setHeight(winSize[1]);
            access.cinema$setFogRenderer(previewFog);
            access.cinema$setMainTarget(target);
            sky.cinema$setRenderTarget(target);
            if (!ownShaders) DofPass.beforeRender(d, main, target);   // 背景ぼかし: 深度が target に書かれるようにする
            // 本来の画面と同じ補間(partialTick)で撮る。1.0 固定だと、動くものが tick ごとにしか動かず、カクつく
            DeltaTracker delta = mc.getDeltaTracker();
            renderer.update(delta);
            renderer.extract(delta, true);
            long extracted = System.nanoTime();
            // 何も描かれない部分は、本来の画面と同じ fog の色で埋める(透明のままにしない)
            Vector4f fog = renderer.gameRenderState().levelRenderState.cameraRenderState.fogData.color;
            float fr = fog.x(), fg = fog.y(), fb = fog.z();
            // 描かれずに透明のまま残る画素は、表示時に捨てられて背景が透ける。表示側でも、同じ色を下に敷く
            backdrop = 0xFF000000 | Math.round(Math.clamp(fr, 0f, 1f) * 255) << 16
                    | Math.round(Math.clamp(fg, 0f, 1f) * 255) << 8 | Math.round(Math.clamp(fb, 0f, 1f) * 255);
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                    target.getColorTexture(), new Vector4f(fr, fg, fb, 1f),
                    target.getDepthTexture(), 1.0);
            updateGlobals(renderer);   // シェーダーに渡すカメラ位置も、定点カメラにする
            // 「透明度の改善」がオンだと、ガラスや水が深度を書かず、空と見分けられないので、ガラス越しの空を扱う撮影ではオフにする
            var options = renderer.gameRenderState().optionsRenderState;
            boolean improved = options.improvedTransparency;
            double fadeIn = options.chunkSectionFadeInTime;
            options.chunkSectionFadeInTime = 0;   // 作ったばかりの地形が、薄いまま写らないように(バニラの、だんだん現れる演出)
            if (cuttingTerrain() || net.kztmc.mc.cinema.ui.panel.world.GlassLayer.wanted()) options.improvedTransparency = false;
            try {
                renderer.renderLevel();
            } finally {
                options.improvedTransparency = improved;
                options.chunkSectionFadeInTime = fadeIn;
            }
            long rendered = System.nanoTime();
            level.blitEntityOutline();   // 発光(輪郭)は、描画先(いまは target)へ重ねる
            // 背景ぼかし(このカメラで使うときだけ)。cut のNPCだけの撮影では、型もぼかす
            RenderTarget softMask = null;
            // パーティクルは、深度を持たないものがあって、距離が分からないので、ぼかさない
            if (cuttingNpc() && net.kztmc.mc.cinema.npc.ParticleNpc.is(cutNpc)) softMask = null;
            else if (cuttingNpc()) softMask = DofPass.applyCut(target, d, winSize, net.kztmc.mc.cinema.entity.RimPass.maskTarget(), true);
            else if (cuttingTerrain() && TerrainMask.target() != null) softMask = DofPass.applyCut(target, d, winSize, TerrainMask.target(), false);
            else DofPass.apply(target, d, winSize);
            previewFog.endFrame();
            captured = d.id();
            if (!shot) {
                PreviewStats.captured(extracted - begun, rendered - extracted, System.nanoTime() - begun,
                        target.width, target.height, ownShaders && IrisPreview.active());
            }
            if (shot && shotStart == 0) shotStart = System.nanoTime();
            long shotElapsed = shot ? (System.nanoTime() - shotStart) / 1_000_000 : 0;
            if (shot && ++shotFrames >= 3 && (shotSkipMin || shotElapsed >= shotWarmMs)
                    && (level.hasRenderedAllSections() || shotElapsed >= shotWarmMs + SHOT_EXTRA_MS)) {
                java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> sink = shotSink;
                shotCamera = null;
                shotSink = null;
                RenderTarget shape = cutKind == 2 ? TerrainMask.target() : net.kztmc.mc.cinema.entity.RimPass.maskTarget();
                net.minecraft.client.Screenshot.takeScreenshot(target, sink);
                java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> maskOut = cutMaskSink;
                cutMaskSink = null;
                if (maskOut != null) {
                    shotSoft = softMask != null;
                    RenderTarget maskTarget = softMask != null ? softMask : shape;
                    if (maskTarget == null) maskOut.accept(null);   // 形が塗れなかった(NPCが画面に入っていない・描けなかった)
                    else if (shotSoft) net.minecraft.client.Screenshot.takeScreenshot(maskTarget, maskOut);
                    else readWithAlpha(maskTarget, maskOut);
                }
            }
        } catch (RuntimeException ex) {
            if (shot) failShot();
            open = false;   // 毎回落ちないように、閉じる
            net.kztmc.mc.cinema.compat.CaptureRecovery.afterFailure(renderer);   // 描きかけの状態を残さない
            Cinema.LOGGER.warn("[Cinema] could not render the camera preview", ex);
        } finally {
            sky.cinema$setRenderTarget(skyTarget);
            access.cinema$setMainTarget(main);
            access.cinema$setFogRenderer(mainFog);
            window.setWidth(windowW);
            window.setHeight(windowH);
            IrisPreview.end();
            SodiumIsolation.end(sodium);
            capturing = null;
            renderer.mainCamera().disablePanoramicMode();
            renderer.setRenderBlockOutline(true);
            renderer.update(mc.getDeltaTracker());   // 自分の視点に戻す
            level.visibleSections().clear();
            level.visibleSections().addAll(visible);
            level.nearbyVisibleSections().clear();
            level.nearbyVisibleSections().addAll(nearby);
            // 撮影中の extract で、ウィンドウの情報が、撮影用の大きさで作られているので、作り直す
            access.cinema$extractWindow();
            // GUI の情報は、撮影中は作らせず(PreviewGuiMixin)、本来のものを残してある。
            // 映像のテクスチャを作り直したとき(古いほうを指したままになる)と、映すカメラが変わったときだけ、作り直す
            Object viewAfter = target == null ? null : target.getColorTextureView();
            if (viewBefore != viewAfter || !Objects.equals(capturedBefore, captured)) {
                mc.gui.extractRenderState(mc.getDeltaTracker(), mc.level != null, true);
            }
        }
    }

    /** 描画先を、アルファつきで読み出す(バニラのスクリーンショットは、アルファを捨ててしまう) */
    private static void readWithAlpha(RenderTarget from, java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> sink) {
        int width = from.width;
        int height = from.height;
        com.mojang.renderpearl.api.buffers.GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Cinema cut layer",
                com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ | com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,
                (long) width * height * 4L);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(from.getColorTexture(), buffer, 0L, () -> {
            com.mojang.blaze3d.platform.NativeImage image = null;
            try (com.mojang.renderpearl.api.buffers.GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                image = new com.mojang.blaze3d.platform.NativeImage(width, height, false);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) image.setPixelABGR(x, height - y - 1, view.data().getInt((x + y * width) * 4));
                }
            } catch (RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not read the cut layer", ex);
                if (image != null) image.close();
                image = null;
            } finally {
                buffer.close();
            }
            sink.accept(image);
        }, 0);
    }

    /** プレビューを撮る解像度。カメラの解像度(1920×1080 など)で毎回描くと重いので、画面に出す大きさ(ドット)までに下げる。比率は、そのまま */
    private static int[] previewSize(int[] full, RenderTarget main, boolean sharedShaders) {
        if (sharedShaders && main.width > 0 && main.height > 0) {
            double k = Math.min((double) main.width / full[0], (double) main.height / full[1]);   // 本画面の中に収まる、カメラの比率の大きさ
            return new int[] {Math.max(16, (int) Math.round(full[0] * k)), Math.max(16, (int) Math.round(full[1] * k))};
        }
        int shown = rect != null ? (int) Math.round(rect[2] * Minecraft.getInstance().getWindow().getGuiScale()) : 640;
        int cap = Math.clamp(shown, 320, 1280);
        int longSide = Math.max(full[0], full[1]);
        if (longSide <= cap) return full;
        double k = (double) cap / longSide;
        return new int[] {Math.max(16, (int) Math.round(full[0] * k)), Math.max(16, (int) Math.round(full[1] * k))};
    }

    private static void failShot() {
        java.util.function.Consumer<com.mojang.blaze3d.platform.NativeImage> sink = shotSink;
        shotCamera = null;
        shotSink = null;
        if (sink != null) sink.accept(null);
    }

    // GameRenderer#render が、レベルを描く前にしていること
    private static void updateGlobals(GameRenderer renderer) {
        GameRenderState state = renderer.gameRenderState();
        ((GameRendererAccessor) renderer).cinema$globalSettings().update(
                state.windowRenderState.width, state.windowRenderState.height,
                state.optionsRenderState.glintStrength,
                state.levelRenderState.gameTime, state.levelRenderState.worldPartialTicks,
                state.optionsRenderState.menuBackgroundBlurriness,
                state.levelRenderState.cameraRenderState.pos,
                state.optionsRenderState.textureFiltering == TextureFilteringMethod.RGSS);
    }

    /** いちばん小さい幅 = 「< カメラ 1/3 >」と「x」が並ぶ幅 */
    private static int minWidth(Font font, List<NpcData> list) {
        int pad = Theme.u(4);
        int bh = Theme.textH() + pad;
        return bh * 3 + Theme.textWidth(font, label(list, indexIn(list))) + pad * 2;
    }

    private static int bodyH(List<NpcData> list, int w) {
        if (list.isEmpty()) return Theme.textH() * 3;
        return Math.round(w * (target != null ? shownAspect : 9f / 16f));
    }

    /** 編集画面で、left〜right の間の上側に、ウィンドウを描く(動かした・大きさを変えたあとは、その位置と大きさ) */
    public static void draw(GuiGraphicsExtractor g, Font font, int left, int right, int top, int screenWidth,
                            int mx, int my) {
        if (!open) return;
        int edge = Theme.u(2);   // 縁は細く
        int pad = Theme.u(4);
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        List<NpcData> list = cameras();
        int minW = minWidth(font, list);
        int w = placed ? Math.clamp(Math.round(winW), minW, Math.max(minW, Math.round(sw * 0.9f)))
                : Math.min(right - left - pad * 4, Math.round(screenWidth * 0.4f));
        if (w < minW) return;

        int index = indexIn(list);
        int bh = Theme.textH() + pad;                        // ボタンの高さ
        int headH = bh + edge * 2;
        int h = bodyH(list, w);
        int totalW = w + edge * 2;
        int totalH = headH + h + edge;
        int px = placed ? Math.clamp(Math.round(winX), 0, Math.max(0, sw - totalW)) : left + (right - left - w) / 2 - edge;
        int py = placed ? Math.clamp(Math.round(winY), 0, Math.max(0, sh - totalH)) : top;
        int x = px + edge;
        int by = py + edge;

        // 出現: 上から降りてくる動き(イーズアウト)と、透明度。しばらく描いていなかったあとの最初の1枚で、始める
        long nowMs = System.currentTimeMillis();
        if (nowMs - drawnAt > 250) appearStart = nowMs;
        float t = Theme.animations ? Math.clamp((nowMs - appearStart) / (float) APPEAR_MS, 0f, 1f) : 1f;
        float inv = 1f - t;
        float eased = 1f - inv * inv * inv;
        float prevFade = Theme.fade;
        boolean appearing = t < 1f;
        if (appearing) {
            Theme.fade = prevFade * eased;
            g.pose().pushMatrix();
            g.pose().translate(0f, -Theme.u(36) * (1f - eased));
        }
        drawFrame(g, font, list, x, py, w, h, headH, edge);

        // 左: < カメラ 1/3 >  右: ゲーム中も表示  ×
        String name = label(list, index);
        int nameW = Theme.textWidth(font, name) + pad * 2;
        prevRect = button(g, font, "<", x, by, bh, bh, mx, my, list.size() > 1, false);
        Theme.textCentered(g, font, name, x + bh + nameW / 2, by + pad / 2, Theme.TEXT);
        nextRect = button(g, font, ">", x + bh + nameW, by, bh, bh, mx, my, list.size() > 1, false);
        closeRect = button(g, font, "x", x + w - bh, by, bh, bh, mx, my, true, false);
        String pin = Tr.get("cinema.ui.camera.pin");
        int pinW = Theme.textWidth(font, pin) + pad * 2;
        int pinX = x + w - bh - pad - pinW;
        int leftEnd = x + bh + nameW + bh + pad;   // 左のボタンの右端。これより左にはみ出すものは消す
        pinRect = null;
        if (pinX >= leftEnd) {
            pinRect = button(g, font, pin, pinX, by, pinW, bh, mx, my, true, pinned);
        }

        // 右下: 引っ張って、大きさを変える持ち手
        int gs = Theme.u(9);
        gripRect = new int[] {px + totalW - gs, py + totalH - gs, gs, gs};
        int dot = Math.max(1, Theme.u(1));
        int dotColor = mode == 2 || inside(mx, my, gripRect) ? Theme.TEXT : Theme.TEXT_NOTE;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; i + j < 3; j++) {
                int dx = gripRect[0] + gs - dot - edge - i * dot * 2;
                int dy = gripRect[1] + gs - dot - edge - j * dot * 2;
                Theme.fill(g, dx, dy, dx + dot, dy + dot, dotColor);
            }
        }

        if (appearing) {
            g.pose().popMatrix();
            Theme.fade = prevFade;
        }

        headRect = new int[] {px, py, totalW, headH};
        rect = new int[] {px, py, totalW, totalH};
        lastW = w;
        lastH = h;
        drawnAt = System.currentTimeMillis();
    }

    // 編集画面を閉じている間(ゲーム中)の表示。ボタンは出さず、同じ位置・大きさで小さく出す
    private static void drawHud(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!open || !pinned || mc.level == null || mc.gui.screen() != null || mc.gui.hud.isHidden()) return;
        List<NpcData> list = cameras();
        if (list.isEmpty()) return;
        int index = indexIn(list);
        int edge = Theme.u(2);
        int pad = Theme.u(4);
        int sw = g.guiWidth();
        int sh = g.guiHeight();
        int minW = minWidth(mc.font, list);
        int w = placed ? Math.clamp(Math.round(winW), minW, Math.max(minW, Math.round(sw * 0.9f))) : Math.round(sw * 0.28f);
        int headH = Theme.textH() + pad + edge * 2;
        int h = bodyH(list, w);
        int px = placed ? Math.clamp(Math.round(winX), 0, Math.max(0, sw - w - edge * 2)) : pad * 2;
        int py = placed ? Math.clamp(Math.round(winY), 0, Math.max(0, sh - headH - h - edge)) : pad;
        drawFrame(g, mc.font, list, px + edge, py, w, h, headH, edge);
        Theme.text(g, mc.font, label(list, index), px + edge + pad, py + edge + pad / 2, Theme.TEXT);
    }

    // 枠と映像
    private static void drawFrame(GuiGraphicsExtractor g, Font font, List<NpcData> list, int x, int top, int w, int h,
                                  int headH, int edge) {
        drawnThisFrame = true;
        boolean ready = target != null && !list.isEmpty();
        int y = top + headH;
        Theme.panel(g, x - edge, top, w + edge * 2, headH + h + edge);

        if (list.isEmpty()) {
            Theme.textCentered(g, font, Tr.get("cinema.ui.camera.none"), x + w / 2, y + Theme.textH(), Theme.TEXT_DIM);
        } else if (!ready || !shown.equals(captured)) {
            Theme.fill(g, x, y, x + w, y + h, 0xFF000000);   // 切り替えた直後の、撮り直すまでの間
        } else {
            Theme.fill(g, x, y, x + w, y + h, backdrop);   // 透明のまま残った画素の下
            // 描画先のテクスチャは、上下が逆なので、v を 1→0 にする。出現の間は、透明度のつく方で描く
            boolean fading = Theme.fade < 1f;
            ((GuiBlitInvoker) (Object) g).cinema$blit(
                    fading ? RenderPipelines.GUI_TEXTURED : RenderPipelines.GUI_OPAQUE_TEXTURED_BACKGROUND,
                    target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                    x, y, x + w, y + h, 0f, 1f, 1f, 0f,
                    fading ? (Math.round(Math.max(0f, Theme.fade) * 255) << 24) | 0xFFFFFF : -1);
            NpcData shownCamera = list.get(indexIn(list));
            if (CameraNpc.grid(shownCamera)) drawGrid(g, x, y, w, h);   // カメラごとの設定
        }
    }

    /** 3分割のグリッド(縦横2本ずつの細い線)。x, y, w, h の範囲に重ねる */
    private static void drawGrid(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        int color = 0x99FFFFFF;
        int t = Math.max(1, Theme.u(1) / 2);
        for (int i = 1; i <= 2; i++) {
            int vx = x + w * i / 3;
            int hy = y + h * i / 3;
            Theme.fill(g, vx - t / 2, y, vx - t / 2 + t, y + h, color);
            Theme.fill(g, x, hy - t / 2, x + w, hy - t / 2 + t, color);
        }
    }

    private static String label(List<NpcData> list, int index) {
        return Tr.get("cinema.ui.npc.camera") + " " + (list.isEmpty() ? 0 : index + 1) + "/" + list.size();
    }

    private static int[] button(GuiGraphicsExtractor g, Font font, String text, int x, int y, int w, int h,
                                int mx, int my, boolean enabled, boolean on) {
        int[] r = {x, y, w, h};
        boolean hover = enabled && inside(mx, my, r);
        if (on || hover) Theme.roundRect(g, x, y, w, h, on ? Theme.SURFACE_HOVER : Theme.GHOST_HOVER);
        Theme.textCentered(g, font, text, x + w / 2, y + Theme.u(4) / 2,
                enabled && (on || hover) ? Theme.TEXT : Theme.TEXT_DIM);
        return r;
    }

    private static boolean inside(double mx, double my, int[] r) {
        return r != null && mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    /** ウィンドウの上のクリック。OUTSIDE なら、ほかの部品や世界へ渡す。CHANGED なら、画面を作り直す */
    public static Click click(double mx, double my, int button) {
        if (!contains(mx, my)) return Click.OUTSIDE;
        // 右クリック(このプロジェクトでは、ボタン番号 2・3。Theme.isRightClick)(ボタンの上以外): このカメラの設定(右パネル)を開く
        if (Theme.isRightClick(button) && !inside(mx, my, prevRect) && !inside(mx, my, nextRect)
                && !inside(mx, my, pinRect) && !inside(mx, my, closeRect)) {
            List<NpcData> list = cameras();
            if (list.isEmpty()) return Click.INSIDE;
            shown = list.get(indexIn(list)).id();
            NpcManager.select(shown);
            lastSelected = shown;
            UiSounds.click();
            return Click.CHANGED;
        }
        if (!Theme.isClick(button)) return Click.INSIDE;
        if (inside(mx, my, prevRect)) step(-1);
        else if (inside(mx, my, nextRect)) step(1);
        else if (inside(mx, my, pinRect)) pinned = !pinned;
        else if (inside(mx, my, closeRect)) setOpen(false);
        else if (inside(mx, my, gripRect)) {
            place();
            mode = 2;   // 右下を引っ張って、大きさを変える
            return Click.INSIDE;
        } else {
            place();
            mode = 1;   // 左クリックで掴んで(映像の上も含めて)、動かす
            return Click.INSIDE;
        }
        UiSounds.click();
        return Click.CHANGED;
    }

    // 動かす・大きさを変える前に、いまの位置と大きさを、自分で決めたものにする
    private static void place() {
        if (placed || rect == null) return;
        placed = true;
        winX = rect[0];
        winY = rect[1];
        winW = lastW;
    }

    /** ドラッグ。動かしている・大きさを変えているときは、true */
    public static boolean drag(double dx, double dy) {
        if (mode == 0) return false;
        Window window = Minecraft.getInstance().getWindow();
        if (mode == 1) {
            winX += dx;
            winY += dy;
        } else {
            double ratio = lastH / (double) Math.max(1, lastW);   // 縦横比は保つ(横と縦の動きの平均で、大きさを決める)
            int minW = minWidth(Minecraft.getInstance().font, cameras());
            winW = Math.clamp(winW + (dx + dy / ratio) / 2, minW, Math.max(minW, window.getGuiScaledWidth() * 0.9));
        }
        return true;
    }

    public static boolean release() {
        boolean was = mode != 0;
        mode = 0;
        return was;
    }

    public enum Click { OUTSIDE, INSIDE, CHANGED }

    /** 画面のその位置が、表示中のプレビューの上か(世界のクリックにしない) */
    public static boolean contains(double mx, double my) {
        return open && rect != null && System.currentTimeMillis() - drawnAt < 250
                && mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3];
    }
}
