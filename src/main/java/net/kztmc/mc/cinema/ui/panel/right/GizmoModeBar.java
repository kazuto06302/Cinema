package net.kztmc.mc.cinema.ui.panel.right;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.HideButton;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.util.Mth;

/**
 * 画面下中央の帯。元に戻す・やり直す・枠線の表示・ギズモの操作モード(移動・回転・拡大)。
 * 戻せる(やり直せる)操作があれば、何も選んでいないときも出す。操作モードは、ギズモが使えるときだけ。
 * 下からスライドして出て、下へスライドして閉じる
 */
public final class GizmoModeBar {
    private static final long SLIDE_MS = 80;

    private final List<AbstractWidget> buttons = new ArrayList<>();

    private boolean target;         // 出したい状態
    private boolean shown;          // 描く必要があるか(閉じる動きの間も true)
    private boolean lastWithMode;   // 操作モードのボタンを出すか(閉じる動きの間も、同じ形で描く)
    private boolean lastWithScale;  // 閉じる動きの間も、同じ形で描く
    private float anim;             // 0 = 隠れている、1 = 出ている(直線)
    private long last;
    private ModernButton undo, redo;
    private int x, y, w, h, slide, dy;

    /** 作り直すたびに呼ぶ。状態(anim)は、作り直しても保つ */
    public void build(Layout lay, PanelHost host, boolean withMode, boolean withScale) {
        boolean show = withMode || hasHistory();
        buttons.clear();
        if (show != target) last = System.currentTimeMillis();
        target = show;
        if (show) {
            lastWithMode = withMode;
            lastWithScale = withScale;
        }
        if (!target && anim <= 0f) {
            shown = false;
            return;
        }
        shown = true;

        // 拡大が出ない所では、拡大のまま残らないように、移動へ戻す
        if (target && lastWithMode && !lastWithScale && PartGizmo.mode == PartGizmo.Mode.SCALE) PartGizmo.mode = PartGizmo.Mode.MOVE;

        // ← 元に戻す / → やり直す / 目: 選択の発光・枠線・ギズモ / 操作モード(押すたびに切り替え)
        int pad = lay.pad();
        int gap = lay.gap();
        int bh = lay.btnH();
        int modeW = Theme.u(56);

        w = pad * 2 + bh * 3 + gap * 2 + (lastWithMode ? modeW + gap : 0);
        h = pad * 2 + bh;
        x = (host.screen().width - w) / 2;
        y = host.screen().height - lay.m() - h;
        slide = h + lay.m();   // 画面の外へ出るまでの距離

        int bx = x + pad;
        undo = historyButton(host, bx, y + pad, bh, "←", "cinema.ui.gizmobar.undo", true);
        bx += bh + gap;
        redo = historyButton(host, bx, y + pad, bh, "→", "cinema.ui.gizmobar.redo", false);
        bx += bh + gap;
        buttons.add(host.add(new HideButton(bx, y + pad, bh, () -> !CinemaState.outlines,
                () -> CinemaState.outlines = !CinemaState.outlines)
                .tooltips("cinema.ui.gizmobar.outline.show", "cinema.ui.gizmobar.outline.hide")));
        bx += bh + gap;
        if (!lastWithMode) {
            tick();
            return;
        }

        String[] names = {Tr.get("cinema.ui.parts.mode.move"), Tr.get("cinema.ui.parts.mode.rotate"),
                Tr.get("cinema.ui.parts.mode.scale")};
        int count = lastWithScale ? 3 : 2;
        int current = Math.min(PartGizmo.mode.ordinal(), count - 1);
        buttons.add(host.add(new ModernButton(bx, y + pad, modeW, bh, names[current], ModernButton.Style.DEFAULT, () -> {
            PartGizmo.mode = PartGizmo.Mode.values()[(current + 1) % count];
            host.refresh();
        }).setSelected(true)));
        tick();
    }

    private ModernButton historyButton(PanelHost host, int bx, int by, int size, String arrow, String tooltip, boolean back) {
        ModernButton button = host.add(new ModernButton(bx, by, size, size, arrow, ModernButton.Style.DEFAULT, () -> {
            host.screen().setFocused(null);   // 入力中の欄は、先に確定する(戻したあとに、上書きしないように)
            if (back ? NpcManager.undo() : NpcManager.redo()) {
                if (back) UiSounds.undo();
                else UiSounds.redo();
                host.refresh();
            } else {
                UiSounds.deny();
            }
        }).setSilent(true).setTooltip(Tr.get(tooltip)));
        buttons.add(button);
        return button;
    }

    private static boolean hasHistory() {
        return NpcManager.canUndo() || NpcManager.canRedo();
    }

    /** 出ていないのに、戻せる操作ができたか(出すには、画面の作り直しが要る) */
    public boolean stale() {
        return !target && hasHistory();
    }

    /** いますぐ閉じる動きを始める(右パネルを閉じるときなど)。戻せる操作があるときは、出したままにする */
    public void hide() {
        if (!target || hasHistory()) return;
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

        if (undo != null) undo.setDisabled(!NpcManager.canUndo());
        if (redo != null) redo.setDisabled(!NpcManager.canRedo());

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