package net.kztmc.mc.cinema.ui.panel;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.RandomSkins;
import net.kztmc.mc.cinema.npc.SkinResolver;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Progress of random and saved skins at the bottom right, also while the editor is closed */
public final class SkinHud {
    private SkinHud() {}

    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "skin_progress"), (g, delta) -> draw(g));
    }

    private static void draw(GuiGraphicsExtractor g) {
        if (Minecraft.getInstance().level == null) return;
        RandomSkins.Progress p = RandomSkins.progress();
        if (p != null) {
            boolean ended = p.ended();
            String note = p.failed() ? "cinema.ui.skin.hud.failed" : p.waiting() ? "cinema.ui.skin.hud.waiting"
                    : ended ? "cinema.ui.skin.hud.done" : "cinema.ui.skin.hud.searching";
            draw(g, Tr.get("cinema.ui.skin.hud.random", p.done(), p.total()),
                    p.last().isEmpty() ? "" : Tr.get("cinema.ui.skin.hud.last", p.last()),
                    Tr.get(note), p.failed() || p.waiting(), p.done(), p.total());
            return;
        }
        SkinResolver.Progress load = SkinResolver.progress();
        if (load != null) {
            draw(g, Tr.get("cinema.ui.skin.hud.load", load.done(), load.total()), Tr.get("cinema.ui.skin.hud.name", load.current()),
                    Tr.get(load.waiting() ? "cinema.ui.skin.hud.waiting" : "cinema.ui.skin.hud.loading"),
                    load.waiting(), load.done(), load.total());
        }
    }

    private static void draw(GuiGraphicsExtractor g, String title, String line, String note, boolean warn, int done, int total) {
        int margin = ProgressHud.margin();
        int right = g.guiWidth() - margin;
        int bottom = g.guiHeight() - margin;
        // To the left of the right panel while it is open
        if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen screen) right = Math.min(right, screen.freeRight() - margin);
        if (right == g.guiWidth() - margin && ScreenshotBatch.running()) bottom -= ProgressHud.height() + margin / 2;
        ProgressHud.draw(g, right, bottom, title, line, note, warn ? Theme.CHANGED : Theme.TEXT_DIM, done, total);
    }
}
