package net.kztmc.mc.cinema.ui.panel.gallery;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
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
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * The gallery of exported images in screenshots/cinema/, grouped by capture with the newest first.
 * Info such as the camera, the cut and the shader comes from the file names.
 * Only visible images are loaded, in the background, and shrunk to their exact size on the screen.
 */
public class GalleryScreen extends Screen {
    private static final DateTimeFormatter FOLDER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss");
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    public static final int SIZE_MIN = 50, SIZE_MAX = 200;
    public static int thumbSize = 100;            // Size of the images in the list in %. Saved in UiSettings
    private static final int KEEP = 96;           // How many list images to keep
    private static final int LOADS = 2;           // How many to load at the same time

    // File names given by ScreenshotBatch
    private static final Pattern NAME = Pattern.compile("camera(\\d+)_(.+?)(?:_(terrain|sky|full|npc\\d+_.+))?\\.png");

    /** title, sub: the two lines below the image. clear: has a transparent background */
    private record Shot(Path file, String name, String when, String title, String sub, boolean clear) {
        static Shot of(Path file, String when) {
            String name = file.getFileName().toString();
            Matcher m = NAME.matcher(name);
            if (!m.matches()) return new Shot(file, name, when, name, "", false);
            String title = Tr.get("cinema.ui.npc.camera") + " " + m.group(1);
            String part = m.group(3);
            boolean npc = part != null && part.startsWith("npc");
            if (npc) title += "  " + part.substring(part.indexOf('_') + 1);
            else if (part != null) title += "  " + Tr.get("cinema.ui.output.layer." + part);
            return new Shot(file, name, when, title, m.group(2), npc || "terrain".equals(part));
        }
    }
    private record Session(LocalDateTime time, String label, List<Shot> shots) {}
    /** Either a heading (header != null) or a row of images. Both cover count images starting at from */
    private record Row(int y, int h, String header, int from, int count) {}

    private static final class Picture {
        DynamicTexture texture;
        int w, h;
        boolean loading, failed;
        long used;
        int boxW, boxH;   // Pixel size of the frame when it was loaded
    }

