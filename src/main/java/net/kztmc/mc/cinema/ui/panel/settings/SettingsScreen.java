package net.kztmc.mc.cinema.ui.panel.settings;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.Stats;
import net.kztmc.mc.cinema.compat.IrisPreview;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.mcp.Mcp;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.McpGuideScreen;
import net.kztmc.mc.cinema.ui.panel.MissingModsScreen;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ColorPicker;
import net.kztmc.mc.cinema.ui.widget.ColorSwatch;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernCheckbox;
import net.kztmc.mc.cinema.ui.widget.ModernDropdown;
import net.kztmc.mc.cinema.ui.widget.ModernSlider;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.kztmc.mc.cinema.ui.widget.Tooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The settings screen with the sections theme, camera and other.
 * The palette opens as a popup. Changes apply at once and are saved on closing.
 */
public class SettingsScreen extends Screen {
    private static final int[] PRESETS = {0x5B9DFF, 0x3CC8E6, 0x4CC38A, 0xA3D95B, 0xF2C94C,
            0xFF8A4C, 0xF0596B, 0xF277B8, 0x9B7BFF, 0x8D95A8};

    private final Screen parent;
    private ColorPicker picker;       // Not registered as a widget, because it is drawn inside the popup
    private ModernTextField hexBox;
    private boolean popupOpen;

    private int panelX, panelY, panelW, panelH, pad;
    private int titleY, colorLabelY;
    private ModernDropdown rateBox;
    private ModernTextField commandBox;

    private record Heading(String text, int y) {}

    private record Tip(AbstractWidget widget, String text) {}

    private final List<Heading> headings = new ArrayList<>();
    private final List<Tip> tips = new ArrayList<>();
    private int popX, popY, popW, popH;

