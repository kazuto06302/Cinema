package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import net.kztmc.mc.cinema.compat.ShaderControl;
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
 * ワールド設定。NPCが選択されていないときの、右パネル。
 * 畳める見出しつきのセクションを縦に並べる。上のタイトルは固定で、セクションの部分は、表示範囲で切り取って、スクロールする。
 * セクションを増やすときは、buildContent に section(...) を足す。部品は scroll.add、文字は scrollLabels に足す。
 */
public final class WorldPanel {
    private record Label(String text, int x, int y, int color) {}

    /** 畳んでいるセクション(画面を開き直しても保持する) */
    private static final Set<String> collapsed = new HashSet<>();

    private static final String[] MOON_NAMES = {
            "cinema.ui.world.moon.phase.0", "cinema.ui.world.moon.phase.1",
            "cinema.ui.world.moon.phase.2", "cinema.ui.world.moon.phase.3",
            "cinema.ui.world.moon.phase.4", "cinema.ui.world.moon.phase.5",
            "cinema.ui.world.moon.phase.6", "cinema.ui.world.moon.phase.7"};

    /** 右パネルの種類。ワールド設定(天気・時間など)と、描画(描画の設定・面の黒)は、別のパネルとして開く */
    public enum Kind { WORLD, RENDER }

    /** いま開いている(開く)パネルの種類。dock の「ワールド設定」「描画」が切り替える */
    public static Kind kind = Kind.WORLD;

    /** 「描画」パネルのタブ */
    private enum RenderTab {
        RENDERING("cinema.ui.render.tab.rendering"), COLOR("cinema.ui.render.tab.color"), BRIGHTNESS("cinema.ui.render.tab.brightness");

        final String label;

        RenderTab(String label) {
            this.label = label;
        }
    }

    private static RenderTab renderTab = RenderTab.RENDERING;   // 画面を開き直しても保持する

    /** 面の選択・線を引く操作のあるタブ(明るさ)を開いているか */
    public static boolean brightnessTabOpen() {
        return renderTab == RenderTab.BRIGHTNESS;
    }

    private final ScrollArea scroll = new ScrollArea();
    // 単色の空の見本: 緑・青(クロマキー用)・マゼンタ・白・黒
    private static final int[] SKY_PRESETS = {0x00FF00, 0x00B140, 0x0000FF, 0x0047BB, 0xFF00FF, 0xFFFFFF, 0x000000};
    private final List<Label> labels = new ArrayList<>();         // 固定(タイトルと説明)
    private final List<Label> scrollLabels = new ArrayList<>();   // スクロールする
    private final List<int[]> spans = new ArrayList<>();          // 各セクションの上と下(スクロール前の座標)
    private Layout lay;
    private PanelHost host;
    private boolean building;
    private int baseX, baseW;      // 見出しとカードの位置(インデントなし)
    private int x, w;              // 中身の位置(インデントあり。各セクションは、これを使う)
    private int clockX, clockY = -1;

    /** 画面が、スクロールの処理を任せる相手 */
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

        labels.add(new Label(Tr.get(kind == Kind.RENDER ? "cinema.ui.render.title" : "cinema.ui.world.title"), fullX, y, Theme.ACCENT));
        y += lay.th() + Theme.u(8);

        // シェーダー使用中の注意(タイトルとタブの間)
        if (kind == Kind.RENDER && ShaderControl.inUse()) {
            for (String line : ConfirmDialog.wrap(host.font(), Tr.get("cinema.ui.render.shader.note"), fullW)) {
                labels.add(new Label(line, fullX, y, 0xFFFF5555));   // §c と同じ赤
                y += lay.th() + Theme.u(1);
            }
            y += Theme.u(5);
        }

        // 右上: 閉じる(ドックのボタンでも閉じられる)
        int ms = Theme.u(16);
        host.add(new DockButton(lay.rightX() + lay.panelW() - ms - Theme.u(4), lay.panelY() + Theme.u(4), ms,
                DockButton.MINIMIZE, Tr.get("cinema.dock.minimize"), host::closeWorldPanel));

