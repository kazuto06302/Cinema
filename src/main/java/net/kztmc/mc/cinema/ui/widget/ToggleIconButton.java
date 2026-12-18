package net.kztmc.mc.cinema.ui.widget;

import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * アイコンだけのオン・オフボタン(文字なし)。横に伸ばした四角の中央に、画像(16x16)を描く。
 * オンのときは、枠と画像の色を変えて、わかりやすくする。
 * 画像: assets/cinema/textures/gui/state/<name>.png(白で描いた絵。色は、ここで掛ける)。無いときは「?」を出す。
 */
public class ToggleIconButton extends AbstractWidget {
    private final Identifier image;
    private final String tip;
    private final Consumer<Boolean> onChange;
    private boolean checked;
    private float hover;
    private long checkedAt;
    private boolean present;

    public ToggleIconButton(int x, int y, int w, int h, String iconName, String tip, boolean checked,
                            Consumer<Boolean> onChange) {
        super(x, y, w, h, Component.literal(tip));
        this.image = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/state/" + iconName + ".png");
        this.tip = tip;
        this.checked = checked;
        this.onChange = onChange;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        boolean hov = active && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;
        if (hov) net.kztmc.mc.cinema.ui.widget.Tooltips.request(this, tip);

        // 面: オンのときは、アクセント色をうっすら混ぜる
        int face = Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover);
        if (checked) face = Theme.lerp(face, Theme.ACCENT, 0.22f);
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), face);

        // 枠: オンは、アクセント色で太く(2px)。オフは、ふつうの枠
        int frame = checked ? Theme.ACCENT : Theme.lerp(Theme.BORDER, Theme.TEXT_DIM, hover);
        Theme.outline(g, getX(), getY(), getWidth(), getHeight(), frame);
        if (checked) Theme.outline(g, getX() + 1, getY() + 1, getWidth() - 2, getHeight() - 2, frame);

        // 画像(16 の整数倍で描く。小さいときだけ縮める)
        int color = checked ? Theme.TEXT_TITLE : Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover);
        long now = System.currentTimeMillis();
        if (now - checkedAt > 1000) {   // リソースパックの入れ替えにも、すぐ追従する
            checkedAt = now;
            present = Minecraft.getInstance().getResourceManager().getResource(image).isPresent();
        }
        int s = Math.min(getWidth(), getHeight());
        if (!present) {
            Theme.textCentered(g, Minecraft.getInstance().font, "?", getX() + getWidth() / 2,
                    getY() + (getHeight() - Theme.textH()) / 2, color);
            return;
        }
        int size = s < 16 ? s : 16 * Math.max(1, (int) (s * 0.7f) / 16);
        g.blit(RenderPipelines.GUI_TEXTURED, image, getX() + (getWidth() - size) / 2, getY() + (getHeight() - size) / 2,
                0f, 0f, size, size, 16, 16, 16, 16, Theme.faded(color));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        checked = !checked;
        UiSounds.click();
        onChange.accept(checked);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}

    public ToggleIconButton setChecked(boolean checked) {
        this.checked = checked;
        return this;
    }
}
