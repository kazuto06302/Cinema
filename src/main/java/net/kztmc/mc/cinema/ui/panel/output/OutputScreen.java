package net.kztmc.mc.cinema.ui.panel.output;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.core.Favorites;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.TextWrap;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.gallery.GalleryScreen;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernSlider;
import net.kztmc.mc.cinema.ui.widget.ScrollPane;
import net.kztmc.mc.cinema.ui.widget.SelectRow;
import net.kztmc.mc.cinema.ui.widget.Tooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Captures every combination of the selected cameras and shaders with the chosen settings. */
public class OutputScreen extends Screen {
    // Stays selected after closing the screen
    private static final Set<UUID> selectedCameras = new LinkedHashSet<>();
    private static final Set<String> selectedShaders = new LinkedHashSet<>();
    private static boolean initialized;
    private static final Favorites FAVORITES = new Favorites("shader_favorites.json");

    private final Screen parent;
    private int panelX, panelY, panelW, panelH, pad, inset, gap;
    private int titleY, headY, footY, footH, footTextW;
    private final List<int[]> cards = new ArrayList<>();      // {x, y, w, h}
    private final List<Heading> headings = new ArrayList<>();
    private final List<Note> notes = new ArrayList<>();       // Text in the settings card that scrolls with it
    private final List<ModernButton> plain = new ArrayList<>();   // Buttons that need a background
    private ScrollPane dragged;      // The list being dragged, such as its slider or scroll bar
    private boolean wasRunning;
    private ModernButton startButton;
    private List<NpcData> cameras = List.of();
    private List<String> shaderNames = List.of();   // OFF comes first

    /** no: step number, right: right edge for the heading */
    private record Heading(int no, String title, Supplier<String> count, int x, int right) {}
    private record Note(String text, int x, int y, int color) {}

    public OutputScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.output.title")));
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

    @Override
    protected void init() {
        cameras = CameraPreview.cameraList();
        List<String> names = new ArrayList<>();
        names.add(ShaderControl.OFF);
        if (ShaderControl.available()) {   // Starred packs first
            for (String pack : ShaderControl.packs()) if (FAVORITES.is(pack)) names.add(pack);
            for (String pack : ShaderControl.packs()) if (!FAVORITES.is(pack)) names.add(pack);
        }
        shaderNames = names;
        if (!initialized) {
            initialized = true;
            for (NpcData d : cameras) selectedCameras.add(d.id());
            String now = ShaderControl.current();
            selectedShaders.add(now == null || !names.contains(now) ? ShaderControl.OFF : now);
        }
        // Deselect cameras and packs that no longer exist
        Set<UUID> ids = new HashSet<>();
        for (NpcData d : cameras) ids.add(d.id());
        selectedCameras.retainAll(ids);
        selectedShaders.retainAll(names);

        wasRunning = ScreenshotBatch.running();
        boolean running = wasRunning;
        pad = Math.max(4, Theme.u(12));
        inset = Math.max(3, Theme.u(8));
        gap = Math.max(2, Theme.u(6));
        int th = Theme.textH();
        int btnH = Math.max(Theme.u(22), 16);

        panelW = Math.min(width - Theme.u(16), Theme.u(720));
        panelH = Math.min(height - Theme.u(12), Theme.u(360));
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        int x = panelX + pad;
        int w = panelW - pad * 2;

        titleY = panelY + pad;
        int galleryW = Theme.u(84);
        int topH = th * 2 + Theme.u(6);
        plain.clear();
        plain.add(addRenderableWidget(new ModernButton(x + w - galleryW, titleY + (topH - btnH) / 2, galleryW, btnH,
                Tr.get("cinema.dock.gallery"), ModernButton.Style.GHOST,
                () -> Minecraft.getInstance().gui.setScreen(new GalleryScreen(this)))));

        footH = Math.max(btnH, th * 2 + Theme.u(14)) + inset * 2;
        footY = panelY + panelH - pad - footH;

        int top = titleY + topH + gap;
        int cardH = footY - gap - top;
        int colW = (w - gap * 2) / 3;
        int[] colX = {x, x + colW + gap, x + (colW + gap) * 2};
        int[] colWs = {colW, colW, w - (colW + gap) * 2};
        cards.clear();
        headings.clear();
        notes.clear();
        for (int i = 0; i < 3; i++) cards.add(new int[] {colX[i], top, colWs[i], cardH});
        cards.add(new int[] {x, footY, w, footH});

        int headH = Math.max(Theme.u(16), 12);
        headY = top + inset;
        int allW = Math.max(Theme.textWidth(font, Tr.get("cinema.ui.output.all")),
                Theme.textWidth(font, Tr.get("cinema.ui.output.none"))) + Theme.u(12);
        headings.add(new Heading(1, Tr.get("cinema.ui.output.cameras.title"),
                () -> selectedCameras.size() + "/" + cameras.size(), colX[0] + inset, colX[0] + colWs[0] - inset - allW));
        headings.add(new Heading(2, Tr.get("cinema.ui.output.shaders.title"),
                () -> selectedShaders.size() + "/" + shaderNames.size(), colX[1] + inset, colX[1] + colWs[1] - inset - allW));
        headings.add(new Heading(3, Tr.get("cinema.ui.output.settings.title"), () -> "",
                colX[2] + inset, colX[2] + colWs[2] - inset));
        allButton(colX[0] + colWs[0] - inset - allW, allW, headH, selectedCameras, ids, running);
        allButton(colX[1] + colWs[1] - inset - allW, allW, headH, selectedShaders, new HashSet<>(names), running);

        int listY = headY + headH + gap;
        int listH = top + cardH - inset - listY;
        ScrollPane cameraPane = pane(colX[0] + inset, listY, colWs[0] - inset * 2, listH);
        ScrollPane shaderPane = pane(colX[1] + inset, listY, colWs[1] - inset * 2, listH);
        ScrollPane settingPane = pane(colX[2] + inset, listY, colWs[2] - inset * 2, listH);
        buildCameras(cameraPane);
        buildShaders(shaderPane);
        buildSettings(settingPane);
        for (ScrollPane p : List.of(cameraPane, shaderPane, settingPane)) p.setLocked(running);   // Locked while capturing

        int closeW = Theme.u(60);
        int startW = Math.min(Theme.u(130), w / 4);
        int by = footY + (footH - btnH) / 2;
        int startX = x + w - inset - startW;
        plain.add(addRenderableWidget(new ModernButton(startX - gap - closeW, by, closeW, btnH,
                Tr.get("cinema.ui.settings.close"), ModernButton.Style.GHOST, this::onClose)));
        startButton = addRenderableWidget(new ModernButton(startX, by, startW, btnH,
                Tr.get(running ? "cinema.ui.output.cancel" : "cinema.ui.output.start"),
                running ? ModernButton.Style.DANGER : ModernButton.Style.PRIMARY, () -> {
                    if (ScreenshotBatch.running()) {
                        ScreenshotBatch.cancel();
                        rebuildWidgets();
                    } else {
                        startBatch();
                    }
                }));
        footTextW = startX - gap * 2 - closeW - x - inset;
    }

