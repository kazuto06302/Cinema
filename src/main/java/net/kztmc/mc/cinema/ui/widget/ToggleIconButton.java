package net.kztmc.mc.cinema.ui.widget;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/**
 * A square on/off button with a 16x16 image above a short name. Tinted while on, gray and disabled if it is not supported.
 * Image: assets/cinema/textures/gui/state/<name>.png, white and tinted here. "?" if it is missing.
 */
public class ToggleIconButton extends AbstractWidget {
    private static final float LABEL_SCALE = 0.65f;

    private final Identifier image;
    private final String label;
    private final Consumer<Boolean> onChange;
    private boolean checked;
    private float hover;
    private long checkedAt;
    private boolean popInit;
    private long popAt;   // Start of the pop animation, in ms
    private static final long POP_MS = 260;
    private static final float POP_SCALE = 0.14f;
    private boolean present;
    private int shiftX2, shiftY2;   // Shift in half image pixels to center the visible part

    public ToggleIconButton(int x, int y, int w, int h, String iconName, String label, boolean checked,
                            Consumer<Boolean> onChange) {
        super(x, y, w, h, Component.literal(label));
        this.image = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/state/" + iconName + ".png");
        this.label = label;
        this.checked = checked;
        this.onChange = onChange;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        // Grows briefly from the center when pressed, more when turned on
        String memKey = AnimMemory.key(this, label);
        if (!popInit) {
            popInit = true;
            AnimMemory.State prev = AnimMemory.recall(memKey);
            if (prev != null) popAt = prev.at;   // Continue the running animation after a rebuild
        }
        AnimMemory.State mem = AnimMemory.state(memKey);
        mem.at = popAt;
        mem.seen = System.currentTimeMillis();
        float scale = 1f;
        long since = System.currentTimeMillis() - popAt;
        if (Theme.animations && since >= 0 && since < POP_MS) {
            float t = since / (float) POP_MS;
            scale = 1f + POP_SCALE * (checked ? 1f : 0.5f) * (float) Math.sin(Math.PI * t) * (1f - t * 0.3f);
        }
        boolean popping = scale != 1f;
        if (popping) {
            float cx0 = getX() + getWidth() / 2f, cy0 = getY() + getHeight() / 2f;
            g.pose().pushMatrix();
            g.pose().translate(cx0, cy0);
            g.pose().scale(scale, scale);
            g.pose().translate(-cx0, -cy0);
        }
        boolean hov = usable() && mx >= getX() && mx < getX() + getWidth() && my >= getY() && my < getY() + getHeight();
        hover += ((hov ? 1f : 0f) - hover) * 0.35f;

        int face = Theme.lerp(Theme.SURFACE, Theme.SURFACE_HOVER, hover);
        if (!usable()) face = Theme.lerp(Theme.SURFACE, Theme.PANEL, 0.5f);
        else if (checked) face = Theme.lerp(face, Theme.ACCENT, 0.22f);
        Theme.roundRect(g, getX(), getY(), getWidth(), getHeight(), face);

        // A thick accent frame while on, a faint one if it is not supported
        int frame = !usable() ? Theme.lerp(Theme.BORDER, Theme.SURFACE, 0.5f)
                : checked ? Theme.ACCENT : Theme.lerp(Theme.BORDER, Theme.TEXT_DIM, hover);
        Theme.outline(g, getX(), getY(), getWidth(), getHeight(), frame);
        if (checked && usable()) Theme.outline(g, getX() + 1, getY() + 1, getWidth() - 2, getHeight() - 2, frame);

        int color = !usable() ? Theme.lerp(Theme.TEXT_DIM, Theme.SURFACE, 0.55f)
                : checked ? Theme.TEXT_TITLE : Theme.lerp(Theme.TEXT_DIM, Theme.TEXT, hover);

        long now = System.currentTimeMillis();
        if (now - checkedAt > 1000) {   // Notices resource pack changes quickly
            checkedAt = now;
            var resource = Minecraft.getInstance().getResourceManager().getResource(image);
            present = resource.isPresent();
            shiftX2 = 0;
            shiftY2 = 0;
            if (present) measure(resource.get());
        }

        // Image, gap and name are centered together
        int textH = Math.round(Theme.textH() * LABEL_SCALE);
        int gap = Math.max(2, Theme.u(3));
        int room = getHeight() - textH - gap - Theme.u(6);
        int size = Math.max(8, room >= 32 ? 24 : room >= 16 ? 12 : room * 3 / 4);
        int total = size + gap + textH;
        int top = getY() + (getHeight() - total) / 2;
        int cx = getX() + getWidth() / 2;

        if (present) {
            int ox = Math.round(shiftX2 * size / 32f);
            int oy = Math.round(shiftY2 * size / 32f);
            g.blit(RenderPipelines.GUI_TEXTURED, image, cx - size / 2 + ox, top + oy,
                    0f, 0f, size, size, 16, 16, 16, 16, Theme.faded(color));
        } else {
            Theme.textCentered(g, font, "?", cx, top + (size - Theme.textH()) / 2, color);
        }
        String shown = Theme.fit(font, label, getWidth() - Theme.u(4), LABEL_SCALE);
        Theme.textCentered(g, font, shown, cx, top + size + gap, color, LABEL_SCALE);
        if (popping) g.pose().popMatrix();
    }

    // Finds the visible part of the image and how far to shift it to the center (8, 8), in half pixels
    private void measure(Resource resource) {
        try (InputStream in = resource.open()) {
            BufferedImage img = ImageIO.read(in);
            if (img == null) return;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
            for (int py = 0; py < img.getHeight(); py++) {
                for (int px = 0; px < img.getWidth(); px++) {
                    if ((img.getRGB(px, py) >>> 24) < 24) continue;   // Ignore nearly transparent pixels
                    minX = Math.min(minX, px);
                    minY = Math.min(minY, py);
                    maxX = Math.max(maxX, px);
                    maxY = Math.max(maxY, py);
                }
            }
            if (maxX < 0) return;
            shiftX2 = img.getWidth() - (minX + maxX + 1);
            shiftY2 = img.getHeight() - (minY + maxY + 1);
        } catch (IOException | RuntimeException ignored) {
            // Unreadable: do not shift it
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!usable() || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        checked = !checked;
        popAt = System.currentTimeMillis();
        AnimMemory.state(AnimMemory.key(this, label)).at = popAt;   // Continue after a rebuild
        UiSounds.click();
        onChange.accept(checked);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}

    private boolean unsupported;

    /** Kept separately from active, which ScrollPane sets back to true */
    public ToggleIconButton setSupported(boolean supported) {
        this.unsupported = !supported;
        return this;
    }

    private boolean usable() {
        return active && !unsupported;
    }

    public ToggleIconButton setChecked(boolean checked) {
        this.checked = checked;
        return this;
    }
}
