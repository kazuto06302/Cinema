package net.kztmc.mc.cinema.ui.panel;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.IrisPreview;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.panel.gallery.GalleryScreen;

/** Saves the UI settings in config/cinema/ui_settings.json */
public final class UiSettings {
    private UiSettings() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/ui_settings.json");

    private static class Data {
        int themeColor = Theme.DEFAULT_THEME;
        boolean npcCompact;
        boolean rounded = true;
        boolean animations = true;
        int galleryThumbSize = 100;
        int rowSpacingV2 = 100;   // V2 because the meaning of 100 changed, so the old rowSpacing is not used
        int previewFps;                  // 0 = automatic
        boolean previewShaders = true;
        boolean previewThinShadows;
        boolean sounds = true;
        boolean bugfix = true;
        boolean modWarning = true;   // Warn about missing mods
    }

    public static void load() {
        try {
            if (!Files.exists(FILE)) return;
            Data d = GSON.fromJson(Files.readString(FILE), Data.class);
            if (d == null) return;
            Theme.setThemeColor(d.themeColor);
            CinemaState.npcCompact = d.npcCompact;
            GalleryScreen.thumbSize = Math.clamp(d.galleryThumbSize, GalleryScreen.SIZE_MIN, GalleryScreen.SIZE_MAX);
            Theme.rounded = d.rounded;
            Theme.animations = d.animations;
            Theme.rowSpacing = Math.clamp(d.rowSpacingV2, Theme.ROW_SPACING_MIN, Theme.ROW_SPACING_MAX);
            CameraPreview.rate = CameraPreview.RATES.contains(d.previewFps) ? d.previewFps : 0;
            IrisPreview.enabled = d.previewShaders;
            IrisPreview.thinShadows = d.previewThinShadows;
            UiSounds.enabled = d.sounds;
            CinemaState.bugfix = d.bugfix;
            MissingModsScreen.enabled = d.modWarning;
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read ui_settings.json", e);
        }
    }

    public static void save() {
        try {
            Data d = new Data();
            d.themeColor = Theme.themeColor();
            d.npcCompact = CinemaState.npcCompact;
            d.galleryThumbSize = GalleryScreen.thumbSize;
            d.rounded = Theme.rounded;
            d.animations = Theme.animations;
            d.rowSpacingV2 = Theme.rowSpacing;
            d.previewFps = CameraPreview.rate;
            d.previewShaders = IrisPreview.enabled;
            d.previewThinShadows = IrisPreview.thinShadows;
            d.sounds = UiSounds.enabled;
            d.bugfix = CinemaState.bugfix;
            d.modWarning = MissingModsScreen.enabled;
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(d));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write ui_settings.json", e);
        }
    }
}