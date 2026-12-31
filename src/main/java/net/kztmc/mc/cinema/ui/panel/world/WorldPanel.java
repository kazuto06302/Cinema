package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.kztmc.mc.cinema.ui.core.*;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.*;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * The render panel on the right, opened from the dock, with the tabs world, color and brightness.
 * The title is fixed and the sections below scroll. To add a section, add section(...) in buildContent. Widgets go into
 * scroll.add and texts into scrollLabels.
 */
public final class WorldPanel {
    private record Label(String text, int x, int y, int color) {}

    /** Kept after closing the screen */
    private static final Set<String> collapsed = new HashSet<>();

    private static final String[] MOON_NAMES = {
            "cinema.ui.world.moon.phase.0", "cinema.ui.world.moon.phase.1",
            "cinema.ui.world.moon.phase.2", "cinema.ui.world.moon.phase.3",
            "cinema.ui.world.moon.phase.4", "cinema.ui.world.moon.phase.5",
            "cinema.ui.world.moon.phase.6", "cinema.ui.world.moon.phase.7"};

    private enum RenderTab {
        WORLD("cinema.ui.render.tab.world"), COLOR("cinema.ui.render.tab.color"), BRIGHTNESS("cinema.ui.render.tab.brightness");

        final String label;

        RenderTab(String label) {
            this.label = label;
        }
    }

    private static RenderTab renderTab = RenderTab.WORLD;   // Kept after closing the screen

    /** The tab for selecting faces and drawing lines */
    public static boolean brightnessTabOpen() {
        return renderTab == RenderTab.BRIGHTNESS;
    }

    private final ScrollArea scroll = new ScrollArea();
    // Green and blue for chroma keys, then magenta, white and black
    private static final int[] SKY_PRESETS = {0x00FF00, 0x00B140, 0x0000FF, 0x0047BB, 0xFF00FF, 0xFFFFFF, 0x000000};
    private final List<Label> labels = new ArrayList<>();         // Fixed (title and notes)
    private final List<Label> scrollLabels = new ArrayList<>();
    private final List<int[]> spans = new ArrayList<>();          // Top and bottom of each section, unscrolled
    private Layout lay;
    private PanelHost host;
    private boolean building;
    private int baseX, baseW;      // Position of headings and cards, not indented
    private int x, w;              // Position of the content, indented
    private int clockX, clockY = -1;

    /** CinemaScreen passes scrolling to it */
    public ScrollPanel scroll() {
        return scroll;
    }

    public void build(Layout lay, PanelHost host) {
        building = true;
        try {
            buildContent(lay, host);
        } finally {
            building = false;
        }
    }

