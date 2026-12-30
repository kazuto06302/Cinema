package net.kztmc.mc.cinema.ui.panel;

import net.kztmc.mc.cinema.mcp.Mcp;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** AI連携(MCP)の導入方法。本文は assets/cinema/mcp_guide/(言語).txt。下に、接続方法をコピーするボタン */
public class McpGuideScreen extends TermsScreen {
    public McpGuideScreen(Screen parent) {
        super(parent, "cinema.ui.mcp.title", "mcp_guide");
    }

    @Override
    protected void addButtons(int x, int y, int w, int h) {
        int gap = Math.max(2, Theme.u(5));
        int bw = (w - gap * 2) / 3;
        copyButton(x, y, bw, h, "cinema.ui.mcp.copy_code", false);
        copyButton(x + bw + gap, y, bw, h, "cinema.ui.mcp.copy_json", true);
        addRenderableWidget(new ModernButton(x + (bw + gap) * 2, y, w - (bw + gap) * 2, h,
                Tr.get("cinema.ui.brand.close"), ModernButton.Style.DEFAULT, this::onClose));
    }

    /** 待ち受けていない間は、押せない */
    private void copyButton(int x, int y, int w, int h, String key, boolean json) {
        ModernButton button = new ModernButton(x, y, w, h, Tr.get(key), ModernButton.Style.DEFAULT, () -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(json ? Mcp.json() : Mcp.command());
            UiSounds.success();
        });
        button.setDisabled(!Mcp.running());
        addRenderableWidget(button);
    }
}