        // タブ(スクロールしない)
        if (kind == Kind.RENDER) {
            RenderTab[] tabs = RenderTab.values();
            int tabW = fullW / tabs.length;
            for (int i = 0; i < tabs.length; i++) {
                RenderTab t = tabs[i];
                int tw = i == tabs.length - 1 ? fullW - tabW * i : tabW;
                host.add(new TabButton(fullX + tabW * i, y, tw, lay.btnH(), Tr.get(t.label), () -> {
                    if (renderTab == t) return;
                    renderTab = t;
                    UiSounds.tab();
                    scroll.reset();   // タブを替えたら、上から
                    host.refresh();
                }).setSelected(renderTab == t));
            }
            y += lay.btnH() + lay.gap();
        }

        // ここから下が、スクロールする部分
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

        // セクション(増やすときは、ここに1行足して、sectionXxx メソッドを書く)
        if (kind == Kind.RENDER) {
            switch (renderTab) {
                case RENDERING -> {
                    y = section("render", Tr.get("cinema.ui.world.section.render"), this::sectionRender, y);
                    // 描画する項目の選択(セクションの外。畳んでいても押せる)
                    scroll.add(new ModernButton(baseX, y, baseW, lay.btnH(), Tr.get("cinema.ui.world.render.select"),
                            ModernButton.Style.DEFAULT, () -> Minecraft.getInstance().gui.setScreen(new RenderTogglesScreen(host.screen()))));
                    y += lay.btnH();
                }
                case COLOR -> {
                    y = section("color", Tr.get("cinema.ui.world.section.color"), this::sectionColor, y);
                    y = section("curve", Tr.get("cinema.ui.world.section.curve"), this::sectionCurve, y);
                }
                case BRIGHTNESS -> y = section("face", Tr.get("cinema.ui.world.section.face"), this::sectionFace, y);
            }
        } else {
            y = section("weather", Tr.get("cinema.ui.world.section.weather"), this::sectionWeather, y);
            y = section("time", Tr.get("cinema.ui.world.section.time"), this::sectionTime, y);
            y = section("moon", Tr.get("cinema.ui.world.section.moon"), this::sectionMoon, y);
            y = section("sky", Tr.get("cinema.ui.world.section.sky"), this::sectionSky, y);
            y = section("biome", Tr.get("cinema.ui.world.section.biome"), this::sectionBiome, y);
            y = section("texture", Tr.get("cinema.ui.world.section.texture"), this::sectionTexture, y);
        }