    private final Screen parent;
    private final List<Session> sessions = new ArrayList<>();
    private final List<Shot> shown = new ArrayList<>();   // The filtered images in display order
    private final List<Row> rows = new ArrayList<>();
    private final Map<Path, Picture> thumbs = new HashMap<>();
    private final Map<Path, Picture> fulls = new HashMap<>();
    private ModernTextField search;
    private ModernButton close;
    private ModernButton viewClose;
    private ModernButton viewCopy, viewFolder, viewDelete;
    private ModernSlider size;
    private ModernButton folder;
    private final ContextMenu menu = new ContextMenu();
    private final ConfirmDialog confirm = new ConfirmDialog();
    private final Set<Path> selected = new LinkedHashSet<>();   // Only contains visible images
    private boolean selectMode;   // While on, a plain click selects
    private ModernButton select, copySelected, deleteSelected, clearSelected;
    private Layout lay;
    private String status = "";    // Result of copying or deleting, shown for a moment
    private long statusUntil;
    private String query = "";
    private int barH, bodyX, bodyY, bodyW, bodyH, cellW, cellH, imageH, gap, contentH;
    private double scroll;
    private boolean draggingBar;
    private int viewing = -1;   // Index in shown for the large view, -1 = list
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
        return parent != null && parent.isPauseScreen();   // Stay paused if it was opened from the pause menu
    }

    @Override
    public void onClose() {
        if (confirm.isOpen() || menu.isOpen()) {
            confirm.close();
            menu.close();
            return;
        }
        if (viewing >= 0) {   // Go back to the list first
            view(-1);
            return;
        }
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public void removed() {
        UiSettings.save();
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

    private void scan() {
        long start = System.nanoTime();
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
                        .shots().add(Shot.of(file, label));
            }
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list {}", root, ex);
        }
        sessions.addAll(found.values());
        sessions.sort(Comparator.comparing(Session::time).reversed());
        for (Session s : sessions) s.shots().sort(Comparator.comparing(Shot::name));
        Dev.log("Gallery", "found {} captures in {} ms", sessions.size(), Dev.ms(start));
    }

    // From the folder name, which is when the capture started, or else from the file time
    private static LocalDateTime timeOf(Path root, Path file) {
        Path dir = file.getParent();
        if (!dir.equals(root)) {
            try {
                return LocalDateTime.parse(dir.getFileName().toString(), FOLDER);
            } catch (DateTimeParseException ignored) {
                // The folder was renamed
            }
        }
        long millis = 0;
        try {
            millis = Files.getLastModifiedTime(file).toMillis();
        } catch (IOException ignored) {
            // Unreadable: treat it as the oldest
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).withNano(0);
    }

    @Override
    protected void init() {
        int pad = pad();
        int small = Math.max(2, Theme.u(6));
        barH = Math.max(Theme.u(24), 18);
        lay = Layout.of(width, height);
        menu.close();
        confirm.reposition(font, lay, width, height);

        int right = width - pad;
        int closeW = buttonW("cinema.ui.settings.close");
        close = addRenderableWidget(new ModernButton(right - closeW, small, closeW, barH,
                Tr.get("cinema.ui.settings.close"), ModernButton.Style.GHOST, this::onClose));
        right -= closeW + small;
        int folderW = barH;
        folder = addRenderableWidget(new ModernButton(right - folderW, small, folderW, barH,
                "", ModernButton.Style.GHOST, this::openScreenshots));
        right -= folderW + small;
        int selectW = buttonW("cinema.ui.gallery.select");
        select = addRenderableWidget(new ModernButton(right - selectW, small, selectW, barH,
                Tr.get("cinema.ui.gallery.select"), ModernButton.Style.DEFAULT, () -> {
                    selectMode = !selectMode;
                    if (!selectMode) selected.clear();
                    selectionChanged();
                }));
        select.setSelected(selectMode);
        right -= selectW + small;
        int sizeW = Theme.u(96);
        int room = right - pad - Theme.u(120) - sizeW - small;
        int searchW = Math.clamp(room, Theme.u(60), Theme.u(200));
        search = new ModernTextField(right - searchW, small, searchW, barH);
        search.setMaxLength(60);
        search.setHint(Tr.get("cinema.ui.gallery.search"));
        search.setValue(query);
        search.setOnChange(s -> {
            query = s;
            scroll = 0;
            layout();
        });
        addRenderableWidget(search);
        right -= searchW + small;
        size = addRenderableWidget(new ModernSlider(right - sizeW, small, sizeW, barH,
                Tr.get("cinema.ui.gallery.size"), "%", SIZE_MIN, SIZE_MAX, 10, thumbSize, v -> {
                    thumbSize = (int) v;
                    layout();
                }));
        size.setDefault(100);

        // Shown at the bottom only while something is selected
        int actionY = height - small - barH;
        right = width - pad;
        int clearW = buttonW("cinema.ui.gallery.deselect");
        clearSelected = addRenderableWidget(new ModernButton(right - clearW, actionY, clearW, barH,
                Tr.get("cinema.ui.gallery.deselect"), ModernButton.Style.GHOST, () -> {
                    selected.clear();
                    selectionChanged();
                }));
        right -= clearW + small;
        int deleteW = buttonW("cinema.ui.delete");
        deleteSelected = addRenderableWidget(new ModernButton(right - deleteW, actionY, deleteW, barH,
                Tr.get("cinema.ui.delete"), ModernButton.Style.DANGER, this::confirmDeleteSelected));
        right -= deleteW + small;
        int copyW = buttonW("cinema.ui.gallery.copy");
        copySelected = addRenderableWidget(new ModernButton(right - copyW, actionY, copyW, barH,
                Tr.get("cinema.ui.gallery.copy"), ModernButton.Style.PRIMARY, this::copySelected));

        right = width - pad;
        viewClose = addRenderableWidget(new ModernButton(right - barH, small, barH, barH,
                "×", ModernButton.Style.GHOST, () -> view(-1)));
        right -= barH + small;
        viewDelete = addRenderableWidget(new ModernButton(right - deleteW, small, deleteW, barH,
                Tr.get("cinema.ui.delete"), ModernButton.Style.DANGER, () -> confirmDelete(shown.get(viewing))));
        right -= deleteW + small;
        int openW = buttonW("cinema.ui.gallery.open_folder");
        viewFolder = addRenderableWidget(new ModernButton(right - openW, small, openW, barH,
                Tr.get("cinema.ui.gallery.open_folder"), ModernButton.Style.GHOST,
                () -> LeftPanel.openFolder(shown.get(viewing).file().getParent())));
        right -= openW + small;
        viewCopy = addRenderableWidget(new ModernButton(right - copyW, small, copyW, barH,
                Tr.get("cinema.ui.gallery.copy"), ModernButton.Style.PRIMARY, () -> copy(shown.get(viewing))));

        bodyX = pad;
        bodyY = barH + small * 2 + Theme.u(4);
        bodyW = width - pad * 2;
        layout();
        showWidgets();
    }

    private static int pad() {
        return Math.max(6, Theme.u(12));
    }

    private int buttonW(String key) {
        return Math.max(Theme.u(48), Theme.textWidth(font, Tr.get(key)) + Theme.u(18));
    }

    private int stripH() {
        return barH + Math.max(2, Theme.u(6)) * 2;
    }

    private void layout() {
        gap = Math.max(3, Theme.u(8));
        int barW = Math.max(3, Theme.u(5));
        int room = bodyW - barW - gap;
        int columns = Math.max(1, (room + gap) / (Math.max(Theme.u(150), 96) * thumbSize / 100 + gap));
        cellW = (room - gap * (columns - 1)) / columns;
        imageH = cellW * 9 / 16;
        cellH = imageH + captionH();
        int headerH = Theme.textH() + Theme.u(16);

        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        shown.clear();
        rows.clear();
        int y = 0;
        for (Session s : sessions) {
            int from = shown.size();
            for (Shot shot : s.shots()) {
                String text = (shot.when() + " " + s.label() + " " + shot.title() + " " + shot.name()).toLowerCase(Locale.ROOT);
                boolean match = true;
                for (String w : words) match &= text.contains(w);
                if (match) shown.add(shot);
            }
            int count = shown.size() - from;
            if (count == 0) continue;
            rows.add(new Row(y, headerH, dateLabel(s.time()), from, count));
            y += headerH;
            for (int i = 0; i < count; i += columns) {
                rows.add(new Row(y, cellH, null, from + i, Math.min(columns, count - i)));
                y += cellH + gap;
            }
            y += gap;
        }
        contentH = y;
        // Deselect images that the filter hides, so they cannot be deleted by accident
        Set<Path> visible = new HashSet<>();
        for (Shot shot : shown) visible.add(shot.file());
        selected.retainAll(visible);
        bodyH = height - bodyY - (selected.isEmpty() ? Theme.u(6) : stripH());
        showWidgets();
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    /** Only one line for small images */
    private int captionH() {
        return captionLines() * (Theme.textH() + Theme.u(3)) + Theme.u(6);
    }

    private int captionLines() {
        return cellW < Theme.u(100) ? 1 : 2;
    }

    /** Today and yesterday in words, others with the date and weekday, plus the year if it is an earlier one */
    private static String dateLabel(LocalDateTime time) {
        LocalDate today = LocalDate.now();
        LocalDate day = time.toLocalDate();
        String clock = time.format(DateTimeFormatter.ofPattern("HH:mm"));
        if (day.equals(today)) return Tr.get("cinema.ui.gallery.today") + "  " + clock;
        if (day.equals(today.minusDays(1))) return Tr.get("cinema.ui.gallery.yesterday") + "  " + clock;
        boolean ja = Minecraft.getInstance().getLanguageManager().getSelected().startsWith("ja");
        String pattern = ja ? "M月d日(E)" : "EEE, MMM d";
        if (day.getYear() != today.getYear()) pattern = ja ? "yyyy年" + pattern : pattern + ", yyyy";
        return day.format(DateTimeFormatter.ofPattern(pattern, ja ? Locale.JAPANESE : Locale.ENGLISH)) + "  " + clock;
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
        viewClose.visible = viewCopy.visible = viewFolder.visible = viewDelete.visible = !list;
    }

    // w, h: size of the frame in GUI units. The image is shrunk to its real pixels and loaded again if that changes, with the old
    // one shown meanwhile
    private Picture picture(Map<Path, Picture> cache, Path file, int w, int h) {
        Picture p = cache.computeIfAbsent(file, k -> new Picture());
        p.used = frame;
        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        int boxW = ((int) Math.ceil(w * scale) + 15) / 16 * 16;   // In steps of 16, so small changes do not reload it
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
                    if (gone || cache.get(file) != p) {   // No longer needed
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

    // Shrinks the image to fit the box if it is larger, keeping the ratio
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

    // Frees unused images, except those drawn in the last frame
    private void trim(Map<Path, Picture> cache, int keep) {
        Iterator<Picture> it = cache.values().iterator();
        while (cache.size() > keep && it.hasNext()) {
            Picture p = it.next();
            if (p.loading || p.used >= frame - 1) continue;
            free(p);
            it.remove();
        }
    }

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
        if (checker) {   // A checkerboard shows transparent areas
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

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.fill(g, 0, 0, width, height, 0xF0101014);
        strip(g, 0, true);
        if (viewing < 0 && !selected.isEmpty()) strip(g, height - stripH(), false);
        // Text alone does not look like a button, so add a background
        for (var b : new AbstractWidget[] {close, folder, select, size, clearSelected, viewFolder, viewClose}) {
            if (b != null && b.visible) Theme.roundRect(g, b.getX(), b.getY(), b.getWidth(), b.getHeight(), Theme.SECTION_CARD);
        }
    }

    private void strip(GuiGraphicsExtractor g, int y, boolean top) {
        Theme.fill(g, 0, y, width, y + stripH(), Theme.PANEL);
        int line = top ? y + stripH() - 1 : y;
        Theme.fill(g, 0, line, width, line + 1, Theme.PANEL_BORDER);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        frame++;
        trim(thumbs, KEEP);
        trim(fulls, 3);
        boolean modal = confirm.isOpen() || menu.isOpen();
        int mx = modal ? -1 : mouseX;   // No hover below a menu or dialog
        int my = modal ? -1 : mouseY;
        super.extractRenderState(g, mx, my, delta);
        if (viewing >= 0 && viewing < shown.size()) {
            drawViewer(g, mx, my);
        } else {
            drawList(g, mx, my);
            if (!selected.isEmpty()) {
                Theme.text(g, font, Tr.get("cinema.ui.gallery.selected", selected.size()),
                        bodyX, copySelected.getY() + (copySelected.getHeight() - Theme.textH()) / 2, Theme.TEXT_TITLE);
            }
            int side = folder.getHeight() / 2;
            int inset = (folder.getHeight() - side) / 2;
            GroupIcon.paint(g, folder.getX() + inset, folder.getY() + inset, side, Theme.TEXT, false);
            if (folder.isMouseOver(mx, my)) Tooltips.request(folder, Tr.get("cinema.ui.gallery.screenshots"));
        }
        drawStatus(g);
        if (!modal) Tooltips.draw(g, font, mouseX, mouseY, width, height);
        menu.extract(g, font, mouseX, mouseY);
        confirm.extract(g, width, height, mouseX, mouseY, delta);
    }

    private void drawList(GuiGraphicsExtractor g, int mx, int my) {
        int titleY = search.getY() + (barH - Theme.textH()) / 2;
        String title = Tr.get("cinema.ui.gallery.title");
        Theme.text(g, font, title, bodyX, titleY, Theme.TEXT_TITLE);
        Theme.text(g, font, Tr.get("cinema.ui.gallery.count", shown.size()),
                bodyX + Theme.textWidth(font, title) + Theme.u(8), titleY, Theme.TEXT_DIM);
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
            if (y + row.h() < bodyY || y > bodyY + bodyH) continue;   // Skip hidden rows, so their images are not loaded
            if (row.header() != null) {
                drawHeader(g, row, y, mx, my);
                continue;
            }
            for (int i = 0; i < row.count(); i++) {
                int index = row.from() + i;
                Shot shot = shown.get(index);
                int x = bodyX + i * (cellW + gap);
                boolean on = selected.contains(shot.file());
                Theme.roundRect(g, x, y, cellW, cellH, index == hover ? 0x38FFFFFF : 0x18FFFFFF);
                Theme.fill(g, x + 2, y + 2, x + cellW - 2, y + imageH, 0xFF08090B);   // Background for images with another ratio
                drawPicture(g, picture(thumbs, shot.file(), cellW - 4, imageH - 2), x + 2, y + 2, cellW - 4, imageH - 2, shot.clear());
                int tx = x + Theme.u(5);
                int tw = cellW - Theme.u(10);
                int ty = y + imageH + Theme.u(5);
                Theme.text(g, font, Theme.fit(font, shot.title(), tw), tx, ty, index == hover || on ? Theme.TEXT_TITLE : Theme.TEXT);
                if (captionLines() > 1) {
                    Theme.text(g, font, Theme.fit(font, shot.sub(), tw), tx, ty + Theme.textH() + Theme.u(3), Theme.TEXT_DIM);
                }
                if (on) frame(g, x, y, cellW, cellH, Math.max(1, Theme.u(2)), Theme.ACCENT);
                else if (index == hover) frame(g, x, y, cellW, cellH, 1, Theme.ACCENT);
                if (selectMode || on) drawMark(g, x, y, on);
                if (index == hover) Tooltips.request(shot, shot.name());
            }
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            int[] bar = thumbRect();
            Theme.roundRect(g, bar[0], bodyY, bar[2], bodyH, Theme.SURFACE);
            Theme.roundRect(g, bar[0], bar[1], bar[2], bar[3], draggingBar ? Theme.ACCENT : Theme.BORDER);
        }
    }

    /** Date, count and a line, with a link on the right that selects the whole capture */
    private void drawHeader(GuiGraphicsExtractor g, Row row, int y, int mx, int my) {
        int ty = y + row.h() - Theme.textH() - Theme.u(6);
        Theme.text(g, font, row.header(), bodyX, ty, Theme.TEXT_TITLE);
        int x = bodyX + Theme.textWidth(font, row.header()) + Theme.u(8);
        String count = Tr.get("cinema.ui.gallery.count", row.count());
        Theme.text(g, font, count, x, ty, Theme.TEXT_DIM);
        x += Theme.textWidth(font, count) + Theme.u(8);
        int left = headerButtonX(row);
        boolean hover = overHeaderButton(row, mx, my);
        Theme.text(g, font, headerButton(row), left, ty, hover ? Theme.ACCENT : Theme.TEXT_LABEL);
        int line = ty + Theme.textH() / 2;
        if (left - Theme.u(8) > x) Theme.fill(g, x, line, left - Theme.u(8), line + 1, Theme.PANEL_BORDER);
    }

    private boolean allSelected(Row row) {
        for (int i = 0; i < row.count(); i++) {
            if (!selected.contains(shown.get(row.from() + i).file())) return false;
        }
        return true;
    }

    private String headerButton(Row row) {
        return Tr.get(allSelected(row) ? "cinema.ui.gallery.deselect" : "cinema.ui.gallery.select.session");
    }

    private int headerButtonX(Row row) {
        return bodyX + bodyW - Math.max(3, Theme.u(5)) - gap - Theme.textWidth(font, headerButton(row));
    }

    private boolean overHeaderButton(Row row, double mx, double my) {
        int y = bodyY + row.y() - (int) scroll;
        return my >= bodyY && my < bodyY + bodyH && my >= y && my < y + row.h()
                && mx >= headerButtonX(row) - Theme.u(4) && mx < bodyX + bodyW - Math.max(3, Theme.u(5)) - gap / 2;
    }

    private static void frame(GuiGraphicsExtractor g, int x, int y, int w, int h, int t, int color) {
        Theme.fill(g, x, y, x + w, y + t, color);
        Theme.fill(g, x, y + h - t, x + w, y + h, color);
        Theme.fill(g, x, y + t, x + t, y + h - t, color);
        Theme.fill(g, x + w - t, y + t, x + w, y + h - t, color);
    }

    private void drawMark(GuiGraphicsExtractor g, int x, int y, boolean on) {
        int size = Theme.textH() + Theme.u(6);
        int bx = x + Theme.u(6);
        int by = y + Theme.u(6);
        Theme.roundRect(g, bx, by, size, size, on ? Theme.ACCENT : 0xB0000000);
        if (on) Theme.textCentered(g, font, "✔", bx + size / 2, by + (size - Theme.textH()) / 2, 0xFFFFFFFF);
        else frame(g, bx, by, size, size, 1, 0xC0FFFFFF);
    }

    private void drawStatus(GuiGraphicsExtractor g) {
        if (System.currentTimeMillis() >= statusUntil) return;
        int w = Theme.textWidth(font, status) + Theme.u(24);
        int h = Theme.textH() + Theme.u(14);
        int x = (width - w) / 2;
        int y = height - stripH() - h - Theme.u(8);
        Theme.panel(g, x, y, w, h);
        Theme.textCentered(g, font, status, width / 2, y + (h - Theme.textH()) / 2, Theme.TEXT_TITLE);
    }

    // ---- Large view ----
    private int filmH() {
        return Math.max(Theme.u(44), 24);
    }

    private int filmW() {
        return filmH() * 16 / 9;
    }

    /** {first index, count, x} of the strip at the bottom */
    private int[] film() {
        int step = filmW() + Theme.u(4);
        int count = Math.min(shown.size(), Math.max(1, (width - pad() * 2 + Theme.u(4)) / step));
        int from = Math.clamp(viewing - count / 2, 0, shown.size() - count);
        return new int[] {from, count, (width - count * step + Theme.u(4)) / 2};
    }

    private int filmY() {
        return height - Theme.u(8) - filmH();
    }

    /** Index of the clicked image in the strip, or -1 */
    private int filmAt(double mx, double my) {
        if (my < filmY() || my >= filmY() + filmH()) return -1;
        int[] f = film();
        int step = filmW() + Theme.u(4);
        int i = (int) Math.floor((mx - f[2]) / step);
        return i >= 0 && i < f[1] && mx - f[2] - i * step < filmW() ? f[0] + i : -1;
    }

    private void drawViewer(GuiGraphicsExtractor g, int mx, int my) {
        Shot shot = shown.get(viewing);
        int pad = pad();
        int room = viewCopy.getX() - pad * 2;
        int ty = viewClose.getY() + (barH - Theme.textH() * 2 - Theme.u(3)) / 2;
        String place = (viewing + 1) + " / " + shown.size();
        String title = Theme.fit(font, shot.title(), room - Theme.textWidth(font, place) - Theme.u(8));
        Theme.text(g, font, title, pad, ty, Theme.TEXT_TITLE);
        Theme.text(g, font, place, pad + Theme.textWidth(font, title) + Theme.u(8), ty, Theme.TEXT_DIM);
        Theme.text(g, font, Theme.fit(font, shot.when() + (shot.sub().isEmpty() ? "" : "   " + shot.sub()), room), pad,
                ty + Theme.textH() + Theme.u(3), Theme.TEXT_DIM);

        int top = stripH() + Theme.u(8);
        int side = arrowW() + Theme.u(8);
        int h = filmY() - Theme.u(8) - top;
        Picture full = picture(fulls, shot.file(), width - side * 2, h);
        // Show the list image until the large one has loaded
        Picture small = thumbs.get(shot.file());
        if (full.texture == null && small != null) small.used = frame;
        Picture use = full.texture == null && small != null && small.texture != null ? small : full;
        drawPicture(g, use, side, top, width - side * 2, h, true);

        if (shown.size() > 1) {   // Clicking the left or right half works the same
            boolean over = my >= top && my < filmY() - Theme.u(4);
            drawArrow(g, 0, top, h, true, over && mx >= 0 && mx < width / 2);
            drawArrow(g, width - arrowW(), top, h, false, over && mx >= width / 2);
        }

        int[] f = film();
        int hover = filmAt(mx, my);
        for (int i = 0; i < f[1]; i++) {
            int index = f[0] + i;
            int x = f[2] + i * (filmW() + Theme.u(4));
            Theme.fill(g, x, filmY(), x + filmW(), filmY() + filmH(), 0xFF08090B);
            Picture p = picture(thumbs, shown.get(index).file(), cellW - 4, imageH - 2);   // Same size as in the list, so it is not loaded again
            drawPicture(g, p, x, filmY(), filmW(), filmH(), false);
            if (index == viewing) frame(g, x, filmY(), filmW(), filmH(), Math.max(1, Theme.u(2)), Theme.ACCENT);
            else if (index != hover) Theme.fill(g, x, filmY(), x + filmW(), filmY() + filmH(), 0x80000000);
        }
    }

    private int arrowW() {
        return Math.max(Theme.u(26), 14);
    }

    private void drawArrow(GuiGraphicsExtractor g, int x, int y, int h, boolean left, boolean hover) {
        int w = arrowW();
        if (hover) Theme.roundRect(g, x + Theme.u(3), y, w - Theme.u(6), h, 0x18FFFFFF);
        int n = Math.max(3, Theme.u(6));
        int cx = x + w / 2 - n / 2;
        int cy = y + h / 2;
        int t = Math.max(1, Theme.u(2));
        for (int i = 0; i < n; i++) {
            int px = cx + (left ? i : n - 1 - i);
            int color = hover ? Theme.TEXT_TITLE : Theme.TEXT_DIM;
            Theme.fill(g, px, cy - i - t / 2, px + t, cy - i + t - t / 2, color);
            Theme.fill(g, px, cy + i - t / 2, px + t, cy + i + t - t / 2, color);
        }
    }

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

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (confirm.isOpen()) return confirm.mouseClicked(event);
        if (menu.isOpen() && menu.mouseClicked(event)) return true;
        if (viewing >= 0) {   // Close or right-click goes back. The left half shows the previous image, the right half the next one
            for (ModernButton b : List.of(viewClose, viewCopy, viewFolder, viewDelete)) {
                if (b.mouseClicked(event, doubleClick)) return true;
            }
            if (Theme.isRightClick(event.button())) {
                view(-1);
            } else if (Theme.isClick(event.button())) {
                int picked = filmAt(event.x(), event.y());
                if (picked >= 0) viewing = picked;
                else if (event.y() >= stripH() && event.y() < filmY()) step(event.x() < width / 2.0 ? -1 : 1);
            }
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
            for (Row row : rows) {
                if (row.header() == null || !overHeaderButton(row, event.x(), event.y())) continue;
                UiSounds.click();
                setFocused(null);
                boolean all = allSelected(row);
                for (int i = 0; i < row.count(); i++) {
                    Path file = shown.get(row.from() + i).file();
                    if (all) selected.remove(file);
                    else selected.add(file);
                }
                selectionChanged();
                return true;
            }
            int index = indexAt(event.x(), event.y());
            if (index >= 0) {
                UiSounds.click();
                setFocused(null);   // Leave the search field, so that Ctrl+A and Delete work on the list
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

    private void openMenu(Shot shot, int mx, int my) {
        UiSounds.tab();
        if (selected.size() > 1 && selected.contains(shot.file())) {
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
                new ContextMenu.Entry(Tr.get("cinema.ui.delete"), () -> confirmDelete(shot), true)));
    }

    private void confirmDelete(Shot shot) {
        setFocused(null);
        confirm.open(font, lay, width, height, Tr.get("cinema.ui.gallery.delete.confirm", shot.name()),
                Tr.get("cinema.ui.delete"), () -> delete(List.of(shot)));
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
        layout();   // The buttons at the bottom change the height of the list
    }

    // In display order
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

    // Moves them to the trash and removes only those that were moved from the list
    private void delete(List<Shot> targets) {
        showStatus(Tr.get("cinema.ui.gallery.deleting"));
        TrashBin.move(targets.stream().map(Shot::file).toList(), left -> {
            removeEmptyFolders(targets);
            if (gone) return;   // The screen was closed meanwhile
            for (Shot shot : targets) {
                if (!left.contains(shot.file())) forget(shot);
            }
            sessions.removeIf(s -> s.shots().isEmpty());
            layout();   // Keeps the scroll position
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

    // Deletes capture folders without images, unless other files such as a PSD or failures.txt remain
    private static void removeEmptyFolders(List<Shot> targets) {
        Path root = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("cinema");
        Set<Path> folders = new LinkedHashSet<>();
        for (Shot shot : targets) folders.add(shot.file().getParent());
        folders.remove(root);
        for (Path folder : folders) {
            try {
                Files.deleteIfExists(folder);   // Only works if it is empty
            } catch (DirectoryNotEmptyException ignored) {
                // Not empty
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
            else if (event.isCopy()) copy(shown.get(viewing));
            else if (event.input() == InputConstants.KEY_DELETE) confirmDelete(shown.get(viewing));
            return true;
        }
        if (event.isEscape() && (selectMode || !selected.isEmpty())) {   // Leave the selection first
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
