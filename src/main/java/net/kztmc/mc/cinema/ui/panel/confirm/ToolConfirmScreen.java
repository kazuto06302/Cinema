package net.kztmc.mc.cinema.ui.panel.confirm;

import net.kztmc.mc.cinema.ui.core.Layout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Only the confirmation dialog on top of the world, for tools such as the delete tool */
public final class ToolConfirmScreen extends Screen {
    private final ConfirmDialog dialog = new ConfirmDialog();
    private final String message;
    private final String confirmLabel;
    private final Runnable action;
    private boolean shown;

    public ToolConfirmScreen(String message, String confirmLabel, Runnable action) {
        super(Component.empty());
        this.message = message;
        this.confirmLabel = confirmLabel;
        this.action = action;
    }

    @Override
    protected void init() {
        Layout layout = Layout.of(this.width, this.height);
        if (!shown) {
            shown = true;
            dialog.open(this.font, layout, this.width, this.height, message, confirmLabel, action);
        } else {
            dialog.reposition(this.font, layout, this.width, this.height);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        // The dialog darkens the background itself
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (!dialog.isOpen()) {
            onClose();
            return;
        }
        dialog.extract(g, this.width, this.height, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return dialog.mouseClicked(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return dialog.keyPressed(event);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(null);
    }
}
