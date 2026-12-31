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
 * The bar at the bottom center: undo, redo, outlines and the gizmo mode.
 * Also shown without a selection if there is something to undo. The mode button only appears when the gizmo can be used. Slides
 * in and out from below.
 */
public final class GizmoModeBar {
    private static final long SLIDE_MS = 80;

    private final List<AbstractWidget> buttons = new ArrayList<>();

    private boolean target;         // Whether it should be shown
    private boolean shown;          // Whether it has to be drawn, also while sliding out
    private boolean lastWithMode;   // Whether it has the mode button. Kept while sliding out
    private boolean lastWithScale;  // Kept while sliding out
    private float anim;             // 0 = hidden, 1 = shown, linear
    private long last;
    private ModernButton undo, redo;
    private int x, y, w, h, slide, dy;

    /** Called on every rebuild. anim is kept */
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

        // Leave scale mode if scaling is not available
        if (target && lastWithMode && !lastWithScale && PartGizmo.mode == PartGizmo.Mode.SCALE) PartGizmo.mode = PartGizmo.Mode.MOVE;

        // Undo, redo, outlines, and the mode button, which cycles through the modes
        int pad = lay.pad();
        int gap = lay.gap();
        int bh = lay.btnH();
        int modeW = Theme.u(56);

        w = pad * 2 + bh * 3 + gap * 2 + (lastWithMode ? modeW + gap : 0);
        h = pad * 2 + bh;
        x = (host.screen().width - w) / 2;
        y = host.screen().height - lay.m() - h;
        slide = h + lay.m();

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
            host.screen().setFocused(null);   // Commit the current input first, or it would overwrite the restored value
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

    /** Something can be undone but the bar is hidden, so the screen has to be rebuilt */
    public boolean stale() {
        return !target && hasHistory();
    }

    /** Starts sliding out at once, unless something can be undone */
    public void hide() {
        if (!target || hasHistory()) return;
        target = false;
        last = System.currentTimeMillis();
    }

    /** Called every frame before drawing. Moves the buttons and updates whether they are active */
    public void tick() {
        if (!shown) return;
        long now = System.currentTimeMillis();
        float step = (now - last) / (float) SLIDE_MS;
        last = now;
        anim = Mth.clamp(anim + (target ? step : -step), 0f, 1f);

        float inv = 1f - anim;
        float eased = 1f - inv * inv * inv;
        dy = Math.round((1f - eased) * slide);

        if (!target && anim <= 0f) shown = false;

        if (undo != null) undo.setDisabled(!NpcManager.canUndo());
        if (redo != null) redo.setDisabled(!NpcManager.canRedo());

        int pad = Math.max(1, (h - (buttons.isEmpty() ? 0 : buttons.get(0).getHeight())) / 2);
        for (AbstractWidget b : buttons) {
            b.setY(y + pad + dy);
            b.visible = shown;
            b.active = target && anim >= 1f;   // Disabled while moving
        }
    }

    public boolean contains(double mx, double my) {
        return shown && mx >= x && mx < x + w && my >= y + dy && my < y + dy + h;
    }

    public void extractBackground(GuiGraphicsExtractor g) {
        if (shown) Theme.panel(g, x, y + dy, w, h);
    }
}