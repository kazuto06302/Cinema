package net.kztmc.mc.cinema.ui.panel.right;

import java.util.*;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;
import net.kztmc.mc.cinema.entity.*;
import net.kztmc.mc.cinema.npc.*;
import net.kztmc.mc.cinema.ui.core.*;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.PartSelection;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.inventory.CinemaCreativeScreen;
import net.kztmc.mc.cinema.ui.panel.left.ContextMenu;
import net.kztmc.mc.cinema.ui.panel.left.NpcFaces;
import net.kztmc.mc.cinema.ui.widget.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.kztmc.mc.cinema.ui.npc.PlayerFavorites;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

// 右パネル: 選択中のNPCの編集
//   最上段: 名前と削除
//   タブ  : [基本(2) | 調整(1)]
//   基本  : 位置・サイズ・向き・状態・姿勢・アニメーション・動き・固有オプション・装備・手の動作
//   調整  : パーツごとのポーズ(準備中)
// 基本の中身は長いので、ホイールと右端のスクロールバーで、上下にスクロールできる
// 各セクションは、見出しをクリックで、畳める
public final class RightPanel{
    private enum RightTab {
        MAIN("cinema.ui.right.basic"), POSE("cinema.ui.right.parts");
        final String label;
        RightTab(String label) {
            this.label = label;
        }
    }

    // ラベル。heading が true なら、見出し(右に線を引く)。scale は、文字の倍率(1 が標準)
    private record Label(String text, int x, int y, int color, boolean heading, float scale) {
        Label(String text, int x, int y, int color) {
            this(text, x, y, color, false, 1f);
        }
        Label(String text, int x, int y, int color, boolean heading) {
            this(text, x, y, color, heading, 1f);
        }
    }

    // 畳んだセクション(画面を開き直しても保持する)
    private static final Set<String> collapsed = new HashSet<>();

    private static RightTab tab = RightTab.MAIN;
    private static int scroll;   // 作り直しても保持する

    private final List<Label> fixedLabels = new ArrayList<>();    // スクロールしない(名前)
    private final List<Label> scrollLabels = new ArrayList<>();   // スクロールする
    private final List<int[]> sectionSpans = new ArrayList<>();   // 各セクションの上と下(スクロール前の座標)
    private final List<int[]> noteBars = new ArrayList<>();       // 小見出し(note)の下の項目の左に引く線 {x, 上, 下}(スクロール前の座標)
    private int barNoteY;   // 小見出しの y(これより下に置いた部品だけ、行として数える)
    private int barTop = -1, barX;   // いま組み立て中の小見出しの、線の上と x(なければ -1)
    private final java.util.Set<Integer> barRows = new java.util.HashSet<>();   // 小見出しの下に置いた部品の行(y)。1行だけなら、線を引かない
    private boolean indented;        // 小見出しの下の項目を、右へ寄せている最中か(x・w をずらしている)
    private int indentW;             // そのずらした幅(小見出しの、2文字目くらいから)
    private final ModernNumberField[] scaleFields = new ModernNumberField[3];
    // ギズモで動かしている間、表示を合わせる欄(出していないものは null)
    private final ModernNumberField[] bodyPosFields = new ModernNumberField[3];
    private final ModernNumberField[] bodyRotFields = new ModernNumberField[3];
    private final ModernNumberField[] partPosFields = new ModernNumberField[3];
    private final ModernNumberField[] partRotFields = new ModernNumberField[3];

    private ScrollPane pane;
    private Layout lay;
    private PanelHost host;
    private UUID id;
    private int x, w, contentTop, contentBottom, maxScroll;
    private AbstractWidget openPartsButton;   // 「パーツ一覧を開く」(ロック中でも押せる)
    private int baseX, baseW;          // 見出しとカードの位置(インデントなし)
    private String currentKey = "";    // 組み立て中のセクション
    private boolean headerMade;        // そのセクションの、最初の見出しを作ったか

    private int iconX, iconY, iconSize;
    private static final float NOTE_SCALE = 0.9f;

    private UUID partsNpc;                // 編集中のパーツが、どの NPC のものか(NPC が変わったら、一覧に戻す)

    // ================= 組み立て =================

    public void build(Layout lay, PanelHost host, NpcData d) {
        this.lay = lay;
        this.host = host;
        this.id = d.id();
        fixedLabels.clear();
        scrollLabels.clear();
        noteBars.clear();
        barTop = -1;
        barRows.clear();
        indented = false;
        sectionSpans.clear();
        for (ModernNumberField[] fields : List.of(scaleFields, bodyPosFields, bodyRotFields, partPosFields, partRotFields)) {
            java.util.Arrays.fill(fields, null);
        }
        if (!d.id().equals(partsNpc)) {
            partsNpc = d.id();
            PartSelection.select(null);
        }
        // ブロックとカメラには、パーツがない
        boolean block = !hasParts(d);
        if (block) tab = RightTab.MAIN;
        PartGlow.setActive(tab == RightTab.POSE);
        PartGlow.setBodyActive(tab == RightTab.MAIN);

        x = lay.rightX() + lay.pad();
        w = lay.panelW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(8);

        boolean locked = NpcManager.isLocked(d);
        int lockSize = lay.btnH();

        // 最上段: 顔の画像と名前(左)、鍵と削除(右)。名前の上にカーソルを置くと、IDを出す
        String name = NpcNames.of(d);
        iconSize = lay.btnH();
        iconX = x;
        iconY = y;
        int nameX = x + iconSize + lay.gap();
        String shownName = Theme.fit(host.font(), name, w - iconSize - lockSize * 4 - lay.gap() * 5);
        fixedLabels.add(new Label(shownName, nameX, y + (lay.btnH() - lay.th()) / 2, Theme.TEXT_TITLE));
        String idText = NpcData.PLAYER.equals(d.kind()) ? d.entityType() + " (" + d.skin().orElse("") + ")" : d.entityType();
        host.add(new NameTip(nameX, y, Math.max(1, Theme.textWidth(host.font(), shownName)), lay.btnH(), idText));
        UUID npcId = id;

        // いちばん右: 小さくする(ほかのパネルと同じ。右パネルを閉じる)
        host.add(new net.kztmc.mc.cinema.ui.widget.DockButton(x + w - lockSize, y, lockSize,
                net.kztmc.mc.cinema.ui.widget.DockButton.MINIMIZE, Tr.get("cinema.dock.minimize"), host::closeRightPanel));

        // 削除(ロック中は、押せない)
        net.kztmc.mc.cinema.ui.widget.TrashButton trash = new net.kztmc.mc.cinema.ui.widget.TrashButton(
                x + w - lockSize * 2 - lay.gap(), y, lockSize, Tr.get("cinema.ui.delete"), () -> host.confirmDelete(npcId));
        trash.active = !locked;
        host.add(trash);

        // 目: 押すと、表示と非表示を切り替える(鍵の左)
        host.add(new net.kztmc.mc.cinema.ui.widget.HideButton(x + w - lockSize * 4 - lay.gap() * 3, y, lockSize,
                () -> NpcManager.isHidden(npcId), () -> {
            NpcManager.setHidden(npcId, !NpcManager.isHidden(npcId));
            host.refresh();
        }));

        // 鍵: 押すと、ロックと解除を切り替える
        host.add(new LockButton(x + w - lockSize * 3 - lay.gap() * 2, y, lockSize,
                () -> NpcManager.isLocked(npcId), () -> {
            edit(npcId, cur -> cur.withOption(NpcManager.LOCK, NpcManager.isLocked(cur) ? 0 : 1));
            host.refresh();
        }));

        y += lay.btnH() + Theme.u(5);

        // タブ行(2:1、角丸なし)
        if (!block) {
            int mainW = w * 2 / 3;
            host.add(new TabButton(x, y, mainW, lay.btnH(), Tr.get(RightTab.MAIN.label), () -> selectTab(RightTab.MAIN)).setSelected(tab == RightTab.MAIN));
            host.add(new TabButton(x + mainW, y, w - mainW, lay.btnH(), Tr.get(RightTab.POSE.label), () -> selectTab(RightTab.POSE)).setSelected(tab == RightTab.POSE));
            y += lay.btnH() + lay.gap();
        }

        contentTop = y;
        contentBottom = lay.panelY() + lay.panelH() - lay.pad();

        // スクロールバーの分だけ、中身の幅を狭くする
        int barW = Theme.u(3);   // 細く
        int fullW = w;
        int barX = lay.rightX() + lay.panelW() - barW - Theme.u(2);   // パネルの右端に寄せる(余白の中)
        w = barX - Theme.u(2) - x;   // 中身も、右へ広げる
        baseX = x;
        baseW = w;

        // スクロールする部分は、ScrollPane が切り取りも入力も受け持つ(左パネルのリストと同じ作り)
        pane = new ScrollPane(lay.rightX(), contentTop, lay.panelW(), contentBottom - contentTop);
        pane.setScrollbar(barX, barW);
        pane.setBackground(this::paintScrollBackground);
        pane.setLocked(locked);
        openPartsButton = null;
        pane.setLockExempt(w -> w instanceof SectionHeader || w == openPartsButton);   // セクションの開閉と、パーツ一覧を開くのは、ロック中でも使える
        host.add(pane);

        int contentStart = y + Theme.u(4);   // 内容の始まりを、少し下げる
        int end = tab == RightTab.MAIN ? buildMain(d, contentStart) : buildParts(d, contentStart);

        pane.setContentEnd(end);
        pane.setScroll(scroll);              // 作り直しても、位置を保つ
        scroll = pane.scroll();
        pane.setOnScroll(v -> scroll = v);
        w = fullW;
    }

    private void selectTab(RightTab t) {
        if (tab != t) UiSounds.tab();
        if (t == RightTab.POSE && tab != RightTab.POSE) {
            // 左は、パーツ一覧にする(いま開いているパネルは、閉じる)。戻るときのために、覚えておく
            CinemaState.mainWasOpen = CinemaState.leftView == CinemaState.LeftView.MAIN;
            CinemaState.leftRequest = CinemaState.LeftView.PARTS;
        } else if (t == RightTab.MAIN && CinemaState.leftView == CinemaState.LeftView.PARTS) {
            // パーツ一覧を閉じて、開いていたパネルを元に戻す
            CinemaState.leftRequest = CinemaState.mainWasOpen ? CinemaState.LeftView.MAIN : CinemaState.LeftView.NONE;
        }
        tab = t;
        scroll = 0;
        host.refresh();
    }

    /** パーツ(ポーズ)を持つNPCか。ブロック・カメラ・パーティクル・画像・モデル・GUIには、ない */
    public static boolean hasParts(NpcData d) {
        return !(NpcData.BLOCK.equals(d.kind()) || NpcData.CAMERA.equals(d.kind()) || NpcData.PARTICLE.equals(d.kind())
                || NpcData.IMAGE.equals(d.kind()) || NpcData.MODEL.equals(d.kind()) || NpcData.GUI.equals(d.kind())
                || NpcData.CRACK.equals(d.kind()));
    }

    // 左側のパーツのボタンから、パーツのタブを開く
    public void showPartsTab() {
        if (NpcManager.get(id).map(n -> !hasParts(n)).orElse(false)) return;
        if (tab == RightTab.POSE) {
            CinemaState.leftRequest = CinemaState.LeftView.PARTS;   // タブは、そのまま。左のパネルだけ開く
            host.refresh();
        } else {
            selectTab(RightTab.POSE);
        }
    }
    // セクション同士の余白
    private static int sectionGap() {
        return Theme.u(9);
    }

    // セクションの中身の、左へのインデント
    private static int sectionIndent() {
        return Theme.u(4);
    }

    // セクションを組み立てる
    //   中身は、インデントして組み立てる
    //   畳んでいるときは、見出し以外を隠して、そのぶん詰める
    private int run(String key, IntUnaryOperator section, int y) {
        int itemsBefore = pane.count();
        int labelsBefore = scrollLabels.size();
        int barsBefore = noteBars.size();

        currentKey = key;
        headerMade = false;
        x = baseX + sectionIndent();
        w = baseW - sectionIndent();
        int next = section.applyAsInt(y);
        closeBar(next - lay.gap());   // セクションの終わりで、最後の小見出しの線を閉じる
        x = baseX;
        w = baseW;
        currentKey = "";

        if (next <= y) return next;

        boolean hasHeader = pane.count() > itemsBefore && pane.widget(itemsBefore) instanceof SectionHeader;
        if (hasHeader && isCollapsed(key)) {
            for (int i = itemsBefore + 1; i < pane.count(); i++) pane.setHidden(i, true);
            scrollLabels.subList(labelsBefore, scrollLabels.size()).clear();
            noteBars.subList(barsBefore, noteBars.size()).clear();
            next = y + headerH();
        }
        sectionSpans.add(new int[] {y, next});
        return next + sectionGap();
    }

    private <T extends AbstractWidget> T add(T widget) {
        if (widget instanceof ModernSlider slider) slider.typable();   // 値を押して、数値を入力できる
        if (barTop >= 0 && widget.getY() > barNoteY) barRows.add(widget.getY());   // 小見出しの下の、行を数える(同じ行の部品は、1行)
        return pane.add(widget);
    }

