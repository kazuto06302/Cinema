package net.kztmc.mc.cinema.ui.panel;

import java.util.List;
import net.kztmc.mc.cinema.Stats;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Tells the player about usage data, once on the first title screen. It can be turned off right here */
public class StatsNoticeScreen extends Screen {
    private final Screen parent;
    private boolean answered;
    private int panelX, panelY, panelW, panelH, pad, lineH;
    private List<String> lines = List.of();

    public StatsNoticeScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.stats.title")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        pad = Math.max(4, Theme.u(12));
        int gap = Math.max(2, Theme.u(5));
        int btnH = Math.max(Theme.u(22), 22);
        lineH = Theme.textH() + Math.max(2, Theme.u(4));
        panelW = Math.min(width - Theme.u(20), Theme.u(360));
        int w = panelW - pad * 2;
        lines = ConfirmDialog.wrap(font, Tr.get("cinema.ui.stats.body"), w);
        panelH = pad * 2 + lineH * (lines.size() + 1) + Theme.u(6) + Theme.u(8) + btnH * 2 + gap;
        panelX = (width - panelW) / 2;
        panelY = Math.max(2, (height - panelH) / 2);

        int x = panelX + pad;
        int y = panelY + panelH - pad - btnH * 2 - gap;
        addRenderableWidget(new ModernButton(x, y, w, btnH, Tr.get("cinema.ui.brand.terms"), ModernButton.Style.GHOST,
                () -> Minecraft.getInstance().gui.setScreen(new TermsScreen(this))));
        y += btnH + gap;
        int half = (w - gap) / 2;   // Both buttons look the same, to not push either choice
        addRenderableWidget(new ModernButton(x, y, half, btnH, Tr.get("cinema.ui.stats.off"), ModernButton.Style.DEFAULT,
                () -> answer(false)));
        addRenderableWidget(new ModernButton(x + half + gap, y, w - half - gap, btnH, Tr.get("cinema.ui.stats.on"),
                ModernButton.Style.DEFAULT, () -> answer(true)));
    }

    private void answer(boolean on) {
        if (!answered) {
            answered = true;
            Stats.answered(on);
        }
        Minecraft.getInstance().gui.setScreen(parent);
    }

    /** Closed with Esc: keep the default, which is on */
    @Override
    public void onClose() {
        answer(true);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int y = panelY + pad;
        Theme.text(g, font, Tr.get("cinema.ui.stats.title"), panelX + pad, y, Theme.ACCENT);
        y += lineH + Theme.u(6);
        for (String line : lines) {
            Theme.text(g, font, line, panelX + pad, y, Theme.TEXT);
            y += lineH;
        }
    }
}
