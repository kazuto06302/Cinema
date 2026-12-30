package net.kztmc.mc.cinema.ui.panel;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 利用規約を読む画面。本文は assets/cinema/terms/(言語).txt。
 * 日本語なら ja_jp、それ以外は en_us。"# " で始まる行は見出し。
 */
public class TermsScreen extends Screen {
    private record Line(String text, boolean heading) {}

    private final Screen parent;
    private final List<Line> lines = new ArrayList<>();
    private int panelX, panelY, panelW, panelH, pad, top, bottom, lineH, scroll, maxScroll;

    private final String folder;

    public TermsScreen(Screen parent) {
        this(parent, "cinema.ui.brand.terms", "terms");
    }

    /** 同じ形の読み物の画面。本文は assets/cinema/(folder)/(言語).txt */
    protected TermsScreen(Screen parent, String titleKey, String folder) {
        super(Component.literal(Tr.get(titleKey)));
        this.parent = parent;
        this.folder = folder;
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
        panelW = Math.min(width - Theme.u(20), Theme.u(520));
        panelH = height - Theme.u(40);
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        lineH = Theme.textH() + Math.max(2, Theme.u(4));
        int btnH = Math.max(Theme.u(22), 22);
        top = panelY + pad;
        bottom = panelY + panelH - pad * 2 - btnH;

        lines.clear();
        int wrap = panelW - pad * 2 - Theme.u(8);
        for (String raw : load()) {
            boolean heading = raw.startsWith("# ");
            if (heading) lines.add(new Line("", false));
            wrap(heading ? raw.substring(2) : raw, wrap, heading);
        }
        maxScroll = Math.max(0, lines.size() * lineH - (bottom - top));
        scroll = Math.min(scroll, maxScroll);

        addButtons(panelX + pad, panelY + panelH - pad - btnH, panelW - pad * 2, btnH);
    }

    /** 下のボタン。x と w は、パネルの内側の左端と幅 */
    protected void addButtons(int x, int y, int w, int h) {
        int bw = Math.min(Theme.u(120), w);
        addRenderableWidget(new ModernButton(x + (w - bw) / 2, y, bw, h,
                Tr.get("cinema.ui.brand.close"), ModernButton.Style.DEFAULT, this::onClose));
    }

    private List<String> load() {
        Minecraft mc = Minecraft.getInstance();
        String lang = mc.getLanguageManager().getSelected().startsWith("ja") ? "ja_jp" : "en_us";
        var resource = mc.getResourceManager().getResource(
                Identifier.fromNamespaceAndPath(Cinema.MOD_ID, folder + "/" + lang + ".txt"));
        if (resource.isEmpty()) return List.of("(text not found)");
        try (BufferedReader in = resource.get().openAsReader()) {
            return in.lines().toList();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the text", ex);
            return List.of("(text not found)");
        }
    }

    /** 幅に収まるように折り返す。英単語は、空白の所で切る */
    private void wrap(String text, int width, boolean heading) {
        if (text.isEmpty()) {
            lines.add(new Line("", false));
            return;
        }
        String rest = text;
        while (!rest.isEmpty()) {
            int end = 0;
            while (end < rest.length() && Theme.textWidth(font, rest.substring(0, end + 1)) <= width) end++;
            if (end == 0) end = 1;
            if (end < rest.length()) {
                int space = rest.lastIndexOf(' ', end);
                // 切れ目が英単語の途中なら、手前の空白まで戻る
                if (space > 0 && rest.charAt(end) < 128 && rest.charAt(end - 1) < 128) end = space;
            }
            lines.add(new Line(rest.substring(0, end).stripTrailing(), heading));
            rest = rest.substring(end).stripLeading();
        }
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
        g.enableScissor(panelX, top, panelX + panelW, bottom);
        int y = top - scroll;
        for (Line line : lines) {
            if (y + lineH > top && y < bottom) {
                Theme.text(g, font, line.text(), panelX + pad, y, line.heading() ? Theme.ACCENT : Theme.TEXT);
            }
            y += lineH;
        }
        g.disableScissor();

        if (maxScroll > 0) {   // スクロール位置の目印
            int track = bottom - top;
            int thumb = Math.max(Theme.u(16), track * track / (track + maxScroll));
            int ty = top + (track - thumb) * scroll / maxScroll;
            int sx = panelX + panelW - Theme.u(6);
            Theme.fill(g, sx, ty, sx + Math.max(1, Theme.u(2)), ty + thumb, Theme.TEXT_DIM);
        }
    }
}
