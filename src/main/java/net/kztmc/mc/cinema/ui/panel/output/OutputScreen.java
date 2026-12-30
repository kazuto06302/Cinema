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
import net.kztmc.mc.cinema.ui.widget.Tooltips;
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
    private int layeredX, layeredY, layeredW, layeredH;   // PSD・XCF の欄(説明を出す範囲)
    private int titleY, summaryY, progressY, headY, colW, barX, barY, barW, barH;
    private final List<int[]> cards = new ArrayList<>();   // 背景のカード { x, y, w, h }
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
        boolean running = wasRunning;
        pad = Math.max(4, Theme.u(10));
        int ci = Math.max(3, Theme.u(6));               // カードの内側の余白
        int th = Theme.textH();
        int btnH = Math.max(Theme.u(24), 24);
        int gap = Math.max(2, Theme.u(5));
        int rowH = Math.max(Theme.u(18), 18);
        int headH = Math.max(Theme.u(16), 16);
        int sliderH = Math.max(Theme.u(20), 20);
        barH = Math.max(3, Theme.u(5));

        panelW = Math.min(width - Theme.u(20), Theme.u(640));
        panelH = Math.min(height - Theme.u(10), Theme.u(330));
        panelX = (width - panelW) / 2;
        panelY = Math.max(Theme.u(5), (height - panelH) / 2);

        int x = panelX + pad;
        int w = panelW - pad * 2;
        int y = panelY + pad;
        titleY = y;
        y += th + gap * 2;

        colW = (w - gap) / 2;
        leftX = x;
        rightX = x + colW + gap;

        int settingsH = ci * 2 + rowH * 2 + gap * 2 + sliderH;
        int progH = th + gap + barH;
        int bottomH = settingsH + gap + progH + gap + btnH;
        int cardTop = y;
        int cardH = Math.max(headH + rowH * 2 + ci * 3, panelY + panelH - pad - bottomH - gap - cardTop);
        cards.clear();
        cards.add(new int[] {leftX, cardTop, colW, cardH});
        cards.add(new int[] {rightX, cardTop, colW, cardH});
        int settingsTop = cardTop + cardH + gap;
        cards.add(new int[] {x, settingsTop, w, settingsH});

        // 各列: 見出し(左に題と数、右に全選択) と 一覧
        headY = cardTop + ci;
        int tw = Theme.u(72);
        addRenderableWidget(new ModernButton(leftX + colW - ci - tw, headY, tw, headH,
                Tr.get("cinema.ui.output.toggle_all"), ModernButton.Style.GHOST, () -> {
                    toggleAll(selectedCameras, ids);
                    rebuildWidgets();
                })).active = !running;
        addRenderableWidget(new ModernButton(rightX + colW - ci - tw, headY, tw, headH,
                Tr.get("cinema.ui.output.toggle_all"), ModernButton.Style.GHOST, () -> {
                    toggleAll(selectedShaders, new HashSet<>(shaderNames));
                    rebuildWidgets();
                })).active = !running;
        int listY = headY + headH + gap;
        int listH = cardTop + cardH - ci - listY;
        buildCameraList(leftX + ci, listY, colW - ci * 2, listH, rowH, gap, running);
        buildShaderList(rightX + ci, listY, colW - ci * 2, listH, rowH, gap, running);

        // 設定: 自動で進む・待ち時間
        int sy = settingsTop + ci;
        int sw = w - ci * 2;
        ModernCheckbox auto = new ModernCheckbox(x + ci, sy, sw, rowH, Tr.get("cinema.ui.output.auto_advance"),
                ScreenshotBatch.autoAdvance(), ScreenshotBatch::setAutoAdvance);
        auto.active = !running;
        addRenderableWidget(auto);
        sy += rowH + gap;
        // cut の右に、PSD・XCF(cut のときだけ選べる)
        int formatW = Theme.u(56);
        ModernCheckbox psdBox = new ModernCheckbox(x + ci + sw - formatW * 2 - gap, sy, formatW, rowH, "PSD",
                ScreenshotBatch.psdOption(), ScreenshotBatch::setPsdOption);
        ModernCheckbox xcfBox = new ModernCheckbox(x + ci + sw - formatW, sy, formatW, rowH, "XCF",
                ScreenshotBatch.xcfOption(), ScreenshotBatch::setXcfOption);
        psdBox.active = xcfBox.active = !running && ScreenshotBatch.cutOption();
        layeredX = x + ci + sw - formatW * 2 - gap;
        layeredY = sy;
        layeredW = formatW * 2 + gap;
        layeredH = rowH;
        addRenderableWidget(psdBox);
        addRenderableWidget(xcfBox);
        ModernCheckbox cutBox = new ModernCheckbox(x + ci, sy, sw - formatW * 2 - gap * 2, rowH, Tr.get("cinema.ui.output.cut"),
                ScreenshotBatch.cutOption(), on -> {
                    ScreenshotBatch.setCutOption(on);
                    rebuildWidgets();   // PSD・XCF を選べるようにする
                });
        cutBox.active = !running;
        addRenderableWidget(cutBox);
        sy += rowH + gap;
        int sliderW = (sw - gap) / 2;
        ModernSlider shaderWait = new ModernSlider(x + ci, sy, sliderW, sliderH, Tr.get("cinema.ui.output.wait_shader"),
                Tr.get("cinema.ui.output.sec"), 0, 60, 1, ScreenshotBatch.shaderWaitSec(),
                v -> ScreenshotBatch.setShaderWaitSec((float) v));
        shaderWait.setDefault(5);
        shaderWait.active = !running;
        addRenderableWidget(shaderWait);
        ModernSlider cameraWait = new ModernSlider(x + ci + sliderW + gap, sy, sw - sliderW - gap, sliderH,
                Tr.get("cinema.ui.output.wait_camera"), Tr.get("cinema.ui.output.sec"), 0, 30, 0.5,
                ScreenshotBatch.cameraWaitSec(), v -> ScreenshotBatch.setCameraWaitSec((float) v));
        cameraWait.setDefault(2);
        cameraWait.active = !running;
        addRenderableWidget(cameraWait);

        // 集計・進み具合(撮影中は、バーも)
        int y2 = settingsTop + settingsH + gap;
        summaryY = y2;
        barX = x;
        barW = w;
        barY = y2 + th + gap;
        progressY = barY;
        y2 += progH + gap;

        int startW = Math.round((w - gap) * 0.65f);
        String startLabel = Tr.get(running ? "cinema.ui.output.cancel" : "cinema.ui.output.start");
        startButton = addRenderableWidget(new ModernButton(x, y2, startW, btnH, startLabel,
                running ? ModernButton.Style.DANGER : ModernButton.Style.PRIMARY, () -> {
                    if (ScreenshotBatch.running()) {
                        ScreenshotBatch.cancel();
                        rebuildWidgets();
                    } else {
                        startBatch();
                    }
                }));
        addRenderableWidget(new ModernButton(x + startW + gap, y2, w - startW - gap, btnH,
                Tr.get("cinema.ui.settings.close"), ModernButton.Style.GHOST, this::onClose));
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
            int[] size = net.kztmc.mc.cinema.npc.CameraNpc.size(d);
            String label = (i + 1) + "  " + NpcNames.of(d) + "  (" + size[0] + "\u00d7" + size[1] + ")";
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
        for (int[] c : cards) Theme.roundRect(g, c[0], c[1], c[2], c[3], Theme.SECTION_CARD);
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
        if (mouseX >= layeredX && mouseX < layeredX + layeredW && mouseY >= layeredY && mouseY < layeredY + layeredH) {
            Tooltips.request(this, Tr.get("cinema.ui.output.layered.tip"));
        }
        int ci = Math.max(3, Theme.u(6));
        int inner = panelW - pad * 2;
        int tw = Theme.u(72);
        Theme.text(g, font, Tr.get("cinema.ui.output.title"), panelX + pad, titleY, Theme.ACCENT);

        // 各列の見出し: 題(明るく)と、選んだ数(うす)
        int hy = headY + Theme.u(4);
        columnTitle(g, leftX + ci, hy, colW - ci * 2 - tw - Theme.u(4), Tr.get("cinema.ui.output.cameras.title"),
                selectedCameras.size() + "/" + cameras.size());
        columnTitle(g, rightX + ci, hy, colW - ci * 2 - tw - Theme.u(4), Tr.get("cinema.ui.output.shaders.title"),
                selectedShaders.size() + "/" + shaderNames.size());
        if (cameras.isEmpty()) {
            Theme.textCentered(g, font, Theme.fit(font, Tr.get("cinema.ui.camera.none"), colW - ci * 2),
                    leftX + colW / 2, headY + Theme.u(48), Theme.TEXT_DIM);
        }

        // 集計: 「3 × 2 = 6枚」を、目立たせる
        int total = selectedCameras.size() * selectedShaders.size();
        String summary;
        if (ScreenshotBatch.cutOption() && !running) {
            int npcs = ScreenshotBatch.cutTargets().size();
            int layered = ScreenshotBatch.layeredOption();
            total *= 2 + npcs + layered;   // 地形 + NPC + 完成見本 + PSD・XCF
            summary = layered == 0
                    ? Tr.get("cinema.ui.output.summary.cut", selectedCameras.size(), selectedShaders.size(), npcs, total)
                    : Tr.get("cinema.ui.output.summary.layered", selectedCameras.size(), selectedShaders.size(), npcs, layered, total);
        } else {
            summary = Tr.get("cinema.ui.output.summary", selectedCameras.size(), selectedShaders.size(), total);
        }
        Theme.text(g, font, Theme.fit(font, summary, inner / 2), panelX + pad, summaryY,
                total == 0 ? Theme.TEXT_DIM : Theme.TEXT);
        if (!ShaderControl.available()) {
            Theme.textRight(g, font, Theme.fit(font, Tr.get("cinema.ui.output.no_iris"), inner / 2),
                    panelX + panelW - pad, summaryY, Theme.CHANGED);
        }
        if (running) {
            int done = ScreenshotBatch.done();
            int all = Math.max(1, ScreenshotBatch.total());
            Theme.textRight(g, font, Math.round(done * 100f / all) + "%", panelX + panelW - pad, summaryY, Theme.ACCENT);
            Theme.roundRect(g, barX, barY, barW, barH, Theme.SURFACE);
            int fill = Math.round(barW * Math.min(1f, done / (float) all));
            if (fill > 0) Theme.roundRect(g, barX, barY, Math.max(fill, barH), barH, Theme.ACCENT);
            Theme.text(g, font, Theme.fit(font, ScreenshotBatch.progress(), inner), panelX + pad, barY + barH + Theme.u(2),
                    Theme.ACCENT);
        } else {
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.note"), inner), panelX + pad, barY,
                    Theme.TEXT_DIM);
        }
        Tooltips.draw(g, font, mouseX, mouseY, width, height);
    }

    private void columnTitle(GuiGraphicsExtractor g, int x, int y, int maxW, String title, String count) {
        Theme.text(g, font, Theme.fit(font, title, maxW), x, y, Theme.TEXT);
        int tx = x + Theme.textWidth(font, title) + Theme.u(5);
        if (tx + Theme.textWidth(font, count) <= x + maxW) Theme.text(g, font, count, tx, y, Theme.TEXT_DIM);
    }
}