    /** Selects all, or none if all are selected */
    private <T> void allButton(int x, int w, int h, Set<T> selected, Set<T> all, boolean running) {
        boolean full = !all.isEmpty() && selected.containsAll(all);
        ModernButton button = addRenderableWidget(new ModernButton(x, headY, w, h,
                Tr.get(full ? "cinema.ui.output.none" : "cinema.ui.output.all"), ModernButton.Style.GHOST, () -> {
                    if (selected.containsAll(all)) selected.clear();
                    else selected.addAll(all);
                    rebuildWidgets();
                }));
        button.setDisabled(running || all.isEmpty());
        plain.add(button);
    }

    private ScrollPane pane(int x, int y, int w, int h) {
        return addRenderableWidget(new ScrollPane(x, y, w, h));
    }

    /** Leaves room for the scroll bar */
    private static int innerW(ScrollPane p) {
        return p.getWidth() - Theme.u(7);
    }

    private static int rowH() {
        return Math.max(Theme.u(18), 12);
    }

    private void buildCameras(ScrollPane p) {
        int y = p.getY();
        for (int i = 0; i < cameras.size(); i++) {
            NpcData d = cameras.get(i);
            UUID id = d.id();
            int[] size = CameraNpc.size(d);
            p.add(new SelectRow(p.getX(), y, innerW(p), rowH(), (i + 1) + "  " + NpcNames.of(d), size[0] + "\u00d7" + size[1],
                    selectedCameras.contains(id), on -> {
                if (on) selectedCameras.add(id);
                else selectedCameras.remove(id);
                rebuildWidgets();
            }));
            y += rowH() + Theme.u(3);
        }
        p.setContentEnd(y);
        keepScroll(p, 0);
    }

