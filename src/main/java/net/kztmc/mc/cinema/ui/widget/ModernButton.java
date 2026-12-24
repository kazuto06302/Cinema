package net.kztmc.mc.cinema.ui.widget;

import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** 自前ボタン。ホバーでなめらかに色が変わる。 */
public class ModernButton extends AbstractWidget {
    public enum Style { PRIMARY, DEFAULT, GHOST, DANGER }

    private final Style style;
    private final Runnable onPress;
    private boolean selected;
    private float hover; // 0..1 のアニメーション値
    private boolean disabled;
    private long pressAt;      // 押した時刻(ミリ秒)
    private float selAnim;     // 選択の度合い 0..1(なめらかに移る)
    private boolean selInit;
    private static final long PRESS_MS = 200;

    private boolean silent;
    private String tooltip;   // カーソルを乗せたときの説明(なければ出さない)

    public ModernButton(int x, int y, int w, int h, String label, Style style, Runnable onPress) {
        super(x, y, w, h, Component.literal(label));
        this.style = style;
        this.onPress = onPress;
    }

    public ModernButton setSelected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public ModernButton setTooltip(String tooltip) {
        this.tooltip = tooltip;
        return this;
    }

    /** true で、灰色になって、押せなくなる */
    public ModernButton setDisabled(boolean disabled) {
        this.disabled = disabled;
        return this;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = this.active && !disabled && mx >= getX() && mx < getX() + getWidth()
                && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        if (hov && tooltip != null) Tooltips.request(this, tooltip);

        // 選択の切り替えは、なめらかに色が移る(作り直されたときは、その状態から始める)
        float selTarget = selected ? 1f : 0f;
        String memKey = AnimMemory.key(this, getMessage().getString());
        if (!selInit) {
            AnimMemory.State prev = Theme.animations ? AnimMemory.recall(memKey) : null;
            selAnim = prev != null ? prev.value : selTarget;   // 作り直されても、動きの途中から続ける
            if (prev != null) pressAt = prev.at;
            selInit = true;
        }
        if (!Theme.animations) {
            selAnim = selTarget;
        } else {
            selAnim += (selTarget - selAnim) * 0.3f;
            if (Math.abs(selTarget - selAnim) < 0.01f) selAnim = selTarget;
        }
        AnimMemory.State mem = AnimMemory.state(memKey);
        mem.value = selAnim;
        mem.at = pressAt;
        mem.seen = System.currentTimeMillis();

        // 押した瞬間: ぎゅっと縮んで戻る + 白い光が消える。乗せている間は、ほんの少し大きい
        float scale = 1f;
        float flash = 0f;
        if (Theme.animations) {
            long since = System.currentTimeMillis() - pressAt;
            if (since >= 0 && since < PRESS_MS) {
                float t = since / (float) PRESS_MS;
                scale -= 0.06f * (float) Math.sin(Math.PI * t);
                flash = 1f - t;
            }
            scale += 0.015f * hover;
        }
        boolean scaled = scale != 1f;
        if (scaled) {
            float cx = getX() + getWidth() / 2f, cy = getY() + getHeight() / 2f;
            g.pose().pushMatrix();
            g.pose().translate(cx, cy);
            g.pose().scale(scale, scale);
            g.pose().translate(-cx, -cy);
        }

        int[] off = palette(false);
        int[] on = palette(true);
        int base = Theme.lerp(off[0], on[0], selAnim);
        int hot = Theme.lerp(off[1], on[1], selAnim);
        int textBase = Theme.lerp(off[2], on[2], selAnim);
        int textHot = Theme.lerp(off[3], on[3], selAnim);

        int bg = Theme.lerp(base, hot, hover);
        int fg = Theme.lerp(textBase, textHot, hover);
        if (style == Style.GHOST) fg = Theme.lerp(fg, Theme.ACCENT, selAnim);
        if (disabled || !this.active) {   // 押せないときは、灰色
            bg = Theme.SURFACE;
            fg = Theme.DISABLED;
        }

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), bg);
        if (flash > 0f && !disabled) {
            Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), (Math.round(0x40 * flash) << 24) | 0xFFFFFF);
        }
        if (style == Style.GHOST && selAnim > 0.02f) {
            // 下線でタブの選択状態を表す(中央から左右へ伸びる)
            int line = Math.max(1, Theme.u(2));
            int inset = Theme.u(4) + Math.round((getWidth() / 2f - Theme.u(4)) * (1f - selAnim));
            if (getWidth() - inset * 2 > 0) {
                Theme.fill(g, getX() + inset, getY() + getHeight() - line, getX() + getWidth() - inset, getY() + getHeight(), Theme.ACCENT);
            }
        }

        String label = Theme.fit(font, getMessage().getString(), getWidth() - Theme.u(5));
        Theme.textCentered(g, font, label, getX() + getWidth() / 2, getY() + (getHeight() - Theme.textH()) / 2, fg);
        if (scaled) g.pose().popMatrix();
    }

    // スタイルごとの色 { 通常の面, 乗せたときの面, 通常の文字, 乗せたときの文字 }。sel: 選択中の色
    private int[] palette(boolean sel) {
        int base, hot, textBase, textHot;
        switch (style) {
            case PRIMARY -> { base = Theme.ACCENT_DIM; hot = Theme.ACCENT; textBase = Theme.TEXT; textHot = 0xFFFFFFFF; }
            case DANGER -> { base = Theme.DANGER_DIM; hot = Theme.DANGER; textBase = 0xFFFF9AA0; textHot = 0xFFFFFFFF; }
            case GHOST -> { base = Theme.GHOST_HOVER; hot = Theme.SURFACE_HOVER; textBase = Theme.TEXT_DIM; textHot = Theme.TEXT; }
            default -> { base = Theme.SURFACE; hot = Theme.SURFACE_HOVER; textBase = Theme.TEXT; textHot = 0xFFFFFFFF; }
        }
        if (sel && style != Style.GHOST) {
            base = Theme.ACCENT_DIM;
            hot = Theme.ACCENT;
            textBase = 0xFFFFFFFF;
        }
        return new int[] {base, hot, textBase, textHot};
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (disabled) return false;
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        pressAt = System.currentTimeMillis();
        AnimMemory.state(AnimMemory.key(this, getMessage().getString())).at = pressAt;   // 画面が作り直されても、続けて見せる
        playDownSound(Minecraft.getInstance().getSoundManager());
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}

    /** true なら、クリック音を鳴らさない(タブなど、別の音を鳴らすボタン用) */
    public ModernButton setSilent(boolean silent) {
        this.silent = silent;
        return this;
    }

    @Override
    public void playDownSound(net.minecraft.client.sounds.SoundManager manager) {
        if (silent) return;
        else UiSounds.click();
    }
}