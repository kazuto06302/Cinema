package net.kztmc.mc.cinema.ui;

import java.util.*;

import net.kztmc.mc.cinema.ui.panel.IdleBrand;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.entity.PartGlow;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.*;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.panel.left.ContextMenu;
import net.kztmc.mc.cinema.ui.panel.left.LeftPanel;
import net.kztmc.mc.cinema.ui.panel.left.PartsPanel;
import net.kztmc.mc.cinema.ui.panel.right.*;
import net.kztmc.mc.cinema.ui.panel.gallery.GalleryScreen;
import net.kztmc.mc.cinema.ui.panel.output.OutputScreen;
import net.kztmc.mc.cinema.ui.panel.settings.SettingsScreen;
import net.kztmc.mc.cinema.ui.panel.world.WorldPanel;
import net.kztmc.mc.cinema.ui.widget.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 撮影用の編集画面の骨格。各パネルの中身は、別のクラスにある。
 *   LeftPanel  : 左(モブ追加・NPC一覧・プレイヤー追加)
 *   RightPanel : 右(選択中のNPCの編集)
 * ここは、画面を開く処理、マウス・キーの振り分け、画面の作り直し、確認ダイアログ・右クリックメニューを受け持つ。
 * ゲーム画面は暗くしない。
 */
public class CinemaScreen extends Screen implements PanelHost {
    private static boolean openRequested;

    // panel
    private final LeftPanel left = new LeftPanel();
    private final RightPanel right = new RightPanel();
    private final ContextMenu menu = new ContextMenu();
    private final ConfirmDialog confirm = new ConfirmDialog();
    private final GizmoModeBar modeBar = new GizmoModeBar();
    private final WorldPanel world = new WorldPanel();
    private final GroupPanel groupPanel = new GroupPanel();
    private final PartsPanel parts = new PartsPanel();

    private Layout layout;
    private boolean hasRight;
    private boolean hasWorld;
    private boolean hasGroup;

    private boolean pendingRefresh;
    private ModernDropdown openDropdown;
    private Draggable pressed;   // 押されているウィジェット(ドラッグの届け先)

    // anim
    private boolean sidePanelAnimating;
    private boolean sidePanelOpening;
    private boolean sidePanelFinishing;
    private boolean closeWorldAfterAnimation;
    private boolean closeRightAfterAnimation;
    private boolean closeGroupAfterAnimation;
    private long sidePanelAnimStart;
    private float sidePanelProgress = 1f;
    private boolean opened;
    private long openedAt;

    private final boolean animate;
    private static boolean animateNext = false;   // 次に開く画面を、スライドで開くか
    private float panelAnim = CinemaState.leftView == CinemaState.LeftView.NONE ? 0f : 1f;   // 0 = 四角、1 = 広がった状態
    private CinemaState.LeftView shownView = CinemaState.leftView == CinemaState.LeftView.NONE ? CinemaState.LeftView.MAIN : CinemaState.leftView;
    private float animFrom, animTo = panelAnim;
    private long animStart;
    private static final long SLIDE_MS = 180;

    // widgets
    private final List<AbstractWidget> leftWidgets = new ArrayList<>();
    private final List<AbstractWidget> modeBarWidgets = new ArrayList<>();
    private final List<AbstractWidget> partsWidgets = new ArrayList<>();
    private final List<DockButton> dock = new ArrayList<>();

    // dock
    private DockButton minimize;
    private DockButton partsDock;

    private enum SideKind { NONE, RIGHT, GROUP, WORLD }
    private SideKind sideKind;   // null: まだ一度も作っていない(最初の表示は、画面全体のスライドに任せる)


    public CinemaScreen() {
        super(Component.literal("Cinema"));
        this.animate = animateNext;
        animateNext = true;
    }

    public static void requestOpen() {
        openRequested = true;
        animateNext = true;
    }

