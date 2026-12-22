package net.kztmc.mc.cinema.ui.widget;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * ドロップダウン(閉じているときは「ラベル  選択中の名前 ▼」)。クリックで、下(入らなければ上)に選択肢が開く。
 * 選択肢が多いときは、MAX_ROWS 行まで表示して、ホイールでスクロールする。
 * 開いた選択肢は、他のウィジェットの上に描く必要があるので、画面(CinemaScreen)が、全部の描画のあとで extractPopup を呼ぶ。
 */
public class ModernDropdown extends AbstractWidget {
    private final ScrollFade fade = new ScrollFade();
    /** 一度に表示する選択肢の数 */
    private static final int MAX_ROWS = 8;

    private final String label;
    private final List<String> names;
    private final IntConsumer onSelect;
    private final Consumer<ModernDropdown> onOpen;
    private int selected;
    private int scroll;   // 先頭に表示する選択肢の番号
    private boolean open;
    private long openAt;   // 開いた時刻(ミリ秒)
    private static final long OPEN_MS = 170;
    private float hover;

    public ModernDropdown(int x, int y, int w, int h, String label, List<String> names, int selected,
                          IntConsumer onSelect, Consumer<ModernDropdown> onOpen) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.names = names;
        this.selected = Math.max(0, Math.min(names.size() - 1, selected));
        this.onSelect = onSelect;
        this.onOpen = onOpen;
    }

    public boolean isOpen() {
        return open;
    }

    public void close() {
        open = false;
    }

    // ---- 閉じているときの本体 ----

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = active && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov || open ? 1f : 0f) - hover) * 0.35f;

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.POPUP, Theme.POPUP_HOVER, hover));

        int pad = Theme.u(7);
        int arrow = Theme.u(8);
        int ty = getY() + (getHeight() - Theme.textH()) / 2;

        Theme.text(g, font, label, getX() + pad, ty, Theme.TEXT_LABEL);
        int room = getWidth() - pad * 2 - arrow - Theme.textWidth(font, label) - Theme.u(6);
        Theme.textRight(g, font, Theme.fit(font, names.get(selected), room), getX() + getWidth() - pad - arrow, ty, Theme.TEXT);
        drawArrow(g, getX() + getWidth() - pad - arrow / 2, getY() + getHeight() / 2, open, Theme.TEXT);
    }

    /** 小さな三角(閉じているときは下向き、開いているときは上向き) */
    private static void drawArrow(GuiGraphicsExtractor g, int cx, int cy, boolean up, int color) {
        int s = Math.max(2, Theme.u(3));
        for (int i = 0; i < s; i++) {
            int half = up ? i + 1 : s - i;
            int y = cy - s / 2 + i;
            Theme.fill(g, cx - half + 1, y, cx + half, y + 1, color);
        }
    }

    // ---- 開いた選択肢(画面が、最後に描く) ----

    private int visibleRows() {
        return Math.min(names.size(), MAX_ROWS);
    }

    private int popupHeight() {
        return getHeight() * visibleRows() + 2;
    }

    private int popupY() {
        int below = getY() + getHeight() + 1;
        int screenH = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        return below + popupHeight() > screenH ? getY() - popupHeight() - 1 : below;
    }

    public boolean popupContains(double mx, double my) {
        int py = popupY();
        return mx >= getX() && mx < getX() + getWidth() && my >= py && my < py + popupHeight();
    }

    public void extractPopup(GuiGraphicsExtractor g, int mx, int my) {
        if (!open) return;
        Font font = Minecraft.getInstance().font;
        int px = getX(), py = popupY(), pw = getWidth(), ph = popupHeight();

        // 開く動き: 本体のそばから、選択肢の高さまで、広がる(イーズアウト)。あわせて、透明から濃くする
        float t = Theme.animations ? Math.clamp((System.currentTimeMillis() - openAt) / (float) OPEN_MS, 0f, 1f) : 1f;
        float eased = 1f - (1f - t) * (1f - t) * (1f - t);
        boolean animating = t < 1f;
        float prevFade = Theme.fade;
        if (animating) {
            int visible = Math.max(1, Math.round((ph + 2) * eased));
            boolean above = py < getY();   // 上に開くときは、下の端(本体のそば)から広げる
            int top = above ? py - 1 + (ph + 2 - visible) : py - 1;
            g.enableScissor(px - 1, top, px + pw + 1, top + visible);
            Theme.fade = prevFade * (0.35f + 0.65f * eased);
        }
        try {
            drawPopup(g, font, px, py, pw, ph, mx, my);
        } finally {
            if (animating) {
                g.disableScissor();
                Theme.fade = prevFade;
            }
        }
    }

    private void drawPopup(GuiGraphicsExtractor g, Font font, int px, int py, int pw, int ph, int mx, int my) {
        Theme.roundRect(g, px - 1, py - 1, pw + 2, ph + 2, Theme.BORDER);
        Theme.roundRect(g, px, py, pw, ph, Theme.SURFACE);

        for (int row = 0; row < visibleRows(); row++) {
            int index = scroll + row;
            int ry = py + 1 + row * getHeight();
            boolean hov = mx >= px && mx < px + pw && my >= ry && my < ry + getHeight();
            if (index == selected) {
                Theme.fill(g, px + 1, ry, px + pw - 1, ry + getHeight(), Theme.SELECTED);
                Theme.fill(g, px + 1, ry, px + 1 + Math.max(1, Theme.u(2)), ry + getHeight(), Theme.ACCENT);
            } else if (hov) {
                Theme.fill(g, px + 1, ry, px + pw - 1, ry + getHeight(), Theme.SURFACE_HOVER);
            }
            Theme.text(g, font, Theme.fit(font, names.get(index), pw - Theme.u(20)), px + Theme.u(8),
                    ry + (getHeight() - Theme.textH()) / 2, index == selected ? 0xFFFFFFFF : Theme.TEXT);
        }

        // 選択肢が多いときは、右端に、スクロールの位置を出す
        float barAlpha = fade.alpha(scroll);
        if (names.size() > MAX_ROWS && barAlpha > 0f) {
            int barW = Math.max(2, Theme.u(3));
            int trackH = ph - 2;
            int thumbH = Math.max(Theme.u(10), trackH * MAX_ROWS / names.size());
            int free = trackH - thumbH;
            int thumbY = py + 1 + free * scroll / (names.size() - MAX_ROWS);
            Theme.fill(g, px + pw - barW - 1, thumbY, px + pw - 1, thumbY + thumbH, ScrollFade.scale(0x88FFFFFF, barAlpha));
        }
    }

    /** 開いた選択肢の中のクリックなら、選んで閉じて true を返す。外なら false(閉じるかどうかは、画面が決める) */
    public boolean popupClicked(MouseButtonEvent event) {
        if (!open || !Theme.isClick(event.button())) return false;
        if (!popupContains(event.x(), event.y())) return false;
        UiSounds.click();   // 選択肢を選ぶ

        int index = scroll + (int) ((event.y() - popupY() - 1) / getHeight());
        if (index >= 0 && index < names.size()) {
            selected = index;
            onSelect.accept(index);
        }
        open = false;
        return true;
    }

    /** ホイール: 開いた選択肢の上なら、スクロールして true を返す */
    public boolean popupScrolled(double mx, double my, double scrollY) {
        if (!open || names.size() <= MAX_ROWS || !popupContains(mx, my) || scrollY == 0) return false;
        scroll = Math.max(0, Math.min(names.size() - MAX_ROWS, scroll - (int) Math.signum(scrollY)));
        return true;
    }

    // ---- 本体のクリック: 開閉の切り替え ----

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        UiSounds.click();   // 開閉
        open = !open;
        if (open) {
            openAt = System.currentTimeMillis();
            // 選択中の項目が、見える位置から始める
            scroll = Math.max(0, Math.min(Math.max(0, names.size() - MAX_ROWS), selected - visibleRows() / 2));
            onOpen.accept(this);
        }
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}