        scroll.end(y, barX, barW);
    }

    /**
     * 見出しと中身を組み立てて、カードの範囲を記録する。畳んでいるときは、見出しだけ。
     * body は、中身の先頭の y を受け取り、中身の下端の y を返す(下の余白は、ここで足す)。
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

    // ================= セクション =================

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
        if (!ClientOverrides.weatherOn) return y;   // 上書きがオフなら、下の設定は出さない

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
        clockY = y;   // 実際の時刻は、毎フレーム描く
        y += lay.th() + Theme.u(4);

        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.time.override"), ClientOverrides.timeOn, on -> {
            if (building) return;
            ClientOverrides.timeOn = on;   // 設定値(timeTicks)には触れない
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (!ClientOverrides.timeOn) return y;   // 上書きがオフなら、下の設定は出さない

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.time.label"), "tick", 0, 24000, 10, ClientOverrides.timeTicks, v -> {
            if (building) return;
            ClientOverrides.timeTicks = (int) v;   // チェックに関係なく、設定値を変える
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
                ClientOverrides.timeTicks = ticks;   // こちらも、チェックに関係なく押せる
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
        if (!ClientOverrides.moonOn) return y;   // 上書きがオフなら、下の設定は出さない

        scroll.add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.world.moon.label"), "", 0, 7, ClientOverrides.moonPhase, v -> {
            if (building) return;
            ClientOverrides.moonPhase = (int) v;   // チェックに関係なく、設定値を変える
            WorldSettings.markDirty();
        }).setValueFormatter(v -> Tr.get(MOON_NAMES[Math.clamp(Math.round(v), 0, 7)])).setDefault(0));
        return y + sh;
    }

    // ---- 空(自分の画像に差し替える) ----
    private int sectionSky(int y) {
        int sh = lay.sliderH();

        // 単色(グリーンバック用)。画像の差し替えとは、どちらか一方
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.sky.solid"), ClientOverrides.skySolid, on -> {
            if (building) return;
            ClientOverrides.skySolid = on;
            if (on) ClientOverrides.skyOn = false;
            WorldSettings.save();
            host.refresh();
        }));
        y += sh;
        if (ClientOverrides.skySolid) {
            // 色の行。見た目は、上下のチェックの行と同じ。押すと、パレットが開く
            final ColorRow[] row = new ColorRow[1];
            row[0] = scroll.add(new ColorRow(x, y, w, sh, Tr.get("cinema.ui.world.sky.color"), () -> ClientOverrides.skyColor,
                    () -> ColorPopup.toggle(this, row[0].swatchX(), row[0].swatchY(), row[0].swatchSize(), row[0].swatchSize(),   // スクロール後の、いまの位置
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
        if (!ClientOverrides.skyOn) return y;   // 差し替えがオフなら、下の設定は出さない

        String file = ClientOverrides.skyFile;
        String label = file == null || file.isBlank() ? Tr.get("cinema.ui.world.sky.pick")
                : Tr.get("cinema.ui.world.sky.picked", net.kztmc.mc.cinema.npc.ImageNpc.shortName(file));
        scroll.add(new ModernButton(x, y, w, lay.btnH(), Theme.fit(host.font(), label, w - Theme.u(8)),
                ModernButton.Style.DEFAULT, () -> {
            String picked = net.kztmc.mc.cinema.npc.ImageNpc.choose();   // OSの画面で選ぶ。キャンセルなら null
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
        if (!ClientOverrides.biomeOn) return y;   // 上書きがオフなら、下の設定は出さない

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

        // 種類(オーバーワールド・ネザー・エンド・その他)で分けて、その中から選ぶ
        BiomeOverride.Kind current = BiomeOverride.categoryOf(ClientOverrides.biomeId);
        if (!kinds.contains(current)) current = kinds.get(0);
        List<String> kindNames = new ArrayList<>();
        for (BiomeOverride.Kind k : kinds) kindNames.add(Tr.get("cinema.ui.world.biome.kind." + k.key));
        scroll.add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.world.biome.kind"), kindNames, kinds.indexOf(current), i -> {
            if (building) return;
            List<String> inKind = BiomeOverride.ids(kinds.get(i));
            if (inKind.isEmpty()) return;
            ClientOverrides.biomeId = inKind.get(0);   // 種類を変えたら、その種類の先頭に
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

        // Sodium・Sodium Extra が入っていれば、同じ設定を共有していることを、知らせる
        String linked = RenderSync.linkedNames();
        if (!linked.isEmpty()) {
            scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.world.render.linked", linked), w),
                    x, y, Theme.TEXT_DIM));
            y += lay.th() + Theme.u(4);
        }

        // エンティティの影
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.render.shadows"), RenderSync.shadows(), on -> {
            if (building) return;
            RenderSync.setShadows(on);
        }));
        y += sh + gap;

        // 雲(処理優先 = FAST、描画優先 = FANCY)
        boolean cloudsOn = RenderSync.cloudsOn();
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.render.clouds"), cloudsOn, on -> {
            if (building) return;
            RenderSync.setClouds(on ? RenderSync.cloudQuality() : CloudStatus.OFF);
            host.refresh();
        }));
        y += sh;
        if (cloudsOn) {   // 雲を描くときだけ、種類を選べる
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

        // フォグ(オンは、バニラと同じ距離)
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.world.render.fog"), RenderSync.fogOn(), on -> {
            if (building) return;
            RenderSync.setFog(on, 1f, true);
        }));
        return y + sh;
    }

    /** 面の黒: NMS が描く6色の向きごとに、画面の上から黒を重ねる濃さ */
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

    /** トーンカーブ(折れ線。RGB / R / G / B) */
    private int sectionCurve(int y) {
        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.curve.hint"), w), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(3);
        int gh = ToneCurveGraph.heightFor(w);
        ToneCurveGraph graph = scroll.add(new ToneCurveGraph(x, y, w, gh, () -> {
            if (!building) WorldSettings.markDirty();
        }));
        y += gh + Theme.u(3);
        ModernButton curveReset = scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.curve.reset"), ModernButton.Style.DEFAULT, () -> {
            ToneCurve.reset(ToneCurveGraph.channel());   // 開いているチャンネルだけ
            WorldSettings.save();
        }));
        graph.resetButton = curveReset;
        curveReset.active = !ToneCurve.isDefault(ToneCurveGraph.channel());
        return y + lay.btnH();
    }

    private int sectionFace(int y) {
        int sh = lay.sliderH();
        int gap = Theme.rowGap(3);
        int swatchW = Math.max(2, Theme.u(3));
        int sg = Math.max(2, Theme.u(4));

        // 面の選択(カーソルの下の面と、同じ向きの面を、画面全体で光らせる)
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.render.select.mode"), FaceSelect.active, on -> {
            if (building) return;
            FaceSelect.active = on;
            if (!on) FaceLines.setDrawMode(false);
            host.refresh();
        }));
        y += sh + gap;
        // 線を引く(面の上に、影・光の線を引く。面の選択も、一緒にオンになる)
        scroll.add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.render.line.mode"), FaceLines.drawMode, on -> {
            if (building) return;
            FaceLines.setDrawMode(on);
            if (on) FaceSelect.active = true;
            host.refresh();
        }));
        y += sh + gap;
        if (FaceSelect.active) {   // カーソルの下の面を見せる
            scroll.add(new FaceHoverRow(x, y, w, sh));
            y += sh + gap;
        }
        y += Theme.u(2);

        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.face.description"), w), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(2);
        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.face.legend"), w), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(4);

        List<FaceRules.Rule> rules = FaceRules.all();
        if (rules.isEmpty()) {
            scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.face.empty"), w), x, y, Theme.TEXT_DIM));
            y += lay.th() + Theme.u(4);
        }
        int delW = Math.max(sh, Theme.u(10));
        for (int i = 0; i < rules.size(); i++) {
            final int index = i;
            FaceRules.Rule r = rules.get(i);
            String dir = FaceRules.directionKey(r);
            String name = dir != null ? Tr.get("cinema.ui.render.face.name." + dir)
                    : Tr.get("cinema.ui.render.face.rule.custom", String.format("%.1f", r.x), String.format("%.1f", r.y), String.format("%.1f", r.z));
            int sliderW = w - swatchW - sg - delW - sg;
            // 値の文字(黒 100% など)に、名前がかからないように、残りの幅に収める
            int labelW = Math.max(8, sliderW - Theme.textWidth(host.font(), Tr.get("cinema.ui.render.face.level.bright", "100")) - Theme.u(10));
            scroll.add(new FaceSwatch(x, y, swatchW, sh, r.color(), index));
            scroll.add(new FaceLevelSlider(x + swatchW + sg, y, sliderW, sh,
                    Theme.fit(host.font(), (i + 1) + ". " + name, labelW),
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
        ModernButton clear = scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.face.reset"), ModernButton.Style.DEFAULT, () -> {
            FaceRules.clear();
            WorldSettings.save();
            host.refresh();
        }));
        clear.active = !rules.isEmpty();
        y += lay.btnH() + Theme.u(6);

        // ---- 面の上の線 ----
        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.line.title"), w), x, y, Theme.TEXT));
        y += lay.th() + Theme.u(2);
        scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.line.description"), w), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(4);
        List<FaceLines.Line> lines = FaceLines.all();
        if (lines.isEmpty()) {
            scrollLabels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.render.line.empty"), w), x, y, Theme.TEXT_DIM));
            y += lay.th() + Theme.u(4);
        }
        for (int i = 0; i < lines.size(); i++) {
            final int index = i;
            FaceLines.Line l = lines.get(i);
            String dir = FaceRules.directionKey(new FaceRules.Rule(l.nx, l.ny, l.nz, 0f));
            String name = dir != null ? Tr.get("cinema.ui.render.face.name." + dir)
                    : Tr.get("cinema.ui.render.face.rule.custom", String.format("%.1f", l.nx), String.format("%.1f", l.ny), String.format("%.1f", l.nz));
            int levelW = w - delW - sg;
            int labelW = Math.max(8, levelW - Theme.textWidth(host.font(), Tr.get("cinema.ui.render.face.level.bright", "100")) - Theme.u(10));
            scroll.add(new FaceLevelSlider(x, y, levelW, sh,
                    Theme.fit(host.font(), Tr.get("cinema.ui.render.line.name", i + 1, name), labelW),
                    Math.round(l.level * 100), v -> {
                if (building) return;
                l.level = (float) (v / 100.0);
                FaceLines.markDirty();
            }));
            scroll.add(new ModernButton(x + w - delW, y, delW, sh, "\u00d7", ModernButton.Style.DANGER, () -> {
                FaceLines.remove(index);
                host.refresh();
            }));
            y += sh + gap;
            ModernSlider blur = new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.render.line.blur"), "%",
                    0, 100, Math.round(l.blur * 100), v -> {
                if (building) return;
                l.blur = (float) (v / 100.0);
                FaceLines.markDirty();
            });
            blur.setDefault(80);
            scroll.add(blur);
            y += sh + gap + Theme.u(4);
        }
        ModernButton clearLines = scroll.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.render.line.reset"), ModernButton.Style.DEFAULT, () -> {
            FaceLines.clear();
            host.refresh();
        }));
        clearLines.active = !lines.isEmpty();
        return y + lay.btnH();
    }

    /** dock の「描画」から開くとき、「面の黒」を開いた状態にする */
    public static void showFace() {
        collapsed.remove("face");
    }

    // ================= 描画 =================

    /** 毎フレーム呼ばれる */
    public void tick() {
        WorldSettings.flush();
        RenderSync.flush(false);
    }

    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.rightX(), lay.panelY(), lay.panelW(), lay.panelH());
        for (Label l : labels) {
            Theme.text(g, host.font(), l.text(), l.x(), l.y(), l.color());
        }

        // スクロールする部分(カード・文字・時計)は、表示範囲で切り取って、スクロール量だけずらして描く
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

        // 実際の(上書き前の)時刻。0 tick = 6:00。時間のセクションを開いているときだけ
        if (clockY >= 0) {
            int ticks = (int) Math.floorMod(ClientOverrides.realTime, 24000L);
            int hour = (ticks / 1000 + 6) % 24;
            int minute = (ticks % 1000) * 60 / 1000;
            Theme.text(g, host.font(),
                    // 言語ファイルの %02d は、マイクラが %s に変えてしまい、桁そろえが効かない。ここで、そろえて渡す
                    Tr.get("cinema.ui.world.time.actual", String.format("%02d", hour), String.format("%02d", minute), ticks),
                    clockX, clockY - off, Theme.TEXT);
        }
        g.disableScissor();
    }
}
