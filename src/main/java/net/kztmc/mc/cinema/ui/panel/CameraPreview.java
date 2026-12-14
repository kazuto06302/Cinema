package net.kztmc.mc.cinema.ui.panel;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.mixin.ui.GameRendererAccessor;
import net.kztmc.mc.cinema.mixin.ui.GuiBlitInvoker;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.GameRenderState;
import org.joml.Vector4f;

/**
 * 選んでいるカメラの視点を、UIに出す。バニラのパノラマ撮影と同じく、tick の中で、カメラを差し替えて
 * レベルを描き、できた画面を別のテクスチャへ写しておく(差し替えは CameraViewMixin)。
 */
public final class CameraPreview {
    private CameraPreview() {}

    private static final int INTERVAL = 2;   // 何tickごとに撮り直すか(2 = 毎秒10回)

    public static boolean enabled = true;    // 右パネルのチェックで切り替える

    private static NpcData capturing;        // 撮影中だけ、撮っているカメラ
    private static RenderTarget target;
    private static UUID captured;            // target に写っているカメラ
    private static int backdrop;             // 撮影したときの fog の色(ARGB)
    private static int wait;
    private static int[] rect;               // 最後に描いた場所 { x, y, w, h }
    private static long drawnAt;

    /** 撮影中のカメラ。撮影中でなければ null */
    public static NpcData capturing() {
        return capturing;
    }

    /** いま出すべきカメラ(編集画面を開いて、同じディメンションのカメラを選んでいる)。なければ null */
    private static NpcData wanted() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.level == null || !(mc.gui.screen() instanceof CinemaScreen)) return null;
        NpcData d = NpcManager.selectedData().filter(CameraNpc::isCamera).orElse(null);
        return d != null && d.dimension().equals(mc.level.dimension().identifier().toString()) ? d : null;
    }

    public static void tick(Minecraft mc) {
        NpcData d = wanted();
        if (d == null) {
            captured = null;
            return;
        }
        if (--wait > 0) return;
        wait = INTERVAL;
        RenderTarget main = mc.gameRenderer.mainRenderTarget();
        if (main.width <= 0 || main.height <= 0) return;

        GameRenderer renderer = mc.gameRenderer;
        // 見える区画の一覧は、撮影で書き換わるので、控えておく
        LevelRenderer level = mc.levelRenderer;
        List<SectionRenderDispatcher.RenderSection> visible = new ArrayList<>(level.visibleSections());
        List<SectionRenderDispatcher.RenderSection> nearby = new ArrayList<>(level.nearbyVisibleSections());
        capturing = d;
        renderer.mainCamera().enablePanoramicMode();   // 手に持った物などを出さない
        renderer.setRenderBlockOutline(false);
        try {
            renderer.update(DeltaTracker.ONE);
            renderer.extract(DeltaTracker.ONE, true);
            updateGlobals(renderer);   // シェーダーに渡すカメラ位置も、定点カメラにする
            renderer.renderLevel();
            if (target == null) {
                target = new TextureTarget("Cinema camera preview", main.width, main.height,
                        main.getColorTexture().getFormat(), null);
            } else if (target.width != main.width || target.height != main.height) {
                target.resize(main.width, main.height);
            }
            target.copyColorFrom(main);
            Vector4f fog = renderer.gameRenderState().levelRenderState.cameraRenderState.fogData.color;
            backdrop = 0xFF000000 | channel(fog.x()) << 16 | channel(fog.y()) << 8 | channel(fog.z());
            finishFrame(mc);
            captured = d.id();
        } catch (RuntimeException ex) {
            enabled = false;   // 毎回落ちないように、止める
            Cinema.LOGGER.warn("[Cinema] could not render the camera preview", ex);
        } finally {
            capturing = null;
            renderer.mainCamera().disablePanoramicMode();
            renderer.setRenderBlockOutline(true);
            renderer.update(DeltaTracker.ONE);   // 自分の視点に戻す
            level.visibleSections().clear();
            level.visibleSections().addAll(visible);
            level.nearbyVisibleSections().clear();
            level.nearbyVisibleSections().addAll(nearby);
        }
    }

    private static int channel(float v) {
        return Math.clamp(Math.round(v * 255f), 0, 255);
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

    // 1フレームの終わりにしていること。撮影ぶんのバッファを、本来の画面のぶんと分ける
    private static void finishFrame(Minecraft mc) {
        ((GameRendererAccessor) mc.gameRenderer).cinema$fogRenderer().endFrame();
        mc.gameRenderer.renderBuffers().endFrame();
        RenderSystem.getDevice().createCommandEncoder().submit();
        RenderSystem.getDynamicUniforms().reset();
        mc.levelRenderer.endFrame();
    }

    /** left〜right の間の上側に、プレビューを描く */
    public static void draw(GuiGraphicsExtractor g, Font font, int left, int right, int top, int screenWidth) {
        NpcData d = wanted();
        if (d == null || target == null || !d.id().equals(captured)) return;

        int pad = Theme.u(4);
        int titleH = Theme.textH() + pad;
        int w = Math.min(right - left - pad * 4, Math.round(screenWidth * 0.4f));
        if (w < Theme.u(60)) return;
        int h = Math.round(w * (float) target.height / target.width);
        int x = left + (right - left - w) / 2;
        int y = top + titleH;

        Theme.panel(g, x - pad, top, w + pad * 2, titleH + h + pad);
        Theme.text(g, font, Tr.get("cinema.ui.camera.preview"), x, top + pad, Theme.TEXT);
        // 地形も空も描かれない部分は透明のままで、貼り付けでは飛ばされる。本来の画面と同じ fog の色を、後ろに敷く
        Theme.fill(g, x, y, x + w, y + h, backdrop);
        // 描画先のテクスチャは、上下が逆なので、v を 1→0 にする
        ((GuiBlitInvoker) (Object) g).cinema$blit(RenderPipelines.GUI_OPAQUE_TEXTURED_BACKGROUND,
                target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                x, y, x + w, y + h, 0f, 1f, 1f, 0f, -1);
        rect = new int[] {x - pad, top, w + pad * 2, titleH + h + pad};
        drawnAt = System.currentTimeMillis();
    }

    /** 画面のその位置が、表示中のプレビューの上か(世界のクリックにしない) */
    public static boolean contains(double mx, double my) {
        return rect != null && System.currentTimeMillis() - drawnAt < 250
                && mx >= rect[0] && mx < rect[0] + rect[2] && my >= rect[1] && my < rect[1] + rect[3];
    }
}