    private void buildContent(Layout lay, PanelHost host) {
        this.lay = lay;
        this.host = host;
        labels.clear();
        scrollLabels.clear();
        spans.clear();
        clockY = -1;
        scroll.begin(host, lay.rightX(), lay.panelY(), lay.panelW(), lay.panelH());

        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;

        int fullX = lay.rightX() + lay.pad();
        int fullW = lay.panelW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(8);

        labels.add(new Label(Tr.get("cinema.ui.render.title"), fullX, y, Theme.ACCENT));
        y += lay.th() + Theme.u(8);

        // Notes for shader packs, between the title and the tabs
        if (ShaderControl.inUse()) {
            for (String line : ConfirmDialog.wrap(host.font(), Tr.get("cinema.ui.render.shader.note"), fullW)) {
                labels.add(new Label(line, fullX, y, 0xFFFF5555));
                y += lay.th() + Theme.u(1);
            }
            y += Theme.u(5);
        }

        int ms = Theme.u(16);
        host.add(new DockButton(lay.rightX() + lay.panelW() - ms - Theme.u(4), lay.panelY() + Theme.u(4), ms,
                DockButton.MINIMIZE, Tr.get("cinema.dock.minimize"), host::closeWorldPanel));

        // The dock button closes it too
        RenderTab[] tabs = RenderTab.values();
        int tabW = fullW / tabs.length;
        for (int i = 0; i < tabs.length; i++) {
            RenderTab t = tabs[i];
            int tw = i == tabs.length - 1 ? fullW - tabW * i : tabW;
            host.add(new TabButton(fullX + tabW * i, y, tw, lay.btnH(), Tr.get(t.label), () -> {
                if (renderTab == t) return;
                renderTab = t;
                UiSounds.tab();
                scroll.reset();   // Another tab starts at the top
                host.refresh();
            }).setSelected(renderTab == t));
        }
        y += lay.btnH() + lay.gap();

        int bandTop = y;
        int bandBottom = lay.panelY() + lay.panelH() - lay.pad();
        scroll.setBand(bandTop, bandBottom);

        int barW = Theme.u(3);
        int barX = lay.rightX() + lay.panelW() - barW - Theme.u(2);
        baseX = fullX;
        baseW = barX - Theme.u(2) - fullX;
        x = baseX;
        w = baseW;
        y += Theme.u(3);

        // Add new sections here
        switch (renderTab) {
            case WORLD -> {
                y = section("weather", Tr.get("cinema.ui.world.section.weather"), this::sectionWeather, y);
                y = section("time", Tr.get("cinema.ui.world.section.time"), this::sectionTime, y);
                y = section("moon", Tr.get("cinema.ui.world.section.moon"), this::sectionMoon, y);
                y = section("sky", Tr.get("cinema.ui.world.section.sky"), this::sectionSky, y);
                y = section("biome", Tr.get("cinema.ui.world.section.biome"), this::sectionBiome, y);
                y = section("texture", Tr.get("cinema.ui.world.section.texture"), this::sectionTexture, y);
                y = section("render", Tr.get("cinema.ui.world.section.render"), this::sectionRender, y);
                // Outside of the sections, so it is always available
                scroll.add(new ModernButton(baseX, y, baseW, lay.btnH(), Tr.get("cinema.ui.world.render.select"),
                        ModernButton.Style.DEFAULT, () -> Minecraft.getInstance().gui.setScreen(new RenderTogglesScreen(host.screen()))));
                y += lay.btnH();
            }
            case COLOR -> {
                y = section("color", Tr.get("cinema.ui.world.section.color"), this::sectionColor, y);
                y = section("curve", Tr.get("cinema.ui.world.section.curve"), this::sectionCurve, y);
            }
            case BRIGHTNESS -> {
                y = section("bright", Tr.get("cinema.ui.world.section.bright"), this::sectionBright, y);
                y = section("face", counted("cinema.ui.world.section.face", FaceRules.all().size()), this::sectionFace, y);
                y = section("line", counted("cinema.ui.world.section.line", FaceLines.all().size()), this::sectionLine, y);
            }
        }

        scroll.end(y, barX, barW);
    }

    /**
     * Builds the heading and the content, and records the area of the card. Collapsed sections only have the heading.
     * body gets the y of the content and returns its bottom.
     */
    private int section(String key, String title, IntUnaryOperator body, int y) {
        int top = y;
        int headerH = SectionHeaderButton.height();
        scroll.add(new SectionHeaderButton(baseX, y, baseW, headerH, title, () -> collapsed.contains(key), () -> {
            if (!collapsed.remove(key)) collapsed.add(key);
            host.refresh();
        }));
        y += headerH;

        if (!collapsed.contains(key)) {
            int indent = Theme.u(4);
            x = baseX + indent;
            w = baseW - indent;
            y = body.applyAsInt(y + Theme.u(2));
            x = baseX;
            w = baseW;
        }
        spans.add(new int[] {top, y});
        return y + Theme.u(9);
    }

    private int sectionWeather(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.weather.override"), ClientOverrides.weatherOn, on -> {
            if (building) return;
            ClientOverrides.weatherOn = on;
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (!ClientOverrides.weatherOn) return y;

        String[] names = {Tr.get("cinema.ui.world.weather.clear"), Tr.get("cinema.ui.world.weather.rain"), Tr.get("cinema.ui.world.weather.thunder")};
        int bw = (w - gap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            int mode = i;
            ModernButton b = scroll.add(new ModernButton(x + i * (bw + gap), y, bw, lay.btnH(), names[i],
                    ModernButton.Style.DEFAULT, () -> {
                ClientOverrides.weather = mode;
                WorldSettings.save();
                host.refresh();
            }));
            b.setSelected(ClientOverrides.weatherOn && ClientOverrides.weather == i);
            b.active = ClientOverrides.weatherOn;
        }
        return y + lay.btnH();
    }

