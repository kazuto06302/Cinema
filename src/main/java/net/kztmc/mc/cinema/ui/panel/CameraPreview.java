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

    private static final int[] RATES = {10, 20, 30, 60};   // 更新速度(回/秒)の選択肢
    private static int rateIndex = 1;                       // 初期は 20

    private static boolean open;             // ウィンドウを開いているか
    private static boolean pinned;           // 編集画面を閉じている間も出すか
    private static UUID shown;               // 映すカメラ
    private static UUID lastSelected;        // 選択が変わったことを知るための控え

    private static NpcData capturing;        // 撮影中だけ、撮っているカメラ
    private static RenderTarget target;
    private static UUID captured;            // target に写っているカメラ
    private static long lastCapture;         // 最後に撮った時刻(ナノ秒)
    private static FogRenderer previewFog;   // プレビュー専用の fog のバッファ
    private static int[] rect;               // 最後に描いた場所 { x, y, w, h }
    private static long drawnAt;
    private static int[] prevRect, nextRect, pinRect, closeRect, rateRect;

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

    // 毎tick、選択に合わせる。撮影そのものは、フレームの中(captureInFrame)で行う
    public static void tick(Minecraft mc) {
        followSelection();
        if (activeCamera(mc) == null) captured = null;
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
        NpcData d = activeCamera(mc);
        if (d == null) return;
        long now = System.nanoTime();
        if (target != null && now - lastCapture < 1_000_000_000L / RATES[rateIndex]) return;
        lastCapture = now;
        GameRenderer renderer = mc.gameRenderer;
        RenderTarget main = renderer.mainRenderTarget();
        if (main.width <= 0 || main.height <= 0 || !main.hasDepth()) return;
        int[] size = CameraNpc.size(d);   // カメラごとの、解像度と比率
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
        renderer.mainCamera().enablePanoramicMode();   // 手に持った物などを出さない
        renderer.setRenderBlockOutline(false);
        try {
            window.setWidth(size[0]);    // 画面の比率(投影)は、ウィンドウの大きさから決まる
            window.setHeight(size[1]);
            access.cinema$setFogRenderer(previewFog);
            access.cinema$setMainTarget(target);
            sky.cinema$setRenderTarget(target);
            renderer.update(DeltaTracker.ONE);
            renderer.extract(DeltaTracker.ONE, true);
            // 何も描かれない部分は、本来の画面と同じ fog の色で埋める(透明のままにしない)
            Vector4f fog = renderer.gameRenderState().levelRenderState.cameraRenderState.fogData.color;
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                    target.getColorTexture(), new Vector4f(fog.x(), fog.y(), fog.z(), 1f),
                    target.getDepthTexture(), 1.0);
            updateGlobals(renderer);   // シェーダーに渡すカメラ位置も、定点カメラにする
            renderer.renderLevel();
            level.blitEntityOutline();   // 発光(輪郭)は、描画先(いまは target)へ重ねる
            previewFog.endFrame();
            captured = d.id();
        } catch (RuntimeException ex) {
            open = false;   // 毎回落ちないように、閉じる
            Cinema.LOGGER.warn("[Cinema] could not render the camera preview", ex);
        } finally {
            sky.cinema$setRenderTarget(skyTarget);
            access.cinema$setMainTarget(main);
            access.cinema$setFogRenderer(mainFog);
            window.setWidth(windowW);
            window.setHeight(windowH);
            capturing = null;
            renderer.mainCamera().disablePanoramicMode();
            renderer.setRenderBlockOutline(true);
            renderer.update(DeltaTracker.ONE);   // 自分の視点に戻す
            level.visibleSections().clear();
            level.visibleSections().addAll(visible);
            level.nearbyVisibleSections().clear();
            level.nearbyVisibleSections().addAll(nearby);
            // 撮影中の extract で、GUI とウィンドウの情報が、撮影用の大きさで作られているので、作り直す
            access.cinema$extractWindow();
            mc.gui.extractRenderState(mc.getDeltaTracker(), mc.level != null, true);
        }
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

    /** 編集画面で、left〜right の間の上側に、ウィンドウを描く */
    public static void draw(GuiGraphicsExtractor g, Font font, int left, int right, int top, int screenWidth,
                            int mx, int my) {
        if (!open) return;
        int pad = Theme.u(4);
        int w = Math.min(right - left - pad * 4, Math.round(screenWidth * 0.4f));
        if (w < Theme.u(110)) return;
        int x = left + (right - left - w) / 2;

        List<NpcData> list = cameras();
        int index = indexIn(list);
        int bh = Theme.textH() + pad;                        // ボタンの高さ
        int h = drawFrame(g, font, list, x, top, w, bh);
        int by = top + pad;

        // 左: < カメラ 1/3 >  右: ゲーム中も表示 ×
        String name = label(list, index);
        int nameW = Theme.textWidth(font, name) + pad * 2;
        prevRect = button(g, font, "<", x, by, bh, bh, mx, my, list.size() > 1, false);
        Theme.textCentered(g, font, name, x + bh + nameW / 2, by + pad / 2, Theme.TEXT);
        nextRect = button(g, font, ">", x + bh + nameW, by, bh, bh, mx, my, list.size() > 1, false);
        closeRect = button(g, font, "x", x + w - bh, by, bh, bh, mx, my, true, false);
        String pin = Tr.get("cinema.ui.camera.pin");
        int pinW = Theme.textWidth(font, pin) + pad * 2;
        int pinX = x + w - bh - pad - pinW;
        pinRect = button(g, font, pin, pinX, by, pinW, bh, mx, my, true, pinned);
        String rate = RATES[rateIndex] + " fps";
        int rateW = Theme.textWidth(font, rate) + pad * 2;
        rateRect = button(g, font, rate, pinX - pad - rateW, by, rateW, bh, mx, my, true, false);

        rect = new int[] {x - pad, top, w + pad * 2, h};
        drawnAt = System.currentTimeMillis();
    }

    // 編集画面を閉じている間(ゲーム中)の表示。ボタンは出さず、左上に小さく出す
    private static void drawHud(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!open || !pinned || mc.level == null || mc.gui.screen() != null || mc.gui.hud.isHidden()) return;
        List<NpcData> list = cameras();
        if (list.isEmpty()) return;
        int index = indexIn(list);
        int pad = Theme.u(4);
        int w = Math.round(g.guiWidth() * 0.28f);
        drawFrame(g, mc.font, list, pad * 2, pad, w, Theme.textH() + pad);
        Theme.text(g, mc.font, label(list, index), pad * 2, pad * 2 + pad / 2, Theme.TEXT);
    }

    // 枠と映像。戻り値は、ウィンドウ全体の高さ
    private static int drawFrame(GuiGraphicsExtractor g, Font font, List<NpcData> list, int x, int top, int w, int bh) {
        int pad = Theme.u(4);
        int headH = bh + pad * 2;
        boolean ready = target != null && !list.isEmpty();
        int h = list.isEmpty() ? Theme.textH() * 3
                : Math.round(w * (ready ? (float) target.height / target.width : 9f / 16f));
        int y = top + headH;
        Theme.panel(g, x - pad, top, w + pad * 2, headH + h + pad);

        if (list.isEmpty()) {
            Theme.textCentered(g, font, Tr.get("cinema.ui.camera.none"), x + w / 2, y + Theme.textH(), Theme.TEXT_DIM);
        } else if (!ready || !shown.equals(captured)) {
            Theme.fill(g, x, y, x + w, y + h, 0xFF000000);   // 切り替えた直後の、撮り直すまでの間
        } else {
            // 描画先のテクスチャは、上下が逆なので、v を 1→0 にする
            ((GuiBlitInvoker) (Object) g).cinema$blit(RenderPipelines.GUI_OPAQUE_TEXTURED_BACKGROUND,
                    target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                    x, y, x + w, y + h, 0f, 1f, 1f, 0f, -1);
        }
        return headH + h + pad;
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
        if (!Theme.isClick(button)) return Click.INSIDE;
        if (inside(mx, my, prevRect)) step(-1);
        else if (inside(mx, my, nextRect)) step(1);
        else if (inside(mx, my, pinRect)) pinned = !pinned;
        else if (inside(mx, my, rateRect)) rateIndex = (rateIndex + 1) % RATES.length;
        else if (inside(mx, my, closeRect)) setOpen(false);
        else return Click.INSIDE;
        UiSounds.click();
        return Click.CHANGED;
    }

    public enum Click { OUTSIDE, INSIDE, CHANGED }

    /** 画面のその位置が、表示中のプレビューの上か(世界のクリックにしない) */
    public static boolean contains(double mx, double my) {
        return open && rect != null && System.currentTimeMillis() - drawnAt < 250
                && mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3];
    }
}
