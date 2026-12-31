package net.kztmc.mc.cinema.ui.panel;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.compat.LinkedMods;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Warns about missing recommended mods (LinkedMods.Recommended), with one card per mod.
 * Shown when entering a world with NPCs or adding the first one, at most once per visit, unless it was turned off.
 */
public class MissingModsScreen extends Screen {
    private static final int DELAY = 20;   // Ticks to wait, so it does not interrupt the player right away

    /** Saved in UiSettings */
    public static boolean enabled = true;

    private static int wait;          // Ticks left, 0 = not requested
    private static boolean shown;     // Already shown in this world

    private final Screen parent;
    private final List<LinkedMods.Recommended> missing = LinkedMods.missing();
    private int panelX, panelY, panelW, panelH, pad, cardPad, lineH, introY;
    private List<String> intro = List.of();
    private final List<Card> cards = new ArrayList<>();

    private record Card(String name, List<String> lines, int y, int h) {}

    public static void joined(boolean hasNpc) {
        shown = false;
        wait = 0;
        if (hasNpc) request();
    }

    /** Does nothing if no mod is missing */
    public static void request() {
        if (enabled && !shown && wait == 0 && !LinkedMods.missing().isEmpty()) wait = DELAY;
    }

    /** Shows it once no other screen or capture is in the way */
    public static void tick(Minecraft mc) {
        if (wait == 0 || mc.level == null || mc.player == null || mc.gui.overlay() != null || ScreenshotBatch.running()) return;
        Screen now = mc.gui.screen();
        if (now != null && !(now instanceof CinemaScreen)) return;
        if (!enabled) {
            wait = 0;
            return;
        }
        if (--wait > 0) return;
        shown = true;
        mc.gui.setScreen(new MissingModsScreen(now));
    }

    private MissingModsScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.missing.title")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        pad = Math.max(4, Theme.u(12));
        int gap = Math.max(2, Theme.u(5));
        int btnH = Math.max(Theme.u(22), 22);
        lineH = Theme.textH() + Math.max(2, Theme.u(4));
        cardPad = Math.max(3, Theme.u(8));
        panelW = Math.min(width - Theme.u(20), Theme.u(380));
        int w = panelW - pad * 2;
        intro = ConfirmDialog.wrap(font, Tr.get("cinema.ui.missing.body"), w);

        // Name and description on the left, button on the right
        int openW = Theme.textWidth(font, Tr.get("cinema.ui.missing.open")) + Theme.u(16);
        int textW = w - cardPad * 3 - openW;
        int cardGap = Math.max(2, Theme.u(6));
        List<List<String>> texts = new ArrayList<>();
        int cardsH = 0;
        for (LinkedMods.Recommended m : missing) {
            List<String> text = ConfirmDialog.wrap(font, Tr.get("cinema.ui.missing." + m.id), textW);
            texts.add(text);
            cardsH += cardHeight(text, btnH) + cardGap;
        }
        int introH = lineH + Theme.u(4) + lineH * intro.size() + Theme.u(6);
        panelH = pad * 2 + introH + cardsH + Theme.u(6) + btnH;
        panelX = (width - panelW) / 2;
        panelY = Math.max(2, (height - panelH) / 2);

        int x = panelX + pad;
        introY = panelY + pad;
        int y = introY + introH;
        cards.clear();
        for (int i = 0; i < missing.size(); i++) {
            LinkedMods.Recommended m = missing.get(i);
            int h = cardHeight(texts.get(i), btnH);
            cards.add(new Card(m.label, texts.get(i), y, h));
            addRenderableWidget(new ModernButton(x + w - cardPad - openW, y + (h - btnH) / 2, openW, btnH, Tr.get("cinema.ui.missing.open"),
                    ModernButton.Style.DEFAULT, () -> IdleBrand.open("https://modrinth.com/mod/" + m.id)).setSilent(true));   // open plays the sound
            y += h + cardGap;
        }
        y += Theme.u(6);
        int half = (w - gap) / 2;
        addRenderableWidget(new ModernButton(x, y, half, btnH, Tr.get("cinema.ui.missing.never"), ModernButton.Style.GHOST, () -> {
            enabled = false;
            UiSettings.save();
            onClose();
        }));
        addRenderableWidget(new ModernButton(x + half + gap, y, w - half - gap, btnH, Tr.get("cinema.ui.missing.close"),
                ModernButton.Style.PRIMARY, this::onClose));
    }

    private int cardHeight(List<String> text, int btnH) {
        return cardPad * 2 + Math.max(btnH, lineH * (text.size() + 1) + Theme.u(1));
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
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
        for (Card c : cards) Theme.roundRect(g, panelX + pad, c.y(), panelW - pad * 2, c.h(), Theme.SECTION_CARD);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int y = introY;
        Theme.text(g, font, Theme.fit(font, getTitle().getString(), panelW - pad * 2), panelX + pad, y, Theme.CHANGED);
        y += lineH + Theme.u(4);
        for (String line : intro) {
            Theme.text(g, font, line, panelX + pad, y, Theme.TEXT_LABEL);
            y += lineH;
        }
        int x = panelX + pad + cardPad;
        for (Card c : cards) {
            y = c.y() + (c.h() - lineH * (c.lines().size() + 1)) / 2 + (lineH - Theme.textH()) / 2;
            Theme.text(g, font, c.name(), x, y, Theme.ACCENT);
            for (String line : c.lines()) {
                y += lineH;
                Theme.text(g, font, line, x, y, Theme.TEXT);
            }
        }
    }
}