    private void buildShaders(ScrollPane p) {
        int y = p.getY();
        for (String name : shaderNames) {
            p.add(new SelectRow(p.getX(), y, innerW(p), rowH(), shaderLabel(name), "", selectedShaders.contains(name), on -> {
                if (on) selectedShaders.add(name);
                else selectedShaders.remove(name);
                rebuildWidgets();
            }).setFavorite(FAVORITES.is(name), ShaderControl.OFF.equals(name) ? null : () -> {
                FAVORITES.toggle(name);
                rebuildWidgets();
            }));
            y += rowH() + Theme.u(3);
        }
        if (!ShaderControl.available()) y = note(Tr.get("cinema.ui.output.no_iris"), p, y + Theme.u(3), Theme.CHANGED);
        p.setContentEnd(y);
        keepScroll(p, 1);
    }

    /** How to split the images, and when to capture */
    private void buildSettings(ScrollPane p) {
        int x = p.getX();
        int w = innerW(p);
        int y = p.getY();
        boolean cut = ScreenshotBatch.cutOption();

        y = note(Tr.get("cinema.ui.output.split"), p, y, Theme.TEXT_LABEL) + Theme.u(3);
        int half = w / 2;
        p.add(new ModernButton(x, y, half, rowH(), Tr.get("cinema.ui.output.split.whole"), ModernButton.Style.DEFAULT,
                () -> setCut(false)).setSelected(!cut));
        p.add(new ModernButton(x + half, y, w - half, rowH(), Tr.get("cinema.ui.output.split.cut"),
                ModernButton.Style.DEFAULT, () -> setCut(true)).setSelected(cut));
        int segmentY = y;
        y += rowH() + Theme.u(5);
        y = note(Tr.get(cut ? "cinema.ui.output.split.cut.note" : "cinema.ui.output.split.whole.note"), p, y, Theme.TEXT_DIM)
                + Theme.u(3);
        if (cut) {
            for (ScreenshotBatch.Part part : ScreenshotBatch.Part.values()) {
                p.add(new SelectRow(x, y, w, rowH(), partLabel(part),
                        part == ScreenshotBatch.Part.NPCS ? Tr.get("cinema.ui.output.npcs", ScreenshotBatch.cutTargets().size()) : "",
                        ScreenshotBatch.cutPart(part), on -> ScreenshotBatch.setCutPart(part, on)));
                y += rowH() + Theme.u(3);
            }
            // Layered files need the images to be split
            y = note(Tr.get("cinema.ui.output.layered"), p, y + Theme.u(3), Theme.TEXT_DIM) + Theme.u(3);
            p.add(new SelectRow(x, y, w, rowH(), "PSD", "Photoshop", ScreenshotBatch.psdOption(), ScreenshotBatch::setPsdOption));
            y += rowH() + Theme.u(3);
            p.add(new SelectRow(x, y, w, rowH(), "XCF", "GIMP", ScreenshotBatch.xcfOption(), ScreenshotBatch::setXcfOption));
            y += rowH() + Theme.u(3);
        }

        // Automatic or by seconds. The fields for seconds only show when needed
        boolean auto = ScreenshotBatch.autoAdvance();
        y += Theme.u(8);
        y = note(Tr.get("cinema.ui.output.timing"), p, y, Theme.TEXT_LABEL) + Theme.u(3);
        int timingY = y;
        p.add(new ModernButton(x, y, half, rowH(), Tr.get("cinema.ui.output.timing.auto"), ModernButton.Style.DEFAULT,
                () -> setAuto(true)).setSelected(auto));
        p.add(new ModernButton(x + half, y, w - half, rowH(), Tr.get("cinema.ui.output.timing.manual"),
                ModernButton.Style.DEFAULT, () -> setAuto(false)).setSelected(!auto));
        y += rowH() + Theme.u(5);
        if (auto) {
            y = note(Tr.get("cinema.ui.output.timing.auto.note"), p, y, Theme.TEXT_DIM);
        } else {
            int sliderH = Theme.textH() + Theme.u(12);
            p.add(new ModernSlider(x, y, w, sliderH, Tr.get("cinema.ui.output.wait_shader"), Tr.get("cinema.ui.output.sec"),
                    0, 60, 1, ScreenshotBatch.shaderWaitSec(), v -> ScreenshotBatch.setShaderWaitSec((float) v))).setDefault(5);
            y = note(Tr.get("cinema.ui.output.wait_shader.note"), p, y + sliderH + Theme.u(2), Theme.TEXT_DIM) + Theme.u(5);
            p.add(new ModernSlider(x, y, w, sliderH, Tr.get("cinema.ui.output.wait_camera"), Tr.get("cinema.ui.output.sec"),
                    0, 30, 0.5, ScreenshotBatch.cameraWaitSec(), v -> ScreenshotBatch.setCameraWaitSec((float) v))).setDefault(2);
            y = note(Tr.get("cinema.ui.output.wait_camera.note"), p, y + sliderH + Theme.u(2), Theme.TEXT_DIM);
        }
        p.setBackground((g, scroll) -> {
            // A shared background shows that the two buttons belong together
            Theme.roundRect(g, x, segmentY - scroll, w, rowH(), Theme.SLOT);
            Theme.roundRect(g, x, timingY - scroll, w, rowH(), Theme.SLOT);
            drawNotes(g, p, scroll);
        });
        p.setContentEnd(y);
        keepScroll(p, 2);
    }

