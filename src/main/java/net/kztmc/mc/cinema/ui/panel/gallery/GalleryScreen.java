package net.kztmc.mc.cinema.ui.panel.gallery;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.mixin.ui.GuiBlitInvoker;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.panel.left.ContextMenu;
import net.kztmc.mc.cinema.ui.panel.left.GroupIcon;
import net.kztmc.mc.cinema.ui.panel.left.LeftPanel;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernSlider;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.kztmc.mc.cinema.ui.widget.Tooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * 書き出した画像の一覧(画面全体)。screenshots/cinema/ の画像を、撮った時間ごとに、新しい順に並べる。
 * 名前・日時で絞り込める。画像を押すと、大きく表示する(左右キーで前後、Esc で戻る)。
 * Ctrl+クリックか「選択」ボタンで複数を選んで、まとめてコピー・削除できる。
 * 画像は、見えている分だけを、裏で読み込み、表示する大きさ(画面の画素数)まで縮めてから使う(ざらつきを抑える)。
 */
public class GalleryScreen extends Screen {
    private static final DateTimeFormatter FOLDER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss");
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    public static final int SIZE_MIN = 50, SIZE_MAX = 200;
    public static int thumbSize = 100;            // 一覧に並べる画像の大きさ(%)。UiSettings で保存する
    private static final int KEEP = 96;           // 持っておく一覧用の画像の数
    private static final int LOADS = 2;           // 同時に読み込む数

    private record Shot(Path file, String name, String when) {}
    private record Session(LocalDateTime time, String label, List<Shot> shots) {}
    /** 一覧の1行: 見出し(header != null)か、画像の並び(from から count 枚) */
    private record Row(int y, int h, String header, int from, int count) {}

    private static final class Picture {
        DynamicTexture texture;
        int w, h;
        boolean loading, failed;
        long used;
        int boxW, boxH;   // 読み込んだときの、表示する枠の画素数
    }

    private final Screen parent;
    private final List<Session> sessions = new ArrayList<>();
    private final List<Shot> shown = new ArrayList<>();   // 絞り込んだ画像(表示順)
    private final List<Row> rows = new ArrayList<>();
    private final Map<Path, Picture> thumbs = new HashMap<>();
    private final Map<Path, Picture> fulls = new HashMap<>();
    private ModernTextField search;
    private ModernButton close;
    private ModernButton viewClose;   // 大きな表示の右上の×
    private ModernSlider size;
    private ModernButton folder;   // screenshots フォルダを開く
    private final ContextMenu menu = new ContextMenu();   // 画像の右クリックメニュー
    private final ConfirmDialog confirm = new ConfirmDialog();
    private final Set<Path> selected = new LinkedHashSet<>();   // 選んでいる画像(いま出ているものだけ)
    private boolean selectMode;   // 「選択」ボタン: 押すだけで選択を切り替える
    private ModernButton select, copySelected, deleteSelected, clearSelected;
    private Layout lay;
    private String status = "";    // コピー・削除の結果(少しの間だけ出す)
    private long statusUntil;
    private String query = "";
    private int bodyX, bodyY, bodyW, bodyH, cellW, cellH, imageH, gap, contentH;
    private double scroll;
    private boolean draggingBar;
    private int viewing = -1;   // 大きく表示している画像(shown の番号)。-1 = 一覧
    private int loading;
    private long frame;
    private boolean gone;

