package net.kztmc.mc.cinema.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.kztmc.mc.cinema.entity.PartGlow;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.*;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.panel.left.ContextMenu;
import net.kztmc.mc.cinema.ui.panel.left.LeftPanel;
import net.kztmc.mc.cinema.ui.panel.left.PartsPanel;
import net.kztmc.mc.cinema.ui.panel.left.TunerPanel;
import net.kztmc.mc.cinema.ui.panel.right.GizmoModeBar;
import net.kztmc.mc.cinema.ui.panel.right.GroupPanel;
import net.kztmc.mc.cinema.ui.panel.right.PartGizmo;
import net.kztmc.mc.cinema.ui.panel.right.RightPanel;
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

/**
 * 撮影用の編集画面の骨格。各パネルの中身は、別のクラスにある。
 *   LeftPanel  : 左(モブ追加・NPC一覧・プレイヤー追加)
 *   RightPanel : 右(選択中のNPCの編集)
 *   TunerPanel : 下(devモードのアイコン調整)
 * ここは、画面を開く処理、マウス・キーの振り分け、画面の作り直し、確認ダイアログ・右クリックメニューを受け持つ。
 * ゲーム画面は暗くしない。
 */
public class CinemaScreen extends Screen implements PanelHost {
    private static boolean openRequested;

    private final LeftPanel left = new LeftPanel();
    private final RightPanel right = new RightPanel();
    private final TunerPanel tuner = new TunerPanel();
    private final ContextMenu menu = new ContextMenu();
    private final ConfirmDialog confirm = new ConfirmDialog();
    private final GizmoModeBar modeBar = new GizmoModeBar();
    private final GroupPanel groupPanel = new GroupPanel();
    private boolean hasGroup;

    private Layout layout;
    private boolean hasRight;
    private boolean hasTuner;
    private boolean pendingRefresh;
    private ModernDropdown openDropdown;
    private Draggable pressed;   // 押されているウィジェット(ドラッグの届け先)

    private final WorldPanel world = new WorldPanel();
    private boolean hasWorld;

    private static boolean animateNext = false;   // 次に開く画面を、スライドで開くか
    private static final long SLIDE_MS = 75;

    private final boolean animate;
    private boolean opened;     // 子画面(装飾・インベントリ)から戻ったときに、やり直さないための印
    private long openedAt;

    private static final long PANEL_MS = 80;

    private final List<AbstractWidget> leftWidgets = new ArrayList<>();   // 左パネルの中身(広がっていないときは隠す)
    private final List<DockButton> dock = new ArrayList<>();              // 左側の四角のボタン(広がっていないときだけ出す)
    private DockButton minimize;                                          // 広がっているとき、右上に出す、小さくするボタン

    // いま描いている左パネル(閉じる動きの間も、これを描く)
    private CinemaState.LeftView shownView = CinemaState.leftView == CinemaState.LeftView.NONE
            ? CinemaState.LeftView.MAIN : CinemaState.leftView;
    private float panelAnim = CinemaState.leftView == CinemaState.LeftView.NONE ? 0f : 1f;   // 0 = 四角、1 = 広がった状態
    private float animFrom, animTo = panelAnim;
    private long animStart;

    private final PartsPanel parts = new PartsPanel();
    private final List<AbstractWidget> partsWidgets = new ArrayList<>();   // パーツ一覧の中身
    private DockButton partsDock;// 左側のパーツのボタン

    private DockButton settingsDock;

