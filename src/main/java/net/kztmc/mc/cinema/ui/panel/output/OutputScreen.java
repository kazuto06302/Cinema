package net.kztmc.mc.cinema.ui.panel.output;

import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 出力画面(独立した画面)。スクリーンショット・書き出しの置き場。
 * いまは、枠だけ(中身は、これから足す)。設定画面と同じ作り。
 */
public class OutputScreen extends Screen {
    private final Screen parent;
    private int panelX, panelY, panelW, panelH, pad;
    private int titleY, noteY;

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
        pad = Math.max(3, Theme.u(8));
        int th = Theme.textH();
        int btnH = Math.max(Theme.u(22), 22);

        panelW = Math.min(width - Theme.u(20), Theme.u(260));
        panelH = pad + (th + Theme.u(5)) + (th + Theme.u(8)) + btnH + pad;
        panelX = (width - panelW) / 2;
        panelY = Math.max(Theme.u(5), (height - panelH) / 2);

        int x = panelX + pad;
        int w = panelW - pad * 2;
        int y = panelY + pad;
        titleY = y;
        y += th + Theme.u(5);
        noteY = y;
        y += th + Theme.u(8);

        addRenderableWidget(new ModernButton(x, y, w, btnH, Tr.get("cinema.ui.settings.close"),
                ModernButton.Style.PRIMARY, this::onClose));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        Theme.text(g, font, Tr.get("cinema.ui.output.title"), panelX + pad, titleY, Theme.ACCENT);
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.note"), panelW - pad * 2), panelX + pad, noteY,
                Theme.TEXT_DIM);
    }
}