    public static void tickOpen(Minecraft mc) {
        if (openRequested && mc.gui.screen() == null && mc.level != null) {
            openRequested = false;
            mc.gui.setScreen(new CinemaScreen());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** ゲーム画面を暗くしない(撮影構図を見ながら編集するため) */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
    }

    // ================= PanelHost =================

    @Override
    public <T extends AbstractWidget> T add(T widget) {
        return addRenderableWidget(widget);
    }

    @Override
    public void refresh() {
        pendingRefresh = true;
    }

    private boolean idleRefresh;   // 操作が終わったら、作り直す

    @Override
    public void refreshWhenIdle() {
        idleRefresh = true;
    }

    private boolean idle() {
        return pressed == null && editingField() == null && !textFieldFocused() && !ColorPopup.isOpen()
                && (openDropdown == null || !openDropdown.isOpen());
    }

    @Override
    public void closeRightPanel() {
        if (!hasRight || sidePanelAnimating) return;
        modeBar.hide();
        beginSidePanelAnimation(false);
        closeRightAfterAnimation = true;
    }

    @Override
    public void closeWorldPanel() {
        if (!hasWorld || sidePanelAnimating) return;
        beginSidePanelAnimation(false);
        closeWorldAfterAnimation = true;
    }

    @Override
    public void closeGroupPanel() {
        if (!hasGroup || sidePanelAnimating) return;
        beginSidePanelAnimation(false);
        closeGroupAfterAnimation = true;
    }

    @Override
    public Font font() {
        return this.font;
    }

    @Override
    public void onDropdownOpen(ModernDropdown dropdown) {
        if (openDropdown != null && openDropdown != dropdown) openDropdown.close();
        openDropdown = dropdown;
    }

    @Override
    public void focus(GuiEventListener widget) {
        setInitialFocus(widget);
    }

    @Override
    public Screen screen() {
        return this;
    }

    @Override
    public void confirmDelete(UUID id) {
        if (NpcManager.isLocked(id)) {   // ロック中は、削除できない
            UiSounds.deny();
            return;
        }
        String name = NpcManager.get(id).map(NpcNames::of).orElse("NPC");
        menu.close();
        confirm.open(this.font, layout, this.width, this.height,
                Tr.get("cinema.ui.confirm.delete",name), Tr.get("cinema.ui.delete"), () -> {
                    NpcManager.remove(id);
                    refresh();
                });
    }

    @Override
    public void confirm(String message, String confirmLabel, Runnable action) {
        menu.close();
        confirm.open(this.font, layout, this.width, this.height, message, confirmLabel, false, action);
    }

    @Override
    public void confirmDeleteGroup(UUID id) {
        NpcGroups.Group group = NpcGroups.find(id);
        String name = group == null ? "" : group.displayName();
        menu.close();
        confirm.open(this.font, layout, this.width, this.height,
                Tr.get("cinema.ui.confirm.delete.group", name), Tr.get("cinema.ui.delete"), () -> {
                    NpcManager.removeGroup(id);   // 中のNPCも、消す
                    refresh();
                });
    }

    @Override
    public void openContextMenu(int x, int y, List<ContextMenu.Entry> entries) {
        menu.open(this.font, layout, this.width, this.height, x, y, entries);
    }
    @Override
    protected void init() {
        left.syncMode();   // 一時的に広げていたコンパクトを、寸法を決める前に戻す
        layout = Layout.of(this.width, this.height);
        confirm.reposition(this.font, layout, this.width, this.height);   // リサイズしても、確認画面は、中央に置き直す
        hasRight = false;
        openDropdown = null;
        ColorPopup.close();
        pressed = null;
        hasWorld = false;
        hasGroup = false;

        // 左パネル(メイン)の中身: あとで、まとめて隠せるように、足されたウィジェットを覚える
        leftWidgets.clear();
        int before = children().size();
        left.build(layout, this);
        captureWidgets(before, leftWidgets);

        // 左パネル(パーツ一覧): NPC を選んでいるときだけ
        partsWidgets.clear();
        Optional<NpcData> selected = NpcManager.selectedData();
        before = children().size();
        selected.ifPresent(d -> parts.build(layout, this, d));
        captureWidgets(before, partsWidgets);
        if (selected.isEmpty()) dropPartsView();

        buildDock();
        Optional<NpcGroups.Group> group = selected.isEmpty() ? Optional.ofNullable(NpcGroups.selected()) : Optional.empty();
        if (selected.isPresent() || group.isPresent()) CinemaState.worldOpen = false;   // NPC・グループを選んだら、ワールドは閉じる
        selected.ifPresentOrElse(d -> {
            hasRight = true;
            right.build(layout, this, d);
        }, () -> {
            PartGlow.setActive(false);
            PartGlow.setBodyActive(false);
            PartGizmo.release();
            if (group.isPresent()) {
                hasGroup = true;
                groupPanel.build(layout, this, group.get());
            } else if (CinemaState.worldOpen) {   // 何も選んでいなくて、開いているときだけ
                hasWorld = true;
                world.build(layout, this);
            }
        });
        modeBarWidgets.clear();
        int modeBarStart = children().size();
        modeBar.build(layout, this, hasRight && right.gizmo().ready(), hasRight && right.gizmo().hasScale());
        captureWidgets(modeBarStart, modeBarWidgets);
        SideKind now = hasRight ? SideKind.RIGHT : hasGroup ? SideKind.GROUP : hasWorld ? SideKind.WORLD : SideKind.NONE;
        if (sideKind == SideKind.NONE && now != SideKind.NONE && !sidePanelAnimating) {
            beginSidePanelAnimation(true);
        }
        sideKind = now;
        updateLeftPanel();
    }

    /** ファイルをウィンドウへドラッグ&ドロップ: jsonなら、確認を出して、グループごと足す */
    @Override
    public void onFilesDrop(List<java.nio.file.Path> files) {
        List<java.nio.file.Path> jsons = files.stream()
                .filter(f -> String.valueOf(f.getFileName()).toLowerCase(Locale.ROOT).endsWith(".json"))
                .toList();
        if (jsons.isEmpty()) return;
        String name = String.valueOf(jsons.get(0).getFileName());
        if (name.toLowerCase(Locale.ROOT).endsWith(".json")) name = name.substring(0, name.length() - 5);
        String message = jsons.size() == 1
                ? net.kztmc.mc.cinema.entity.UserPoses.isPose(jsons.get(0)) ? Tr.get("cinema.ui.parts.preset.import.confirm", name) : Tr.get("cinema.ui.left.import.confirm", name)
                : Tr.get("cinema.ui.left.import.confirm.multi", jsons.size());
        menu.close();
        confirm.open(this.font, layout, this.width, this.height, message, Tr.get("cinema.ui.left.import"), false, () -> {
            for (java.nio.file.Path file : jsons) {
                if (net.kztmc.mc.cinema.entity.UserPoses.isPose(file)) RightPanel.importPose(file);
                else left.importGroup(file);
            }
            refresh();
        });
    }

    private void captureWidgets(int from, List<AbstractWidget> into) {
        for (int i = from; i < children().size(); i++) {
            if (children().get(i) instanceof AbstractWidget w) into.add(w);
        }
    }

    // NPC を選んでいないときは、パーツ一覧を閉じる(パーツを開く前に開いていたパネルがあれば、それに戻す)
    private void dropPartsView() {
        if (CinemaState.leftView != CinemaState.LeftView.PARTS) return;
        CinemaState.leftView = CinemaState.mainWasOpen ? CinemaState.LeftView.MAIN : CinemaState.LeftView.NONE;
        if (CinemaState.leftView != CinemaState.LeftView.NONE) shownView = CinemaState.leftView;
        panelAnim = CinemaState.leftView == CinemaState.LeftView.NONE ? 0f : 1f;
        animFrom = panelAnim;
        animTo = panelAnim;
    }

    /** いま出ている左パネルの幅(メインは、コンパクトだと細い) */
    private int leftWidth() {
        return shownView == CinemaState.LeftView.PARTS ? layout.leftW() : layout.mainW();
    }

    private static final int DOCK_SLOTS = 7;   // dock に縦に並ぶ四角の数(設定が、いちばん下)

    private int dockSize() {
        // 画面が低くて、全部が入らないときは、入る大きさまで縮める
        int fit = (layout.panelH() - dockGap() * (DOCK_SLOTS - 1)) / DOCK_SLOTS;
        int size = Math.min((Theme.u(28) + 1) & ~1, fit);
        return Math.max(8, size & ~1);   // 偶数にする(奇数だと、16px の画像を、ちょうど中央に置けず、半ピクセルずれる)
    }
    // dock の四角どうしの間隔。行間の設定(Layout.gap)には従わず、いつも同じ
    private static int dockGap() {
        return Theme.u(4);   // 行間の設定を入れる前の Layout.gap と、同じ値
    }

    // 左側の四角の位置(メインは一番上、パーツはその下)
    private int[] dockRect(CinemaState.LeftView view) {
        int s = dockSize();
        int y = layout.panelY() + (view == CinemaState.LeftView.PARTS ? s + dockGap() : 0);
        return new int[] {layout.leftX(), y, s, s};
    }

    private int[] slotRect(int slot) {
        int s = dockSize();
        return new int[] {layout.leftX(), layout.panelY() + slot * (s + dockGap()), s, s};
    }

    // カメラの視点: メイン(0)、パーツ(1。NPC未選択のときは、灰色)の次
    private int[] cameraDockRect() {
        return slotRect(2);
    }

    // 描画: カメラの次
    private int[] renderDockRect() {
        return slotRect(3);
    }

    // 出力: 描画の次
    private int[] outputDockRect() {
        return slotRect(4);
    }

    // 画像一覧: 出力の次
    private int[] galleryDockRect() {
        return slotRect(5);
    }

    // 設定: 画像一覧の次
    private int[] settingsRect() {
        return slotRect(6);
    }

    // 左側の四角のボタン。今後、エクスポート・設定などを、ここに足す
    private void buildDock() {
        dock.clear();
        int[] main = dockRect(CinemaState.LeftView.MAIN);
        dock.add(add(new DockButton(main[0], main[1], main[2], DockButton.MENU, Tr.get("cinema.dock.menu"),
                () -> setLeftView(CinemaState.LeftView.MAIN))));

        int[] p = dockRect(CinemaState.LeftView.PARTS);
        partsDock = add(new DockButton(p[0], p[1], p[2], DockButton.PARTS, Tr.get("cinema.dock.parts"),
                right::showPartsTab));   // 右のタブが「パーツ」になり、その要求で、左のパネルが開く
        dock.add(partsDock);

        int[] cd = cameraDockRect();
        DockButton cameraDock = add(new DockButton(cd[0], cd[1], cd[2], DockButton.CAMERA, Tr.get("cinema.dock.camera"),
                () -> {
                    CameraPreview.setOpen(!CameraPreview.isOpen());
                    refresh();   // 右パネルのチェックも合わせる
                }));
        dock.add(cameraDock);

        int[] rd = renderDockRect();
        DockButton renderDock = add(new DockButton(rd[0], rd[1], rd[2], DockButton.RENDER, Tr.get("cinema.dock.render"),
                this::openRender));
        dock.add(renderDock);

        int[] od = outputDockRect();
        DockButton outputDock = add(new DockButton(od[0], od[1], od[2], DockButton.OUTPUT, Tr.get("cinema.dock.output"),
                () -> Minecraft.getInstance().gui.setScreen(new OutputScreen(this))));
        dock.add(outputDock);

        int[] gd = galleryDockRect();
        DockButton galleryDock = add(new DockButton(gd[0], gd[1], gd[2], DockButton.GALLERY, Tr.get("cinema.dock.gallery"),
                () -> Minecraft.getInstance().gui.setScreen(new GalleryScreen(this))));
        dock.add(galleryDock);

        int[] st = settingsRect();
        DockButton settingsDock = add(new DockButton(st[0], st[1], st[2], DockButton.SETTINGS, Tr.get("cinema.dock.settings"),
                () -> Minecraft.getInstance().gui.setScreen(new SettingsScreen(this))));
        dock.add(settingsDock);

        // 広がっているとき、左パネルの右上に出す、小さくするボタン
        int ms = Theme.u(16);
        minimize = add(new DockButton(layout.leftX() + layout.leftW() - ms - Theme.u(4), layout.panelY() + Theme.u(4),
                ms, DockButton.MINIMIZE, Tr.get("cinema.dock.minimize"), () -> setLeftView(CinemaState.LeftView.NONE)));
    }

    // 左パネルを切り替える(NONE で、まとめる)。別のパネルが開いていたら、それは、すぐ閉じる
    private void setLeftView(CinemaState.LeftView view) {
        if (CinemaState.leftView == view) return;
        CinemaState.leftView = view;
        menu.close();
        if (openDropdown != null) openDropdown.close();
        openDropdown = null;
        setFocused(null);

        if (view == CinemaState.LeftView.NONE) {
            animFrom = panelAnim;   // いま開いているものを、四角へ縮める
            animTo = 0f;
        } else {
            shownView = view;
            panelAnim = 0f;         // 前のパネルは、すぐ消えて、新しいものが、四角から広がる
            animFrom = 0f;
            animTo = 1f;
            UiSounds.open();
        }
        animStart = System.currentTimeMillis();
    }

    /** パーツのボタンを押せるか: パーツ(ポーズ)のあるNPC を選んでいるとき。カメラ・ブロックなどは、押せない */
    private boolean partsUsable() {
        return hasRight && NpcManager.selectedData().map(RightPanel::hasParts).orElse(false);
    }

    // アニメーションを進めて、広がり具合に合わせて、ウィジェットの表示を切り替える
    private void updateLeftPanel() {
        // 右パネルからの切り替えの要求(パーツのタブを開いた・閉じた)
        CinemaState.LeftView request = CinemaState.leftRequest;
        if (request != null) {
            CinemaState.leftRequest = null;
            if (request != CinemaState.LeftView.PARTS || partsUsable()) setLeftView(request);
        }

        if (panelAnim != animTo) {
            float t = (System.currentTimeMillis() - animStart) / (float) SLIDE_MS;
            if (t >= 1f) {
                panelAnim = animTo;
            } else {
                float e = Math.clamp(t, 0f, 1f);
                panelAnim = animFrom + (animTo - animFrom) * (animTo > animFrom ? easeOut(e) : easeIn(e));
            }
        }
        boolean open = panelAnim >= 0.999f;
        boolean closed = panelAnim <= 0.001f && animTo == 0f;
        boolean main = open && shownView == CinemaState.LeftView.MAIN;
        boolean partsShown = open && shownView == CinemaState.LeftView.PARTS;

        for (AbstractWidget w : leftWidgets) {
            w.visible = main;
            w.active = main;
        }
        for (AbstractWidget w : partsWidgets) {
            w.visible = partsShown;
            w.active = partsShown;
        }
        for (DockButton b : dock) {
            b.visible = closed;
            b.active = closed && (b != partsDock || partsUsable());   // パーツのボタンは、パーツのあるNPC を選んでいるときだけ押せる(それ以外は、灰色)
        }
        if (minimize != null) {
            int ms = minimize.getWidth();   // コンパクトのときは、細いパネルの真ん中の上
            boolean narrow = shownView == CinemaState.LeftView.MAIN && CinemaState.npcCompact;
            minimize.setX(layout.leftX() + (narrow ? (leftWidth() - ms) / 2 : leftWidth() - ms - Theme.u(4)));
            minimize.visible = open;
            minimize.active = open;
        }
    }
    // 広がっている途中の、左パネルの大きさ { x, y, w, h }(四角のボタンの位置から、パネル全体へ)
    private int[] leftRect() {
        int[] from = dockRect(shownView);
        return new int[] {
                Math.round(Mth.lerp(panelAnim, from[0], layout.leftX())),
                Math.round(Mth.lerp(panelAnim, from[1], layout.panelY())),
                Math.round(Mth.lerp(panelAnim, from[2], leftWidth())),
                Math.round(Mth.lerp(panelAnim, from[3], layout.panelH()))};
    }

    /** dock の「描画」: 右パネル(ワールド・色・明るさ)を開く。もう一度押すと閉じる */
    private void openRender() {
        if (CinemaState.worldOpen) {
            closeWorldPanel();
            return;
        }
        WorldPanel.showFace();
        NpcManager.select(null);
        NpcGroups.select(null);
        CinemaState.worldOpen = true;
        UiSounds.open();
        refresh();
    }

    // 左パネルの背景。広がりきっていないときは、四角から広がる途中の大きさで描く
    private void drawLeftBackground(GuiGraphicsExtractor g) {
        if (panelAnim >= 0.999f) {
            if (shownView == CinemaState.LeftView.PARTS) parts.extractBackground(g);
            else left.extractBackground(g);   // パネルと、「CINEMA」などの文字
            return;
        }
        if (panelAnim <= 0.001f && animTo == 0f) {
            int[] m = dockRect(CinemaState.LeftView.MAIN);
            Theme.panel(g, m[0], m[1], m[2], m[3]);
            // パーツ: パーツのあるNPC を選んでいないときは押せないので、枠も、押せないときの灰色にする(アイコンと同じ薄さ)
            int[] p = dockRect(CinemaState.LeftView.PARTS);
            if (partsUsable()) Theme.panel(g, p[0], p[1], p[2], p[3]);
            else Theme.panel(g, p[0], p[1], p[2], p[3], Theme.lerp(Theme.PANEL, Theme.DISABLED, 0.35f));
            int[] cd = cameraDockRect();
            Theme.panel(g, cd[0], cd[1], cd[2], cd[3]);
            int[] rd = renderDockRect();
            Theme.panel(g, rd[0], rd[1], rd[2], rd[3]);
            int[] od = outputDockRect();
            Theme.panel(g, od[0], od[1], od[2], od[3]);
            int[] gd = galleryDockRect();
            Theme.panel(g, gd[0], gd[1], gd[2], gd[3]);
            int[] st = settingsRect();   // 追加
            Theme.panel(g, st[0], st[1], st[2], st[3]);
            return;
        }
        int[] r = leftRect();
        Theme.panel(g, r[0], r[1], r[2], r[3]);
    }

    private static boolean inside(double mx, double my, int[] r) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

    // ================= マウス・キー =================

    /** いま、文字を入力している数値欄(なければ null) */
    private ModernNumberField editingField() {
        for (GuiEventListener child : children()) {
            if (child instanceof ModernNumberField field && field.isEditing()) return field;
            if (child instanceof TypingSlider slider && slider.editingField() != null) return slider.editingField();
            if (child instanceof ScrollPane pane) {
                ModernNumberField inner = pane.editingField();
                if (inner != null) return inner;
            }
        }
        return null;
    }

    private int refocusPane = -1, refocusInput = -1;   // 部品を作り直したあとに、入力を続ける欄(何番目の一覧の、何番目か)

    /** いまの欄を確定して、同じ一覧の中の、次・前の入力欄へ移る。何も入力していなければ false */
    private boolean moveInput(boolean back) {
        GuiEventListener focused = getFocused();
        if (focused instanceof ScrollPane pane) {
            if (pane.focusedChild() == null) return false;
            NpcManager.beginOperation();   // 前の欄と次の欄の変更を、別々に元に戻せるようにする
            int index = pane.moveInput(back);
            if (index >= 0) UiSounds.tab();
            if (index >= 0 && pendingRefresh) {   // 確定で、部品が作り直される
                refocusPane = panes().indexOf(pane);
                refocusInput = index;
            }
            return true;
        }
        ModernNumberField number = editingField();
        AbstractWidget current = number != null ? number : focusedTextField();
        if (current == null) return false;
        List<AbstractWidget> widgets = new ArrayList<>();
        boolean right = current.getX() >= this.width / 2;
        for (GuiEventListener child : children()) {   // 左右のパネルをまたがない
            if (child instanceof AbstractWidget w && w.getX() + w.getWidth() / 2 >= this.width / 2 == right) widgets.add(w);
        }
        AbstractWidget next = InputCycle.next(widgets, current, back);
        if (next == null) return true;
        NpcManager.beginOperation();
        if (number != null) number.commitEditing();
        setFocused(null);
        setFocused(InputCycle.start(next));
        UiSounds.tab();
        return true;
    }

    private List<ScrollPane> panes() {
        List<ScrollPane> out = new ArrayList<>();
        for (GuiEventListener child : children()) if (child instanceof ScrollPane pane) out.add(pane);
        return out;
    }

    /** 検索欄・ユーザー名欄に、フォーカスがあるか(あれば、Del/Backspace は文字の削除に使う) */
    private boolean textFieldFocused() {
        return focusedTextField() != null;
    }

    private ModernTextField focusedTextField() {
        GuiEventListener focused = getFocused();
        if (focused instanceof ScrollPane pane) focused = pane.focusedChild();
        return focused instanceof ModernTextField field && field.isFocused() ? field : null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (sidePanelAnimating) return true;
        if (isSliding()) return true;
        if (confirm.isOpen()) return confirm.mouseClicked(event);
        if (ColorPopup.isOpen()) return ColorPopup.mouseClicked(event);

        if (menu.isOpen() && menu.mouseClicked(event)) return true;
        if (Theme.isRightClick(event.button()) && left.rightClick(event)) return true;

        ModernNumberField editing = editingField();
        if (editing != null && !editing.isMouseOver(event.x(), event.y())) {
            editing.commitEditing();
        }
        // 文字の欄も、押した部品が動く前に確定する(あとから確定すると、部品が変えた値を上書きしてしまう)
        ModernTextField typing = focusedTextField();
        if (typing != null && !typing.isMouseOver(event.x(), event.y())) typing.commit();
        NpcManager.beginOperation();   // 上で確定した入力と、このあと押すボタンの変更は、別々に元に戻せるようにする

        if (openDropdown != null && openDropdown.isOpen()) {
            if (openDropdown.popupClicked(event)) {
                openDropdown = null;
                return true;
            }
            if (!openDropdown.isMouseOver(event.x(), event.y())) {
                openDropdown.close();
                openDropdown = null;
            }
        }

        // プレビューは、パネルより奥に描かれる。パネルと重なる所のクリックは、パネルへ渡す(プレビューに取らせない)
        CameraPreview.Click camera = overPanel(event.x(), event.y())
                ? CameraPreview.Click.OUTSIDE : CameraPreview.click(event.x(), event.y(), event.button());
        if (camera != CameraPreview.Click.OUTSIDE) {
            pressed = null;
            if (camera == CameraPreview.Click.CHANGED) refresh();
            return true;
        }

        // gizmo mode bar
        if (modeBar.contains(event.x(), event.y())) {
            pressed = null;
            for (AbstractWidget w : modeBarWidgets) {
                if (w.mouseClicked(event, doubleClick)) {
                    setFocused(w);
                    break;
                }
            }
            return true;
        }

        // 右側の題字のリンク(Discord・作者)
        if (idleClickable() && Theme.isClick(event.button()) && IdleBrand.click(event.x(), event.y())) {
            pressed = null;
            return true;
        }

        boolean handled = super.mouseClicked(event, doubleClick);

        // 面の選択中: 世界の面を右クリックすると、その向きが、黒のルールに加わる
        if (!handled && Theme.isRightClick(event.button()) && net.kztmc.mc.cinema.ui.panel.world.FaceSelect.active
                && cursorOverWorld() && (net.kztmc.mc.cinema.ui.panel.world.FaceLines.drawMode
                ? net.kztmc.mc.cinema.ui.panel.world.FaceOverlay.pickLineAtCursor()
                : net.kztmc.mc.cinema.ui.panel.world.FaceOverlay.pickAtCursor())) {
            pressed = null;
            return true;
        }

        // 線を引くモード: 左クリックで、1点目・2点目の丸をつかんで、動かす(1点目は面の縁の上、2点目は同じ面の中)
        if (!handled && Theme.isClick(event.button()) && net.kztmc.mc.cinema.ui.panel.world.FaceLines.drawMode
                && cursorOverWorld() && net.kztmc.mc.cinema.ui.panel.world.FaceOverlay.grabPointAtCursor()) {
            pressed = null;
            return true;
        }

        if (!handled && hasGroup && Theme.isClick(event.button()) && overWorld(event.x(), event.y())) {
            UUID groupId = NpcGroups.selectedId();
            if (groupId != null) {   // クローンを選ぶ。何もなければ、選択を外す
                Vec3 from = Minecraft.getInstance().gameRenderer.mainCamera().position();
                boolean had = NpcFill.hasSelection(groupId);
                boolean hit = NpcFill.pick(groupId, from, ViewProjection.ray(event.x(), event.y()));
                if (hit || had) refresh();   // 右パネルに、選んだ人のスキンの欄を出す・消す
                if (hit) return true;
            }
        }

        pressed = null;
        if (!handled && hasRight && Theme.isClick(event.button())
                && overWorld(event.x(), event.y()) && right.gizmo().press(event.x(), event.y())) return true;
        // 画面に写っているNPCを、左クリックで選ぶ(面の選択中は、使わない)
        if (!handled && Theme.isClick(event.button()) && !net.kztmc.mc.cinema.ui.panel.world.FaceSelect.active
                && !overPanel(event.x(), event.y()) && overWorld(event.x(), event.y())) {
            Vec3 from = Minecraft.getInstance().gameRenderer.mainCamera().position();
            if (net.kztmc.mc.cinema.npc.WorldPick.select(from, ViewProjection.ray(event.x(), event.y()))) {
                UiSounds.click();
                refresh();
                return true;
            }
        }
        if (handled && Theme.isClick(event.button())) {
            getChildAt(event.x(), event.y()).ifPresent(child -> {
                if (child instanceof Draggable draggable) pressed = draggable;
            });
        }
        return handled;
    }

    /** この環境では、ドラッグの標準処理にボタン番号が合わないことがあるので、押したウィジェットへ直接届ける */
    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (sidePanelAnimating) return true;
        if (confirm.isOpen()) return true;
        if (ColorPopup.dragging()) {
            ColorPopup.drag(event.x(), event.y());
            return true;
        }
        if (net.kztmc.mc.cinema.ui.panel.world.FaceLines.dragging()) {
            net.kztmc.mc.cinema.ui.panel.world.FaceOverlay.dragPointToCursor();
            return true;
        }
        if (CameraPreview.drag(dx, dy)) return true;
        if (hasRight && right.gizmo().dragging()) {
            right.gizmo().drag(dx, dy);
            return true;
        }
        if (pressed != null) {
            pressed.dragBy(dx, dy);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (sidePanelAnimating) return true;
        if (confirm.isOpen()) return true;
        if (ColorPopup.dragging()) {
            ColorPopup.release();
            return true;
        }
        if (net.kztmc.mc.cinema.ui.panel.world.FaceLines.dragging()) {
            net.kztmc.mc.cinema.ui.panel.world.FaceLines.endDrag();
            return true;
        }
        if (CameraPreview.release()) return true;
        if (hasRight && right.gizmo().dragging()) {
            right.gizmo().release();
            return true;
        }
        if (pressed != null) {
            Draggable p = pressed;
            pressed = null;
            p.dragEnd(event.x(), event.y());
            return true;
        }
        return super.mouseReleased(event);
    }

    /** ホイール: パネルをスクロールしはじめたら、短い間は、項目(スライダー・数値欄)より先にパネルが受ける */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (sidePanelAnimating) return true;
        if (isSliding()) return true;
        if (confirm.isOpen()) return true;
        if (ColorPopup.isOpen()) return true;
        if (modeBar.contains(mouseX, mouseY)) return true;
        if (openDropdown != null && openDropdown.isOpen() && openDropdown.popupScrolled(mouseX, mouseY, scrollY)) return true;

        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        return hasWorld && world.scroll().mouseScrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (sidePanelAnimating) return true;
        if (confirm.isOpen()) return confirm.keyPressed(event);

        int key = event.shortcutKey();
        if (ColorPopup.isOpen() && key == 27) {   // Esc: パレットだけ閉じる
            ColorPopup.close();
            return true;
        }
        if (menu.isOpen() && key == 27) {   // Esc: メニューを閉じる
            menu.close();
            return true;
        }

        // Tab / Shift+Tab: 入力している間は、次・前の入力欄へ移る
        if (key == 9 && moveInput(event.hasShiftDown())) return true;

        // 数値を入力している間は、キーを入力欄へ直接渡す(Escで、画面が閉じないように)
        ModernNumberField field = editingField();
        if (field != null) {
            field.keyPressed(event);
            return true;
        }

        // Ctrl+Z: 元に戻す / Ctrl+Y(または Ctrl+Shift+Z): やり直す。文字を入力している間と、つまみなどを操作している間は、使わない
        if (!textFieldFocused() && pressed == null && event.hasControlDownWithQuirk()) {
            // 文字キーの値は、小文字の文字コード(全選択の A が 97 なのと同じ)
            boolean undo = key == 'z' && !event.hasShiftDown();
            boolean redo = key == 'y' || (key == 'z' && event.hasShiftDown());
            if (undo || redo) {
                if (undo ? NpcManager.undo() : NpcManager.redo()) {
                    if (undo) UiSounds.undo();
                    else UiSounds.redo();
                    refresh();
                } else {
                    UiSounds.deny();   // 戻せるものが、もう無い
                }
                return true;
            }
        }

        // Cinema のキー(設定のコントロールで変えられる)。文字を入力している間は、使わない
        if (!textFieldFocused()) {
            if (net.kztmc.mc.cinema.CinemaKeys.isOpenKey(event)) {   // 開くキーで、閉じる
                onClose();
                return true;
            }
            if (net.kztmc.mc.cinema.CinemaKeys.handleCameraKeys(event)) {
                refresh();   // 右パネルのチェックも合わせる
                return true;
            }
        }

        // Del / Backspace: 選択中のNPCを削除する(確認ダイアログを出す)。文字入力中は、文字の削除に使う
        if ((key == 8 || key == 127) && !textFieldFocused()) {
            if (hasGroup && NpcFill.hasSelection(NpcGroups.selectedId()) && NpcFill.deleteSelected()) {
                refresh();
                return true;
            }
            UUID selected = NpcManager.selectedId();
            if (selected != null) {
                confirmDelete(selected);
                return true;
            }
            NpcGroups.Group group = NpcGroups.selected();
            if (group != null) {
                confirmDeleteGroup(group.id());
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (confirm.isOpen()) return true;
        ModernNumberField field = editingField();
        if (field != null) return field.charTyped(event);
        return super.charTyped(event);
    }

    // ================= 描画 =================
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (idleRefresh && idle()) pendingRefresh = true;
        if (pendingRefresh) {
            pendingRefresh = false;
            idleRefresh = false;
            left.saveScroll();
            parts.saveScroll();
            rebuildWidgets();
            if (refocusPane >= 0 && refocusPane < panes().size()) {
                ScrollPane pane = panes().get(refocusPane);
                setFocused(pane);
                pane.focusInput(refocusInput);
            }
            refocusPane = -1;
            if (sidePanelFinishing) {
                sidePanelFinishing = false;
                sidePanelAnimating = false;
            }
        }

        boolean modal = confirm.isOpen();
        // メニュー・ドロップダウンの選択肢の上にカーソルがあるときは、下の部品に、ホバーを出さない
        boolean covered = modal
                || ColorPopup.contains(mouseX, mouseY)
                || (menu.isOpen() && menu.contains(mouseX, mouseY))
                || (openDropdown != null && openDropdown.isOpen() && openDropdown.popupContains(mouseX, mouseY));
        int mx = covered ? -1 : mouseX;   // 下の部品に渡す座標
        int my = covered ? -1 : mouseY;
        int popupX = modal ? -1 : mouseX;   // メニュー・選択肢自身の強調には、本当の座標を使う
        int popupY = modal ? -1 : mouseY;

        if (hasWorld) world.tick();
        // 面の選択は、描画パネルの明るさタブが開いている間だけ(切るチェックボックスが、そこにしかない)
        if (!(hasWorld && WorldPanel.brightnessTabOpen())) {
            net.kztmc.mc.cinema.ui.panel.world.FaceSelect.active = false;
            net.kztmc.mc.cinema.ui.panel.world.FaceLines.setDrawMode(false);
        }
        updateLeftPanel();
        updateSidePanelAnimation();
        if (modeBar.stale()) refreshWhenIdle();
        modeBar.tick();
        drawIdleBrand(g, mouseX, mouseY);   // パネルやプレビューより先に描く(上に重なる)

        float slide = slideProgress();
        if (slide < 1f) {
            int mid = this.width / 2;
            int fromLeft = -(layout.leftX() + leftWidth());
            int fromRight = this.width - layout.rightX();
            List<AbstractWidget> barHidden = new ArrayList<>();
            for (AbstractWidget widget : modeBarWidgets) {   // 中央付近にあり、背景なしで映り込むため
                if (widget.visible) {
                    widget.visible = false;
                    barHidden.add(widget);
                }
            }
            // ギズモの軸は、パネルより先に描く。パネルと一緒に出す(あとから出さない)
            if (hasRight) right.gizmo().drawAxes(g, layout.rightX(), this.height);
            // 画面を開くとき: 左右とも、スライドの進み具合を、そのまま透明度にする
            extractSide(g, 0, mid, Math.round(fromLeft * (1f - slide)), true, slide, delta);
            extractSide(g, mid, this.width, Math.round(fromRight * (1f - slide)), false, slide, delta);
            for (AbstractWidget widget : barHidden) widget.visible = true;
            // モードバーも、パネルと同時に、自分の動き(下からスライド)で出す
            modeBar.extractBackground(g);
            for (AbstractWidget widget : modeBarWidgets) {
                if (widget.visible) widget.extractRenderState(g, mouseX, mouseY, delta);
            }
            return;
        }

        if (sidePanelAnimating) {
            int sideStartX = Math.max(layout.leftX() + leftWidth(), layout.rightX() - Theme.u(32));
            int dx = Math.round((1f - sidePanelProgress) * (this.width - layout.rightX()));
            List<Boolean> modeBarVisibility = new ArrayList<>(modeBarWidgets.size());
            for (AbstractWidget widget : modeBarWidgets) {
                modeBarVisibility.add(widget.visible);
                widget.visible = false;
            }
            drawCameraPreview(g, mouseX, mouseY);
            if (hasRight) right.gizmo().drawAxes(g, layout.rightX(), this.height);   // 軸も、パネルの開閉の間、出し続ける
            // 右パネルなどの開閉: 左は、そのまま。右だけ、フェードする
            extractSide(g, 0, sideStartX, 0, true, 1f, delta);
            extractSide(g, sideStartX, this.width, dx, false, sidePanelProgress, delta);
            modeBar.extractBackground(g);
            for (int i = 0; i < modeBarWidgets.size(); i++) {
                AbstractWidget widget = modeBarWidgets.get(i);
                widget.visible = modeBarVisibility.get(i);
                if (widget.visible) widget.extractRenderState(g, mouseX, mouseY, delta);
            }
            drawOverlays(g, mouseX, mouseY, popupX, popupY, covered, delta);
            return;
        }

        // 軸は、パネルの背景より先に描く(パネルが上に重なる)
        if (hasRight) right.gizmo().drawAxes(g, layout.rightX(), this.height);
        // カメラのプレビュー(左右のパネルの間の上側。パネルより先に描く)
        drawCameraPreview(g, mx, my);

        drawLeftBackground(g);
        if (hasRight) right.extractBackground(g);
        if (hasWorld) world.extractBackground(g);
        if (hasGroup) groupPanel.extractBackground(g);
        modeBar.extractBackground(g);
        super.extractRenderState(g, mx, my, delta);

        if (hasWorld) world.scroll().extractScrollItems(g, mx, my, delta);

        if (openDropdown != null && openDropdown.isOpen()) {
            openDropdown.extractPopup(g, popupX, popupY);
        }
        net.kztmc.mc.cinema.ui.panel.world.FaceHint.draw(g, this.font, this.width);
        menu.extract(g, this.font, popupX, popupY);
        ColorPopup.extract(g, popupX, popupY, delta);
        confirm.extract(g, this.width, this.height, mouseX, mouseY, delta);
        if (hasRight) {
            right.gizmo().hover(mouseX, mouseY, !covered && overWorld(mouseX, mouseY));
            right.gizmo().overlay(g, mouseX, mouseY);
        }
        Tooltips.draw(g, this.font, mouseX, mouseY, this.width, this.height);
    }

    /** 右に出ているパネル(と、戻るボタン)に隠れない範囲の、右端 */
    public int freeRight() {
        return layout != null && (hasRight || hasWorld || hasGroup) ? layout.rightX() : this.width;
    }

    // ================= 右パネルがないときの、右側のぼかしと題字 =================

    private float idleShown;   // いま出している濃さ(目標へ、なめらかに寄せる)
    private long idleTick;

    /** 右側のぼかしと題字の濃さ(0..1) */
    public float idleAmount() {
        return layout == null ? 0f : idleShown;
    }

    /** 毎フレーム1回: 右に何か出ていれば 0 へ、何もなければ 1 へ、なめらかに寄せる */
    private void updateIdle() {
        float side = sidePanelAnimating ? sidePanelProgress : hasRight || hasWorld || hasGroup ? 1f : 0f;
        float target = IdleBrand.closed() ? 0f : (1f - side) * slideProgress();
        long now = System.currentTimeMillis();
        float dt = idleTick == 0 ? 0f : Math.min(100, now - idleTick);
        idleTick = now;
        idleShown += (target - idleShown) * (1f - (float) Math.exp(-dt / 110f));
        if (Math.abs(target - idleShown) < 0.005f) idleShown = target;
    }

    /** 題字のリンクを押せるか(右に何も出ていなくて、十分に見えているとき) */
    private boolean idleClickable() {
        return !hasRight && !hasWorld && !hasGroup && (IdleBrand.closed() || idleAmount() > 0.5f);
    }

    /** ぼかしの左端(ピクセル)。画面の右側の半分弱。右パネルより狭くはしない */
    private int idleLeftPx() {
        return Math.min(layout.rightX() - Theme.u(24), Math.round(this.width * 0.55f));
    }

    /** ぼかしの左端(画面の幅に対する割合)。題字の帯より、左まで広げる */
    public float idleBlurLeft() {
        return (float) Math.min(layout.rightX() - Theme.u(24), Math.round(this.width * 0.38f)) / this.width;
    }

    /** ぼかしを左端でなじませる幅(画面の幅に対する割合) */
    public float idleBlurFeather() {
        return (float) Theme.u(220) / this.width;
    }

    private void drawIdleBrand(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        updateIdle();
        float amount = idleAmount();
        boolean hoverable = !confirm.isOpen() && !menu.isOpen() && !CameraPreview.contains(mouseX, mouseY);
        if (amount >= 0.02f) {
            IdleBrand.draw(g, this.font, (idleLeftPx() + this.width) / 2, (this.width - idleLeftPx()) * 0.7f,
                    this.height, amount, mouseX, mouseY, hoverable);
        }
        // 閉じている間は、右に何もなければ、もう一度開くボタンを出す
        if (IdleBrand.closed() && !hasRight && !hasWorld && !hasGroup) {
            IdleBrand.drawReopen(g, this.font, slideProgress() * (1f - amount), mouseX, mouseY, hoverable);
        }
    }

    // 左の dock(またはパネル)と、右に出ているパネルの間に描く
    private void drawCameraPreview(GuiGraphicsExtractor g, int mx, int my) {
        int left = layout.leftX() + (panelAnim > 0.5f ? leftWidth() : dockSize());
        int right = hasRight || hasWorld || hasGroup ? layout.rightX() - Theme.u(32) : this.width;
        CameraPreview.draw(g, this.font, left, right, layout.panelY(), this.width, mx, my);
    }

    private void drawOverlays(GuiGraphicsExtractor g, int mouseX, int mouseY,
                              int popupX, int popupY, boolean covered, float delta) {
        if (openDropdown != null && openDropdown.isOpen()) openDropdown.extractPopup(g, popupX, popupY);
        menu.extract(g, this.font, popupX, popupY);
        ColorPopup.extract(g, popupX, popupY, delta);
        confirm.extract(g, this.width, this.height, mouseX, mouseY, delta);
        if (hasRight) {
            right.gizmo().hover(mouseX, mouseY, !covered && overWorld(mouseX, mouseY));
            right.gizmo().overlay(g, mouseX, mouseY);
        }
        Tooltips.draw(g, this.font, mouseX, mouseY, this.width, this.height);
    }

    private void beginSidePanelAnimation(boolean opening) {
        sidePanelAnimating = true;
        sidePanelOpening = opening;
        sidePanelFinishing = false;
        sidePanelProgress = opening ? 0f : 1f;
        sidePanelAnimStart = System.currentTimeMillis();
        if (!opening) {
            menu.close();
            if (openDropdown != null) openDropdown.close();
            openDropdown = null;
            setFocused(null);
        }
    }

    private void updateSidePanelAnimation() {
        if (!sidePanelAnimating) return;
        float raw = (System.currentTimeMillis() - sidePanelAnimStart) / (float) SLIDE_MS;
        float t = Math.clamp(raw, 0f, 1f);
        sidePanelProgress = sidePanelOpening ? easeOut(t) : 1f - easeIn(t);
        if (raw < 1f) return;
        // panel
        sidePanelProgress = sidePanelOpening ? 1f : 0f;
        if (sidePanelOpening) {
            sidePanelAnimating = false;
            return;
        }
        // world close
        if (closeWorldAfterAnimation) {
            closeWorldAfterAnimation = false;
            CinemaState.worldOpen = false;
        }
        // group close
        if (closeGroupAfterAnimation) {
            closeGroupAfterAnimation = false;
            NpcGroups.select(null);
        }
        // right close
        if (closeRightAfterAnimation) {
            closeRightAfterAnimation = false;
            NpcManager.select(null);
        }
        sidePanelFinishing = true;
        refresh();
    }

    private static float easeOut(float t) {   // 開く: 最初が速く、最後がゆっくり
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    private static float easeIn(float t) {    // 閉じる: 最初がゆっくり、最後が速く
        return t * t * t;
    }

    /** スライド中の描画: 画面の半分だけを、dx ずらして描く(はみ出しは切り取る) */
    private void extractSide(GuiGraphicsExtractor g, int x0, int x1, int dx, boolean leftSide, float alpha, float delta) {
        // この側に属さない部品は、描かない(ずらした先で、画面の反対側に、背景なしで映り込むため)
        Set<AbstractWidget> leftOwned = Collections.newSetFromMap(new IdentityHashMap<>());
        leftOwned.addAll(leftWidgets);
        leftOwned.addAll(partsWidgets);
        leftOwned.addAll(dock);
        if (minimize != null) leftOwned.add(minimize);

        List<AbstractWidget> hidden = new ArrayList<>();
        for (GuiEventListener child : children()) {
            if (!(child instanceof AbstractWidget w) || !w.visible) continue;
            if (leftOwned.contains(w) != leftSide) {
                w.visible = false;
                hidden.add(w);
            }
        }

        float prevFade = Theme.fade;
        Theme.fade = alpha;
        try {
            g.enableScissor(x0, 0, x1, this.height);
            g.pose().pushMatrix();
            g.pose().translate(dx, 0);
            if (leftSide) {
                drawLeftBackground(g);
            } else {
                if (hasRight) right.extractBackground(g);
                if (hasWorld) world.extractBackground(g);
                if (hasGroup) groupPanel.extractBackground(g);
            }
            super.extractRenderState(g, -1, -1, delta);
            if (!leftSide && hasWorld) world.scroll().extractScrollItems(g, -1, -1, delta);
            g.pose().popMatrix();
            g.disableScissor();
        } finally {
            Theme.fade = prevFade;
        }

        for (AbstractWidget w : hidden) w.visible = true;
    }


    /** インベントリなどから戻る: アニメーションなしで開く */
    public static void requestReturn() {
        openRequested = true;
        animateNext = false;
    }

    @Override
    public void added() {
        if (opened) return;
        opened = true;
        openedAt = System.currentTimeMillis();
        if (animate) UiSounds.slideOpen();
    }

    @Override
    public void onClose() {
        setFocused(null);   // 入力中の欄を、確定してから閉じる
        UiSounds.slideClose();
        super.onClose();
    }

    /** この画面が閉じた(ほかの画面へ替わった)とき: 線の点をつかんだ状態を終えて、まだ書いていない設定を書く */
    @Override
    public void removed() {
        net.kztmc.mc.cinema.ui.panel.world.FaceLines.endDrag();
        net.kztmc.mc.cinema.ui.panel.world.WorldSettings.saveIfDirty();
        super.removed();
    }

    /** 0(画面の外)〜1(定位置)。ゆっくり止まる動き */
    private float slideProgress() {
        if (!animate) return 1f;
        float t = (System.currentTimeMillis() - openedAt) / (float) SLIDE_MS;
        if (t >= 1f) return 1f;
        float inv = 1f - Math.max(0f, t);
        return 1f - inv * inv * inv;
    }

    private boolean isSliding() {
        return slideProgress() < 1f;
    }

    // 左パネル(または、まとめた四角)の上か
    private boolean overLeftPanel(double mx, double my) {
        if (panelAnim <= 0.001f && animTo == 0f) {
            int[] m = dockRect(CinemaState.LeftView.MAIN);
            if (inside(mx, my, m)) return true;
            if (inside(mx, my, settingsRect())) return true;
            if (inside(mx, my, outputDockRect())) return true;
            if (inside(mx, my, galleryDockRect())) return true;
            if (inside(mx, my, renderDockRect())) return true;
            if (inside(mx, my, cameraDockRect())) return true;
            return inside(mx, my, dockRect(CinemaState.LeftView.PARTS));   // 押せないときも、枠は出ているので、世界のクリックは通さない
        }
        return inside(mx, my, leftRect());
    }

    // 左・右・ワールド・グループのパネルか、モードバーの上か(カメラのプレビューより手前に描かれるもの)
    private boolean overPanel(double mx, double my) {
        if (overLeftPanel(mx, my) || modeBar.contains(mx, my)) return true;
        if (hasRight && right.contains(mx, my)) return true;
        if (hasGroup && groupPanel.contains(mx, my)) return true;
        return hasWorld && mx >= layout.rightX() && mx < layout.rightX() + layout.panelW()
                && my >= layout.panelY() && my < layout.panelY() + layout.panelH();
    }

    // パネル(左・右・戻るボタン)の外で、世界が見えている所か
    private boolean overWorld(double mx, double my) {
        if (overLeftPanel(mx, my)) return false;
        if (modeBar.contains(mx, my)) return false;
        if (CameraPreview.contains(mx, my)) return false;
        if (idleClickable() && IdleBrand.contains(mx, my)) return false;
        if (hasGroup && groupPanel.contains(mx, my)) return false;
        return !(hasRight && right.contains(mx, my));
    }

    /** 面の選択: カーソルが、世界の見える所の上か(パネル・ドックの上ではないか) */
    public boolean cursorOverWorld() {
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (!overWorld(mx, my)) return false;
        return !(hasWorld && mx >= layout.rightX() && mx < layout.rightX() + layout.panelW()
                && my >= layout.panelY() && my < layout.panelY() + layout.panelH());
    }

    @Override
    public <T extends AbstractWidget> T addChild(T widget) {
        addWidget(widget);   // 入力の対象にだけ入れる(描画の一覧には入れない)
        return widget;
    }
}
