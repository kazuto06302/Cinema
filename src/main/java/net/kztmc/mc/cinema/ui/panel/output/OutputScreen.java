package net.kztmc.mc.cinema.ui.panel.output;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernCheckbox;
import net.kztmc.mc.cinema.ui.widget.ModernSlider;
import net.kztmc.mc.cinema.ui.widget.ScrollPane;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 出力画面(独立した画面)。いまは、スクリーンショットのまとめ撮り:
 * 定点カメラとシェーダー(なし含む)を、それぞれ複数選んで、全通りを自動で撮る。
 */
public class OutputScreen extends Screen {
    // 選んだもの(画面を閉じても残す)
    private static final Set<UUID> selectedCameras = new LinkedHashSet<>();
    private static final Set<String> selectedShaders = new LinkedHashSet<>();
    private static boolean initialized;

    private final Screen parent;
    private int panelX, panelY, panelW, panelH, pad;
    private int titleY, summaryY, progressY, headY, colW;
    private int leftX, rightX;
    private boolean wasRunning;
    private ModernButton startButton;
    private List<NpcData> cameras = List.of();
    private List<String> shaderNames = List.of();   // 先頭は OFF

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
        if (ShaderControl.available()) names.addAll(ShaderControl.packs());
        shaderNames = names;
        if (!initialized) {
            initialized = true;
            for (NpcData d : cameras) selectedCameras.add(d.id());
            String now = ShaderControl.current();
            selectedShaders.add(now == null || !names.contains(now) ? ShaderControl.OFF : now);
        }
        // 消えたカメラ・パックは、選択から外す
        Set<UUID> ids = new HashSet<>();
        for (NpcData d : cameras) ids.add(d.id());
        selectedCameras.retainAll(ids);
        selectedShaders.retainAll(names);

        wasRunning = ScreenshotBatch.running();
        pad = Math.max(3, Theme.u(8));
        int th = Theme.textH();
        int btnH = Math.max(Theme.u(22), 22);
        int gap = Math.max(2, Theme.u(4));
        int rowH = Math.max(Theme.u(18), 18);

        panelW = Math.min(width - Theme.u(20), Theme.u(380));
        panelH = Math.min(height - Theme.u(10), Theme.u(300));
        panelX = (width - panelW) / 2;
        panelY = Math.max(Theme.u(5), (height - panelH) / 2);

        int x = panelX + pad;
        int w = panelW - pad * 2;
        int y = panelY + pad;
        titleY = y;
        y += th + Theme.u(5);

        colW = (w - gap) / 2;
        leftX = x;
        rightX = x + colW + gap;
        headY = y;
        int headH = Math.max(Theme.u(16), 16);
        boolean running = ScreenshotBatch.running();
        addRenderableWidget(new ModernButton(leftX + colW - Theme.u(70), y, Theme.u(70), headH,
                Tr.get("cinema.ui.output.toggle_all"), ModernButton.Style.GHOST, () -> {
                    toggleAll(selectedCameras, ids);
                    rebuildWidgets();
                })).active = !running;
        addRenderableWidget(new ModernButton(rightX + colW - Theme.u(70), y, Theme.u(70), headH,
                Tr.get("cinema.ui.output.toggle_all"), ModernButton.Style.GHOST, () -> {
                    toggleAll(selectedShaders, new HashSet<>(shaderNames));
                    rebuildWidgets();
                })).active = !running;
        y += headH + gap;

        int sliderH = Math.max(Theme.u(20), 20);
        int bottomH = rowH + gap + sliderH + gap + th + gap + th + gap + btnH;   // 待ち時間・集計・進み具合・ボタン
        int listH = Math.max(rowH * 2, panelY + panelH - pad - bottomH - gap - y);
        buildCameraList(leftX, y, colW, listH, rowH, gap, running);
        buildShaderList(rightX, y, colW, listH, rowH, gap, running);
        y += listH + gap;

        ModernCheckbox auto = new ModernCheckbox(leftX, y, w, rowH, Tr.get("cinema.ui.output.auto_advance"),
                ScreenshotBatch.autoAdvance(), ScreenshotBatch::setAutoAdvance);
        auto.active = !running;
        addRenderableWidget(auto);
        y += rowH + gap;

        ModernSlider shaderWait = new ModernSlider(leftX, y, colW, sliderH, Tr.get("cinema.ui.output.wait_shader"),
                Tr.get("cinema.ui.output.sec"), 0, 60, 1, ScreenshotBatch.shaderWaitSec(),
                v -> ScreenshotBatch.setShaderWaitSec((float) v));
        shaderWait.setDefault(5);
        shaderWait.active = !running;
        addRenderableWidget(shaderWait);
        ModernSlider cameraWait = new ModernSlider(rightX, y, colW, sliderH, Tr.get("cinema.ui.output.wait_camera"),
                Tr.get("cinema.ui.output.sec"), 0, 30, 0.5, ScreenshotBatch.cameraWaitSec(),
                v -> ScreenshotBatch.setCameraWaitSec((float) v));
        cameraWait.setDefault(2);
        cameraWait.active = !running;
        addRenderableWidget(cameraWait);
        y += sliderH + gap;

