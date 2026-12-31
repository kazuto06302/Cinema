package net.kztmc.mc.cinema.ui;

import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.kztmc.mc.cinema.ui.panel.gallery.GalleryScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;

/** Adds vanilla buttons to the pause menu that open the editor and the gallery */
public final class PauseMenuButton {
    private PauseMenuButton() {}

    private static final int BUTTON_H = 20;
    private static final int GAP = 4;

    public static void init() {
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!(screen instanceof PauseScreen) || client.level == null) return;
            List<AbstractWidget> buttons = Screens.getWidgets(screen);
            if (buttons.isEmpty()) return;   // The bare "Game Paused" screen without buttons

            int minX = Integer.MAX_VALUE;
            int maxRight = Integer.MIN_VALUE;
            int maxBottom = Integer.MIN_VALUE;
            for (AbstractWidget b : buttons) {
                minX = Math.min(minX, b.getX());
                maxRight = Math.max(maxRight, b.getX() + b.getWidth());
                maxBottom = Math.max(maxBottom, b.getY() + b.getHeight());
            }
            int y = Math.min(maxBottom + GAP, scaledHeight - BUTTON_H - GAP);

            int galleryW = (maxRight - minX - GAP) * 2 / 5;   // Side by side, as wide as the buttons above
            int openW = maxRight - minX - GAP - galleryW;

            buttons.add(Button.builder(Component.translatable("cinema.pause.open"),
                            button -> client.gui.setScreen(new CinemaScreen()))
                    .bounds(minX, y, openW, BUTTON_H)
                    .build());
            buttons.add(Button.builder(Component.translatable("cinema.pause.gallery"),
                            button -> client.gui.setScreen(new GalleryScreen(screen)))
                    .bounds(minX + openW + GAP, y, galleryW, BUTTON_H)
                    .build());
        });
    }
}