    private int sectionTime(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);

        clockX = x;
        clockY = y;   // The real time is drawn every frame
        y += lay.th() + Theme.u(4);

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.time.override"), ClientOverrides.timeOn, on -> {
            if (building) return;
            ClientOverrides.timeOn = on;   // Keeps timeTicks
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (!ClientOverrides.timeOn) return y;

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.time.label"), "tick", 0, 24000, 10, ClientOverrides.timeTicks, v -> {
            if (building) return;
            ClientOverrides.timeTicks = (int) v;
            WorldSettings.markDirty();
        }));
        y += sh;

        String[] presetNames = {Tr.get("cinema.ui.world.time.morning"), Tr.get("cinema.ui.world.time.noon"), Tr.get("cinema.ui.world.time.evening"), Tr.get("cinema.ui.world.time.night")};
        int[] presetTicks = {0, 6000, 12000, 18000};
        int pw = (w - gap * 3) / 4;
        for (int i = 0; i < 4; i++) {
            int ticks = presetTicks[i];
            scroll.add(new ModernButton(x + i * (pw + gap), y, pw, lay.btnH(), presetNames[i],
                    ModernButton.Style.DEFAULT, () -> {
                ClientOverrides.timeTicks = ticks;
                WorldSettings.save();
                host.refresh();
            }));
        }
        return y + lay.btnH();
    }

    private int sectionMoon(int y) {
        int sh = lay.sliderH();

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.moon.override"), ClientOverrides.moonOn, on -> {
            if (building) return;
            ClientOverrides.moonOn = on;
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (!ClientOverrides.moonOn) return y;

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.moon.label"), "", 0, 7, ClientOverrides.moonPhase, v -> {
            if (building) return;
            ClientOverrides.moonPhase = (int) v;
            WorldSettings.markDirty();
        }).setValueFormatter(v -> Tr.get(MOON_NAMES[Math.clamp(Math.round(v), 0, 7)])).setDefault(0));
        return y + sh;
    }

    private int sectionSky(int y) {
        int sh = lay.sliderH();

        // One solid color, for a green screen. Cannot be combined with an image
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.sky.solid"), ClientOverrides.skySolid, on -> {
            if (building) return;
            ClientOverrides.skySolid = on;
            if (on) ClientOverrides.skyOn = false;
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (ClientOverrides.skySolid) {
            // A color row that looks like the checkboxes and opens the palette
            final ColorRow[] row = new ColorRow[1];
            row[0] = scroll.add(new ColorRow(x, y, w, sh, Tr.get("cinema.ui.world.sky.color"), () -> ClientOverrides.skyColor,
                    () -> ColorPopup.toggle(this, row[0].swatchX(), row[0].swatchY(), row[0].swatchSize(), row[0].swatchSize(),
                            host.screen().width, host.screen().height, ClientOverrides.skyColor, SKY_PRESETS, rgb -> {
                                ClientOverrides.skyColor = rgb;
                                WorldSettings.markDirty();
                            })));
            y += sh;
        }

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.sky.override"), ClientOverrides.skyOn, on -> {
            if (building) return;
            ClientOverrides.skyOn = on;
            if (on) ClientOverrides.skySolid = false;
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (!ClientOverrides.skyOn) return y;

        String file = ClientOverrides.skyFile;
        String label = file == null || file.isBlank() ? Tr.get("cinema.ui.world.sky.pick")
                : Tr.get("cinema.ui.world.sky.picked", ImageNpc.shortName(file));
        scroll.add(new ModernButton(x, y, w, lay.btnH(), Theme.fit(host.font(), label, w - Theme.u(8)),
                ModernButton.Style.DEFAULT, () -> {
            String picked = ImageNpc.choose();
            if (picked == null) return;
            ClientOverrides.skyFile = picked;
            WorldSettings.save();
            host.refresh();
        }));
        y += lay.btnH();

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.sky.bright"), ClientOverrides.skyBright, on -> {
            if (building) return;
            ClientOverrides.skyBright = on;
            WorldSettings.save();
        }));
        y += sh;

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.sky.offx"), "%", -100, 100, 1, ClientOverrides.skyYaw, v -> {
            if (building) return;
            ClientOverrides.skyYaw = (float) v;
            WorldSettings.markDirty();
        }).setDefault(0));
        y += sh;

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.sky.offy"), "%", -90, 90, 1, ClientOverrides.skyPitch, v -> {
            if (building) return;
            ClientOverrides.skyPitch = (float) v;
            WorldSettings.markDirty();
        }).setDefault(0));
        y += sh;

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.sky.width"), "%", CustomSky.MIN_SIZE, CustomSky.MAX_SIZE, 1, ClientOverrides.skySize, v -> {
            if (building) return;
            ClientOverrides.skySize = (int) v;
            WorldSettings.markDirty();
        }).setDefault(100));
        return y + sh;
    }

    private int sectionBiome(int y) {
        int sh = lay.sliderH();

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.biome.override"), ClientOverrides.biomeOn, on -> {
            if (building) return;
            ClientOverrides.biomeOn = on;
            WorldSettings.save();
            BiomeOverride.apply();
            host.refresh();
        }));
        y += sh;
        if (!ClientOverrides.biomeOn) return y;

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.biome.particles"), ClientOverrides.biomeParticles, on -> {
            if (building) return;
            ClientOverrides.biomeParticles = on;
            WorldSettings.save();
        }));
        y += sh;

        List<BiomeOverride.Kind> kinds = new ArrayList<>();
        for (BiomeOverride.Kind k : BiomeOverride.Kind.values()) if (!BiomeOverride.ids(k).isEmpty()) kinds.add(k);
        if (kinds.isEmpty()) {
            scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.world.biome.noworld"), w), x, y, Theme.TEXT_DIM));
            return y + lay.th() + Theme.u(4);
        }

        // Choose the kind first, then a biome of that kind
        BiomeOverride.Kind current = BiomeOverride.categoryOf(ClientOverrides.biomeId);
        if (!kinds.contains(current)) current = kinds.get(0);
        List<String> kindNames = new ArrayList<>();
        for (BiomeOverride.Kind k : kinds) kindNames.add(Tr.get("cinema.ui.world.biome.kind." + k.key));
        scroll.add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.world.biome.kind"), kindNames, kinds.indexOf(current), i -> {
            if (building) return;
            List<String> inKind = BiomeOverride.ids(kinds.get(i));
            if (inKind.isEmpty()) return;
            ClientOverrides.biomeId = inKind.get(0);
            WorldSettings.save();
            BiomeOverride.apply();
            host.refresh();
        }, host::onDropdownOpen));
        y += sh;

        List<String> ids = BiomeOverride.ids(current);
        List<String> names = new ArrayList<>();
        for (String id : ids) names.add(BiomeOverride.displayName(id));
        scroll.add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.world.biome.pick"), names, ids.indexOf(ClientOverrides.biomeId), i -> {
            if (building) return;
            ClientOverrides.biomeId = ids.get(i);
            WorldSettings.save();
            BiomeOverride.apply();
        }, host::onDropdownOpen));
        y += sh;

        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.world.biome.note"), w), x, y, Theme.TEXT_DIM));
        return y + lay.th() + Theme.u(4);
    }

    private int sectionTexture(int y) {
        int sh = lay.sliderH();

        scrollLabels.add(new Label(Theme.fit(host.font(),
                Tr.get("cinema.ui.world.texture.description"), w), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(4);

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.texture.tick"), "tick", 0, 20, 1,
                TextureAnimations.isFixed() ? TextureAnimations.fixedTick() : WorldSettings.textureTick, v -> {
            if (building) return;
            int tick = (int) v;
            if (tick == WorldSettings.textureTick && TextureAnimations.isFixed()) return;
            WorldSettings.textureTick = tick;
            if (TextureAnimations.isFixed()) TextureAnimations.fix(tick);
            WorldSettings.save();
        }));
        y += sh;

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.texture.freeze"), TextureAnimations.isFixed(), on -> {
            if (building) return;
            if (on) TextureAnimations.fix(WorldSettings.textureTick);
            else TextureAnimations.release();
            WorldSettings.textureFixed = on;
            WorldSettings.save();
        }));
        return y + sh;
    }

    private int sectionRender(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.render.shadows"), RenderSync.shadows(), on -> {
            if (building) return;
            RenderSync.setShadows(on);
        }));
        y += sh + gap;

        // Performance = FAST, quality = FANCY
        boolean cloudsOn = RenderSync.cloudsOn();
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.render.clouds"), cloudsOn, on -> {
            if (building) return;
            RenderSync.setClouds(on ? RenderSync.cloudQuality() : CloudStatus.OFF);
            host.refresh();
        }));
        y += sh;
        if (cloudsOn) {
            CloudStatus[] qualities = {CloudStatus.FAST, CloudStatus.FANCY};
            String[] qualityNames = {Tr.get("cinema.ui.world.render.clouds.fast"), Tr.get("cinema.ui.world.render.clouds.fancy")};
            int bw = (w - gap) / 2;
            for (int i = 0; i < 2; i++) {
                CloudStatus quality = qualities[i];
                ModernButton b = scroll.add(new ModernButton(x + i * (bw + gap), y, bw, lay.btnH(), qualityNames[i],
                        ModernButton.Style.DEFAULT, () -> {
                    RenderSync.setClouds(quality);
                    host.refresh();
                }));
                b.setSelected(RenderSync.clouds() == quality);
            }
            y += lay.btnH();
        }
        y += gap;

        // Turning it on restores the distance that was set in Sodium Extra
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.render.fog"), RenderSync.fogOn(), on -> {
            if (building) return;
            RenderSync.setFogOn(on);
        }));
        return y + sh;
    }

    private int sectionColor(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);
        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.render.color.brightness"), "%", -100, 100, 1,
                Math.round(ColorGrade.brightness * 100), v -> {
            if (building) return;
            ColorGrade.brightness = (float) (v / 100.0);
            WorldSettings.markDirty();
        }).setDefault(0));
        y += sh + gap;
        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.render.color.saturation"), "%", -100, 100, 1,
                Math.round(ColorGrade.saturation * 100), v -> {
            if (building) return;
            ColorGrade.saturation = (float) (v / 100.0);
            WorldSettings.markDirty();
        }).setDefault(0));
        y += sh + gap;
        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.render.color.luminance"), "%", -100, 100, 1,
                Math.round(ColorGrade.luminance * 100), v -> {
            if (building) return;
            ColorGrade.luminance = (float) (v / 100.0);
            WorldSettings.markDirty();
        }).setDefault(0));
        y += sh + gap;
        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.render.color.hue"), "\u00b0", -180, 180, 1,
                Math.round(ColorGrade.hue), v -> {
            if (building) return;
            ColorGrade.hue = (float) v;
            WorldSettings.markDirty();
        }).setDefault(0));
        y += sh + gap + Theme.u(2);
        ModernButton reset = scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.color.reset"), ModernButton.Style.DEFAULT, () -> {
            ColorGrade.reset();
            WorldSettings.save();
            host.refresh();
        }));
        reset.active = !ColorGrade.isDefault();
        return y + lay.btnH();
    }

    private int sectionCurve(int y) {
        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.curve.hint"), w), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(3);
        int gh = ToneCurveGraph.heightFor(w);
        ToneCurveGraph graph = scroll.add(new ToneCurveGraph(x, y, w, gh, () -> {
            if (!building) WorldSettings.markDirty();
        }));
        y += gh + Theme.u(3);
        ModernButton curveReset = scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.curve.reset"), ModernButton.Style.DEFAULT, () -> {
            ToneCurve.reset(ToneCurveGraph.channel());
            WorldSettings.save();
        }));
        graph.resetButton = curveReset;
        curveReset.active = !ToneCurve.isDefault(ToneCurveGraph.channel());
        return y + lay.btnH();
    }

    /** Darkens or brightens all faces with the same direction as the selected ones */
    private int sectionBright(int y) {
        int sh = lay.sliderH();
        int game = (int) Math.round(Minecraft.getInstance().options.gamma().get() * 100);
        int now = ClientOverrides.bright < 0f ? game : Math.round(ClientOverrides.bright * 100);
        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.render.bright"), "%", 0, Math.round(ClientOverrides.BRIGHT_MAX * 100), 1, now, v -> {
            if (building) return;
            int percent = (int) Math.round(v);
            ClientOverrides.bright = percent == game ? ClientOverrides.BRIGHT_GAME : percent / 100f;   // The default follows the game settings
            WorldSettings.markDirty();
        }).setDefault(game));
        return y + sh;
    }

    private int sectionFace(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);
        boolean picking = FaceSelect.active && !FaceLines.drawMode;
        List<FaceRules.Rule> rules = FaceRules.all();

        y = note("cinema.ui.render.face.description", y);
        // Only one of the two modes at a time, so it is clear what a right-click does
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.render.select.mode"), picking, on -> {
            if (building) return;
            FaceLines.setDrawMode(false);
            FaceSelect.active = on;
            host.refresh();
        }));
        y += sh + gap;
        if (picking) {
            scroll.add(new FaceHoverRow(x, y, w, sh));
            y += sh + gap;
        }
        y += Theme.u(3);
        if (rules.isEmpty()) return note("cinema.ui.render.face.empty", y);

        int swatchW = swatchW(), sg = swatchGap(), delW = deleteW();
        int sliderW = w - swatchW - sg - delW - sg;
        for (int i = 0; i < rules.size(); i++) {
            final int index = i;
            FaceRules.Rule r = rules.get(i);
            scroll.add(new FaceSwatch(x, y, swatchW, sh, r.color(), index));
            scroll.add(new FaceLevelSlider(x + swatchW + sg, y, sliderW, sh, levelLabel(i, r, sliderW),
                    Math.round(r.level * 100), v -> {
                if (building) return;
                r.level = (float) (v / 100.0);
                WorldSettings.markDirty();
            }));
            scroll.add(new ModernButton(x + w - delW, y, delW, sh, "\u00d7", ModernButton.Style.DANGER, () -> {
                FaceRules.remove(index);
                WorldSettings.save();
                host.refresh();
            }));
            y += sh + gap;
        }
        y += Theme.u(2);
        scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.face.reset"), ModernButton.Style.DEFAULT, () -> {
            FaceRules.clear();
            WorldSettings.save();
            host.refresh();
        }));
        return y + lay.btnH();
    }

    /** Adds a fading shadow or light along lines on faces */
    private int sectionLine(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);
        List<FaceLines.Line> lines = FaceLines.all();

        y = note("cinema.ui.render.line.description", y);
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.render.line.mode"), FaceLines.drawMode, on -> {
            if (building) return;
            FaceLines.setDrawMode(on);
            FaceSelect.active = on;   // Drawing lines needs face selection too
            host.refresh();
        }));
        y += sh + gap + Theme.u(3);
        if (lines.isEmpty()) return note("cinema.ui.render.line.empty", y);

        int swatchW = swatchW(), sg = swatchGap(), delW = deleteW();
        int sliderW = w - swatchW - sg - delW - sg;
        int sliderX = x + swatchW + sg;
        for (int i = 0; i < lines.size(); i++) {
            final int index = i;
            FaceLines.Line l = lines.get(i);
            FaceRules.Rule facing = new FaceRules.Rule(l.nx, l.ny, l.nz, 0f);
            int blockH = sh * 2 + gap;   // Each line has two rows, for level and blur. The strip and the remove button span both
            scroll.add(new FaceSwatch(x, y, swatchW, blockH, facing.color(), -1));
            scroll.add(new FaceLevelSlider(sliderX, y, sliderW, sh, levelLabel(i, facing, sliderW),
                    Math.round(l.level * 100), v -> {
                if (building) return;
                l.level = (float) (v / 100.0);
                FaceLines.markDirty();
            }));
            ModernSlider blur = new ModernSlider(sliderX, y + sh + gap, sliderW, sh, Tr.get("cinema.ui.render.line.blur"), "%",
                    0, 100, Math.round(l.blur * 100), v -> {
                if (building) return;
                l.blur = (float) (v / 100.0);
                FaceLines.markDirty();
            });
            blur.setDefault(80);
            scroll.add(blur);
            scroll.add(new ModernButton(x + w - delW, y, delW, blockH, "\u00d7", ModernButton.Style.DANGER, () -> {
                FaceLines.remove(index);
                host.refresh();
            }));
            y += blockH + gap + Theme.u(5);
        }
        scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.line.reset"), ModernButton.Style.DEFAULT, () -> {
            FaceLines.clear();
            host.refresh();
        }));
        return y + lay.btnH();
    }

    /** Adds the count to the heading, so it is visible while collapsed */
    private static String counted(String key, int count) {
        return count == 0 ? Tr.get(key) : Tr.get(key) + " (" + count + ")";
    }

    /** Wrapped text. Returns the next y */
    private int note(String key, int y) {
        for (String line : ConfirmDialog.wrap(host.font(), Tr.get(key), w)) {
            scrollLabels.add(new Label(line, x, y, Theme.TEXT_DIM));
            y += lay.th() + Theme.u(1);
        }
        return y + Theme.u(3);
    }

    private static int swatchW() {
        return Math.max(2, Theme.u(3));
    }

    private static int swatchGap() {
        return Math.max(2, Theme.u(4));
    }

    private int deleteW() {
        return Math.max(lay.sliderH(), Theme.u(10));
    }

    /** A name such as "1. Up", cut to leave room for the value */
    private String levelLabel(int i, FaceRules.Rule r, int sliderW) {
        String dir = FaceRules.directionKey(r);
        String name = dir != null ? Tr.get("cinema.ui.render.face.name." + dir)
                : Tr.get("cinema.ui.render.face.rule.custom", String.format("%.1f", r.x), String.format("%.1f", r.y), String.format("%.1f", r.z));
        int labelW = Math.max(8, sliderW - Theme.textWidth(host.font(), Tr.get("cinema.ui.render.face.level.bright", "100")) - Theme.u(10));
        return Theme.fit(host.font(), (i + 1) + ". " + name, labelW);
    }

    /** Right-clicking into the air with the wand opens the world tab */
    public static void showWorld() {
        renderTab = RenderTab.WORLD;
    }

    /** Opens the brightness section when it is opened from the dock */
    public static void showFace() {
        collapsed.remove("face");
    }

    public void tick() {
        WorldSettings.flush();
        RenderSync.flush(false);
    }

    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.rightX(), lay.panelY(), lay.panelW(), lay.panelH());
        for (Label l : labels) {
            Theme.text(g, host.font(), l.text(), l.x(), l.y(), l.color());
        }

        // Cards, texts and the clock scroll, so clip and shift them
        int off = scroll.offset();
        int padV = Theme.u(2);
        int padH = Theme.cardPad();
        g.enableScissor(lay.rightX(), scroll.top(), lay.rightX() + lay.panelW(), scroll.bottom());

        for (int[] s : spans) {
            int top = s[0] - off - padV;
            Theme.roundRect(g, baseX - padH, top, baseW + padH * 2, s[1] - off - top, Theme.SECTION_CARD);
        }
        for (Label l : scrollLabels) {
            Theme.text(g, host.font(), l.text(), l.x(), l.y() - off, l.color());
        }

        // The real time without the override. Tick 0 is 6:00. Only while the time section is open
        if (clockY >= 0) {
            int ticks = (int) Math.floorMod(ClientOverrides.realTime, 24000L);
            int hour = (ticks / 1000 + 6) % 24;
            int minute = (ticks % 1000) * 60 / 1000;
            Theme.text(g, host.font(),
                    // Minecraft turns %02d in language files into %s, so format the numbers here
                    Tr.get("cinema.ui.world.time.actual", String.format("%02d", hour), String.format("%02d", minute), ticks),
                    clockX, clockY - off, Theme.TEXT);
        }
        g.disableScissor();
    }
}