        summaryY = y;
        y += th + gap;
        progressY = y;
        y += th + gap;

        int half = (w - gap) / 2;
        if (running) {
            startButton = addRenderableWidget(new ModernButton(x, y, half, btnH, Tr.get("cinema.ui.output.cancel"),
                    ModernButton.Style.PRIMARY, () -> {
                        ScreenshotBatch.cancel();
                        rebuildWidgets();
                    }));
        } else {
            startButton = addRenderableWidget(new ModernButton(x, y, half, btnH, Tr.get("cinema.ui.output.start"),
                    ModernButton.Style.PRIMARY, this::startBatch));
        }
        addRenderableWidget(new ModernButton(x + half + gap, y, w - half - gap, btnH, Tr.get("cinema.ui.settings.close"),
                ModernButton.Style.GHOST, this::onClose));
    }

    private static <T> void toggleAll(Set<T> selected, Set<T> all) {
        if (selected.containsAll(all)) selected.clear();
        else selected.addAll(all);
    }

    private void buildCameraList(int x, int y, int w, int h, int rowH, int gap, boolean running) {
        ScrollPane pane = new ScrollPane(x, y, w, h);
        int bar = Theme.u(5);
        int rw = w - bar - Math.max(1, Theme.u(2));
        int ry = y;
        for (int i = 0; i < cameras.size(); i++) {
            NpcData d = cameras.get(i);
            UUID id = d.id();
            String label = (i + 1) + "  " + NpcNames.of(d);
            ModernCheckbox box = pane.add(new ModernCheckbox(x, ry, rw, rowH, label, selectedCameras.contains(id), on -> {
                if (on) selectedCameras.add(id);
                else selectedCameras.remove(id);
            }));
            box.active = !running;
            ry += rowH + Math.max(1, gap / 2);
        }
        pane.setContentEnd(ry);
        addRenderableWidget(pane);
    }

    private void buildShaderList(int x, int y, int w, int h, int rowH, int gap, boolean running) {
        ScrollPane pane = new ScrollPane(x, y, w, h);
        int bar = Theme.u(5);
        int rw = w - bar - Math.max(1, Theme.u(2));
        int ry = y;
        for (String name : shaderNames) {
            String label = shaderLabel(name);
            ModernCheckbox box = pane.add(new ModernCheckbox(x, ry, rw, rowH, label, selectedShaders.contains(name), on -> {
                if (on) selectedShaders.add(name);
                else selectedShaders.remove(name);
            }));
            box.active = !running;
            ry += rowH + Math.max(1, gap / 2);
        }
        pane.setContentEnd(ry);
        addRenderableWidget(pane);
    }

    private static String shaderLabel(String name) {
        if (ShaderControl.OFF.equals(name)) return Tr.get("cinema.ui.output.shader.off");
        return name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    }

    private void startBatch() {
        if (selectedCameras.isEmpty() || selectedShaders.isEmpty()) return;
        // 画面の並び順で、撮る(カメラ番号順・シェーダー名順)
        List<UUID> cams = new ArrayList<>();
        for (NpcData d : cameras) if (selectedCameras.contains(d.id())) cams.add(d.id());
        List<String> shs = new ArrayList<>();
        for (String n : shaderNames) if (selectedShaders.contains(n)) shs.add(n);
        if (ScreenshotBatch.start(shs, cams)) {
            UiSounds.success();
            rebuildWidgets();
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        boolean running = ScreenshotBatch.running();
        if (running != wasRunning) {   // 始まった・終わった: 部品を作り直す
            rebuildWidgets();
            wasRunning = running;
        }
        if (startButton != null && !running) {
            startButton.setDisabled(selectedCameras.isEmpty() || selectedShaders.isEmpty());
        }
        super.extractRenderState(g, mouseX, mouseY, delta);
        int colorLabel = Theme.TEXT_DIM;
        Theme.text(g, font, Tr.get("cinema.ui.output.title"), panelX + pad, titleY, Theme.ACCENT);
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.cameras", selectedCameras.size(), cameras.size()),
                colW - Theme.u(74)), leftX, headY + Theme.u(4), colorLabel);
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.shaders", selectedShaders.size(), shaderNames.size()),
                colW - Theme.u(74)), rightX, headY + Theme.u(4), colorLabel);
        if (cameras.isEmpty()) {
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.camera.none"), colW), leftX, headY + Theme.textH() * 3,
                    colorLabel);
        }
        int total = selectedCameras.size() * selectedShaders.size();
        String summary = Tr.get("cinema.ui.output.summary", selectedCameras.size(), selectedShaders.size(), total);
        if (!ShaderControl.available()) summary += "  " + Tr.get("cinema.ui.output.no_iris");
        Theme.text(g, font, Theme.fit(font, summary, panelW - pad * 2), panelX + pad, summaryY, Theme.TEXT);
        if (running) {
            Theme.text(g, font, Theme.fit(font, ScreenshotBatch.progress(), panelW - pad * 2), panelX + pad, progressY,
                    Theme.ACCENT);
        } else {
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.note"), panelW - pad * 2), panelX + pad,
                    progressY, colorLabel);
        }
    }
}