    private ScrollPanel scrollPanel;   // いまのスクロールするパネル(右パネル または ワールド設定)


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
        String name = NpcManager.get(id).map(NpcNames::of).orElse("NPC");
        menu.close();
        confirm.open(this.font, layout, this.width, this.height,
                Tr.get("cinema.ui.confirm.delete",name), Tr.get("cinema.ui.delete"), () -> {
                    NpcManager.remove(id);
                    refresh();
                });
    }

    @Override
    public void confirmDeleteGroup(UUID id) {
        NpcGroups.Group group = NpcGroups.find(id);
        String name = group == null ? "" : group.displayName();
        menu.close();
        confirm.open(this.font, layout, this.width, this.height,
                Tr.get("cinema.ui.confirm.delete.group", name), Tr.get("cinema.ui.delete"), () -> {
                    NpcGroups.remove(id);
                    refresh();
                });
    }

    @Override
    public void openContextMenu(int x, int y, List<ContextMenu.Entry> entries) {
        menu.open(this.font, layout, this.width, this.height, x, y, entries);
    }
    @Override
    protected void init() {
        layout = Layout.of(this.width, this.height);
        hasRight = false;
        hasTuner = false;
        openDropdown = null;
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
        selected.ifPresentOrElse(d -> {
            hasRight = true;
            right.build(layout, this, d);
        }, () -> {
            PartGlow.setActive(false);   // 光らせる・軸を出すのを、止める
            PartGlow.setBodyActive(false);
            PartGizmo.release();
            if (group.isPresent()) {
                hasGroup = true;
                groupPanel.build(layout, this, group.get());
            } else {
                hasWorld = true;
                world.build(layout, this);
            }
        });
        scrollPanel = hasRight ? right : hasWorld ? world.scroll() : null;
        modeBar.build(layout, this, hasRight && right.gizmo().ready(), hasRight && right.gizmo().hasScale());
        if (CinemaState.devMode && left.isMobsTab()) {
            hasTuner = true;
            tuner.build(layout, this);
        }
        updateLeftPanel();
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

    private int dockSize() {
        return Theme.u(28);
    }
    // 左側の四角の位置(メインは一番上、パーツはその下)
    private int[] dockRect(CinemaState.LeftView view) {
        int s = dockSize();
        int y = layout.panelY() + (view == CinemaState.LeftView.PARTS ? s + layout.gap() : 0);
        return new int[] {layout.leftX(), y, s, s};
    }

    // 設定のボタンの位置(パーツのボタンの下。NPC を選んでいないときは、メインの下)
    private int[] settingsRect() {
        int s = dockSize();
        int slot = NpcManager.selectedData().isPresent() ? 2 : 1;
        return new int[] {layout.leftX(), layout.panelY() + slot * (s + layout.gap()), s, s};
    }

    // 左側の四角のボタン。今後、エクスポート・設定などを、ここに足す
    private void buildDock() {
        dock.clear();
        int[] main = dockRect(CinemaState.LeftView.MAIN);
        dock.add(add(new DockButton(main[0], main[1], main[2], DockButton.MENU, Tr.get("cinema.dock.menu"),
                () -> setLeftView(CinemaState.LeftView.MAIN))));

        int[] p = dockRect(CinemaState.LeftView.PARTS);
        partsDock = add(new DockButton(p[0], p[1], p[2], DockButton.PARTS, Tr.get("cinema.dock.parts"),
                () -> right.showPartsTab()));   // 右のタブが「パーツ」になり、その要求で、左のパネルが開く
        dock.add(partsDock);

        int[] st = settingsRect();
        settingsDock = add(new DockButton(st[0], st[1], st[2], DockButton.SETTINGS, Tr.get("cinema.dock.settings"),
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
            UiSounds.tab();
        } else {
            shownView = view;
            panelAnim = 0f;         // 前のパネルは、すぐ消えて、新しいものが、四角から広がる
            animFrom = 0f;
            animTo = 1f;
            UiSounds.open();
        }
        animStart = System.currentTimeMillis();
    }

    /** 広げる/まとめる。アニメーションを始める */
    private void setLeftOpen(boolean open) {
        if (CinemaState.leftOpen == open) return;
        CinemaState.leftOpen = open;
        animFrom = panelAnim;
        animTo = open ? 1f : 0f;
        animStart = System.currentTimeMillis();
        menu.close();
        if (openDropdown != null) openDropdown.close();
        openDropdown = null;
        setFocused(null);
        if (open) UiSounds.open();
        else UiSounds.tab();
    }
    // アニメーションを進めて、広がり具合に合わせて、ウィジェットの表示を切り替える
    private void updateLeftPanel() {
        // 右パネルからの切り替えの要求(パーツのタブを開いた・閉じた)
        CinemaState.LeftView request = CinemaState.leftRequest;
        if (request != null) {
            CinemaState.leftRequest = null;
            if (request != CinemaState.LeftView.PARTS || NpcManager.selectedData().isPresent()) setLeftView(request);
        }

        if (panelAnim != animTo) {
            float t = (System.currentTimeMillis() - animStart) / (float) PANEL_MS;
            if (t >= 1f) {
                panelAnim = animTo;
            } else {
                float inv = 1f - Math.max(0f, t);
                panelAnim = animFrom + (animTo - animFrom) * (1f - inv * inv * inv);   // ゆっくり止まる動き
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
            boolean show = closed && (b != partsDock || hasRight);   // パーツのボタンは、NPC を選んでいるときだけ
            b.visible = show;
            b.active = show;
        }
        if (minimize != null) {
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
                Math.round(Mth.lerp(panelAnim, from[2], layout.leftW())),
                Math.round(Mth.lerp(panelAnim, from[3], layout.panelH()))};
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
            if (hasRight) {
                int[] p = dockRect(CinemaState.LeftView.PARTS);
                Theme.panel(g, p[0], p[1], p[2], p[3]);
            }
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
        }
        return null;
    }

    /** 検索欄・ユーザー名欄に、フォーカスがあるか(あれば、Del/Backspace は文字の削除に使う) */
    private boolean textFieldFocused() {
        return getFocused() instanceof ModernTextField field && field.isFocused();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isSliding()) return true;
        if (confirm.isOpen()) return confirm.mouseClicked(event);

        boolean blocked = blockScrollItems(event.x(), event.y());
        try{
            // 右クリックのメニュー(中のクリックは、ここで受ける。外のクリックは、閉じて、そのまま下へ通す)
            if (menu.isOpen() && menu.mouseClicked(event)) return true;

            // NPCリストの上の右クリック: メニューを開く
            if (Theme.isRightClick(event.button()) && left.rightClick(event)) return true;

            // 入力中の数値欄の外をクリックしたら、確定する
            ModernNumberField editing = editingField();
            if (editing != null && !editing.isMouseOver(event.x(), event.y())) {
                editing.commitEditing();
            }

            // 開いているドロップダウンの選択肢が、他のウィジェットより先にクリックを受ける
            if (openDropdown != null && openDropdown.isOpen()) {
                if (openDropdown.popupClicked(event)) {
                    openDropdown = null;
                    return true;
                }
                if (!openDropdown.isMouseOver(event.x(), event.y())) {
                    openDropdown.close();   // 外をクリックしたら閉じる(ボタン自身のクリックは、ボタンが開閉する)
                    openDropdown = null;
                }
            }

            // 通常。ドラッグできるウィジェット(数値欄・スクロールバー)を押したら、覚えておく
            boolean handled = super.mouseClicked(event, doubleClick);
            pressed = null;

            // 3軸
            if (!handled && hasRight && Theme.isClick(event.button())
                    && overWorld(event.x(), event.y()) && right.gizmo().press(event.x(), event.y())) return true;
            if (handled && Theme.isClick(event.button())) {
                getChildAt(event.x(), event.y()).ifPresent(child -> {
                    if (child instanceof Draggable draggable) pressed = draggable;
                });
            }
            // 右パネルの、項目のない所を押した: そこからのドラッグで、パネルをスクロールする
            if (!handled && Theme.isClick(event.button()) && scrollPanel != null
                    && scrollPanel.beginDragScroll(event.x(), event.y())) return true;
            return handled;
        } finally {
            if (blocked && scrollPanel != null) scrollPanel.setScrollItemsActive(true);
        }
    }

    /** この環境では、ドラッグの標準処理にボタン番号が合わないことがあるので、押したウィジェットへ直接届ける */
    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (confirm.isOpen()) return true;
        if (hasRight && right.gizmo().dragging()) {
            right.gizmo().drag(dx, dy);
            return true;
        }
        if (scrollPanel != null && scrollPanel.isDragScrolling()) {
            scrollPanel.dragScrollBy(dy);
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
        if (confirm.isOpen()) return true;
        if (hasRight && right.gizmo().dragging()) {
            right.gizmo().release();
            return true;
        }
        if (scrollPanel != null && scrollPanel.isDragScrolling()) {
            scrollPanel.endDragScroll();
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
        if (isSliding()) return true;
        if (confirm.isOpen()) return true;
        if (openDropdown != null && openDropdown.isOpen() && openDropdown.popupScrolled(mouseX, mouseY, scrollY)) {
            return true;
        }
        if (scrollPanel != null && scrollPanel.wheelLocked(mouseX, mouseY)) {
            return scrollPanel.mouseScrolled(mouseX, mouseY, scrollY);
        }
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        return scrollPanel != null && scrollPanel.mouseScrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (confirm.isOpen()) return confirm.keyPressed(event);

        int key = event.shortcutKey();
        if (menu.isOpen() && key == 27) {   // Esc: メニューを閉じる
            menu.close();
            return true;
        }

        // 数値を入力している間は、キーを入力欄へ直接渡す(Escで、画面が閉じないように)
        ModernNumberField field = editingField();
        if (field != null) {
            field.keyPressed(event);
            return true;
        }

        // Del / Backspace: 選択中のNPCを削除する(確認ダイアログを出す)。文字入力中は、文字の削除に使う
        if ((key == 8 || key == 127) && !textFieldFocused()) {
            UUID selected = NpcManager.selectedId();
            if (selected != null) {
                confirmDelete(selected);
                return true;
            }
            NpcGroups.Group group = NpcGroups.selected();
            if (group != null) {   // 追加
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
        if (pendingRefresh) {
            pendingRefresh = false;
            left.saveScroll();
            parts.saveScroll();
            rebuildWidgets();
        }

        boolean modal = confirm.isOpen();
        // メニュー・ドロップダウンの選択肢の上にカーソルがあるときは、下の部品に、ホバーを出さない
        boolean covered = modal
                || (menu.isOpen() && menu.contains(mouseX, mouseY))
                || (openDropdown != null && openDropdown.isOpen() && openDropdown.popupContains(mouseX, mouseY));
        int mx = covered ? -1 : mouseX;   // 下の部品に渡す座標
        int my = covered ? -1 : mouseY;
        int popupX = modal ? -1 : mouseX;   // メニュー・選択肢自身の強調には、本当の座標を使う
        int popupY = modal ? -1 : mouseY;

        if (hasWorld) world.tick();
        updateLeftPanel();

        float slide = hasTuner ? 1f : slideProgress();   // 下のパネル(dev)があるときは、アニメーションしない
        if (slide < 1f) {
            int mid = this.width / 2;
            int fromLeft = -(layout.leftX() + layout.leftW());
            int fromRight = this.width - layout.rightX();
            extractSide(g, 0, mid, Math.round(fromLeft * (1f - slide)), true, delta);
            extractSide(g, mid, this.width, Math.round(fromRight * (1f - slide)), false, delta);
            return;
        }

        drawLeftBackground(g);
        if (hasRight) right.extractBackground(g);
        if (hasWorld) world.extractBackground(g);
        if (hasGroup) groupPanel.extractBackground(g);
        if (scrollPanel != null) scrollPanel.extractScrollItems(g, mx, my, delta);
        modeBar.extractBackground(g);
        if (hasTuner) tuner.extractBackground(g);
        super.extractRenderState(g, mx, my, delta);

        if (openDropdown != null && openDropdown.isOpen()) {
            openDropdown.extractPopup(g, popupX, popupY);
        }
        menu.extract(g, this.font, popupX, popupY);
        confirm.extract(g, this.width, this.height, mouseX, mouseY, delta);
        if (hasRight) {
            right.gizmo().hover(mouseX, mouseY, !covered && overWorld(mouseX, mouseY));
            right.gizmo().overlay(g, mouseX, mouseY);
        }
        Tooltips.draw(g, this.font, mouseX, mouseY, this.width, this.height);
    }

    /** スライド中の描画: 画面の半分だけを、dx ずらして描く(はみ出しは切り取る) */
    private void extractSide(GuiGraphicsExtractor g, int x0, int x1, int dx, boolean leftSide, float delta) {
        g.enableScissor(x0, 0, x1, this.height);   // 切り取りの範囲は、ずらす前の座標で決める
        g.pose().pushMatrix();
        g.pose().translate(dx, 0);
        if (leftSide) {
            drawLeftBackground(g);
        } else {
            if (hasRight) right.extractBackground(g);
            if (hasWorld) world.extractBackground(g);
            if (hasGroup) groupPanel.extractBackground(g);
            if (scrollPanel != null) scrollPanel.extractScrollItems(g, -1, -1, delta);
        }
        super.extractRenderState(g, -1, -1, delta);   // 動いている間は、ホバーの表示を止める
        g.pose().popMatrix();
        g.disableScissor();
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
        UiSounds.slideClose();
        super.onClose();
    }

    /** 0(画面の外)〜1(定位置)。ゆっくり止まる動き */
    private float slideProgress() {
        if (!animate) return 1f;
        float t = (System.currentTimeMillis() - openedAt) / (float) SLIDE_MS;
        if (t >= 1f) return 1f;
        float inv = 1f - Math.max(0f, t);
        return 1f - inv * inv * inv;
    }

    // スクロールの表示範囲の外(上のタブの行・下の余白)を押したときは、スクロールする部品を、押せなくする。
    // 戻り値が true なら、呼び出し側が、終わったあとに、元に戻す
    private boolean blockScrollItems(double mx, double my) {
        if (scrollPanel == null || !scrollPanel.outsideScrollBand(mx, my)) return false;
        scrollPanel.setScrollItemsActive(false);
        return true;
    }

    private boolean isSliding() {
        return !hasTuner && slideProgress() < 1f;
    }

    // 左パネル(または、まとめた四角)の上か
    private boolean overLeftPanel(double mx, double my) {
        if (panelAnim <= 0.001f && animTo == 0f) {
            int[] m = dockRect(CinemaState.LeftView.MAIN);
            if (inside(mx, my, m)) return true;
            if (inside(mx, my, settingsRect())) return true;
            return hasRight && inside(mx, my, dockRect(CinemaState.LeftView.PARTS));
        }
        return inside(mx, my, leftRect());
    }

    // パネル(左・右・戻るボタン)の外で、世界が見えている所か
    private boolean overWorld(double mx, double my) {
        if (overLeftPanel(mx, my)) return false;
        if (modeBar.contains(mx, my)) return false;
        return !(hasRight && right.contains(mx, my));
    }

    @Override
    public <T extends AbstractWidget> T addChild(T widget) {
        addWidget(widget);   // 入力の対象にだけ入れる(描画の一覧には入れない)
        return widget;
    }
}