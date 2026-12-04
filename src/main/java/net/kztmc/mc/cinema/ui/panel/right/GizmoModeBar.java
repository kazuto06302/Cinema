package net.kztmc.mc.cinema.ui.panel.right;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.util.Mth;

/** 画面下中央の、ギズモの操作モード(移動・回転・拡大)の切り替え。下からスライドして出て、下へスライドして閉じる */
public final class GizmoModeBar {
    private static final long SLIDE_MS = 80;

    private final List<AbstractWidget> buttons = new ArrayList<>();

    private boolean target;         // 出したい状態
    private boolean shown;          // 描く必要があるか(閉じる動きの間も true)
    private boolean lastWithScale;  // 閉じる動きの間も、同じ形で描く
    private float anim;             // 0 = 隠れている、1 = 出ている(直線)
    private long last;
    private int x, y, w, h, slide, dy;

    /** 作り直すたびに呼ぶ。状態(anim)は、作り直しても保つ */
    public void build(Layout lay, PanelHost host, boolean show, boolean withScale) {
        buttons.clear();
        if (show != target) last = System.currentTimeMillis();
        target = show;
        if (show) lastWithScale = withScale;
        if (!target && anim <= 0f) {
            shown = false;
            return;
        }
        shown = true;

        // 拡大が出ない所では、拡大のまま残らないように、移動へ戻す
        if (target && !lastWithScale && PartGizmo.mode == PartGizmo.Mode.SCALE) PartGizmo.mode = PartGizmo.Mode.MOVE;

        String[] names = {Tr.get("cinema.ui.parts.mode.move"), Tr.get("cinema.ui.parts.mode.rotate"),
                Tr.get("cinema.ui.parts.mode.scale")};
        int count = lastWithScale ? 3 : 2;
        int pad = lay.pad();
        int gap = lay.gap();
        int bw = Theme.u(56);
        int bh = lay.btnH();

        w = pad * 2 + bw * count + gap * (count - 1);
        h = pad * 2 + bh;
        x = (host.screen().width - w) / 2;
        y = host.screen().height - lay.m() - h;
        slide = h + lay.m();   // 画面の外へ出るまでの距離

        for (int i = 0; i < count; i++) {
            PartGizmo.Mode mode = PartGizmo.Mode.values()[i];
            buttons.add(host.add(new ModernButton(x + pad + i * (bw + gap), y + pad, bw, bh, names[i],
                    ModernButton.Style.DEFAULT, () -> {
                PartGizmo.mode = mode;
                host.refresh();
            }).setSelected(PartGizmo.mode == mode)));
        }
        tick();
    }

    /** いますぐ閉じる動きを始める(右パネルを閉じるときなど) */
    public void hide() {
        if (!target) return;
        target = false;
        last = System.currentTimeMillis();
    }

    /** 毎フレーム、描画の前に呼ぶ。動きを進めて、ボタンの位置と、押せるかを合わせる */
    public void tick() {
        if (!shown) return;
        long now = System.currentTimeMillis();
        float step = (now - last) / (float) SLIDE_MS;
        last = now;
        anim = Mth.clamp(anim + (target ? step : -step), 0f, 1f);

        float inv = 1f - anim;
        float eased = 1f - inv * inv * inv;   // ゆっくり止まる動き
        dy = Math.round((1f - eased) * slide);

        if (!target && anim <= 0f) shown = false;

        int pad = Math.max(1, (h - (buttons.isEmpty() ? 0 : buttons.get(0).getHeight())) / 2);
        for (AbstractWidget b : buttons) {
            b.setY(y + pad + dy);
            b.visible = shown;
            b.active = target && anim >= 1f;   // 動いている間は、押せない
        }
    }

    public boolean contains(double mx, double my) {
        return shown && mx >= x && mx < x + w && my >= y + dy && my < y + dy + h;
    }

    public void extractBackground(GuiGraphicsExtractor g) {
        if (shown) Theme.panel(g, x, y + dy, w, h);
    }
}