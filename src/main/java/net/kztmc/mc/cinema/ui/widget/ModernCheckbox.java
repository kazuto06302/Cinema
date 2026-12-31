package net.kztmc.mc.cinema.ui.widget;

import java.util.function.Consumer;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Label on the left (a leading emoji is drawn separately) and a box on the right that is filled while on. */
public class ModernCheckbox extends AbstractWidget {
    private final String label;
    private final Consumer<Boolean> onChange;
    private boolean checked;
    private float hover;
    private float checkAnim;   // 0 to 1
    private boolean checkInit;

    public ModernCheckbox(int x, int y, int w, int h, String label, boolean checked, Consumer<Boolean> onChange) {
        super(x, y, w, h, Component.literal(label));
        this.label = label;
        this.checked = checked;
        this.onChange = onChange;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        boolean hov = active && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;

        // Fades in and out. A rebuilt one starts from its current state
        float target = checked ? 1f : 0f;
        String memKey = AnimMemory.key(this, label);
        if (!checkInit) {
            AnimMemory.State prev = Theme.animations ? AnimMemory.recall(memKey) : null;
            checkAnim = prev != null ? prev.value : target;   // Continue the running animation after a rebuild
            checkInit = true;
        }
        if (!Theme.animations) {
            checkAnim = target;
        } else {
            checkAnim += (target - checkAnim) * 0.3f;
            if (Math.abs(target - checkAnim) < 0.01f) checkAnim = target;
        }
        AnimMemory.State mem = AnimMemory.state(memKey);
        mem.value = checkAnim;
        mem.seen = System.currentTimeMillis();

        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(),
                Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover));

        int pad = Theme.u(7);
        int size = Math.max(6, Math.min(getHeight() - Theme.u(6), Theme.u(12)));

        // Up to the box. The emoji is drawn separately, so all texts line up
        int labelRoom = getWidth() - pad * 3 - size;
        Theme.labelWithIcon(g, font, label, getX() + pad, getY() + (getHeight() - Theme.textH()) / 2,
                Theme.TEXT_LABEL, labelRoom);

        // Only the fill moves, growing from the center
        int bx = getX() + getWidth() - pad - size;
        int by = getY() + (getHeight() - size) / 2;
        Theme.outline(g, bx, by, size, size, checked ? Theme.ACCENT : Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover));
        int full = Math.max(2, size / 4);                 // Inner margin when fully filled
        int inset = Math.round(size / 2f - (size / 2f - full) * checkAnim);
        if (checkAnim > 0.02f && size - inset * 2 >= 1) {
            Theme.fill(g, bx + inset, by + inset, bx + size - inset, by + size - inset, Theme.ACCENT);
        }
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

    /** Does not call the callback */
    public ModernCheckbox setChecked(boolean checked) {
        this.checked = checked;
        return this;
    }
}