    private static String partLabel(ScreenshotBatch.Part part) {
        return Tr.get("cinema.ui.output.layer." + part.name().toLowerCase(Locale.ROOT));
    }

    private void setAuto(boolean on) {
        ScreenshotBatch.setAutoAdvance(on);
        rebuildWidgets();
    }

    private void setCut(boolean on) {
        ScreenshotBatch.setCutOption(on);
        rebuildWidgets();
    }

    /** Adds wrapped text to the list and returns its bottom */
    private int note(String text, ScrollPane p, int y, int color) {
        int lineH = Theme.textH() + Theme.u(3);
        for (String line : TextWrap.wrap(font, text, innerW(p))) {
            notes.add(new Note(line, p.getX(), y, color));
            y += lineH;
        }
        p.setBackground((g, scroll) -> drawNotes(g, p, scroll));
        return y;
    }

    private void drawNotes(GuiGraphicsExtractor g, ScrollPane p, int scroll) {
        for (Note n : notes) {
            if (n.x() == p.getX()) Theme.text(g, font, n.text(), n.x(), n.y() - scroll, n.color());
        }
    }

    private final int[] scrolls = new int[3];   // Keeps the scroll positions across rebuilds

    private void keepScroll(ScrollPane p, int index) {
        p.setScroll(scrolls[index]);
        p.setOnScroll(v -> scrolls[index] = v);
    }

    private static String shaderLabel(String name) {
        if (ShaderControl.OFF.equals(name)) return Tr.get("cinema.ui.output.shader.off");
        return name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    }

    private void startBatch() {
        if (selectedCameras.isEmpty() || selectedShaders.isEmpty()) return;
        // Capture in the order shown on the screen
        List<UUID> cams = new ArrayList<>();
        for (NpcData d : cameras) if (selectedCameras.contains(d.id())) cams.add(d.id());
        List<String> shs = new ArrayList<>();
        for (String n : shaderNames) if (selectedShaders.contains(n)) shs.add(n);
        if (ScreenshotBatch.start(shs, cams)) {
            UiSounds.success();
            rebuildWidgets();
        }
    }

    // ---- Dragging sliders and scroll bars in the lists ----
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        dragged = null;
        for (var child : List.copyOf(children())) {
            if (child instanceof ScrollPane p && p.mouseClicked(event, doubleClick)) {
                dragged = p;
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragged == null) return super.mouseDragged(event, dx, dy);
        dragged.dragBy(dx, dy);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragged == null) return super.mouseReleased(event);
        dragged.dragEnd(event.x(), event.y());
        dragged = null;
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
        for (int[] c : cards) Theme.roundRect(g, c[0], c[1], c[2], c[3], Theme.SECTION_CARD);
        for (ModernButton b : plain) {   // Text alone does not look like a button, so add a background
            Theme.roundRect(g, b.getX(), b.getY(), b.getWidth(), b.getHeight(), Theme.SECTION_CARD);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        boolean running = ScreenshotBatch.running();
        if (running != wasRunning) {   // Started or finished: rebuild the widgets
            rebuildWidgets();
            wasRunning = running;
        }
        if (startButton != null && !running) {
            startButton.setDisabled(selectedCameras.isEmpty() || selectedShaders.isEmpty() || ScreenshotBatch.plannedPerCamera() == 0);
        }
        super.extractRenderState(g, mouseX, mouseY, delta);
        int x = panelX + pad;
        Theme.text(g, font, Tr.get("cinema.ui.output.title"), x, titleY, Theme.TEXT_TITLE);
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.note"), panelW - pad * 2 - Theme.u(94)), x,
                titleY + Theme.textH() + Theme.u(5), Theme.TEXT_DIM);