    private void label(String text, int lx, int ly, int color) {
        boolean heading = color == Theme.TEXT_DIM || color == Theme.SECTION;
        if (heading) {
            if (indented) lx -= indentW;   // 見出しは、寄せる前の位置に置く
            closeBar(ly - lay.gap());
        }
        if (heading && !headerMade && !currentKey.isEmpty()) {
            headerMade = true;
            add(new SectionHeader(baseX, ly, baseW, currentKey, text, false));
            return;
        }
        scrollLabels.add(new Label(text, lx, ly, heading ? Theme.SECTION : color, heading));
    }

    /** 小見出し。このあとに続く項目(次の小見出し・セクションの終わりまで)の左に、線を引く */
    private void note(String text, int lx, int ly) {
        if (indented) lx -= indentW;   // 呼び出し側が渡した x は、前の小見出しで寄せたあとの値。寄せる前に戻す
        closeBar(ly - lay.gap());   // 前の小見出しの線は、ここまで(x・w も戻る)
        info(text, lx, ly);
        barNoteY = ly;
        barTop = ly + (int) Math.ceil(Theme.textH() * NOTE_SCALE) + Theme.u(1);
        // 下の項目は、小見出しの2文字目くらいから書く(全角1文字ぶん右へ)。x・w を使う組み立てが、そのまま従う
        indentW = Math.round(Theme.textWidth(host.font(), "あ") * NOTE_SCALE);
        barX = lx + indentW - Theme.u(3);   // 線は、寄せた項目のすぐ左
        x += indentW;
        w -= indentW;
        indented = true;
    }

    /** 注釈(線なし)。説明やファイル名など、あとに続く項目を束ねないもの */
    private void info(String text, int lx, int ly) {
        float scale = Theme.fontScale() * NOTE_SCALE;
        String shown = Theme.fit(host.font(), text, Math.max(0, x + w - lx), scale);
        scrollLabels.add(new Label(shown, lx, ly, Theme.TEXT_NOTE, false, NOTE_SCALE));
    }

    /** ここ(y)で、いまの小見出しの項目を終える(線を閉じて、右への寄せも戻す) */
    private void endNote(int y) {
        closeBar(y - lay.gap());
    }

    /** 組み立て中の小見出しの線を、bottom で閉じる(短すぎるものは、引かない) */
    private void closeBar(int bottom) {
        // 項目(行)が1つだけなら、線は引かない
        if (barTop >= 0 && barRows.size() >= 2 && bottom > barTop + Theme.u(4)) noteBars.add(new int[] {barX, barTop, bottom});
        barTop = -1;
        barRows.clear();
        if (indented) {   // 寄せていた項目を、元の位置・幅に戻す
            x -= indentW;
            w += indentW;
            indented = false;
        }
    }

    private static void edit(UUID id, UnaryOperator<NpcData> fn) {
        NpcManager.get(id).ifPresent(cur -> NpcManager.replace(fn.apply(cur)));
    }

    // ================= タブ「基本」 =================
    private int buildMain(NpcData d, int y) {
        y = buildMainBody(d, y);
        // 透明度: プレイヤー・モブは「モディファイア」の中。カメラにはない。それ以外は、専用のセクション
        boolean modifierKind = !NpcData.CAMERA.equals(d.kind()) && !NpcData.BLOCK.equals(d.kind()) && !NpcData.PARTICLE.equals(d.kind())
                && !NpcData.IMAGE.equals(d.kind()) && !NpcData.MODEL.equals(d.kind()) && !NpcData.GUI.equals(d.kind())
                && !NpcData.CRACK.equals(d.kind());
        if (!NpcData.CAMERA.equals(d.kind()) && !NpcData.CRACK.equals(d.kind()) && !modifierKind) y = run("opacity", yy -> sectionOpacity(d, yy), y);
        // リムライト: 生き物(プレイヤー・モブ)・ブロック・モデル
        if (modifierKind || NpcData.BLOCK.equals(d.kind()) || NpcData.MODEL.equals(d.kind())) y = run("rim", yy -> sectionRim(d, yy), y);
        return y;
    }