    public SettingsScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.settings.title")));
        this.parent = parent;
    }

    @Override
    public void added() {
        UiSounds.open();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    /** Save however the screen was closed */
    @Override
    public void removed() {
        UiSettings.save();
    }

    private static String hex(int rgb) {
        return String.format("%06X", rgb & 0xFFFFFF);
    }

    @Override
    protected void init() {
        headings.clear();
        tips.clear();
        pad = Math.max(3, Theme.u(8));
        int gap = Math.max(1, Theme.u(4));
        int th = Theme.textH();
        int btnH = Math.max(Theme.u(22), 22);
        int boxH = Math.max(th + 3, Theme.u(14));
        int sliderH = th + Theme.u(11);
        int titleH = th + Theme.u(6);
        int headH = th + Theme.u(5);
        int sectionGap = Theme.u(12);

        boolean iris = ShaderControl.available();   // Without Iris, leave out the two rows for shaders
        int lineCount = iris ? 12 : 10;
        int gapCount = lineCount - 2;

        // Height = padding + title + 3 headings + rows (lineCount) + slider + buttons + gaps inside sections (gapCount) + 3 gaps
        // between sections
        panelW = Math.min(width - Theme.u(20), Theme.u(280));
        int others = titleH + headH * 3 + sliderH + btnH + pad * 2;
        boxH = Math.max(th + 2, Math.min(boxH, (height - 4 - others - 12) / lineCount));
        int rows = others + boxH * lineCount;
        int room = height - Theme.u(10) - rows;
        if (gap * gapCount + sectionGap * 3 > room) {
            gap = Math.max(1, Math.min(gap, room / 18));
            sectionGap = Math.max(1, Math.min(sectionGap, room / 18 * 3));
        }
        panelH = rows + gap * gapCount + sectionGap * 3;
        panelX = (width - panelW) / 2;
        panelY = Math.max(2, (height - panelH) / 2);

        int x = panelX + pad;
        int w = panelW - pad * 2;
        int y = panelY + pad;

        titleY = y;
        y += titleH;

        y = heading("cinema.ui.settings.section.theme", y, headH);

        // Name on the left, color square (opens the palette) and HEX on the right
        int swatchY = y;
        int half = (w - gap) / 2;
        int swatchX = x + half + gap;
        colorLabelY = swatchY + (boxH - th) / 2;
        addRenderableWidget(new ColorSwatch(swatchX, swatchY, boxH, boxH, Theme::themeColor, () -> popupOpen = !popupOpen));
        int fx = swatchX + boxH + gap;
        hexBox = new ModernTextField(fx, swatchY, x + w - fx, boxH);
        hexBox.setHint("RRGGBB");
        hexBox.setMaxLength(7);
        hexBox.setCharFilter(cp -> cp < 128 && (Character.digit(cp, 16) >= 0 || cp == '#'));
        hexBox.setValue(hex(Theme.themeColor()));
        hexBox.setOnChange(this::onHex);
        addRenderableWidget(hexBox);
        y += boxH + gap;

        addRenderableWidget(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.rounded"), Theme.rounded, on -> Theme.rounded = on));
        y += boxH + gap;

        addRenderableWidget(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.animations"), Theme.animations, on -> Theme.animations = on));
        y += boxH + gap;

        addRenderableWidget(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.sounds"), UiSounds.enabled, on -> UiSounds.enabled = on));
        y += boxH + gap;

        // Takes effect when the screen is rebuilt after closing
        addRenderableWidget(new ModernSlider(x, y, w, sliderH, Tr.get("cinema.ui.settings.rowspacing"), "%",
                Theme.ROW_SPACING_MIN, Theme.ROW_SPACING_MAX, 5, Theme.rowSpacing, v -> Theme.rowSpacing = (int) v).setDefault(100));
        y += sliderH + sectionGap;

        y = heading("cinema.ui.settings.section.camera", y, headH);

        List<String> rates = CameraPreview.RATES.stream()
                .map(r -> r == 0 ? Tr.get("cinema.ui.settings.camera.fps.auto") : r + " fps").toList();
        rateBox = new ModernDropdown(x, y, w, boxH, Tr.get("cinema.ui.settings.camera.fps"), rates,
                CameraPreview.RATES.indexOf(CameraPreview.rate), i -> CameraPreview.rate = CameraPreview.RATES.get(i), d -> {});
        addWithTip(rateBox, "cinema.ui.settings.camera.fps.tip");
        y += boxH;

        if (iris) {
            y += gap;
            addWithTip(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.camera.shaders"), IrisPreview.enabled,
                    on -> IrisPreview.enabled = on), "cinema.ui.settings.camera.shaders.tip");
            y += boxH + gap;

            addWithTip(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.camera.shadows"), IrisPreview.thinShadows,
                    on -> IrisPreview.thinShadows = on), "cinema.ui.settings.camera.shadows.tip");
            y += boxH;
        }
        y += sectionGap;

        y = heading("cinema.ui.settings.section.other", y, headH);

        addWithTip(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.bugfix"), CinemaState.bugfix,
                on -> CinemaState.bugfix = on), "cinema.ui.settings.bugfix.tip");
        y += boxH + gap;

        addWithTip(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.modwarning"), MissingModsScreen.enabled,
                on -> MissingModsScreen.enabled = on), "cinema.ui.settings.modwarning.tip");
        y += boxH + gap;

        addWithTip(new ModernCheckbox(x, y, w, boxH, Tr.get("cinema.ui.settings.stats"), Stats.enabled(), Stats::setEnabled),
                "cinema.ui.settings.stats.tip");
        y += boxH + gap;

        // AI access (MCP), off by default, with a button for the guide
        int guideW = Math.min(w / 2, Theme.u(110));
        addWithTip(new ModernCheckbox(x, y, w - guideW - gap, boxH, Tr.get("cinema.ui.settings.mcp"), Mcp.enabled(), on -> {
            Mcp.setEnabled(on);
            if (on && !Mcp.running()) UiSounds.deny();
            rebuildWidgets();
        }), "cinema.ui.settings.mcp.tip");
        boolean busy = Mcp.enabled() && !Mcp.running();
        addWithTip(new ModernButton(x + w - guideW, y, guideW, boxH,
                Tr.get(busy ? "cinema.ui.settings.mcp.busy" : "cinema.ui.settings.mcp.guide"), ModernButton.Style.DEFAULT,
                () -> Minecraft.getInstance().gui.setScreen(new McpGuideScreen(this))),
                busy ? "cinema.ui.settings.mcp.busy.tip" : "cinema.ui.settings.mcp.guide.tip");
        y += boxH + gap;

        int sendW = Math.min(w / 3, Theme.u(56));
        commandBox = new ModernTextField(x, y, w - sendW - gap, boxH);
        commandBox.setMaxLength(64);
        addRenderableWidget(commandBox);
        addRenderableWidget(new ModernButton(x + w - sendW, y, sendW, boxH, Tr.get("cinema.ui.settings.send"),
                ModernButton.Style.DEFAULT, this::sendCommand));
        y += boxH + sectionGap;

        addRenderableWidget(new ModernButton(x, y, half, btnH, Tr.get("cinema.ui.settings.reset"), ModernButton.Style.DEFAULT, () -> {
            Theme.setThemeColor(Theme.DEFAULT_THEME);
            rebuildWidgets();
        }));
        addRenderableWidget(new ModernButton(x + half + gap, y, w - half - gap, btnH, Tr.get("cinema.ui.settings.close"),
                ModernButton.Style.PRIMARY, this::onClose));

        // The palette is below the color square, or above it if there is not enough room
        int popPad = Math.max(3, Theme.u(6));
        int pickerW = Math.min(w, Theme.u(170));
        int pickerH = Theme.u(80) + gap + Theme.u(14);
        popW = pickerW + popPad * 2;
        popH = pickerH + popPad * 2;
        popX = Math.max(2, Math.min(swatchX, width - popW - 2));
        popY = swatchY + boxH + gap;
        if (popY + popH > height - 2) popY = Math.max(2, swatchY - gap - popH);

        picker = new ColorPicker(popX + popPad, popY + popPad, pickerW, pickerH, Theme.themeColor(), PRESETS, rgb -> {
            Theme.setThemeColor(rgb);
            hexBox.setValue(hex(rgb));
        });
    }

    private void sendCommand() {
        if (HiddenCommands.run(commandBox.getValue())) {
            commandBox.setValue("");
            UiSounds.success();
        } else {
            UiSounds.deny();
        }
    }

    // Heading of a section. Returns the y of the next row
    private int heading(String key, int y, int height) {
        headings.add(new Heading(Tr.get(key), y));
        return y + height;
    }

    private void addWithTip(AbstractWidget widget, String key) {
        addRenderableWidget(widget);
        tips.add(new Tip(widget, Tr.get(key)));
    }

    /** Applied once there are 6 digits */
    private void onHex(String text) {
        String s = text.startsWith("#") ? text.substring(1) : text;
        if (s.length() != 6) return;
        try {
            int rgb = Integer.parseInt(s, 16);
            Theme.setThemeColor(rgb);
            picker.setRgb(rgb);
        } catch (NumberFormatException ignored) {
            // Not a number, so keep the color
        }
    }

    private boolean inPopup(double mx, double my) {
        return mx >= popX && mx < popX + popW && my >= popY && my < popY + popH;
    }

    // ---- Input. While the palette is open, it comes first ----

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (rateBox != null && rateBox.isOpen()) {
            if (rateBox.popupClicked(event)) return true;
            if (!rateBox.isMouseOver(event.x(), event.y())) {   // Clicking outside only closes it. The box itself handles clicks on it
                rateBox.close();
                return true;
            }
        }
        if (popupOpen) {
            if (inPopup(event.x(), event.y())) {
                picker.mouseClicked(event, doubleClick);
                return true;   // Clicks inside the popup stay there
            }
            popupOpen = false;
            // Clicking the color square only closes it and does not open it again
            if (event.x() >= panelX && event.x() < panelX + panelW && event.y() < popY + popH
                    && isOverSwatch(event.x(), event.y())) {
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private boolean isOverSwatch(double mx, double my) {
        for (var child : children()) {
            if (child instanceof ColorSwatch s && s.isMouseOver(mx, my)) return true;
        }
        return false;
    }

    /** Pass drags straight to the palette, whatever the button number is */
    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (picker != null && picker.dragging()) {
            picker.drag(event.x(), event.y());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (picker != null && picker.dragging()) {
            picker.release();
            return true;
        }
        return super.mouseReleased(event);
    }

    /** Esc closes only the palette or the choices if they are open */
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (rateBox != null && rateBox.isOpen() && event.shortcutKey() == 27) {
            rateBox.close();
            return true;
        }
        if (popupOpen && event.shortcutKey() == 27) {
            popupOpen = false;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        // No hover below the popup
        boolean covered = popupOpen || rateBox != null && rateBox.isOpen();
        int mx = covered ? -1 : mouseX;
        int my = covered ? -1 : mouseY;
        super.extractRenderState(g, mx, my, delta);

        Theme.text(g, font, Tr.get("cinema.ui.settings.title") + (Dev.on() ? "  [DEV]" : ""), panelX + pad, titleY, Theme.ACCENT);
        Theme.text(g, font, Tr.get("cinema.ui.settings.theme"), panelX + pad + Theme.u(7), colorLabelY, Theme.TEXT_LABEL);
        for (Heading h : headings) {
            Theme.text(g, font, h.text(), panelX + pad, h.y(), Theme.SECTION);
            int lineX = panelX + pad + Theme.textWidth(font, h.text()) + Theme.u(6);
            int lineY = h.y() + Theme.textH() / 2;
            Theme.fill(g, lineX, lineY, panelX + panelW - pad, lineY + 1, Theme.SECTION_LINE);
        }
        for (Tip tip : tips) {
            if (!covered && tip.widget().isMouseOver(mouseX, mouseY)) Tooltips.request(tip.widget(), tip.text());
        }

        if (rateBox != null && rateBox.isOpen()) {
            g.nextStratum();
            rateBox.extractPopup(g, mouseX, mouseY);
        }

        if (popupOpen) {
            g.nextStratum();   // Above the other widgets
            Theme.roundRect(g, popX - 1, popY - 1, popW + 2, popH + 2, Theme.ACCENT);
            Theme.roundRect(g, popX, popY, popW, popH, Theme.POPUP);
            picker.extractRenderState(g, mouseX, mouseY, delta);
        }
        Tooltips.draw(g, font, mouseX, mouseY, width, height);
    }
}