    public GalleryScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.gallery.title")));
        this.parent = parent;
        scan();
    }

    @Override
    public void added() {
        gone = false;
        UiSounds.open();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (confirm.isOpen() || menu.isOpen()) {
            confirm.close();
            menu.close();
            return;
        }
        if (viewing >= 0) {   // 大きな表示中は、Esc などで画面ごと閉じず、一覧へ戻る
            view(-1);
            return;
        }
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public void removed() {
        UiSettings.save();   // 画像の大きさを保存
        gone = true;
        for (Picture p : thumbs.values()) free(p);
        for (Picture p : fulls.values()) free(p);
        thumbs.clear();
        fulls.clear();
    }

    private static void free(Picture p) {
        if (p.texture != null) p.texture.close();
        p.texture = null;
    }

    // ---- 画像を探す ----
    private void scan() {
        sessions.clear();
        Path root = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("cinema");
        if (!Files.isDirectory(root)) return;
        Map<String, Session> found = new HashMap<>();
        try (Stream<Path> walk = Files.walk(root, 2)) {
            for (Path file : walk.toList()) {
                if (!Files.isRegularFile(file) || !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) continue;
                LocalDateTime time = timeOf(root, file);
                String label = time.format(SHOWN);
                found.computeIfAbsent(label, k -> new Session(time, k, new ArrayList<>()))
                        .shots().add(new Shot(file, file.getFileName().toString(), label));
            }
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list {}", root, ex);
        }
        sessions.addAll(found.values());
        sessions.sort(Comparator.comparing(Session::time).reversed());
        for (Session s : sessions) s.shots().sort(Comparator.comparing(Shot::name));
    }

    // 撮った時間: フォルダの名前(撮影を始めた日時)。読めなければ、ファイルの更新日時
    private static LocalDateTime timeOf(Path root, Path file) {
        Path dir = file.getParent();
        if (!dir.equals(root)) {
            try {
                return LocalDateTime.parse(dir.getFileName().toString(), FOLDER);
            } catch (DateTimeParseException ignored) {
                // 名前を変えたフォルダ
            }
        }
        long millis = 0;
        try {
            millis = Files.getLastModifiedTime(file).toMillis();
        } catch (IOException ignored) {
            // 読めなければ、いちばん古い扱い
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).withNano(0);
    }

    // ---- 並べる ----
    @Override
    protected void init() {
        int pad = Math.max(6, Theme.u(12));
        int barH = Math.max(Theme.u(26), 24);
        int closeW = Math.max(Theme.u(70), 50);
        int sizeW = Math.max(Theme.u(100), 70);
        int folderW = Math.max(16, barH * 3 / 4);   // フォルダのボタンは、ほかより小さく
        int selectW = Math.max(Theme.u(60), 40);
        int searchW = Math.min(Theme.u(220), width - pad * 7 - closeW - folderW - selectW - sizeW - Theme.u(120));
        int folderX = width - pad * 2 - closeW - folderW;
        int selectX = folderX - pad - selectW;
        lay = Layout.of(width, height);
        menu.close();
        confirm.reposition(font, lay, width, height);
        close = addRenderableWidget(new ModernButton(width - pad - closeW, pad, closeW, barH,
                Tr.get("cinema.ui.settings.close"), ModernButton.Style.GHOST, this::onClose));
        search = new ModernTextField(selectX - pad - searchW, pad, searchW, barH);
        search.setMaxLength(60);
        search.setHint(Tr.get("cinema.ui.gallery.search"));
        search.setValue(query);
        search.setOnChange(s -> {
            query = s;
            scroll = 0;
            layout();
        });
        addRenderableWidget(search);
        size = addRenderableWidget(new ModernSlider(selectX - pad * 2 - searchW - sizeW, pad, sizeW, barH,
                Tr.get("cinema.ui.gallery.size"), "%", SIZE_MIN, SIZE_MAX, 10, thumbSize, v -> {
                    thumbSize = (int) v;
                    layout();
                }));
        size.setDefault(100);
        folder = addRenderableWidget(new ModernButton(folderX, pad + (barH - folderW) / 2, folderW, folderW,
                "", ModernButton.Style.GHOST, this::openScreenshots));
        select = addRenderableWidget(new ModernButton(selectX, pad, selectW, barH,
                Tr.get("cinema.ui.gallery.select"), ModernButton.Style.GHOST, () -> {
                    selectMode = !selectMode;
                    if (!selectMode) selected.clear();
                    selectionChanged();
                }));
        select.setSelected(selectMode);
        // 選んでいる間だけ、下に出すボタン
        int actionW = Math.max(Theme.u(70), 50);
        int actionY = height - pad - barH;
        clearSelected = addRenderableWidget(new ModernButton(width - pad - actionW, actionY, actionW, barH,
                Tr.get("cinema.ui.gallery.deselect"), ModernButton.Style.GHOST, () -> {
                    selected.clear();
                    selectionChanged();
                }));
        deleteSelected = addRenderableWidget(new ModernButton(width - pad * 2 - actionW * 2, actionY, actionW, barH,
                Tr.get("cinema.ui.delete"), ModernButton.Style.DANGER, this::confirmDeleteSelected));
        copySelected = addRenderableWidget(new ModernButton(width - pad * 3 - actionW * 3, actionY, actionW, barH,
                Tr.get("cinema.ui.gallery.copy"), ModernButton.Style.DEFAULT, this::copySelected));
        viewClose = addRenderableWidget(new ModernButton(width - pad - barH, pad, barH, barH,
                "×", ModernButton.Style.GHOST, () -> view(-1)));
        bodyX = pad;
        bodyY = pad * 2 + barH;
        bodyW = width - pad * 2;
        layout();
        showWidgets();
    }

    private void layout() {
        gap = Math.max(3, Theme.u(8));
        int barW = Math.max(3, Theme.u(5));
        int room = bodyW - barW - gap;
        int columns = Math.max(1, (room + gap) / (Math.max(Theme.u(150), 96) * thumbSize / 100 + gap));
        cellW = (room - gap * (columns - 1)) / columns;
        imageH = cellW * 9 / 16;
        cellH = imageH;
        int headerH = Theme.textH() + Theme.u(8);

        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        shown.clear();
        rows.clear();
        int y = 0;
        for (Session s : sessions) {
            int from = shown.size();
            for (Shot shot : s.shots()) {
                String text = (shot.when() + " " + shot.name()).toLowerCase(Locale.ROOT);
                boolean match = true;
                for (String w : words) match &= text.contains(w);
                if (match) shown.add(shot);
            }
            int count = shown.size() - from;
            if (count == 0) continue;
            rows.add(new Row(y, headerH, s.label() + "  (" + count + ")", 0, 0));
            y += headerH;
            for (int i = 0; i < count; i += columns) {
                rows.add(new Row(y, cellH, null, from + i, Math.min(columns, count - i)));
                y += cellH + gap;
            }
            y += gap;
        }
        contentH = y;
        // 絞り込みで見えなくなった画像は、選択から外す(見えないまま削除しないように)
        Set<Path> visible = new java.util.HashSet<>();
        for (Shot shot : shown) visible.add(shot.file());
        selected.retainAll(visible);
        int pad = Math.max(6, Theme.u(12));
        int barH = Math.max(Theme.u(26), 24);
        bodyH = height - bodyY - pad - (selected.isEmpty() ? 0 : barH + pad);
        showWidgets();
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private int maxScroll() {
        return Math.max(0, contentH - bodyH);
    }

    private void showWidgets() {
        boolean list = viewing < 0;
        search.visible = list;
        size.visible = list;
        close.visible = list;
        folder.visible = list;
        select.visible = list;
        copySelected.visible = deleteSelected.visible = clearSelected.visible = list && !selected.isEmpty();
        viewClose.visible = !list;
    }

    // ---- 読み込み ----
    // w, h は表示する枠(GUI の大きさ)。その画素数まで縮めて読み込む。大きさが変わったら読み直す(それまでは前の画像)
    private Picture picture(Map<Path, Picture> cache, Path file, int w, int h) {
        Picture p = cache.computeIfAbsent(file, k -> new Picture());
        p.used = frame;
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        int boxW = ((int) Math.ceil(w * scale) + 15) / 16 * 16;   // 16 刻み(少しの変化では読み直さない)
        int boxH = ((int) Math.ceil(h * scale) + 15) / 16 * 16;
        boolean stale = p.texture == null || p.boxW != boxW || p.boxH != boxH;
        if (stale && !p.loading && !p.failed && loading < LOADS) {
            p.loading = true;
            loading++;
            Minecraft mc = Minecraft.getInstance();
            Util.nonCriticalIoPool().execute(() -> {
                NativeImage image = read(file, boxW, boxH);
                mc.execute(() -> {
                    loading--;
                    p.loading = false;
                    if (gone || cache.get(file) != p) {   // もう要らない
                        if (image != null) image.close();
                    } else if (image == null) {
                        p.failed = true;
                    } else {
                        free(p);
                        p.boxW = boxW;
                        p.boxH = boxH;
                        p.w = image.getWidth();
                        p.h = image.getHeight();
                        p.texture = new DynamicTexture(() -> "cinema_gallery", image);
                    }
                });
            });
        }
        return p;
    }

    // 画像を読んで、枠 (boxW, boxH) より大きければ、比率を保って収まる大きさまで縮める
    private static NativeImage read(Path file, int boxW, int boxH) {
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            double k = Math.min((double) boxW / image.getWidth(), (double) boxH / image.getHeight());
            if (k >= 1) return image;
            try (image) {
                NativeImage small = new NativeImage(Math.max(1, (int) Math.round(image.getWidth() * k)),
                        Math.max(1, (int) Math.round(image.getHeight() * k)), false);
                image.resizeSubRectTo(0, 0, image.getWidth(), image.getHeight(), small);
                return small;
            }
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", file, ex);
            return null;
        }
    }

    // 使っていない画像を手放す(直前のフレームで描いたものは、残す)
    private void trim(Map<Path, Picture> cache, int keep) {
        Iterator<Picture> it = cache.values().iterator();
        while (cache.size() > keep && it.hasNext()) {
            Picture p = it.next();
            if (p.loading || p.used >= frame - 1) continue;
            free(p);
            it.remove();
        }
    }

    // 画像を、枠 (x, y, w, h) の中に、比率を保って描く。描いた範囲を返す
    private void drawPicture(GuiGraphicsExtractor g, Picture p, int x, int y, int w, int h, boolean checker) {
        if (p.texture == null) {
            Theme.textCentered(g, font, p.failed ? "?" : "...", x + w / 2, y + (h - Theme.textH()) / 2, Theme.TEXT_DIM);
            return;
        }
        double k = Math.min((double) w / p.w, (double) h / p.h);
        int dw = Math.max(1, (int) (p.w * k));
        int dh = Math.max(1, (int) (p.h * k));
        int dx = x + (w - dw) / 2;
        int dy = y + (h - dh) / 2;
        if (checker) {   // 透明な所(cut の画像)が分かるように、市松模様を敷く
            int cell = Math.max(6, Theme.u(10));
            for (int cy = 0; cy < dh; cy += cell) {
                for (int cx = 0; cx < dw; cx += cell) {
                    Theme.fill(g, dx + cx, dy + cy, dx + Math.min(dw, cx + cell), dy + Math.min(dh, cy + cell),
                            ((cx / cell + cy / cell) & 1) == 0 ? 0xFF3A3A3A : 0xFF4A4A4A);
                }
            }
        }
        ((GuiBlitInvoker) (Object) g).cinema$blit(RenderPipelines.GUI_TEXTURED, p.texture.getTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                dx, dy, dx + dw, dy + dh, 0f, 1f, 0f, 1f, -1);
    }

    // ---- 描画 ----
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.fill(g, 0, 0, width, height, 0xE6101014);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        frame++;
        trim(thumbs, KEEP);
        trim(fulls, 3);
        boolean modal = confirm.isOpen() || menu.isOpen();
        int mx = modal ? -1 : mouseX;   // メニューや確認の下は、ホバーを出さない
        int my = modal ? -1 : mouseY;
        super.extractRenderState(g, mx, my, delta);
        if (viewing >= 0 && viewing < shown.size()) {
            drawViewer(g);
            viewClose.extractRenderState(g, mouseX, mouseY, delta);   // 画像より手前に、もう一度描く
        } else {
            drawList(g, mx, my);
            if (!selected.isEmpty()) {
                Theme.text(g, font, Tr.get("cinema.ui.gallery.selected", selected.size()),
                        bodyX, copySelected.getY() + (copySelected.getHeight() - Theme.textH()) / 2, Theme.TEXT);
            }
            int side = folder.getHeight() * 3 / 4;
            int inset = (folder.getHeight() - side) / 2;
            GroupIcon.paint(g, folder.getX() + inset, folder.getY() + inset, side, Theme.TEXT, false);
            if (folder.isMouseOver(mx, my)) Tooltips.request(folder, Tr.get("cinema.ui.gallery.screenshots"));
        }
        if (!modal) Tooltips.draw(g, font, mouseX, mouseY, width, height);
        menu.extract(g, font, mouseX, mouseY);
        confirm.extract(g, width, height, mouseX, mouseY, delta);
    }

    private void drawList(GuiGraphicsExtractor g, int mx, int my) {
        int pad = bodyX;
        Theme.text(g, font, Tr.get("cinema.ui.gallery.title"), pad, pad + (search.getHeight() - Theme.textH()) / 2, Theme.ACCENT);
        Theme.text(g, font, Tr.get("cinema.ui.gallery.count", shown.size()),
                pad + Theme.textWidth(font, Tr.get("cinema.ui.gallery.title")) + Theme.u(8),
                pad + (search.getHeight() - Theme.textH()) / 2, Theme.TEXT_DIM);
        if (System.currentTimeMillis() < statusUntil) {   // タイトルの下の余白に出す
            Theme.text(g, font, status, pad, bodyY - Theme.textH() - 1, Theme.TEXT);
        }
        if (shown.isEmpty()) {
            Theme.textCentered(g, font, Tr.get(query.isBlank() ? "cinema.ui.gallery.empty" : "cinema.ui.gallery.nomatch"),
                    width / 2, bodyY + bodyH / 3, Theme.TEXT_DIM);
            return;
        }
        g.enableScissor(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH);
        int off = (int) scroll;
        int hover = indexAt(mx, my);
        for (Row row : rows) {
            int y = bodyY + row.y() - off;
            if (y + row.h() < bodyY || y > bodyY + bodyH) continue;   // 見えていない行は、描かない(読み込まない)
            if (row.header() != null) {
                Theme.text(g, font, row.header(), bodyX, y + Theme.u(3), Theme.TEXT);
                continue;
            }
            for (int i = 0; i < row.count(); i++) {
                int index = row.from() + i;
                Shot shot = shown.get(index);
                int x = bodyX + i * (cellW + gap);
                Theme.roundRect(g, x, y, cellW, cellH, index == hover ? Theme.SURFACE_HOVER : Theme.SURFACE);
                drawPicture(g, picture(thumbs, shot.file(), cellW - 4, imageH - 2), x + 2, y + 2, cellW - 4, imageH - 2, false);
                if (selectMode || selected.contains(shot.file())) drawMark(g, x, y, selected.contains(shot.file()));
                if (index == hover) Tooltips.request(shot, shot.name());   // ファイル名は、乗せたときだけ出す
            }
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            int[] bar = thumbRect();
            Theme.roundRect(g, bar[0], bodyY, bar[2], bodyH, Theme.SURFACE);
            Theme.roundRect(g, bar[0], bar[1], bar[2], bar[3], draggingBar ? Theme.ACCENT : Theme.BORDER);
        }
    }

    // 選択の印: 左上のチェック欄と、選んでいる画像の枠
    private void drawMark(GuiGraphicsExtractor g, int x, int y, boolean on) {
        int t = Math.max(1, Theme.u(2));
        if (on) {
            Theme.fill(g, x, y, x + cellW, y + t, Theme.ACCENT);
            Theme.fill(g, x, y + cellH - t, x + cellW, y + cellH, Theme.ACCENT);
            Theme.fill(g, x, y + t, x + t, y + cellH - t, Theme.ACCENT);
            Theme.fill(g, x + cellW - t, y + t, x + cellW, y + cellH - t, Theme.ACCENT);
        }
        int size = Theme.textH() + Theme.u(6);
        int bx = x + Theme.u(5);
        int by = y + Theme.u(5);
        Theme.roundRect(g, bx, by, size, size, on ? Theme.ACCENT : 0xB0000000);
        if (on) Theme.textCentered(g, font, "✔", bx + size / 2, by + (size - Theme.textH()) / 2, 0xFF000000);
    }

    private void drawViewer(GuiGraphicsExtractor g) {
        Shot shot = shown.get(viewing);
        int pad = Math.max(6, Theme.u(12));
        int foot = Theme.textH() * 2 + Theme.u(10);
        int top = pad + viewClose.getHeight() + Theme.u(4);   // ×ボタンの下から
        Picture full = picture(fulls, shot.file(), width - pad * 2, height - top - pad - foot);
        // 読み込みが終わるまでは、一覧用の画像を出しておく
        Picture small = thumbs.get(shot.file());
        if (full.texture == null && small != null) small.used = frame;
        Picture use = full.texture == null && small != null && small.texture != null ? small : full;
        drawPicture(g, use, pad, top, width - pad * 2, height - top - pad - foot, true);
        int y = height - pad - foot + Theme.u(6);
        Theme.textCentered(g, font, Theme.fit(font, shot.name(), width - pad * 2), width / 2, y, Theme.TEXT);
        Theme.textCentered(g, font, shot.when() + "   " + (viewing + 1) + " / " + shown.size() + "   "
                + Tr.get("cinema.ui.gallery.keys"), width / 2, y + Theme.textH() + Theme.u(2), Theme.TEXT_DIM);
    }

    // スクロールバーのつまみ { x, y, w, h }
    private int[] thumbRect() {
        int w = Math.max(3, Theme.u(5));
        int h = Math.max(Theme.u(20), (int) ((long) bodyH * bodyH / Math.max(1, contentH)));
        int y = bodyY + (int) ((bodyH - h) * scroll / Math.max(1, maxScroll()));
        return new int[] {bodyX + bodyW - w, y, w, h};
    }

    private int indexAt(double mx, double my) {
        if (mx < bodyX || mx >= bodyX + bodyW || my < bodyY || my >= bodyY + bodyH) return -1;
        for (Row row : rows) {
            int y = bodyY + row.y() - (int) scroll;
            if (row.header() != null || my < y || my >= y + row.h()) continue;
            int i = (int) ((mx - bodyX) / (cellW + gap));
            return i < row.count() && mx - bodyX - i * (cellW + gap) < cellW ? row.from() + i : -1;
        }
        return -1;
    }

    // ---- 操作 ----
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (confirm.isOpen()) return confirm.mouseClicked(event);
        if (menu.isOpen() && menu.mouseClicked(event)) return true;
        if (viewing >= 0) {   // 大きな表示: ×か右クリックで戻る。左クリックは、左半分で前、右半分で次
            if (viewClose.mouseClicked(event, doubleClick)) return true;
            if (Theme.isRightClick(event.button())) view(-1);
            else if (Theme.isClick(event.button())) step(event.x() < width / 2.0 ? -1 : 1);
            return true;
        }
        if (Theme.isRightClick(event.button())) {
            int index = indexAt(event.x(), event.y());
            if (index >= 0) {
                openMenu(shown.get(index), (int) event.x(), (int) event.y());
                return true;
            }
        }
        if (Theme.isClick(event.button())) {
            if (maxScroll() > 0 && event.x() >= thumbRect()[0] - Theme.u(3) && event.x() < bodyX + bodyW
                    && event.y() >= bodyY && event.y() < bodyY + bodyH) {
                draggingBar = true;
                scrollToBar(event.y());
                return true;
            }
            int index = indexAt(event.x(), event.y());
            if (index >= 0) {
                UiSounds.click();
                setFocused(null);   // 検索欄から外す(Ctrl+A・Delete を一覧で使えるように)
                if (selectMode || event.hasControlDownWithQuirk()) {
                    Path file = shown.get(index).file();
                    if (!selected.remove(file)) selected.add(file);
                    selectionChanged();
                } else {
                    view(index);
                }
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    // ---- 右クリックメニュー ----
    private void openMenu(Shot shot, int mx, int my) {
        UiSounds.tab();
        if (selected.size() > 1 && selected.contains(shot.file())) {   // 選んでいる画像の上: まとめて操作
            menu.open(font, lay, width, height, mx, my, List.of(
                    new ContextMenu.Entry(Tr.get("cinema.ui.gallery.open_folder"),
                            () -> LeftPanel.openFolder(shot.file().getParent()), false),
                    new ContextMenu.Entry(Tr.get("cinema.ui.gallery.copy.many", selected.size()),
                            this::copySelected, false),
                    ContextMenu.Entry.separator(),
                    new ContextMenu.Entry(Tr.get("cinema.ui.gallery.delete.many", selected.size()),
                            this::confirmDeleteSelected, true)));
            return;
        }
        menu.open(font, lay, width, height, mx, my, List.of(
                new ContextMenu.Entry(Tr.get("cinema.ui.gallery.open_folder"),
                        () -> LeftPanel.openFolder(shot.file().getParent()), false),
                new ContextMenu.Entry(Tr.get("cinema.ui.gallery.copy"), () -> copy(shot), false),
                ContextMenu.Entry.separator(),
                new ContextMenu.Entry(Tr.get("cinema.ui.delete"), () -> {
                    setFocused(null);
                    confirm.open(font, lay, width, height, Tr.get("cinema.ui.gallery.delete.confirm", shot.name()),
                            Tr.get("cinema.ui.delete"), () -> delete(List.of(shot)));
                }, true)));
    }

    private void showStatus(String text) {
        status = text;
        statusUntil = System.currentTimeMillis() + 3000;
    }

    private void copy(Shot shot) {
        showStatus(Tr.get("cinema.ui.gallery.copying"));
        ImageClipboard.copy(List.of(shot.file()), this::copied);
    }

    private void copied(ImageClipboard.Result result) {
        switch (result) {
            case IMAGE -> showStatus(Tr.get("cinema.ui.gallery.copied"));
            case FILES -> showStatus(Tr.get("cinema.ui.gallery.copied.files"));
            case PATH -> showStatus(Tr.get("cinema.ui.gallery.copied.path"));
            case FAILED -> showStatus(Tr.get("cinema.ui.gallery.copy.fail"));
        }
        if (result == ImageClipboard.Result.FAILED) UiSounds.deny();
        else UiSounds.success();
    }

    private void selectionChanged() {
        select.setSelected(selectMode);
        layout();   // 下のボタンの分、一覧の高さが変わる
    }

    // 選んでいる画像(表示順)
    private List<Shot> selectedShots() {
        return shown.stream().filter(s -> selected.contains(s.file())).toList();
    }

    private void copySelected() {
        List<Path> files = selectedShots().stream().map(Shot::file).toList();
        if (files.isEmpty()) return;
        showStatus(Tr.get("cinema.ui.gallery.copying"));
        ImageClipboard.copy(files, this::copied);
    }

    private void confirmDeleteSelected() {
        List<Shot> targets = selectedShots();
        if (targets.isEmpty()) return;
        setFocused(null);
        confirm.open(font, lay, width, height, Tr.get("cinema.ui.gallery.delete.confirm.many", targets.size()),
                Tr.get("cinema.ui.delete"), () -> delete(targets));
    }

    // ごみ箱へ移す。移せたものだけを、一覧から外す
    private void delete(List<Shot> targets) {
        showStatus(Tr.get("cinema.ui.gallery.deleting"));
        TrashBin.move(targets.stream().map(Shot::file).toList(), left -> {
            removeEmptyFolders(targets);
            if (gone) return;   // もう画面を閉じた
            for (Shot shot : targets) {
                if (!left.contains(shot.file())) forget(shot);
            }
            sessions.removeIf(s -> s.shots().isEmpty());
            layout();   // スクロール位置は保つ
            if (viewing >= shown.size()) view(-1);
            if (left.isEmpty()) {
                showStatus(Tr.get("cinema.ui.gallery.deleted", targets.size()));
                UiSounds.success();
            } else {
                showStatus(Tr.get("cinema.ui.gallery.delete.fail"));
                UiSounds.deny();
            }
        });
    }

    // 画像がなくなった撮影のフォルダを消す。ほかのファイル(PSD・failures.txt など)が残っていれば、消さない
    private static void removeEmptyFolders(List<Shot> targets) {
        Path root = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("cinema");
        Set<Path> folders = new LinkedHashSet<>();
        for (Shot shot : targets) folders.add(shot.file().getParent());
        folders.remove(root);
        for (Path folder : folders) {
            try {
                Files.deleteIfExists(folder);   // 空のときだけ消える
            } catch (java.nio.file.DirectoryNotEmptyException ignored) {
                // まだ中身がある
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not remove the folder {}", folder, ex);
            }
        }
    }

    private void forget(Shot shot) {
        for (Session s : sessions) s.shots().remove(shot);
        Picture thumb = thumbs.remove(shot.file());
        if (thumb != null) free(thumb);
        Picture full = fulls.remove(shot.file());
        if (full != null) free(full);
        selected.remove(shot.file());
    }

    private void openScreenshots() {
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not create {}", dir, ex);
        }
        LeftPanel.openFolder(dir);
    }

    private void scrollToBar(double my) {
        int h = thumbRect()[3];
        scroll = Math.clamp((my - bodyY - h / 2.0) / Math.max(1, bodyH - h) * maxScroll(), 0, maxScroll());
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingBar) {
            scrollToBar(event.y());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingBar = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (confirm.isOpen()) return true;
        menu.close();
        if (viewing >= 0) {
            if (sy != 0) step(sy > 0 ? -1 : 1);
        } else {
            scroll = Math.clamp(scroll - sy * (cellH + gap) / 2.0, 0, maxScroll());
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (confirm.isOpen()) return confirm.keyPressed(event);
        if (menu.isOpen() && event.isEscape()) {
            menu.close();
            return true;
        }
        if (viewing >= 0) {
            if (event.isEscape()) view(-1);
            else if (event.isLeft()) step(-1);
            else if (event.isRight()) step(1);
            return true;
        }
        if (event.isEscape() && (selectMode || !selected.isEmpty())) {   // まず選択をやめる
            selectMode = false;
            selected.clear();
            selectionChanged();
            return true;
        }
        if (getFocused() != search) {
            if (event.isSelectAll()) {
                for (Shot shot : shown) selected.add(shot.file());
                selectionChanged();
                return true;
            }
            if (event.isCopy() && !selected.isEmpty()) {
                copySelected();
                return true;
            }
            if (event.input() == InputConstants.KEY_DELETE && !selected.isEmpty()) {
                confirmDeleteSelected();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private void view(int index) {
        viewing = index;
        showWidgets();
    }

    private void step(int direction) {
        if (!shown.isEmpty()) viewing = Math.floorMod(viewing + direction, shown.size());
    }
}