    // ---- リムライト(輪郭に近い面を、白く光らせる) ----
    private int sectionRim(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.rim"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);
        boolean on = NpcManager.rimOn(d);
        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.right.rim.on"), on, v -> {
            edit(id, cur -> cur.withOption(NpcManager.RIM_ON, v ? 1 : 0));
            host.refresh();   // 使う/使わないで、下の設定の欄を出し入れする
        }));
        y += sh + lay.gap();
        if (!on) return y;   // 使わないときは、設定を出さない
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.strength"), "%", 0, 100, d.option(NpcManager.RIM, 60),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM, (int) v))).setDefault(60));
        y += sh + Theme.rowExtra();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.range"), "%", 0, 100, d.option(NpcManager.RIM_RANGE, 40),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM_RANGE, (int) v))).setDefault(40));
        y += sh + Theme.rowExtra();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.taper"), "%", 0, 200, d.option(NpcManager.RIM_TAPER, 100),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM_TAPER, (int) v))).setDefault(100));
        y += sh + Theme.rowExtra();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.blur"), "%", 0, 100, d.option(NpcManager.RIM_BLUR, 10),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM_BLUR, (int) v))).setDefault(10));
        y += sh + Theme.rowExtra();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.glow"), "%", 0, 100, d.option(NpcManager.RIM_GLOW, 15),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM_GLOW, (int) v))).setDefault(15));
        y += sh + Theme.rowExtra();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.glow_width"), "%", 0, 100, d.option(NpcManager.RIM_GLOW_WIDTH, 50),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM_GLOW_WIDTH, (int) v))).setDefault(50));
        y += sh + Theme.rowExtra();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.rim.angle"), "°", 0, 359, d.option(NpcManager.RIM_ANGLE, 0),
                v -> edit(id, cur -> cur.withOption(NpcManager.RIM_ANGLE, (int) v))).setDefault(0));
        y += sh + Theme.rowExtra();
        // 色の行。見た目は、上のチェックの行と同じ。押すと、パレットが開く
        java.util.function.IntSupplier current = () -> NpcManager.get(id).map(NpcManager::rimColor).orElse(0xFFFFFF);
        // パネルをスクロールすると、行の画面上の位置が変わるので、押したときの、いまの位置で開く
        final ColorRow[] row = new ColorRow[1];
        row[0] = add(new ColorRow(x, y, w, sh, Tr.get("cinema.ui.right.rim.color"), current,
                () -> ColorPopup.toggle(this, row[0].swatchX(), row[0].swatchY(), row[0].swatchSize(), row[0].swatchSize(),
                        host.screen().width, host.screen().height, current.getAsInt(), GLOW_PRESETS,
                        rgb -> edit(id, cur -> cur.withOption(NpcManager.RIM_COLOR, rgb)))));
        return y + sh + lay.gap();
    }

    // ---- 透明度 ----
    private int sectionOpacity(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.opacity"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.opacity"), "%", 0, 100, d.option(NpcManager.OPACITY, 100),
                v -> edit(id, cur -> cur.withOption(NpcManager.OPACITY, (int) v))).setDefault(100));
        return y + sh + lay.gap();
    }

    private int buildMainBody(NpcData d, int y) {
        if (NpcData.CAMERA.equals(d.kind())) {   // カメラ: 位置・向き・画角と、プレビュー
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("camera", yy -> sectionCamera(d, yy), y);
            return y;
        }
        if (NpcData.GUI.equals(d.kind())) {   // GUI画面: 位置・回転と、画像・幅・切り出し
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("gui", yy -> sectionGui(d, yy), y);
            return y;
        }
        if (NpcData.MODEL.equals(d.kind())) {   // JSONモデル: 位置・回転と、モデルの指定・大きさ
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("model", yy -> sectionModel(d, yy), y);
            return y;
        }
        if (NpcData.IMAGE.equals(d.kind())) {   // 画像: 位置・回転と、ファイル・幅
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("image", yy -> sectionImage(d, yy), y);
            return y;
        }
        if (NpcData.PARTICLE.equals(d.kind())) {   // パーティクル: 位置と、種類・数・範囲
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("particle", yy -> sectionParticle(d, yy), y);
            return y;
        }
        if (NpcData.CRACK.equals(d.kind())) {   // ひび割れ: ブロックの位置と、段階
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("crack", yy -> sectionCrack(d, yy), y);
            return y;
        }
        if (NpcData.BLOCK.equals(d.kind())) {   // ブロック: 位置・回転・大きさと、アニメーションだけ
            y = run("transform", yy -> sectionTransform(d, yy), y);
            y = run("blockanim", yy -> sectionBlock(d, yy), y);
            return y;
        }
        y = run("transform", yy -> sectionTransform(d, yy), y);
        y = run("modifier", yy -> sectionModifier(d, yy), y);
        if (NpcData.PLAYER.equals(d.kind())) {   // プレイヤー: モディファイア → 装備 → アニメーション
            y = run("equipment", yy -> sectionEquipment(d, yy), y);
            y = run("animation", yy -> sectionAnimation(d, yy), y);
        } else {
            y = run("animation", yy -> sectionAnimation(d, yy), y);
            y = run("equipment", yy -> sectionEquipment(d, yy), y);
        }
        return y;
    }

    // ---- トランスフォーム(位置・回転) ----
    private static final String[] AXES = {"X", "Y", "Z"};
    private static final int[] AXIS_COLORS = {0xFFE5534B, 0xFF57AB5A, 0xFF539BF5};

    @FunctionalInterface
    private interface AxisConsumer {
        void accept(int axis, double value);
    }

    private int sectionTransform(NpcData d, int y) {
        int lh = lay.th() + Theme.u(3);
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.transform"), x, y, Theme.SECTION);
        y += lh;

        // 位置(X・Y・Z)
        boolean rider = NpcRides.isRider(id);
        boolean arranged = NpcFill.isArranged(id);
        boolean locked = rider || arranged;
        boolean crack = NpcData.CRACK.equals(d.kind());
        boolean particle = NpcData.PARTICLE.equals(d.kind()) || crack;   // ひび割れも、位置だけ
        String positionText = Tr.get(rider ? "cinema.ui.right.transform.position.ride"
                : arranged ? "cinema.ui.right.transform.position.fill"
                : "cinema.ui.right.transform.position");
        if (particle) info(positionText, x, y);   // 位置だけ(回転がない)なら、束ねるものがないので、線も寄せもなし
        else note(positionText, x, y);
        y += lay.th() + Theme.u(2);
        double[] position = {d.x(), d.y(), d.z()};
        y = numberRow(y, position, 0.05, crack ? 1.0 : 0.1, this::changePosition, bodyPosFields, null, locked);
        y += lay.gap();

        // 回転(パーティクルには、向きがない)
        if (!particle) y = rotationRows(d, y);
        endNote(y);   // 位置・回転の線は、ここまで(下のサイズ・ボタンは、小見出しの下ではない)

        // サイズ(生き物だけ)
        Entity live = NpcManager.entityOf(id);
        boolean camera = NpcData.CAMERA.equals(d.kind());
        boolean living = !camera && !particle && !NpcData.IMAGE.equals(d.kind()) && !NpcData.MODEL.equals(d.kind()) && !NpcData.GUI.equals(d.kind()) && (live == null || live instanceof LivingEntity);
        if (living && !EntityProfiles.of(d.entityType()).hasNoScale()) {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.size"), "%", 10, 400, 5,
                    d.option(EntityFlags.SCALE, 100),
                    v -> edit(id, cur -> cur.withOption(EntityFlags.SCALE, (int) v))).setDefault(100));
            y += sh + lay.gap();
        }

        int bw = particle ? w : (w - lay.gap()) / 2;
        add(new ModernButton(x, y, bw, lay.btnH(), Tr.get("cinema.ui.right.movetomyself"),
                ModernButton.Style.DEFAULT, () -> {
            NpcManager.moveToPlayer(id);   // カメラは、自分の視点の位置と向きになる
            host.refresh();   // 位置欄の表示も、新しい値にする
        }).setDisabled(locked));
        if (!particle) add(new ModernButton(x + bw + lay.gap(), y, w - bw - lay.gap(), lay.btnH(),
                Tr.get("cinema.ui.right.facetome"), ModernButton.Style.DEFAULT, () -> {
            NpcManager.faceToPlayer(id);
            host.refresh();   // 向きの欄も、新しい値にする
        }));
        return y + lay.btnH() + lay.gap();
    }

    // 全体の回転(X: 前後に倒す / Y: 体の向き / Z: 左右に倒す)。モデル全体が回る
    private int rotationRows(NpcData d, int y) {
        note(Tr.get("cinema.ui.right.transform.rotation"), x, y);
        y += lay.th() + Theme.u(2);
        y = numberRow(y, rotationValues(d), 1.0, 1.0, this::changeRotation, bodyRotFields,
                new double[] {0, Double.NaN, 0},false);
        return y + lay.gap();
    }

    // X・Y・Z の3列の数値欄(枠の外の左上に、軸のラベル)。戻り値は、次の y
    private int numberRow(int y, double[] values, double dragPerPixel, double wheelStep, AxisConsumer onChange) {
        return numberRow(y, values, dragPerPixel, wheelStep, onChange, null, null, false);
    }

    private int numberRow(int y, double[] values, double dragPerPixel, double wheelStep, AxisConsumer onChange, ModernNumberField[] out) {
        return numberRow(y, values, dragPerPixel, wheelStep, onChange, out, null, false);
    }

    private int numberRow(int y, double[] values, double dragPerPixel, double wheelStep, AxisConsumer onChange, ModernNumberField[] out, double[] defaults, boolean disabled) {
        int labelH = lay.th() + Theme.u(2);
        int colGap = Math.max(2, Theme.u(4));
        int colW = (w - colGap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            final int axis = i;
            int cx = x + i * (colW + colGap);
            label(AXES[i], cx, y, disabled ? Theme.DISABLED : AXIS_COLORS[i]);
            ModernNumberField field = add(new ModernNumberField(cx, y + labelH, colW, lay.sliderH(), "", AXIS_COLORS[i],
                    values[i], v -> onChange.accept(axis, v)).framed().dragSpeed(dragPerPixel, wheelStep));
            if (defaults != null && !Double.isNaN(defaults[i])) field.setDefault(defaults[i]);
            field.setDisabled(disabled);
            if (out != null) out[i] = field;
        }
        return y + labelH + lay.sliderH();
    }

    /** 画像・モデルの指定の欄: 確定したとき(Enter・ほかをクリック)に反映して、「読めません」の表示も新しくする */
    private void commitRef(ModernTextField field) {
        UUID npcId = id;   // 確定は、別のNPCを選んだあとに来ることがある
        field.setOnCommit(s -> {
            String v = s.strip();
            if (!v.isEmpty()) edit(npcId, cur -> cur.withEntityType(v));
            host.refreshWhenIdle();
        });
    }

    // ---- GUI画面(画像・幅・切り出し) ----
    private int sectionGui(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.gui"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        List<String> textures = net.kztmc.mc.cinema.npc.GuiNpc.textures();
        List<String> names = new ArrayList<>();
        for (String t : textures) names.add(net.kztmc.mc.cinema.npc.GuiNpc.shortName(t));
        add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.gui.screen"), names, net.kztmc.mc.cinema.npc.GuiNpc.indexOfRef(textures, d.entityType()),
                i -> {
                    edit(id, cur -> cur.withEntityType(textures.get(i)));
                    host.refresh();   // 下の入力欄の表示も、変える
                }, host::onDropdownOpen));
        y += sh + lay.gap();

        ModernTextField ref = new ModernTextField(x, y, w, lay.btnH());
        ref.setHint(net.kztmc.mc.cinema.npc.GuiNpc.DEFAULT_TEXTURE);
        ref.setMaxLength(160);
        ref.setValue(d.entityType());
        commitRef(ref);
        add(ref);
        y += lay.btnH() + lay.gap();

        if (net.kztmc.mc.cinema.npc.GuiNpc.isFailed(d.entityType())) {
            label(Theme.fit(host.font(), "§c" + Tr.get("cinema.ui.gui.failed"), w), x, y, Theme.TEXT_NOTE);
            y += lay.th() + Theme.u(2);
        }

        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.image.width"), "", 0.1, net.kztmc.mc.cinema.npc.GuiNpc.MAX_WIDTH / 10.0, 0.1,
                net.kztmc.mc.cinema.npc.GuiNpc.width(d),
                v -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.GuiNpc.WIDTH,
                        (int) Math.clamp(Math.round(v * 10), net.kztmc.mc.cinema.npc.GuiNpc.MIN_WIDTH,
                                net.kztmc.mc.cinema.npc.GuiNpc.MAX_WIDTH))))
                .setDefault(net.kztmc.mc.cinema.npc.GuiNpc.DEFAULT_WIDTH / 10.0));
        y += sh + lay.gap();

        if (net.kztmc.mc.cinema.npc.HudTextures.is(d.entityType())) {
            y = sectionHud(d, y);   // ゲーム画面の部品: 画像ぜんぶを使うので、切り出しの大きさはいらない
        } else {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.gui.region_w"), "px", 1, 256,
                    net.kztmc.mc.cinema.npc.GuiNpc.regionW(d),
                    v -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.GuiNpc.REGION_W, (int) v)))
                    .setDefault(net.kztmc.mc.cinema.npc.GuiNpc.DEFAULT_REGION_W));
            y += sh + lay.gap();
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.gui.region_h"), "px", 1, 256,
                    net.kztmc.mc.cinema.npc.GuiNpc.regionH(d),
                    v -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.GuiNpc.REGION_H, (int) v)))
                    .setDefault(net.kztmc.mc.cinema.npc.GuiNpc.DEFAULT_REGION_H));
            y += sh + lay.gap();
        }

        if (net.kztmc.mc.cinema.npc.GuiNpc.fieldRect(d.entityType()) != null) {   // 金床の名前欄など、文字を入れる欄がある画像
            ModernTextField field = new ModernTextField(x, y, w, lay.btnH());
            field.setHint(Tr.get("cinema.ui.gui.field_text"));
            field.setMaxLength(50);
            field.setValue(net.kztmc.mc.cinema.npc.NpcTexts.get(id, net.kztmc.mc.cinema.npc.GuiNpc.FIELD_KEY));
            field.setOnChange(s -> net.kztmc.mc.cinema.npc.NpcTexts.set(id, net.kztmc.mc.cinema.npc.GuiNpc.FIELD_KEY, s));
            add(field);
            y += lay.btnH() + lay.gap();
        }

        if (net.kztmc.mc.cinema.npc.GuiNpc.isInventory(d)) {   // インベントリのときだけ: プレイヤーを出すか、誰を出すか
            boolean show = net.kztmc.mc.cinema.npc.GuiNpc.showPlayer(d);
            add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.gui.show_player"), show, on -> {
                edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.GuiNpc.SHOW_PLAYER, on ? 1 : 0));
                host.refresh();
            }));
            y += sh + lay.gap();
            if (show) {
                ModernTextField who = new ModernTextField(x, y, w, lay.btnH());
                who.setHint(Tr.get("cinema.ui.gui.player_name"));
                who.setMaxLength(16);
                who.setValue(net.kztmc.mc.cinema.npc.NpcTexts.get(id, net.kztmc.mc.cinema.npc.GuiNpc.PLAYER_KEY));
                who.setOnChange(s -> net.kztmc.mc.cinema.npc.NpcTexts.set(id, net.kztmc.mc.cinema.npc.GuiNpc.PLAYER_KEY, s.strip()));
                add(who);
                y += lay.btnH() + lay.gap();
            }
        }
        return sectionGuiItems(d, y);
    }

    // ---- GUI画面の上の、アイテム・文字 ----
    /** ゲーム画面(HUD)の設定。部品ごとに、小さい見出しでまとめる。値を変えるたびに、今の画像の指定から作り直す */
    private int sectionHud(NpcData d, int y) {
        int sh = lay.sliderH();
        net.kztmc.mc.cinema.npc.HudTextures.Hud h = net.kztmc.mc.cinema.npc.HudTextures.parse(d.entityType());
        // 変えるときは、その時点の指定を読み直す(別の欄で先に変えた値を、古い値で上書きしないため)
        java.util.function.Consumer<UnaryOperator<net.kztmc.mc.cinema.npc.HudTextures.Hud>> apply = fn -> edit(id, cur -> cur.withEntityType(
                net.kztmc.mc.cinema.npc.HudTextures.ref(fn.apply(net.kztmc.mc.cinema.npc.HudTextures.parse(cur.entityType())))));
        int headH = (int) Math.ceil(Theme.textH() * NOTE_SCALE) + Theme.u(2);
        for (String part : net.kztmc.mc.cinema.npc.HudTextures.PARTS) {
            note(Tr.get("cinema.ui.hud." + part), x, y);   // 他の注釈(note)と同じ大きさ
            y += headH;
            boolean on = h.on(part);
            add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.hud.show"), on, v -> {
                apply.accept(hh -> hh.toggle(part));
                host.refresh();   // 出す/出さないで、下の値の欄も変える
            }));
            y += sh + lay.gap();
            if (on) {
                switch (part) {
                    case "hotbar" -> y = hudNumber(y, sh, "cinema.ui.hud.sel", h.sel(), 0, 9, 1, 1,
                            v -> apply.accept(hh -> hh.withSel((int) Math.round(v))));
                    case "health" -> {
                        y = hudNumber(y, sh, "cinema.ui.hud.max", h.hm(), 1, 20, 1, 1,   // 10個ごとに段が重なる
                                v -> apply.accept(hh -> hh.withHm((int) Math.round(v))));
                        y = hudNumber(y, sh, "cinema.ui.hud.value", h.hp() / 2.0, 0, 20, 0.5, 0.5,   // ハート単位(半ハートまで)
                                v -> apply.accept(hh -> hh.withHp((int) Math.round(v * 2))));
                        String[] styles = {"normal", "poison", "wither", "frozen"};
                        List<String> names = new ArrayList<>();
                        for (String st : styles) names.add(Tr.get("cinema.ui.hud.style." + st));
                        add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.hud.style"), names, Math.max(0, List.of(styles).indexOf(h.style())),
                                i -> apply.accept(hh -> hh.withStyle(styles[i])), host::onDropdownOpen));
                        y += sh + lay.gap();
                        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.hud.hardcore"), h.hc(), v -> apply.accept(hh -> hh.withHc(v))));
                        y += sh + lay.gap();
                        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.hud.blink"), h.bl(), v -> apply.accept(hh -> hh.withBl(v))));
                        y += sh + lay.gap();
                    }
                    case "armor" -> y = hudNumber(y, sh, "cinema.ui.hud.value", h.ar() / 2.0, 0, 10, 0.5, 0.5,
                            v -> apply.accept(hh -> hh.withAr((int) Math.round(v * 2))));
                    case "food" -> {
                        y = hudNumber(y, sh, "cinema.ui.hud.value", h.fd() / 2.0, 0, 10, 0.5, 0.5,
                                v -> apply.accept(hh -> hh.withFd((int) Math.round(v * 2))));
                        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.hud.style.hunger"), h.hunger(), v -> apply.accept(hh -> hh.withHunger(v))));
                        y += sh + lay.gap();
                    }
                    case "air" -> y = hudNumber(y, sh, "cinema.ui.hud.value", h.ai(), 0, 10, 1, 1,
                            v -> apply.accept(hh -> hh.withAi((int) Math.round(v))));
                    default -> {   // xp
                        y = hudNumber(y, sh, "cinema.ui.hud.value", h.xp(), 0, 100, 1, 1,
                                v -> apply.accept(hh -> hh.withXp((int) Math.round(v))));
                        y = hudNumber(y, sh, "cinema.ui.hud.level", h.lv(), 0, 9999, 1, 1,   // 0 なら、数字は出さない
                                v -> apply.accept(hh -> hh.withLv((int) Math.round(v))));
                    }
                }
            }
            y += Theme.u(3);
        }
        return y;
    }

    /** 数値の欄(最小・最大・進む単位つき)。次の y を返す */
    private int hudNumber(int y, int sh, String labelKey, double value, double min, double max, double step, double wheel,
            java.util.function.DoubleConsumer onChange) {
        ModernNumberField field = new ModernNumberField(x, y, w, sh, Tr.get(labelKey), Theme.ACCENT, value, onChange)
                .range(min, max).step(step).dragSpeed(step * 0.2, wheel);
        if (step >= 1) field.integer();   // 整数の欄は、小数を出さない
        add(field);
        return y + sh + lay.gap();
    }

    private int sectionGuiItems(NpcData d, int y) {
        label(Tr.get("cinema.ui.gui.items"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.gui.open_editor"), ModernButton.Style.PRIMARY,
                () -> Minecraft.getInstance().gui.setScreen(new GuiEditorScreen(host.screen(), id))));
        return y + lay.btnH() + lay.gap();
    }

    // ---- JSONモデル(ID・ファイル・大きさ) ----
    private int sectionModel(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.jsonmodel"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        ModernTextField ref = new ModernTextField(x, y, w, lay.btnH());
        ref.setHint(net.kztmc.mc.cinema.npc.ModelNpc.DEFAULT_REF);
        ref.setMaxLength(160);
        ref.setValue(d.entityType());
        commitRef(ref);
        add(ref);
        y += lay.btnH() + lay.gap();

        if (net.kztmc.mc.cinema.npc.ModelNpc.isFailed(d.entityType())) {
            label(Theme.fit(host.font(), "§c" + Tr.get("cinema.ui.model.failed"), w), x, y, Theme.TEXT_NOTE);
            y += lay.th() + Theme.u(2);
        }

        add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.model.file"), ModernButton.Style.DEFAULT, () -> {
            String file = net.kztmc.mc.cinema.npc.ModelNpc.choose();   // OSの画面で選ぶ。キャンセルなら null
            if (file != null) edit(id, cur -> cur.withEntityType(file));
            host.refresh();
        }));
        y += lay.btnH() + lay.gap();

        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.size"), "%", 5, 1000, 5,
                d.option(EntityFlags.SCALE, 100),
                v -> edit(id, cur -> cur.withOption(EntityFlags.SCALE, (int) v))).setDefault(100));
        return y + sh + lay.gap();
    }

    // ---- 画像(ファイル・幅) ----
    private int sectionImage(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.image"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        info(Theme.fit(host.font(), d.entityType(), w), x, y);
        y += lay.th() + Theme.u(2);
        add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.image.change"), ModernButton.Style.DEFAULT, () -> {
            String file = net.kztmc.mc.cinema.npc.ImageNpc.choose();   // OSの画面で選ぶ。キャンセルなら null
            if (file != null) edit(id, cur -> cur.withEntityType(file));
            host.refresh();
        }));
        y += lay.btnH() + lay.gap();

        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.image.width"), "", 0.1, net.kztmc.mc.cinema.npc.ImageNpc.MAX_WIDTH / 10.0, 0.1,
                net.kztmc.mc.cinema.npc.ImageNpc.width(d),
                v -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.ImageNpc.WIDTH,
                        (int) Math.clamp(Math.round(v * 10), net.kztmc.mc.cinema.npc.ImageNpc.MIN_WIDTH,
                                net.kztmc.mc.cinema.npc.ImageNpc.MAX_WIDTH))))
                .setDefault(net.kztmc.mc.cinema.npc.ImageNpc.DEFAULT_WIDTH / 10.0));
        return y + sh + lay.gap();
    }

    // ---- パーティクル(種類・数・範囲) ----
    private int sectionParticle(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.particle"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        List<String> types = net.kztmc.mc.cinema.npc.ParticleNpc.types();
        List<String> names = new ArrayList<>();
        for (String type : types) names.add(net.kztmc.mc.cinema.npc.ParticleNpc.shortName(type));
        int current = Math.max(0, types.indexOf(d.entityType()));
        add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.particle.type"), names, current,
                i -> {
                    edit(id, cur -> cur.withEntityType(types.get(i)));
                    host.refresh();   // 色の欄を、出す・隠すため
                }, host::onDropdownOpen));
        y += sh + Theme.rowExtra();

        if (net.kztmc.mc.cinema.npc.ParticleNpc.hasColor(d.entityType())) {   // note など、色を決められる種類だけ
            boolean random = net.kztmc.mc.cinema.npc.ParticleNpc.hueRandom(d);
            add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.particle.hue.random"), random, on -> {
                edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.ParticleNpc.HUE_RANDOM, on ? 1 : 0));
                host.refresh();
            }));
            y += sh + Theme.rowExtra();
            if (!random) {
                add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.particle.hue"), "%", 0, 100,
                        net.kztmc.mc.cinema.npc.ParticleNpc.hue(d),
                        v -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.ParticleNpc.HUE, (int) v)))
                        .setDefault(0));
                y += sh + Theme.rowExtra();
            }
        }

        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.particle.count"), "", 1, net.kztmc.mc.cinema.npc.ParticleNpc.MAX_COUNT,
                net.kztmc.mc.cinema.npc.ParticleNpc.count(d),
                v -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.ParticleNpc.COUNT, (int) v)))
                .setDefault(net.kztmc.mc.cinema.npc.ParticleNpc.DEFAULT_COUNT));
        y += sh + lay.gap();

        note(Tr.get("cinema.ui.particle.range"), x, y);
        y += lay.th() + Theme.u(2);
        String[] keys = {net.kztmc.mc.cinema.npc.ParticleNpc.SIZE_X, net.kztmc.mc.cinema.npc.ParticleNpc.SIZE_Y,
                net.kztmc.mc.cinema.npc.ParticleNpc.SIZE_Z};
        double[] size = new double[3];
        for (int i = 0; i < 3; i++) size[i] = net.kztmc.mc.cinema.npc.ParticleNpc.size(d, keys[i]);
        y = numberRow(y, size, 0.1, 0.5, (axis, v) -> edit(id, cur -> cur.withOption(keys[axis],
                (int) Math.clamp(Math.round(v * 10), 1, net.kztmc.mc.cinema.npc.ParticleNpc.MAX_SIZE))),
                null, new double[] {net.kztmc.mc.cinema.npc.ParticleNpc.DEFAULT_SIZE / 10.0,
                        net.kztmc.mc.cinema.npc.ParticleNpc.DEFAULT_SIZE / 10.0,
                        net.kztmc.mc.cinema.npc.ParticleNpc.DEFAULT_SIZE / 10.0}, false);
        y += lay.gap();
        endNote(y);   // 範囲の線は、ここまで(下のボタンは、小見出しの下ではない)

        add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.particle.reroll"), ModernButton.Style.DEFAULT,
                () -> edit(id, cur -> cur.withOption(net.kztmc.mc.cinema.npc.ParticleNpc.SEED,
                        java.util.concurrent.ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE)))));
        return y + lay.btnH() + lay.gap();
    }

    // ---- カメラ(画角と、プレビュー) ----
    private int sectionCamera(NpcData d, int y) {
        int sh = lay.sliderH();
        label(Tr.get("cinema.ui.right.camera"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.camera.fov"), "", 10, 110,
                CameraNpc.fov(d),
                v -> edit(id, cur -> cur.withOption(CameraNpc.FOV, (int) v))).setDefault(CameraNpc.DEFAULT_FOV));
        y += sh + Theme.rowExtra();
        // 比率か解像度の、どちらかを「カスタム」にすると、ふたつとも、カスタムになる(ピクセル数を、入力して決める)
        List<String> ratios = new ArrayList<>(List.of(CameraNpc.RATIO_NAMES));
        ratios.add(Tr.get("cinema.ui.camera.custom"));
        add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.camera.ratio"), ratios,
                CameraNpc.ratio(d), i -> {
                    edit(id, cur -> i == CameraNpc.RATIO_NAMES.length ? CameraNpc.toCustom(cur)
                            : CameraNpc.custom(cur) ? CameraNpc.fromCustom(cur, CameraNpc.RATIO, i)
                            : cur.withOption(CameraNpc.RATIO, i));
                    host.refresh();   // 「カスタム」の入力欄を、出す・隠す
                }, host::onDropdownOpen));
        y += sh + Theme.rowExtra();
        List<String> sizes = new ArrayList<>();
        for (int px : CameraNpc.RES_LONG_SIDE) sizes.add(px + " px");
        sizes.add(Tr.get("cinema.ui.camera.custom"));
        add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.camera.resolution"), sizes,
                CameraNpc.resolution(d), i -> {
                    edit(id, cur -> i == CameraNpc.RES_LONG_SIDE.length ? CameraNpc.toCustom(cur)
                            : CameraNpc.custom(cur) ? CameraNpc.fromCustom(cur, CameraNpc.RES, i)
                            : cur.withOption(CameraNpc.RES, i));
                    host.refresh();
                }, host::onDropdownOpen));
        y += sh + Theme.rowExtra();
        if (CameraNpc.custom(d)) {   // カスタム: 映像の横・縦を、ピクセル数で入力する
            int[] size = CameraNpc.customSize(d);
            int gap = Theme.u(4);
            int half = (w - gap) / 2;
            add(new ModernNumberField(x, y, half, sh, Tr.get("cinema.ui.camera.width"), Theme.TEXT_DIM, size[0],
                    v -> edit(id, cur -> cur.withOption(CameraNpc.CUSTOM_W, (int) v))).integer()
                    .range(CameraNpc.MIN_PIXELS, CameraNpc.MAX_PIXELS).framed().dragSpeed(2.0, 16.0));
            add(new ModernNumberField(x + half + gap, y, w - half - gap, sh, Tr.get("cinema.ui.camera.height"), Theme.TEXT_DIM, size[1],
                    v -> edit(id, cur -> cur.withOption(CameraNpc.CUSTOM_H, (int) v))).integer()
                    .range(CameraNpc.MIN_PIXELS, CameraNpc.MAX_PIXELS).framed().dragSpeed(2.0, 16.0));
            y += sh + Theme.rowExtra();
        }
        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.camera.grid"), CameraNpc.grid(d),
                on -> edit(id, cur -> cur.withOption(CameraNpc.GRID, on ? 1 : 0))));   // このカメラだけ
        y += sh + Theme.rowExtra();
        // 背景ぼかし(このカメラの映像だけ)
        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.camera.dof"), CameraNpc.dof(d), on -> {
            edit(id, cur -> cur.withOption(CameraNpc.DOF, on ? 1 : 0));
            host.refresh();   // 使う/使わないで、下の設定の欄を出し入れする
        }));
        y += sh + Theme.rowExtra();
        if (CameraNpc.dof(d)) {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.camera.dof.focus"), "", 0.5, 64, 0.1, CameraNpc.dofFocus(d),
                    v -> edit(id, cur -> cur.withOption(CameraNpc.DOF_FOCUS, (int) Math.round(v * 10))))
                    .setDefault(CameraNpc.DEFAULT_DOF_FOCUS / 10.0));
            y += sh + Theme.rowExtra();
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.camera.dof.range"), "", 0, 10, 0.1, CameraNpc.dofRange(d),
                    v -> edit(id, cur -> cur.withOption(CameraNpc.DOF_RANGE, (int) Math.round(v * 10))))
                    .setDefault(CameraNpc.DEFAULT_DOF_RANGE / 10.0));
            y += sh + Theme.rowExtra();
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.camera.dof.blur"), "%", 0, 100, CameraNpc.dofBlur(d),
                    v -> edit(id, cur -> cur.withOption(CameraNpc.DOF_BLUR, (int) v))).setDefault(CameraNpc.DEFAULT_DOF_BLUR));
            y += sh + Theme.rowExtra();
        }
        add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.camera.preview"), CameraPreview.isOpen(),
                CameraPreview::setOpen));
        return y + sh + lay.gap();
    }

    private static final int[] GLOW_PRESETS = {0xFFFFFF, 0xFF5555, 0xFFAA00, 0xFFFF55, 0x55FF55,
            0x55FFFF, 0x5555FF, 0xFF55FF, 0xAAAAAA, 0x000000};

    // ---- 修飾(状態 + エンティティ固有の設定) ----
    private int sectionModifier(NpcData d, int y) {
        Entity live = NpcManager.entityOf(id);
        boolean living = live == null || live instanceof LivingEntity;
        boolean canBaby = live != null && EntityReflect.hasMethodBefore(live, "setBaby", Mob.class);

        EntityProfile profile = EntityProfiles.of(d.entityType());
        // {キー, 名前, 対応しているか("1"/"0")}。対応していないものも、灰色で並べる。発光は、一番うしろ(色の四角が、その右に付く)
        List<String[]> flags = new ArrayList<>();
        flags.add(new String[] {EntityFlags.FIRE, Tr.get("cinema.ui.right.fire"),
                !profile.isStateHidden(EntityFlags.FIRE) && !EntityFlags.isFireImmune(d.entityType()) ? "1" : "0"});
        flags.add(new String[] {EntityFlags.BABY, Tr.get("cinema.ui.right.child"), canBaby ? "1" : "0"});
        flags.add(new String[] {EntityFlags.DAMAGE, Tr.get("cinema.ui.right.damage"), living ? "1" : "0"});
        flags.add(new String[] {EntityFlags.GHOST, Tr.get("cinema.ui.right.ghost"),
                !profile.isStateHidden(EntityFlags.GHOST) ? "1" : "0"});
        flags.add(new String[] {EntityFlags.GLOW, Tr.get("cinema.ui.right.glow"),
                !profile.isStateHidden(EntityFlags.GLOW) ? "1" : "0"});
        if (flags.stream().noneMatch(f -> "1".equals(f[2]))) flags.clear();   // 1つも対応していなければ、欄ごと出さない
        List<EntityOption> specs = profile.options();
        List<NpcPose> poses = NpcData.PLAYER.equals(d.kind())
                ? NpcPose.PLAYER : profile.poses();
        boolean hasPoseOptions = poses.size() > 1 || NpcData.PLAYER.equals(d.kind());

        label(Tr.get("cinema.ui.right.modifier"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        if (!flags.isEmpty()) {
            // 正方形のボタンを並べる(入らなければ、次の行へ)。各行は、パネルの中央にそろえる。オンのときは、枠の色が変わる
            int g = Math.max(2, lay.gap());
            int sw = Theme.u(15);          // 色の四角
            // 正方形(偶数にして、中身を、ぴったり中央に置く)。画面が小さいときは、全部が1行に入るまで、枠を小さくする
            boolean glowShown = flags.stream().anyMatch(f -> EntityFlags.GLOW.equals(f[0]) && "1".equals(f[2]) && d.option(f[0], 0) == 1);
            int count = flags.size();
            int fit = (w - (count - 1) * g - (glowShown ? g + sw : 0)) / Math.max(1, count);
            int side = Math.max(Theme.u(16), Math.min(Theme.u(40), fit)) & ~1;

            // 1回目: どの行に入るか、各行の幅を調べる
            List<Integer> rowWidths = new ArrayList<>();
            int rowW = 0;
            for (String[] flag : flags) {
                boolean glowOn = EntityFlags.GLOW.equals(flag[0]) && "1".equals(flag[2]) && d.option(flag[0], 0) == 1;
                int need = side + (glowOn ? g + sw : 0);
                if (rowW > 0 && rowW + g + need > w) {
                    rowWidths.add(rowW);
                    rowW = 0;
                }
                rowW += (rowW > 0 ? g : 0) + need;
            }
            rowWidths.add(rowW);

            // 2回目: 置く
            int row = 0;
            int cx = x + (w - rowWidths.get(0)) / 2;
            int used = 0;
            for (String[] flag : flags) {
                String key = flag[0];
                boolean supported = "1".equals(flag[2]);
                String tip = flag[1].replaceFirst("^\\S+\\s+", "");   // 先頭の絵文字は、ホバーの文字から除く
                boolean on0 = supported && d.option(key, 0) == 1;
                boolean glowOn = EntityFlags.GLOW.equals(key) && on0;
                int need = side + (glowOn ? g + sw : 0);
                if (used > 0 && used + g + need > w) {   // 1回目と同じ判定で、次の行へ
                    row++;
                    cx = x + (w - rowWidths.get(row)) / 2;
                    used = 0;
                    y += side + g;
                }
                used += (used > 0 ? g : 0) + need;
                ToggleIconButton button = new ToggleIconButton(cx, y, side, side, key, tip, on0, on -> {
                    edit(id, cur -> cur.withOption(key, on ? 1 : 0));
                    if (EntityFlags.GLOW.equals(key)) host.refresh();   // 色の四角を、出す・隠す
                });
                button.setSupported(supported);   // active は、ScrollPane に戻されるので、使わない
                add(button);
                cx += side + g;
                if (glowOn) {
                    // 発光の右: いまの色の四角。押すと、パレットが手前に開く
                    int sx = cx, sy = y + (side - sw) / 2;
                    add(new ColorSwatch(sx, sy, sw, sw,
                            () -> NpcManager.get(id).map(n -> n.option(EntityFlags.GLOW_COLOR, EntityFlags.GLOW_COLOR_DEFAULT))
                                    .orElse(EntityFlags.GLOW_COLOR_DEFAULT),
                            () -> ColorPopup.toggle(this, sx, sy, sw, sw, host.screen().width, host.screen().height,
                                    NpcManager.get(id).map(n -> n.option(EntityFlags.GLOW_COLOR, EntityFlags.GLOW_COLOR_DEFAULT))
                                            .orElse(EntityFlags.GLOW_COLOR_DEFAULT),
                                    GLOW_PRESETS, rgb -> edit(id, cur -> cur.withOption(EntityFlags.GLOW_COLOR, rgb)))));
                    cx += sw + g;
                }
            }
            y += side + g;
        }

        // 透明度(火・子供などのボタンの下)
        int opacityH = lay.sliderH();
        add(new ModernSlider(x, y, w, opacityH, Tr.get("cinema.ui.right.opacity"), "%", 0, 100, d.option(NpcManager.OPACITY, 100),
                v -> edit(id, cur -> cur.withOption(NpcManager.OPACITY, (int) v))).setDefault(100));
        y += opacityH + Theme.rowExtra();

        // エンティティ固有の設定(色・種類など。プロフィールが宣言したものだけ)
        boolean isPlayer = NpcData.PLAYER.equals(d.kind());
        if (isPlayer) {
            // プレイヤー: 「ネームタグ」と「ケープ」の、2つの note に分ける(「個別設定」は出さない)
            y += Theme.u(2);
            note(Tr.get("cinema.ui.player.nametag"), x, y);
            y += lay.th();
            // 「ネームタグを表示」→(オンのときだけ)名前の入力欄2つ
            for (EntityOption spec : specs) if (isNameTagOption(spec)) y = addOption(d, spec, y);
            if (d.option(net.kztmc.mc.cinema.entity.profile.PlayerProfile.NAME_TAG, 0) == 1) y = playerNameFields(d, y);

            y += Theme.u(2);
            note(Tr.get("cinema.ui.player.cape.section"), x, y);
            y += lay.th();
            // 「ケープを表示」→(オンのときだけ)ケープの種類→ケープの位置(開き・左右)
            for (EntityOption spec : specs) if (isCapeVisibleOption(spec)) y = addOption(d, spec, y);
            if (d.option(net.kztmc.mc.cinema.entity.profile.PlayerProfile.CAPE, 1) == 1) {
                y = playerCapeButton(d, y);
                for (EntityOption spec : specs) if (!isNameTagOption(spec) && !isCapeVisibleOption(spec)) y = addOption(d, spec, y);
            }
        } else if (!specs.isEmpty()) {
            y += Theme.u(2);
            note(Tr.get("cinema.ui.right.entityoption"), x, y);
            y += lay.th();
            for (EntityOption spec : specs) y = addOption(d, spec, y);
        }
        y = sectionPose(d, y);
        return y + lay.gap();
    }

    private static boolean isCapeVisibleOption(EntityOption spec) {
        return net.kztmc.mc.cinema.entity.profile.PlayerProfile.CAPE.equals(spec.key());
    }

    private static boolean isNameTagOption(EntityOption spec) {
        return net.kztmc.mc.cinema.entity.profile.PlayerProfile.NAME_TAG.equals(spec.key());
    }

    /** エンティティ固有の設定の、1行(チェック・選択・スライダー)。置いた行の下の y を返す */
    private int addOption(NpcData d, EntityOption spec, int y) {
        int sh = lay.sliderH();
        boolean capeOn = d.option(net.kztmc.mc.cinema.entity.profile.PlayerProfile.CAPE, 1) == 1;
        {
            // 「ケープを表示」がオフなら、ケープの詳細(開き・左右)は出さない
            if (!capeOn && ("cape_open".equals(spec.key()) || "cape_side".equals(spec.key()))) return y;
            String optionLabel = Tr.maybe(spec.label());
            List<String> optionNames = spec.names().stream().map(Tr::maybe).toList();
            if (spec.kind() == EntityOption.Kind.CHECKBOX) {
                add(new ModernCheckbox(x, y, w, sh, optionLabel, d.option(spec.key(), spec.def()) == 1,
                        on -> {
                            edit(id, cur -> cur.withOption(spec.key(), on ? 1 : 0));
                            if (net.kztmc.mc.cinema.entity.profile.PlayerProfile.CAPE.equals(spec.key())
                                    || net.kztmc.mc.cinema.entity.profile.PlayerProfile.NAME_TAG.equals(spec.key())) host.refresh();   // 続きの項目を、出す・隠す
                        })
                );//.setDefault(spec.def() == 1));
            } else if (spec.kind() == EntityOption.Kind.DROPDOWN) {
                add(new ModernDropdown(x, y, w, sh, optionLabel, optionNames, d.option(spec.key(), spec.def()),
                        i -> edit(id, cur -> cur.withOption(spec.key(), i)), host::onDropdownOpen)
                );//.setDefault(spec.def()));
            } else {
                ModernSlider slider = new ModernSlider(x, y, w, sh, optionLabel, "",
                        spec.min(), spec.max(), d.option(spec.key(), spec.def()),
                        v -> edit(id, cur -> cur.withOption(spec.key(), (int) v)));
                slider.setDefault(spec.def());
                if (!optionNames.isEmpty()) {
                    slider.setValueFormatter(v -> {
                        int i = Math.clamp(Math.round(v), 0, optionNames.size() - 1);
                        return optionNames.get(i);
                    });
                }
                add(slider);
            }
            y += sh + Theme.rowExtra();
        }
        return y;
    }

    // ---- 姿勢・モデル ----
    private int sectionPose(NpcData d, int y) {
        int pgap = Math.max(1, Theme.u(3));

        // 姿勢: モブごとに、意味のあるものだけを出す(選べるものがなければ、欄ごと出さない)
        List<NpcPose> poses = NpcData.PLAYER.equals(d.kind())
                ? NpcPose.PLAYER : EntityProfiles.of(d.entityType()).poses();
        if (poses.size() > 1) {
            y += Theme.u(2);
            note(Tr.get("cinema.ui.right.pose"), x, y);
            y += lay.th();
            int pw = (w - pgap * (poses.size() - 1)) / poses.size();
            for (int i = 0; i < poses.size(); i++) {
                NpcPose p = poses.get(i);
                add(new ModernButton(x + i * (pw + pgap), y, pw, lay.btnH(), Tr.get(p.labelKey), ModernButton.Style.DEFAULT, () -> {
                    edit(id, cur -> cur.withPose(p));
                    host.refresh();
                }).setSelected(d.npcPose() == p));
            }
            y += lay.btnH() + lay.gap();
        }

        // スキンとモデル(腕の太さ): プレイヤーのみ
        if (NpcData.PLAYER.equals(d.kind())) {
            y += Theme.u(2);
            note(Tr.get("cinema.ui.skin.label"), x, y);
            y += lay.th();
            UUID npcId = id;
            int randomW = Theme.u(56);
            int starW = lay.btnH() + Theme.u(4);
            String skin = d.skin().orElse("");
            add(new ModernButton(x + w - randomW - pgap - starW, y, starW, lay.btnH(), PlayerFavorites.is(skin) ? "★" : "☆",
                    ModernButton.Style.DEFAULT, () -> {
                PlayerFavorites.toggle(skin);
                host.refresh();
            }).setDisabled(skin.isBlank()).setTooltip(Tr.get("cinema.ui.skin.favorite.tip")));
            ModernTextField skinField = new ModernTextField(x, y, w - randomW - starW - pgap * 2, lay.btnH());
            skinField.setHint(Tr.get("cinema.ui.left.username"));
            skinField.setMaxLength(16);
            skinField.setCharFilter(cp -> cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_'));
            skinField.setValue(skin);
            skinField.setOnCommit(s -> {
                NpcManager.setSkin(npcId, s);
                host.refresh();
            });
            add(skinField);
            add(new ModernButton(x + w - randomW, y, randomW, lay.btnH(), Tr.get("cinema.ui.skin.random"),
                    ModernButton.Style.DEFAULT, () -> net.kztmc.mc.cinema.npc.RandomSkins.find(name -> {
                if (name == null) tell(Tr.get("cinema.ui.skin.random.fail"));
                else NpcManager.setSkin(npcId, name);
                host.refreshWhenIdle();
            })).setTooltip(Tr.get("cinema.ui.skin.random.tip")));
            y += lay.btnH() + lay.gap();

            note(Tr.get("cinema.ui.right.skinmodel"), x, y);
            y += lay.th();
            String[] modelLabels = {
                    Tr.get("cinema.ui.right.model.auto"),
                    Tr.get("cinema.ui.right.model.normal"),
                    Tr.get("cinema.ui.right.model.slim")
            };
            String[] modelValues = {null, "wide", "slim"};
            int mw = (w - pgap * 2) / 3;
            for (int i = 0; i < 3; i++) {
                String value = modelValues[i];
                add(new ModernButton(x + i * (mw + pgap), y, mw, lay.btnH(), modelLabels[i],
                        ModernButton.Style.DEFAULT, () -> {
                    edit(id, cur -> cur.withModel(Optional.ofNullable(value)));
                    host.refresh();
                }).setSelected(Objects.equals(d.model().orElse(null), value)));
            }
            y += lay.btnH() + lay.gap();
        }
        return y;
    }

    // ---- アニメーション(時間・歩行・腕) ----
    private int sectionAnimation(NpcData d, int y) {
        int lh = lay.th() + Theme.u(3);
        int sh = lay.sliderH();

        Entity live = NpcManager.entityOf(id);
        boolean living = live == null || live instanceof LivingEntity;   // エンドクリスタルやボートは、生き物ではない
        boolean isPlayer = NpcData.PLAYER.equals(d.kind());
        boolean showWalk = living && (isPlayer || EntityProfiles.of(d.entityType()).walks());
        boolean showArms = living && (isPlayer || EntityProfiles.of(d.entityType()).isHumanoid());

        label(Tr.get("cinema.ui.right.animation"), x, y, Theme.SECTION);
        y += lh;

        // 時間
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.animation.frame"), "tick", 0,
                EntityTweaks.animTickMax(d.entityType()), 0.1, d.animTickOrDefault(),
                v -> edit(id, cur -> cur.withAnimTick((float) v)))
                .setDefault(EntityTweaks.defaultAnimTick(d.entityType())));
        y += sh + Theme.rowExtra();

        // 歩行
        if (showWalk) {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.movement.walk"), "%", -100, 100,
                    d.option(EntityMotion.WALK, 0), v -> edit(id, cur -> cur.withOption(EntityMotion.WALK, (int) v)))
                    .setDefault(0));
            y += sh + Theme.rowExtra();
        }

        // 腕(構える・振る)
        if (showArms) {
            add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.right.movement.ready"),
                    d.option(EntityMotion.ARMS, 0) == 1,
                    on -> edit(id, cur -> cur.withOption(EntityMotion.ARMS, on ? 1 : 0))));//.setDefault(false));
            y += sh + Theme.rowExtra();
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.movement.swing"), "%", 0, 100, 1,
                    d.option(EntityMotion.SWING, 0),
                    v -> edit(id, cur -> cur.withOption(EntityMotion.SWING, (int) v))).setDefault(0));
            y += sh + Theme.rowExtra();
        }
        return y + lay.gap();
    }

    // ---- 装備 ----
    private int sectionEquipment(NpcData d, int y) {
        EntityProfile profile = EntityProfiles.of(d.entityType());
        if (profile.equipmentMode() == EquipmentMode.NONE) return y;   // 装備欄なし(手の動作も出さない)

        int lh = lay.th() + Theme.u(3);
        int sh = lay.sliderH();

        // スロットは、クリックで外す。右クリックで装飾(エンチャント光沢・トリム)。入れるのは、インベントリの画面から
        label(Theme.fit(host.font(), Tr.get("cinema.ui.right.equipment"), w), x, y, Theme.SECTION);
        y += lh;

        // メインハンドだけの装備欄(落下ブロック・額縁など)
        if (profile.isMainHandOnly()) return sectionHeldItem(d, y, profile.heldItemLabelOrDefault()) - lay.gap();   // 下の余白は、セクションの間隔だけにする

        // 動物(馬・豚・狼など): 動物ごとの、1〜2個のスロットだけ。手や防具の欄はない
        boolean animalGear = profile.hasAnimalGear();
        var animalLayout = profile.equipmentMode() == EquipmentMode.ANIMAL
                ? net.kztmc.mc.cinema.entity.AnimalSlots.of(d.entityType()) : null;
        if (animalLayout != null) {
            int agap = Math.max(1, Theme.u(3));
            int aw = (w - agap * 3) / 4;   // 通常の装備の1マスと同じ大きさ
            int ah = Math.max(Theme.u(26), 26);
            int total = aw * animalLayout.size() + agap * (animalLayout.size() - 1);
            int startX = x + (w - total) / 2;
            for (int i = 0; i < animalLayout.size(); i++) {
                addSlotButton(d, animalLayout.get(i).key(), startX + i * (aw + agap), y, aw, ah, animalGear);
            }
            return y + ah;   // 下の余白は、セクションの間隔だけにする
        }

        // 6スロットを、1行に並べる(メイン・オフ・頭・胴・脚・足)
        int cgap = Math.max(1, Theme.u(2));
        int cw = (w - cgap * 5) / 6;
        int ch = Math.max(Theme.u(26), 26);
        EquipmentSlot[] order = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD,
                EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < order.length; i++) {
            addSlotButton(d, order[i], x + i * (cw + cgap), y, cw, ch, animalGear);
        }
        y += ch + lay.gap();

        // エリトラの開き具合(胴に着けているときだけ)
        boolean elytra = EntityMotion.isElytra(EquipmentEdit.stackOf(d, EquipmentSlot.CHEST))
                && (NpcData.PLAYER.equals(d.kind()) || profile.isHumanoid());
        if (elytra) {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.elytra"), "%", 0, 100, d.option(EntityMotion.ELYTRA, 0),
                    v -> edit(id, cur -> cur.withOption(EntityMotion.ELYTRA, (int) v))).setDefault(0));
            y += sh + Theme.rowExtra();
        }

        // 手の動作(使えるアイテムを持っているときだけ)
        ItemStack mainItem = EquipmentEdit.stackOf(d, EquipmentSlot.MAINHAND);
        ItemStack offItem = EquipmentEdit.stackOf(d, EquipmentSlot.OFFHAND);
        boolean anyMotion = EntityMotion.isSpear(mainItem) || hasUseMotion(mainItem) || hasUseMotion(offItem)
                || mainItem.is(Items.CROSSBOW) || offItem.is(Items.CROSSBOW);
        if (anyMotion) {
            // 同じセクションの中の2つ目の見出し(畳める部品にはならない)
            label(Tr.get("cinema.ui.right.handmovements"), x, y, Theme.SECTION);
            y += lh;
        }

        if (EntityMotion.isSpear(mainItem)) {
            // 槍: 突き(ジャブ)と突進(チャージ)は、別の動作。どちらの進み具合も、同じスライダーで決める
            add(new ModernDropdown(x, y, w, sh, Tr.get("cinema.ui.right.handmovements.spear.attack"), java.util.Arrays.stream(EntityMotion.SPEAR_NAMES).map(Tr::get).toList(),
                    d.option(EntityMotion.SPEAR, 0),
                    i -> edit(id, cur -> cur.withOption(EntityMotion.SPEAR, i)), host::onDropdownOpen));
            //.setDefault(0));
            y += sh + Theme.rowExtra();
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.handmovements.spear.motion"), "%", 0, 100, d.option(EntityMotion.SPEAR_AMOUNT, 50),
                    v -> edit(id, cur -> cur.withOption(EntityMotion.SPEAR_AMOUNT, (int) v))).setDefault(50));
            y += sh + Theme.rowExtra();
        } else if (hasUseMotion(mainItem)) {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.handmovements.mainhand.motion"), "%", 0, 100,
                    d.option(EntityMotion.USE_MAIN, EntityMotion.defaultUse(mainItem)),
                    v -> edit(id, cur -> cur.withOption(EntityMotion.USE_MAIN, (int) v)))
                    .setDefault(EntityMotion.defaultUse(mainItem)));
            y += sh + Theme.rowExtra();
        }
        if (offItem.is(Items.SHIELD)) {
            // オフハンドの盾: 構えるかどうか(スライダーではなく、チェック)
            add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.right.handmovement.block"), d.option(EntityMotion.USE_OFF, 0) > 0,
                    on -> edit(id, cur -> cur.withOption(EntityMotion.USE_OFF, on ? 100 : 0))));
            y += sh + Theme.rowExtra();
        } else if (hasUseMotion(offItem)) {
            add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.handmovements.offhand.motion"), "%", 0, 100,
                    d.option(EntityMotion.USE_OFF, EntityMotion.defaultUse(offItem)),
                    v -> edit(id, cur -> cur.withOption(EntityMotion.USE_OFF, (int) v)))
                    .setDefault(EntityMotion.defaultUse(offItem)));
            y += sh + Theme.rowExtra();
        }
        if (mainItem.is(Items.CROSSBOW) || offItem.is(Items.CROSSBOW)) {
            add(new ModernCheckbox(x, y, w, sh, Tr.get("cinema.ui.right.handmovement.charged"), d.option(EntityMotion.LOADED, 0) == 1,
                    on -> edit(id, cur -> cur.withOption(EntityMotion.LOADED, on ? 1 : 0))));//.setDefault(false));
            y += sh + Theme.rowExtra();
        }
        return anyMotion || elytra ? y : y - lay.gap();   // 下の余白は、セクションの間隔だけにする
    }

    // 持ち物がそのまま内容物のエンティティ(落下ブロック・額縁): メインハンドのスロットだけ(中央に置く)
    private int sectionHeldItem(NpcData d, int y, String heldLabel) {
        return sectionHeldItem(d, y, heldLabel, EquipmentEdit.ghostOf(EquipmentSlot.MAINHAND));
    }


    private int sectionHeldItem(NpcData d, int y, String heldLabel, ItemStack ghost) {
        int cgap = Math.max(1, Theme.u(3));
        int cw = (w - cgap * 3) / 4;   // 通常の装備の1マスと同じ大きさ
        int ch = Math.max(Theme.u(26), 26);
        ItemStack stack = EquipmentEdit.stackOf(d, EquipmentSlot.MAINHAND);

        UUID npcId = d.id();
        ItemButton slot = new ItemButton(x + (w - cw) / 2, y, cw, ch, stack,
                EquipmentEdit.ghostOf(EquipmentSlot.MAINHAND), b -> {
            ItemStack current = currentStack(npcId, EquipmentSlot.MAINHAND);   // クリック時点の最新の装備
            if (Modifiers.shift()) {   // Shift+クリック(左右とも): 外す
                if (!current.isEmpty()) {
                    EquipmentEdit.set(npcId, EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    host.refresh();
                }
                return;
            }
            if (b == 0) openInventory();
            else if (current.isEmpty()) UiSounds.deny();   // 右クリック: 装飾(空のときは、できない)
            else Minecraft.getInstance().gui.setScreen(new EquipmentMenuScreen(host.screen(), heldLabel,
                    () -> currentStack(npcId, EquipmentSlot.MAINHAND), s -> EquipmentEdit.set(npcId, EquipmentSlot.MAINHAND, s)));
        });
        slot.tip(stack.isEmpty() ? heldLabel + "\n" + Tr.get("cinema.ui.right.equipment.click.none")
                : heldLabel + ": " + stack.getHoverName().getString() + "\n" + Tr.get("cinema.ui.right.equipment.click.held.item"));
        add(slot);
        y += ch + lay.gap();

        return y;
    }
    // ---- ブロック(スロットと、アニメーション) ----
    private int sectionCrack(NpcData d, int y) {
        label(Tr.get("cinema.ui.right.crack"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);
        int sh = lay.sliderH();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.crack.stage"), "", 1, CrackNpc.MAX_STAGE,
                d.option(CrackNpc.STAGE, CrackNpc.DEFAULT_STAGE),
                v -> edit(id, cur -> cur.withOption(CrackNpc.STAGE, (int) v))).setDefault(CrackNpc.DEFAULT_STAGE));
        return y + sh + lay.gap();
    }

    private int sectionBlock(NpcData d, int y) {
        label(Tr.get("cinema.ui.right.block"), x, y, Theme.SECTION);
        y += lay.th() + Theme.u(3);

        // スロット: 入れたブロックのアイテムが、表示するブロックになる(空なら、チェスト)
        y = sectionHeldItem(d, y, Tr.get("cinema.ui.right.block"), new ItemStack(Items.CHEST));

        // アニメーション(開き具合・揺れ)と、周りを照らすか: そのブロックが持つ項目だけ
        List<EntityOption> specs = BlockProps.optionsOf(BlockProps.idOf(d));
        int sh = lay.sliderH();
        add(new ModernSlider(x, y, w, sh, Tr.get("cinema.ui.right.crack.stage"), "", 0, CrackNpc.MAX_STAGE,
                d.option(CrackNpc.STAGE, 0),
                v -> edit(id, cur -> cur.withOption(CrackNpc.STAGE, (int) v))).setDefault(0));
        y += sh + Theme.rowExtra();
        for (EntityOption spec : specs) {
            if (spec.kind() == EntityOption.Kind.CHECKBOX) {
                add(new ModernCheckbox(x, y, w, sh, Tr.maybe(spec.label()), d.option(spec.key(), spec.def()) == 1,
                        on -> edit(id, cur -> cur.withOption(spec.key(), on ? 1 : 0))));
            } else {
                add(new ModernSlider(x, y, w, sh, Tr.maybe(spec.label()), "", spec.min(), spec.max(),
                        d.option(spec.key(), spec.def()),
                        v -> edit(id, cur -> cur.withOption(spec.key(), (int) v))).setDefault(spec.def()));
            }
            y += sh + Theme.rowExtra();
        }
        return y + lay.gap();
    }

    // 使用モーション(弓・クロスボウ・トライデント・盾・食べ物など)があるアイテムか
    private static boolean hasUseMotion(ItemStack stack) {
        return !stack.isEmpty() && !"NONE".equals(stack.getUseAnimation().name());
    }

    // クリエ画面を、ゲームモード・OP に関係なく開く(サーバーへは何も送らない)
    private static void openInventory() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        mc.gui.setScreen(new CinemaCreativeScreen(player, player.connection.enabledFeatures(), true));
        UiSounds.inventory();
    }

    private void addSlotButton(NpcData d, EquipmentSlot slot, int bx, int by, int bw, int bh, boolean animalGear) {
        UUID npcId = d.id();
        ItemStack stack = EquipmentEdit.stackOf(d, slot);   // 表示用(ツールチップ)。クリックでは、最新を取り直す
        String slotName = EquipmentEdit.label(d.entityType(), slot, animalGear);
        ItemButton button = new ItemButton(bx, by, bw, bh, stack, EquipmentEdit.ghostOf(d.entityType(), slot), b -> {
            ItemStack current = currentStack(npcId, slot);
            if (Modifiers.shift()) {   // Shift+クリック(左右とも): 外す
                if (!current.isEmpty()) {
                    EquipmentEdit.set(npcId, slot, ItemStack.EMPTY);
                    host.refresh();
                }
                return;
            }
            if (b == 0) {   // 左クリック: インベントリを開く
                openInventory();
            } else if (current.isEmpty()) {   // 右クリック: 装飾(空のときは、できない)
                UiSounds.deny();
            } else {
                Minecraft.getInstance().gui.setScreen(new EquipmentMenuScreen(host.screen(), slotName,
                        () -> currentStack(npcId, slot), s -> EquipmentEdit.set(npcId, slot, s)));
            }
        });
        button.tip(stack.isEmpty() ?
                slotName + "\n" + Tr.get("cinema.ui.right.equipment.click.none") :
                slotName + ": " + stack.getHoverName().getString() + "\n" + Tr.get("cinema.ui.right.equipment.click.equip.item")
        );
        add(button);
    }

    // ---- プレイヤーのネームタグ・ケープの文字と画像(プレイヤーだけ。sectionModifier の、ネームタグ・ケープの note の中に置く) ----
    private int playerNameFields(NpcData d, int y) {
        // 表示名(空欄: ユーザー名)
        ModernTextField nameField = new ModernTextField(x, y, w, lay.btnH());
        nameField.setHint(Tr.get("cinema.ui.player.name_hint"));
        nameField.setMaxLength(48);
        nameField.setValue(NpcTexts.get(id, NpcTexts.NAME_TAG));
        nameField.setOnChange(s -> {
            NpcTexts.set(id, NpcTexts.NAME_TAG, s);
            edit(id, cur -> cur);   // 反映し直す
        });
        add(nameField);
        y += lay.btnH() + lay.gap();

        // BelowName(名前の下に出る文字)
        ModernTextField belowField = new ModernTextField(x, y, w, lay.btnH());
        belowField.setHint(Tr.get("cinema.ui.player.below_hint"));
        belowField.setMaxLength(48);
        belowField.setValue(NpcTexts.get(id, NpcTexts.BELOW_NAME));
        belowField.setOnChange(s -> {
            NpcTexts.set(id, NpcTexts.BELOW_NAME, s);
            edit(id, cur -> cur);
        });
        add(belowField);
        y += lay.btnH() + lay.gap();

        return y;
    }

    private int playerCapeButton(NpcData d, int y) {
        // ケープ: 画像と名前から選ぶ画面を開く
        String capeName = NpcTexts.get(id, NpcTexts.CAPE_FILE);
        add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.player.cape", CapeLibrary.labelOf(capeName)),
                ModernButton.Style.DEFAULT, () -> Minecraft.getInstance().gui.setScreen(
                new CapeScreen(host.screen(), capeName, picked -> {
                    NpcTexts.set(id, NpcTexts.CAPE_FILE, picked);
                    edit(id, cur -> cur);
                }))));
        y += lay.btnH() + lay.gap();
        return y;
    }

    // ================= タブ「パーツ」 =================

    // 全体の回転と、選んだパーツの調整(パーツの一覧は、左パネルにある)
    private int buildParts(NpcData d, int y) {
        Entity live = NpcManager.entityOf(id);
        String selected = PartSelection.selected();

        // 選んでいたパーツが、このモブに無ければ、選択を外す
        if (selected != null && !selected.startsWith("@")) {
            List<ModelPartTree.Node> nodes = live == null ? List.of() : ModelPartTree.of(live);
            if (nodes.stream().noneMatch(n -> n.path().equals(selected))) PartSelection.select(null);
        }

        y = run("rotation", yy -> sectionRotation(d, yy), y);
        y = run("part", yy -> sectionPartEditor(d, yy), y);
        if (NpcData.PLAYER.equals(d.kind())) y = run("preset", this::sectionPosePresets, y);
        return y;
    }

    // ポーズのプリセット(プレイヤーだけ)。灰色の体の見本が付いたカードを、3列で
    private int sectionPosePresets(int y) {
        label(Tr.get("cinema.ui.parts.preset"), x, y, Theme.SECTION);
        y += headerH();
        int columns = 3;
        int cell = (w - lay.gap() * (columns - 1)) / columns;
        int high = cell + lay.th() + Theme.u(4);

        // いまのポーズを、名前を付けて保存する
        int saveW = Math.min(w / 3, Theme.u(56));
        ModernTextField nameField = new ModernTextField(x, y, w - saveW - lay.gap(), lay.btnH());
        nameField.setHint(Tr.get("cinema.ui.parts.preset.name"));
        nameField.setMaxLength(40);
        nameField.setValue(poseName);
        nameField.setOnChange(s -> poseName = s);
        add(nameField);
        add(new ModernButton(x + w - saveW, y, saveW, lay.btnH(), Tr.get("cinema.ui.parts.preset.save"),
                ModernButton.Style.PRIMARY, this::savePose));
        y += lay.btnH() + lay.gap();
        int half = (w - lay.gap()) / 2;
        boolean dialogs = net.kztmc.mc.cinema.ui.panel.FileDialogs.supported();   // 選ぶ画面が出せないときは、フォルダに置いてもらう
        if (dialogs) add(new ModernButton(x, y, half, lay.btnH(), Tr.get("cinema.ui.parts.preset.import"), ModernButton.Style.DEFAULT, () -> {
            java.nio.file.Path picked = net.kztmc.mc.cinema.ui.panel.FileDialogs.open(
                    Tr.get("cinema.ui.parts.preset.import.dialog"), UserPoses.dir());
            if (picked != null && importPose(picked)) host.refresh();
        }));
        add(new ModernButton(dialogs ? x + half + lay.gap() : x, y, dialogs ? w - half - lay.gap() : w, lay.btnH(),
                Tr.get("cinema.ui.parts.preset.folder"), ModernButton.Style.DEFAULT, RightPanel::openPoseFolder));
        y += lay.btnH() + lay.gap();

        // 自分で保存したポーズを先に、最初から入っているものを後に並べる
        List<UserPoses.Saved> own = UserPoses.all();
        List<PosePresets.Preset> presets = new java.util.ArrayList<>();
        for (UserPoses.Saved s : own) presets.add(s.preset());
        presets.addAll(PosePresets.ALL);
        for (int i = 0; i < presets.size(); i++) {
            PosePresets.Preset preset = presets.get(i);
            java.nio.file.Path file = i < own.size() ? own.get(i).file() : null;
            String name = preset.name() != null ? preset.name() : Tr.get(preset.labelKey());
            int column = i % columns;
            add(new PoseCard(x + column * (cell + lay.gap()), y, cell, high, preset, name, () -> {
                edit(id, preset::apply);
                host.refresh();   // 位置・回転の欄に、入れた値を出す
            }).setOnMenu((mx, my) -> openPoseMenu(mx, my, preset, name, file)));
            if (column == columns - 1 || i == presets.size() - 1) y += high + lay.gap();
        }
        return y;
    }

    private static String poseName = "";   // 保存する名前の欄(作り直しても残す)

    private void savePose() {
        NpcManager.get(id).ifPresent(d -> {
            String name = poseName.strip();
            if (name.isEmpty()) name = Tr.get("cinema.ui.parts.preset.unnamed");
            java.nio.file.Path file = UserPoses.save(PosePresets.of(d, name));
            tell(file == null ? Tr.get("cinema.ui.parts.preset.export.fail") : Tr.get("cinema.ui.parts.preset.saved", name));
            if (file == null) {
                UiSounds.deny();
                return;
            }
            poseName = "";
            host.screen().setFocused(null);
            host.refresh();
        });
    }

    /** ポーズのファイルを読み込んで、一覧に加える(ボタンと、ドラッグ&ドロップで使う) */
    public static boolean importPose(java.nio.file.Path file) {
        PosePresets.Preset preset = UserPoses.importFile(file);
        tell(preset == null ? Tr.get("cinema.ui.left.import.fail", String.valueOf(file.getFileName()))
                : Tr.get("cinema.ui.parts.preset.imported", preset.name()));
        if (preset == null) UiSounds.deny();
        else UiSounds.success();
        return preset != null;
    }

    // カードの右クリック: 書き出し(自分のポーズは、削除も)
    private void openPoseMenu(int mx, int my, PosePresets.Preset preset, String name, java.nio.file.Path file) {
        List<ContextMenu.Entry> list = new java.util.ArrayList<>();
        list.add(new ContextMenu.Entry(Tr.get("cinema.ui.group.export"), () -> exportPose(preset, name), false));
        if (file != null) {
            list.add(ContextMenu.Entry.separator());
            list.add(new ContextMenu.Entry(Tr.get("cinema.ui.delete"), () -> host.confirm(
                    Tr.get("cinema.ui.gallery.delete.confirm", name), Tr.get("cinema.ui.delete"),
                    () -> net.kztmc.mc.cinema.ui.panel.gallery.TrashBin.move(List.of(file), left -> {
                        if (left.isEmpty()) {
                            UiSounds.success();
                        } else {
                            tell(Tr.get("cinema.ui.gallery.delete.fail"));
                            UiSounds.deny();
                        }
                        host.refresh();
                    })), true));
        }
        host.openContextMenu(mx, my, list);
    }

    private static void exportPose(PosePresets.Preset preset, String name) {
        PosePresets.Preset named = new PosePresets.Preset(preset.id(), name, preset.offsets(), preset.angles());
        java.nio.file.Path target;
        if (net.kztmc.mc.cinema.ui.panel.FileDialogs.supported()) {
            target = net.kztmc.mc.cinema.ui.panel.FileDialogs.save(Tr.get("cinema.ui.parts.preset.export.dialog"),
                    java.nio.file.Path.of(System.getProperty("user.home", ".")).resolve(UserPoses.fileName(name) + ".json"));
            if (target == null) return;   // キャンセル
            if (!UserPoses.write(named, target)) target = null;
        } else {   // 保存先を選べないときは、ポーズのフォルダへ
            target = UserPoses.save(named);
        }
        tell(target == null ? Tr.get("cinema.ui.parts.preset.export.fail")
                : Tr.get("cinema.ui.parts.preset.exported", target.toString()));
        if (target == null) UiSounds.deny();
        else UiSounds.success();
    }

    private static void openPoseFolder() {
        try {
            java.nio.file.Files.createDirectories(UserPoses.dir());
        } catch (java.io.IOException ignored) {
            // 開けなければ、何も起きない
        }
        net.kztmc.mc.cinema.ui.panel.left.LeftPanel.openFolder(UserPoses.dir());
    }

    private static void tell(String message) {
        Minecraft mc = Minecraft.getInstance();
        String prefix = "[Cinema] ";
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(message.startsWith(prefix) ? message : prefix + message));
    }

    // 全体の回転(基本タブと同じ欄)
    private int sectionRotation(NpcData d, int y) {
        label(Tr.get("cinema.ui.parts.rotation"), x, y, Theme.SECTION);
        y += headerH();
        return rotationRows(d, y);
    }

    private void setChannel(String path, PartEdits.Channel channel, double value) {
        PartGlow.select(path);
        edit(id, cur -> cur.withOption(PartEdits.key(path, channel), PartEdits.encode(value)));
    }

    private static double[] channelValues(NpcData d, String path, PartEdits.Channel a, PartEdits.Channel b, PartEdits.Channel c) {
        return new double[] {PartEdits.get(d, path, a), PartEdits.get(d, path, b), PartEdits.get(d, path, c)};
    }

    // 選んでいるパーツの調整(表示・位置・回転・大きさ)
    private int sectionPartEditor(NpcData d, int y) {
        String path = PartSelection.selected();
        int sh = lay.sliderH();

        if (path == null) {
            label(Tr.get("cinema.ui.parts.editor"), x, y, Theme.SECTION);
            y += headerH();
            info(Theme.fit(host.font(), Tr.get("cinema.ui.parts.select_hint"), w), x, y);
            y += lay.th() + Theme.u(3);
            openPartsButton = add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.parts.open_list"),
                    ModernButton.Style.DEFAULT, this::showPartsTab));
            return y + lay.btnH() + lay.gap();
        }

        label(ModelPartTree.label(ModelPartTree.lastName(path)), x, y, Theme.SECTION);
        y += headerH();

        // 表示とリセットを、1行に
        int half = (w - lay.gap()) / 2;
        add(new ModernCheckbox(x, y, half, sh, Tr.get("cinema.ui.parts.visible"),
                PartEdits.get(d, path, PartEdits.Channel.VISIBLE) >= 0.5,
                on -> {
                    setChannel(path, PartEdits.Channel.VISIBLE, on ? 1 : 0);
                    host.refresh();   // 位置・回転・大きさの欄を、灰色にする/戻す
                }));
        add(new ModernButton(x + half + lay.gap(), y, w - half - lay.gap(), sh, Tr.get("cinema.ui.parts.reset"),
                ModernButton.Style.DEFAULT, () -> {
            edit(id, cur -> PartEdits.reset(cur, path));
            host.refresh();
        }));
        y += sh + lay.gap();

        boolean visible = PartEdits.get(d, path, PartEdits.Channel.VISIBLE) >= 0.5;
        // 位置のずれ(ピクセル)
        note(Tr.get("cinema.ui.parts.position"), x, y);
        y += lay.th() + Theme.u(2);
        y = numberRow(y, channelValues(d, path, PartEdits.Channel.PX, PartEdits.Channel.PY, PartEdits.Channel.PZ),
                0.1, 0.5, (axis, v) -> setChannel(path, PartEdits.Channel.position(axis), v),
                partPosFields, new double[] {0, 0, 0}, !visible);
        y += lay.gap();

        // 回転(足し算。度)
        note(Tr.get("cinema.ui.parts.rotation.add"), x, y);
        y += lay.th() + Theme.u(2);
        y = numberRow(y, channelValues(d, path, PartEdits.Channel.RX, PartEdits.Channel.RY, PartEdits.Channel.RZ),
                1.0, 1.0, (axis, v) -> setChannel(path, PartEdits.Channel.rotation(axis), v),
                partRotFields, new double[] {0, 0, 0}, !visible);
        y += lay.gap();

        // 大きさ(%): 位置・回転と同じ XYZ。右上のリンクがオンなら、1つ変えると、3軸が割合を保ったまま変わる
        int linkSize = lay.th() + Theme.u(6);
        note(Tr.get("cinema.ui.parts.scale"), x, y);
        add(new LinkButton(x + w - linkSize, y, linkSize, linkSize, () -> PartGizmo.scaleLinked, on -> PartGizmo.scaleLinked = on));
        y += lay.th() + Theme.u(1); // 2 → 1
        java.util.Arrays.fill(scaleFields, null);
        y = numberRow(y, channelValues(d, path, PartEdits.Channel.SX, PartEdits.Channel.SY, PartEdits.Channel.SZ),
                1.0, 5.0, (axis, v) -> changeScale(path, axis, v, PartGizmo.scaleLinked),
                scaleFields, new double[] {100, 100, 100}, !visible);
        y += lay.gap();

        return y;
    }

    // 大きさの入力。リンクがオンなら、変えた軸の変化の割合を、ほかの軸にもかける(3軸の割合を保つ)
    private void changeScale(String path, int axis, double value, boolean linked) {
        NpcData data = NpcManager.get(id).orElse(null);
        if (!linked || data == null) {
            putScale(path, axis, value);
            return;
        }

        double old = PartEdits.get(data, path, PartEdits.Channel.scale(axis));
        if (old == 0 || value == 0 || (old < 0) != (value < 0)) {
            PartGizmo.scaleLinked = false;
            putScale(path, axis, value);
            return;
        }

        double ratio = value / old;
        for (int a = 0; a < 3; a++) {
            double next = a == axis ? value : PartEdits.get(data, path, PartEdits.Channel.scale(a)) * ratio;
            putScale(path, a, next);
        }
    }

    /** 1軸ぶんを保存して、欄の表示も合わせる(欄の作り直しは、ドラッグを切ってしまうので、しない) */
    private void putScale(String path, int axis, double value) {
        setChannel(path, PartEdits.Channel.scale(axis), value);
        if (scaleFields[axis] != null) scaleFields[axis].setValueSilently(value);
    }

    // 畳んでいるか(基本タブのセクションだけ)
    private static boolean isCollapsed(String key) {
        return collapsed.contains(key);
    }
    private static void toggleSection(String key) {
        if (!collapsed.remove(key)) collapsed.add(key);
    }
    private int headerH() {
        return lay.th() + Theme.u(3);
    }

    public boolean contains(double mx, double my) {
        return mx >= lay.rightX() && mx < lay.rightX() + lay.panelW() && my >= lay.panelY() && my < lay.panelY() + lay.panelH();
    }

    // ==描画==

    // クリックで畳める見出し(▼ 開いている / ▶ 畳んでいる)。右に、線を引く。edited なら、黄色
    private final class SectionHeader extends AbstractWidget {
        private final String key;
        private final String text;
        private final boolean edited;
        private float hover;

        SectionHeader(int hx, int hy, int hw, String key, String text, boolean edited) {
            super(hx, hy, hw, headerH(), Component.literal(text));
            this.key = key;
            this.text = text;
            this.edited = edited;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
            Font font = host.font();
            boolean hov = active && isMouseOver(mx, my);
            hover += ((hov ? 1f : 0f) - hover) * 0.35f;
            int color = Theme.lerp(edited ? Theme.CHANGED : Theme.SECTION, 0xFFFFFFFF, hover * 0.5f);

            // 背の高い見出しは、文字を縦の中央に置く
            int top = getY() + (getHeight() - lay.th() - Theme.u(3)) / 2;
            int headH = lay.th();
            int s = Math.max(3, Theme.u(4));
            triangle(g, getX() + s, top + headH / 2, s, !isCollapsed(key), color);

            int tx = getX() + s * 2 + Theme.u(4);
            String shown = Theme.fit(font, text, getWidth() - (tx - getX()));
            Theme.text(g, font, shown, tx, top, color);
            int lineX = tx + Theme.textWidth(font, shown) + Theme.u(6);
            int lineEnd = getX() + getWidth();
            if (lineEnd - lineX > Theme.u(12)) {
                int lineY = top + headH / 2;
                Theme.fill(g, lineX, lineY, lineEnd, lineY + 1, Theme.SECTION_LINE);
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
            toggleSection(key);
            UiSounds.tab();
            host.refresh();
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {}
    }

    // モブ名の上に、IDを出すための、見えない部品(クリックは、受けない)
    private static final class NameTip extends AbstractWidget {
        private final String text;

        NameTip(int nx, int ny, int nw, int nh, String text) {
            super(nx, ny, nw, nh, Component.empty());
            this.text = text;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
            if (active && isMouseOver(mx, my)) Tooltips.request(this, text);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            return false;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {}
    }

    // 小さな三角(down が true なら▼、false なら▶)
    private static void triangle(GuiGraphicsExtractor g, int cx, int cy, int s, boolean down, int color) {
        for (int i = 0; i < s; i++) {
            int half = s - i;
            if (down) {
                Theme.fill(g, cx - half + 1, cy - s / 2 + i, cx + half, cy - s / 2 + i + 1, color);
            } else {
                Theme.fill(g, cx - s / 2 + i, cy - half + 1, cx - s / 2 + i + 1, cy + half, color);
            }
        }
    }

    // パネルの背景と、文字(ウィジェットの前に呼ぶ)
    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.rightX(), lay.panelY(), lay.panelW(), lay.panelH());
        NpcManager.get(id).ifPresent(d -> NpcFaces.paint(g, d, iconX, iconY, iconSize));
        for (Label l : fixedLabels) {
            Theme.text(g, host.font(), l.text(), l.x(), l.y(), l.color());
        }
    }

    // 最新の装備を取得する(クリックの時点で、データが変わっていても、安全なように)
    private static ItemStack currentStack(UUID npcId, EquipmentSlot slot) {
        return NpcManager.get(npcId).map(cur -> EquipmentEdit.stackOf(cur, slot)).orElse(ItemStack.EMPTY);
    }

    // ScrollPane の切り取りの中で、部品より先に呼ばれる(スクロールに合わせて動く背景・ラベル)
    private void paintScrollBackground(GuiGraphicsExtractor g, int scroll) {
        int padV = Theme.u(2);
        int padH = Theme.cardPad();
        for (int[] span : sectionSpans) {
            int top = span[0] - scroll - padV;
            int bottom = span[1] - scroll;
            Theme.roundRect(g, baseX - padH, top, baseW + padH * 2, bottom - top, Theme.SECTION_CARD);
        }

        // 小見出しの下の項目の左の線(控えめな色)
        int barColor = (Theme.TEXT_NOTE & 0xFFFFFF) | 0x66000000;
        for (int[] bar : noteBars) {
            int top = bar[1] - scroll;
            int bottom = bar[2] - scroll;
            if (bottom < contentTop || top > contentBottom) continue;
            Theme.fill(g, bar[0], top, bar[0] + Math.max(1, Theme.u(1)), bottom, barColor);
        }

        for (Label l : scrollLabels) {
            int ly = l.y() - scroll;
            if (ly + lay.th() * 2 < contentTop || ly > contentBottom) continue;

            if (l.scale() != 1f) {
                int dy = (lay.th() - Math.round(lay.th() * l.scale())) / 2;
                dy += Theme.u(1);
                Theme.text(g, host.font(), l.text(), l.x(), ly + dy, l.color(), Theme.fontScale() * l.scale());
            } else {
                Theme.text(g, host.font(), l.text(), l.x(), ly, l.color());
            }

            if (l.heading()) {
                int lineX = l.x() + Theme.textWidth(host.font(), l.text()) + Theme.u(6);
                int lineEnd = baseX + baseW;
                if (lineEnd - lineX > Theme.u(12)) {
                    int lineY = ly + lay.th() / 2;
                    Theme.fill(g, lineX, lineY, lineEnd, lineY + 1, Theme.SECTION_LINE);
                }
            }
        }
    }


    // ---- ギズモ(中身は RightGizmo。値を書き換える処理だけ、ここに残して、貸す) ----
    private final RightGizmo gizmo = new RightGizmo(new RightGizmo.Host() {
        // 注意: この匿名クラスの中では、同じ名前のメソッドを呼ぶと、自分自身を呼んでしまう。RightPanel.this を付ける
        @Override
        public UUID npcId() {return id;}
        @Override
        public boolean isBodyTab() {return tab == RightTab.MAIN;}
        @Override
        public boolean isPartsTab() {return tab == RightTab.POSE;}
        @Override
        public void setChannel(String path, PartEdits.Channel channel, double value) {
            RightPanel.this.setChannel(path, channel, value);
            syncPartFields(path);
        }
        @Override
        public void changeScale(String path, int axis, double value, boolean linked) {RightPanel.this.changeScale(path, axis, value, linked);}
        @Override
        public void changePosition(int axis, double blocks) {
            RightPanel.this.changePosition(axis, blocks);
            syncBodyFields();
        }
        @Override
        public void changeRotation(int axis, double degrees) {
            RightPanel.this.changeRotation(axis, degrees);
            syncBodyFields();
        }
        @Override
        public void refresh() {RightPanel.this.host.refresh();}
        @Override
        public Font font() {return RightPanel.this.host.font();}
    });
    public RightGizmo gizmo() {return gizmo;}

    /** 全体の回転の、欄に出す値(度)。カメラの X は、上下の向き(プラスが下) */
    private static double[] rotationValues(NpcData d) {
        double pitch = NpcData.CAMERA.equals(d.kind()) ? d.xRot() : d.option(EntityRotation.X, 0) / 100.0;
        return new double[] {pitch, Mth.wrapDegrees(d.bodyYRot()), d.option(EntityRotation.Z, 0) / 100.0};
    }

    /** ギズモで全体を動かしている間、位置と回転の欄を、いまの値にする */
    private void syncBodyFields() {
        NpcManager.get(id).ifPresent(d -> {
            show(bodyPosFields, new double[] {d.x(), d.y(), d.z()});
            show(bodyRotFields, rotationValues(d));
        });
    }

    /** ギズモでパーツを動かしている間、位置と回転の欄を、いまの値にする(大きさは putScale が合わせる) */
    private void syncPartFields(String path) {
        NpcManager.get(id).ifPresent(d -> {
            show(partPosFields, channelValues(d, path, PartEdits.Channel.PX, PartEdits.Channel.PY, PartEdits.Channel.PZ));
            show(partRotFields, channelValues(d, path, PartEdits.Channel.RX, PartEdits.Channel.RY, PartEdits.Channel.RZ));
        });
    }

    private static void show(ModernNumberField[] fields, double[] values) {
        for (int i = 0; i < 3; i++) {
            if (fields[i] != null) fields[i].setValueSilently(values[i]);
        }
    }

    // 位置の変更(軸: 0=X, 1=Y, 2=Z)。数値入力と、ギズモで共通
    private void changePosition(int axis, double v) {
        if (NpcRides.isRider(id)) return;
        if (NpcManager.isPositionLocked(id)) return;
        edit(id, cur -> {
            double[] p = {cur.x(), cur.y(), cur.z()};
            p[axis] = v;
            return cur.withTransform(p[0], p[1], p[2], cur.yRot(), cur.xRot(), cur.headYRot(), cur.bodyYRot());
        });
    }

    // 全体の回転の変更(0=X: 前後に倒す / 1=Y: 体の向き / 2=Z: 左右に倒す)。数値入力と、ギズモで共通
    private void changeRotation(int axis, double v) {
        switch (axis) {
            case 0 -> edit(id, cur -> {
                if (!NpcData.CAMERA.equals(cur.kind())) return cur.withOption(EntityRotation.X, Math.round((float) (v * 100)));
                return cur.withTransform(cur.x(), cur.y(), cur.z(), cur.yRot(), Mth.clamp((float) v, -90f, 90f),
                        cur.headYRot(), cur.bodyYRot());
            });
            case 1 -> edit(id, cur -> {
                // 体の向きを変えても、頭の左右のずれは、保つ
                float body = (float) v;
                float offset = Mth.clamp(Mth.wrapDegrees(cur.headYRot() - cur.bodyYRot()), -75f, 75f);
                float head = body + offset;
                return cur.withTransform(cur.x(), cur.y(), cur.z(), head, cur.xRot(), head, body);
            });
            default -> edit(id, cur -> cur.withOption(EntityRotation.Z, Math.round((float) (v * 100))));
        }
    }
}