        for (Heading h : headings) drawHeading(g, h);
        if (cameras.isEmpty()) {
            int[] c = cards.getFirst();
            Theme.textCentered(g, font, Theme.fit(font, Tr.get("cinema.ui.camera.none"), c[2] - inset * 2),
                    c[0] + c[2] / 2, c[1] + c[3] / 2, Theme.TEXT_DIM);
        }
        if (running) drawProgress(g);
        else drawSummary(g);
        Tooltips.draw(g, font, mouseX, mouseY, width, height);
    }

    private void drawHeading(GuiGraphicsExtractor g, Heading h) {
        int badge = Theme.textH() + Theme.u(6);
        Theme.roundRect(g, h.x(), headY, badge, badge, Theme.ACCENT_DIM);
        int ty = headY + (badge - Theme.textH()) / 2;
        Theme.textCentered(g, font, String.valueOf(h.no()), h.x() + badge / 2, ty, 0xFFFFFFFF);
        int tx = h.x() + badge + Theme.u(5);
        String title = Theme.fit(font, h.title(), h.right() - tx);
        Theme.text(g, font, title, tx, ty, Theme.TEXT);
        tx += Theme.textWidth(font, title) + Theme.u(5);
        String count = h.count().get();
        if (tx + Theme.textWidth(font, count) <= h.right()) Theme.text(g, font, count, tx, ty, Theme.TEXT_DIM);
    }

    /** The total number of images in large text, with the calculation next to it */
    private void drawSummary(GuiGraphicsExtractor g) {
        int total = selectedCameras.size() * selectedShaders.size();
        String detail = Tr.get("cinema.ui.output.detail", selectedCameras.size(), selectedShaders.size());
        if (ScreenshotBatch.cutOption()) {
            total *= ScreenshotBatch.plannedPerCamera();
            List<String> parts = new ArrayList<>();
            for (ScreenshotBatch.Part part : ScreenshotBatch.cutParts()) {
                parts.add(part == ScreenshotBatch.Part.NPCS
                        ? Tr.get("cinema.ui.output.detail.npcs", ScreenshotBatch.cutTargets().size()) : partLabel(part));
            }
            int layered = ScreenshotBatch.layeredOption();
            if (layered > 0) parts.add(Tr.get("cinema.ui.output.detail.files", layered));
            detail += Tr.get("cinema.ui.output.detail.parts", String.join(" + ", parts));
        }
        String big = Tr.get("cinema.ui.output.total", total);
        String hint = selectedCameras.isEmpty() || selectedShaders.isEmpty() ? Tr.get("cinema.ui.output.pick")
                : total == 0 ? Tr.get("cinema.ui.output.pick.part") : detail;
        drawFoot(g, big, total == 0 ? Theme.TEXT_DIM : Theme.TEXT_TITLE, hint, total == 0 ? Theme.CHANGED : Theme.TEXT_DIM);
    }

    private void drawFoot(GuiGraphicsExtractor g, String big, int bigColor, String small, int smallColor) {
        int x = panelX + pad + inset;
        float scale = Theme.fontScale() * 1.6f;
        int bigH = Math.round(8 * scale);
        Theme.text(g, font, big, x, footY + (footH - bigH) / 2, bigColor, scale);
        int tx = x + Theme.textWidth(font, big, scale) + Theme.u(12);
        List<String> lines = TextWrap.wrap(font, small, Math.max(Theme.u(20), x + footTextW - tx));
        int shown = Math.min(3, lines.size());
        int lineH = Theme.textH() + Theme.u(3);
        int y = footY + (footH - lineH * shown + Theme.u(3)) / 2;
        for (int i = 0; i < shown; i++) Theme.text(g, font, lines.get(i), tx, y + lineH * i, smallColor);
    }

    private void drawProgress(GuiGraphicsExtractor g) {
        int x = panelX + pad + inset;
        int done = ScreenshotBatch.done();
        int all = Math.max(1, ScreenshotBatch.total());
        float part = Math.min(1f, done / (float) all);
        int th = Theme.textH();
        int barH = Math.max(3, Theme.u(5));
        int y = footY + (footH - th - Theme.u(5) - barH) / 2;
        String percent = Math.round(part * 100f) + "%";
        Theme.text(g, font, Theme.fit(font, ScreenshotBatch.progress(), footTextW - Theme.textWidth(font, percent) - gap), x, y, Theme.TEXT);
        Theme.textRight(g, font, percent, x + footTextW, y, Theme.ACCENT);
        y += th + Theme.u(5);
        Theme.roundRect(g, x, y, footTextW, barH, Theme.SLOT);
        int fill = Math.round(footTextW * part);
        if (fill > 0) Theme.roundRect(g, x, y, Math.max(fill, barH), barH, Theme.ACCENT);
    }
}
