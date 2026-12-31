package net.kztmc.mc.cinema.ui.panel;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.mcp.Mcp;
import net.kztmc.mc.cinema.ui.core.TextWrap;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernCheckbox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * How to connect AI apps through MCP: a switch at the top, the apps on the left and the steps of the selected app on the right.
 * The text is in assets/cinema/mcp_guide/<language>.txt:
 * "@ name|note" = an app, up to the next "@"
 * "1. text" = a numbered card
 * "# text" = a card without a number
 * "= label|value" = a value with a copy button
 * "+ label|value" = only a copy button
 * "& value" = the whole value in a box, for json. The "cinema" part is highlighted
 * anything else = a note
 * {path} {json} {entry} {command} {codex} are replaced with their values
 */
public class McpGuideScreen extends Screen {
    private static final long COPIED_MS = 1500;
    private static int selected;   // The app shown last

    private record Page(String name, String sub, List<String> body) {}

    /** One line in a card. y is relative to the top of the content */
    private record TextLine(String text, int x, int y, int color) {}
    private record Field(String label, String value, int y) {}
    private record Code(int x, int y, int w, int h) {}
    private record Copy(ModernButton button, String label, int y) {}
    private record Card(int number, int y, int h) {}

    private final Screen parent;
    private final List<Page> pages = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final List<TextLine> texts = new ArrayList<>();
    private final List<Field> fields = new ArrayList<>();
    private final List<Code> codes = new ArrayList<>();
    private final List<Copy> copies = new ArrayList<>();

    private int panelX, panelY, panelW, panelH, pad, gap, lineH, rowH;
    private int sideW, itemH, headY, top, bottom, bodyX, bodyW, labelW, copyW, cardX, cardIn;
    private int scroll, maxScroll;
    private Copy copied;
    private long copiedAt;

    public McpGuideScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.mcp.title")));
        this.parent = parent;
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
        pad = Math.max(4, Theme.u(12));
        gap = Math.max(2, Theme.u(5));
        lineH = Theme.textH() + Math.max(2, Theme.u(4));
        rowH = Theme.textH() + Math.max(4, Theme.u(9));
        int btnH = Math.max(Theme.u(22), 16);
        panelW = Math.min(width - Theme.u(20), Theme.u(600));
        panelH = Math.min(height - Theme.u(16), Theme.u(430));
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        sideW = Math.min(Theme.u(130), panelW / 3);
        headY = panelY + pad + lineH + gap;
        top = headY + btnH + gap * 2;
        bottom = panelY + panelH - pad - btnH - gap * 2;
        bodyX = panelX + pad + sideW + gap * 2;
        bodyW = panelX + panelW - pad - bodyX;

        // The settings can only be copied while it is on
        addRenderableWidget(new ModernCheckbox(panelX + pad, headY, sideW, btnH,
                Tr.get("cinema.ui.settings.mcp"), Mcp.enabled(), on -> {
            Mcp.setEnabled(on);
            if (on && !Mcp.running()) UiSounds.deny();
            rebuildWidgets();
        }));

        // The labels have two lines, so they are drawn on top of the buttons
        loadPages();
        selected = Math.clamp(selected, 0, pages.size() - 1);
        int n = pages.size();
        itemH = Math.min(Theme.u(34), (bottom - top - gap * (n - 1)) / n);
        for (int i = 0; i < n; i++) {
            int index = i;
            addRenderableWidget(new ModernButton(panelX + pad, top + i * (itemH + gap), sideW, itemH, "",
                    ModernButton.Style.DEFAULT, () -> {
                selected = index;
                scroll = 0;
                rebuildWidgets();
            }).setSelected(i == selected));
        }

        int closeW = Math.min(Theme.u(120), panelW - pad * 2);
        addRenderableWidget(new ModernButton(panelX + (panelW - closeW) / 2, panelY + panelH - pad - btnH, closeW, btnH,
                Tr.get("cinema.ui.brand.close"), ModernButton.Style.DEFAULT, this::onClose));

