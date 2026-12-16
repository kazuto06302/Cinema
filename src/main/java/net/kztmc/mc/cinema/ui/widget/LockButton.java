package net.kztmc.mc.cinema.ui.widget;

import java.util.function.BooleanSupplier;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;

/** 鍵のボタン(ロック中は、鍵が閉じて、黄色になる)。押すたびに、onToggle が呼ばれる */
public class LockButton extends AbstractWidget {
    private final BooleanSupplier locked;
    private final Runnable onToggle;
    private float hover;

    // 画像(16x16)。ロック中 / 解除中 の2枚。無いときは、従来の線の鍵を描く
    private static final Identifier LOCKED = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/lock/locked.png");
    private static final Identifier UNLOCKED = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/lock/unlocked.png");
    private long checkedAt;
    private boolean present;

    public LockButton(int x, int y, int size, BooleanSupplier locked, Runnable onToggle) {
        super(x, y, size, size, Component.empty());
        this.locked = locked;
        this.onToggle = onToggle;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean on = locked.getAsBoolean();
        boolean hov = active && isMouseOver(mx, my);
        if (hov) Tooltips.request(this, Tr.get(on ? "cinema.ui.right.unlock" : "cinema.ui.right.lock"));
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));

        int color = on ? Theme.CHANGED : Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover);
        int s = Math.min(getWidth(), getHeight());

        long now = System.currentTimeMillis();
        if (now - checkedAt > 1000) {   // リソースパックの入れ替えにも、すぐ追従する
            checkedAt = now;
            var rm = Minecraft.getInstance().getResourceManager();
            present = rm.getResource(LOCKED).isPresent() && rm.getResource(UNLOCKED).isPresent();
        }
        if (present) {
            // 16 の整数倍で描く(ぼやけないように)。ボタンが小さいときだけ、縮める。色は、ボタンの色(ロック中は黄色)を掛ける
            int size = s < 16 ? s : 16 * Math.max(1, (int) (s * 0.8f) / 16);
            g.blit(RenderPipelines.GUI_TEXTURED, on ? LOCKED : UNLOCKED,
                    getX() + (getWidth() - size) / 2, getY() + (getHeight() - size) / 2, 0f, 0f,
                    size, size, 16, 16, 16, 16, Theme.faded(color));
            return;
        }

        int bw = Math.max(5, s * 11 / 20);       // 本体
        int bh = Math.max(4, s * 8 / 20);
        int bx = getX() + (getWidth() - bw) / 2;
        int by = getY() + getHeight() / 2 - bh / 5;
        int sw = Math.max(3, bw * 3 / 5);        // つる
        int sh = Math.max(3, s * 6 / 20);
        int sx = getX() + (getWidth() - sw) / 2;
        int sy = by - sh + (on ? 0 : -Math.max(2, s / 8));   // 解除中は、つるが持ち上がる

        Theme.fill(g, bx, by, bx + bw, by + bh, color);
        Theme.outline(g, sx, sy, sw, sh + (on ? 1 : 0), color);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        UiSounds.click();
        onToggle.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}
}