        layoutBody(pages.get(selected).body());
    }

    private void loadPages() {
        pages.clear();
        for (String raw : TermsScreen.load("mcp_guide")) {
            if (raw.startsWith("@ ")) {
                String[] p = split(raw);
                pages.add(new Page(p[0], p[1], new ArrayList<>()));
            } else if (!raw.isBlank() && !pages.isEmpty()) {
                pages.getLast().body().add(raw);
            }
        }
        if (pages.isEmpty()) pages.add(new Page("(text not found)", "", List.of()));
    }

    /** Splits "@ name|note" into two */
    private static String[] split(String raw) {
        String body = raw.substring(2);
        int bar = body.indexOf('|');
        return bar < 0 ? new String[] {body, ""} : new String[] {body.substring(0, bar), body.substring(bar + 1)};
    }

    private static String value(String raw) {
        return switch (raw) {
            case "{path}" -> Mcp.bridgePath();
            case "{json}" -> Mcp.json();
            case "{entry}" -> Mcp.jsonEntry();
            case "{command}" -> Mcp.command();
            case "{codex}" -> Mcp.codexCommand();
            default -> raw;
        };
    }

    private void layoutBody(List<String> body) {
        cards.clear();
        texts.clear();
        fields.clear();
        codes.clear();
        copies.clear();
        copied = null;
        cardIn = Math.max(3, Theme.u(8));
        cardX = bodyX;
        labelW = Theme.u(56);
        copyW = Theme.u(62);
        int badge = lineH + Theme.u(4);
        int cardW = bodyW - Theme.u(8);
        int textX = cardX + cardIn + badge + gap;
        int textW = Math.max(Theme.u(40), cardX + cardW - cardIn - textX);

        int y = 0, start = 0, number = -1;
        boolean open = false;
        for (String raw : body) {
            boolean step = raw.length() > 3 && Character.isDigit(raw.charAt(0)) && raw.startsWith(". ", 1);
            boolean heading = raw.startsWith("# ");
            if (step || heading || !open) {
                if (open) {
                    cards.add(new Card(number, start, y + cardIn - start));
                    y += cardIn + gap;
                }
                open = true;
                start = y;
                y += cardIn;
                number = step ? raw.charAt(0) - '0' : 0;
            }
            // Without a number, the text starts at the left edge
            int x = number > 0 ? textX : cardX + cardIn;
            int w = number > 0 ? textW : cardW - cardIn * 2;
            if (raw.startsWith("= ")) {
                String[] p = split(raw);
                y += Math.max(1, Theme.u(3));
                fields.add(new Field(p[0], value(p[1]), y));
                copyButton(x + w - copyW, y, copyW, Tr.get("cinema.ui.mcp.copy"), p[1]);
                y += rowH + Math.max(1, Theme.u(1));
            } else if (raw.startsWith("+ ")) {
                String[] p = split(raw);
                y += Math.max(1, Theme.u(3));
                int bw = Math.min(w, Theme.textWidth(font, p[0]) + Theme.u(24));
                copyButton(x, y, bw, p[0], p[1]);
                y += rowH + Math.max(1, Theme.u(1));
            } else if (raw.startsWith("& ")) {
                y += Math.max(1, Theme.u(3));
                int h = addCode(value(raw.substring(2)), x, y, w);
                codes.add(new Code(x, y, w, h));
                y += h + Math.max(1, Theme.u(3));
            } else {
                String text = step ? raw.substring(3) : heading ? raw.substring(2) : raw;
                int color = heading ? Theme.ACCENT : step ? Theme.TEXT : Theme.TEXT_DIM;
                for (String line : TextWrap.wrap(font, text, w)) {
                    texts.add(new TextLine(line, x, y + (lineH - Theme.textH()) / 2, color));
                    y += lineH;
                }
            }
        }
        if (open) {
            cards.add(new Card(number, start, y + cardIn - start));
            y += cardIn;
        }
        maxScroll = Math.max(0, y - (bottom - top));
        scroll = Math.clamp(scroll, 0, maxScroll);
    }

    /** Keeps the indentation and breaks long lines. Returns the height of the box */
    private int addCode(String code, int x, int y, int w) {
        int in = Math.max(2, Theme.u(5));
        int ty = y + in;
        for (String line : code.split("\n")) {
            String body = line.stripLeading();
            int depth = line.length() - body.length();
            int tx = x + in + Theme.u(4) * depth;
            // Indented by 4 or more is the "cinema" part, which is what to add if mcpServers already exists
            int color = depth >= 4 ? Theme.ACCENT : Theme.TEXT;
            while (!body.isEmpty()) {
                int end = body.length();
                while (end > 1 && Theme.textWidth(font, body.substring(0, end)) > x + w - in - tx) end--;
                texts.add(new TextLine(body.substring(0, end), tx, ty + (lineH - Theme.textH()) / 2, color));
                body = body.substring(end);
                ty += lineH;
            }
        }
        return ty + in - y;
    }

    /** Values in { } only exist while it is on, so the button is disabled otherwise */
    private void copyButton(int x, int y, int w, String label, String raw) {
        Copy[] self = new Copy[1];
        ModernButton button = new ModernButton(x, top + y, w, rowH, label, ModernButton.Style.PRIMARY, () -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(value(raw));
            UiSounds.success();
            copied = self[0];
            copiedAt = System.currentTimeMillis();
        }).setSilent(true);
        button.setDisabled(raw.startsWith("{") && !Mcp.running());
        self[0] = new Copy(button, label, y);
        copies.add(self[0]);
    }

    private boolean inBody(double x, double y) {
        return x >= bodyX && x < bodyX + bodyW && y >= top && y < bottom;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (inBody(event.x(), event.y())) {
            for (Copy c : copies) {
                c.button().setY(top + c.y() - scroll);
                if (c.button().mouseClicked(event, doubleClick)) return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.clamp(scroll - (int) Math.round(scrollY * lineH * 3), 0, maxScroll);
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        Theme.text(g, font, Tr.get("cinema.ui.mcp.title"), panelX + pad, panelY + pad, Theme.TEXT_TITLE);
        drawStatus(g);
        drawSide(g);
        g.enableScissor(bodyX, top, bodyX + bodyW, bottom);
        drawBody(g, mouseX, mouseY, delta);
        g.disableScissor();
        drawScrollMark(g);
    }

    private void drawStatus(GuiGraphicsExtractor g) {
        boolean running = Mcp.running();
        String key = running ? "cinema.ui.mcp.state.on" : Mcp.enabled() ? "cinema.ui.mcp.state.busy" : "cinema.ui.mcp.state.off";
        int color = running ? Theme.ACCENT : Mcp.enabled() ? Theme.DANGER : Theme.CHANGED;
        int h = top - gap * 2 - headY;
        int dot = Math.max(2, Theme.u(5));
        Theme.fill(g, bodyX, headY + (h - dot) / 2, bodyX + dot, headY + (h - dot) / 2 + dot, color);
        List<String> lines = TextWrap.wrap(font, Tr.get(key), bodyW - dot - gap);
        int shown = Math.min(lines.size(), 2);
        int step = Theme.textH() + 1;
        int y = headY + (h - shown * step) / 2;
        for (int i = 0; i < shown; i++) {
            Theme.text(g, font, lines.get(i), bodyX + dot + gap, y + i * step, Theme.TEXT);
        }
        Theme.fill(g, panelX + pad, top - gap, panelX + panelW - pad, top - gap + 1, Theme.PANEL_BORDER);
    }

    private void drawSide(GuiGraphicsExtractor g) {
        int x = panelX + pad + Theme.u(8);
        int w = sideW - Theme.u(12);
        for (int i = 0; i < pages.size(); i++) {
            Page page = pages.get(i);
            int y = top + i * (itemH + gap);
            boolean two = !page.sub().isEmpty() && itemH >= Theme.textH() * 2 + Theme.u(4);
            int block = two ? Theme.textH() * 2 + Theme.u(3) : Theme.textH();
            int ty = y + (itemH - block) / 2;
            Theme.text(g, font, Theme.fit(font, page.name(), w), x, ty, i == selected ? Theme.TEXT_TITLE : Theme.TEXT);
            if (two) {
                Theme.text(g, font, Theme.fit(font, page.sub(), w), x, ty + Theme.textH() + Theme.u(3),
                        i == selected ? Theme.TEXT : Theme.TEXT_DIM);
            }
        }
        int lineX = bodyX - gap;
        Theme.fill(g, lineX, top, lineX + 1, bottom, Theme.PANEL_BORDER);
    }

    private void drawBody(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int y0 = top - scroll;
        int cardW = bodyW - Theme.u(8);
        int badge = lineH + Theme.u(4);
        for (Card c : cards) {
            Theme.roundRect(g, cardX, y0 + c.y(), cardW, c.h(), Theme.SECTION_CARD);
            if (c.number() <= 0) continue;
            int by = y0 + c.y() + cardIn - Theme.u(2);
            Theme.roundRect(g, cardX + cardIn, by, badge, badge, Theme.ACCENT_DIM);
            Theme.textCentered(g, font, String.valueOf(c.number()), cardX + cardIn + badge / 2,
                    by + (badge - Theme.textH()) / 2, 0xFFFFFFFF);
        }
        for (Code c : codes) Theme.roundRect(g, c.x(), y0 + c.y(), c.w(), c.h(), Theme.SLOT);
        for (TextLine t : texts) Theme.text(g, font, t.text(), t.x(), y0 + t.y(), t.color());

        int right = cardX + cardW - cardIn;
        int x = cardX + cardIn + badge + gap;
        for (Field f : fields) {
            int y = y0 + f.y();
            int ty = y + (rowH - Theme.textH()) / 2;
            Theme.text(g, font, Theme.fit(font, f.label(), labelW - Theme.u(3)), x, ty, Theme.TEXT_LABEL);
            int vx = x + labelW;
            int vw = right - copyW - gap - vx;
            Theme.roundRect(g, vx, y, vw, rowH, Theme.SLOT);
            Theme.text(g, font, fitTail(f.value(), vw - Theme.u(8)), vx + Theme.u(4), ty, Theme.TEXT);
        }

        boolean inside = inBody(mouseX, mouseY);
        boolean fresh = System.currentTimeMillis() - copiedAt < COPIED_MS;
        for (Copy c : copies) {
            c.button().setY(y0 + c.y());
            c.button().setMessage(Component.literal(fresh && c == copied ? Tr.get("cinema.ui.mcp.copied") : c.label()));
            c.button().extractRenderState(g, inside ? mouseX : -1, inside ? mouseY : -1, delta);
        }
    }

    /** Cuts long paths at the start, so the file name stays visible */
    private String fitTail(String s, int maxWidth) {
        if (Theme.textWidth(font, s) <= maxWidth) return s;
        int start = 0;
        while (start < s.length() && Theme.textWidth(font, "…" + s.substring(start)) > maxWidth) start++;
        return "…" + s.substring(start);
    }

    private void drawScrollMark(GuiGraphicsExtractor g) {
        if (maxScroll <= 0) return;
        int track = bottom - top;
        int thumb = Math.max(Theme.u(16), track * track / (track + maxScroll));
        int y = top + (track - thumb) * scroll / maxScroll;
        int x = bodyX + bodyW - Math.max(1, Theme.u(3));
        Theme.fill(g, x, y, x + Math.max(1, Theme.u(2)), y + thumb, Theme.TEXT_DIM);
    }
}
