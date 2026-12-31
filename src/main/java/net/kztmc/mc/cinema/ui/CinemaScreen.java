package net.kztmc.mc.cinema.ui;

import java.nio.file.Path;
import java.util.*;

import net.kztmc.mc.cinema.CinemaKeys;
import net.kztmc.mc.cinema.entity.UserPoses;
import net.kztmc.mc.cinema.npc.WorldPick;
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
import net.kztmc.mc.cinema.ui.panel.world.FaceHint;
import net.kztmc.mc.cinema.ui.panel.world.FaceLines;
import net.kztmc.mc.cinema.ui.panel.world.FaceOverlay;
import net.kztmc.mc.cinema.ui.panel.world.FaceSelect;
import net.kztmc.mc.cinema.ui.panel.world.WorldPanel;
import net.kztmc.mc.cinema.ui.panel.world.WorldSettings;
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
 * The editor. LeftPanel and RightPanel hold the content, while this class handles opening, input, rebuilding, dialogs and menus.
 * The game is not darkened behind it.
 */
public class CinemaScreen extends Screen implements PanelHost {
    private static boolean openRequested;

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
    private Draggable pressed;   // The widget that gets the drag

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
    private static boolean animateNext = false;   // Slide in the next time it opens
    private float panelAnim = CinemaState.leftView == CinemaState.LeftView.NONE ? 0f : 1f;   // 0 = small square, 1 = fully open
    private CinemaState.LeftView shownView = CinemaState.leftView == CinemaState.LeftView.NONE ? CinemaState.LeftView.MAIN : CinemaState.leftView;
    private float animFrom, animTo = panelAnim;
    private long animStart;
    private static final long SLIDE_MS = 180;

    private final List<AbstractWidget> leftWidgets = new ArrayList<>();
    private final List<AbstractWidget> modeBarWidgets = new ArrayList<>();
    private final List<AbstractWidget> partsWidgets = new ArrayList<>();
    private final List<DockButton> dock = new ArrayList<>();

    private DockButton minimize;
    private DockButton partsDock;

    private enum SideKind { NONE, RIGHT, GROUP, WORLD }
    private SideKind sideKind;   // Null until the first build, when the whole screen slides in instead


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

    /** Not darkened, since the framing has to be visible */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
    }

    @Override
    public <T extends AbstractWidget> T add(T widget) {
        return addRenderableWidget(widget);
    }

    @Override
    public void refresh() {
        pendingRefresh = true;
    }

    private boolean idleRefresh;   // Rebuild once the current action is over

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
        if (NpcManager.isLocked(id)) {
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
                    NpcManager.removeGroup(id);
                    refresh();
                });
    }

    @Override
    public void openContextMenu(int x, int y, List<ContextMenu.Entry> entries) {
        menu.open(this.font, layout, this.width, this.height, x, y, entries);
    }
    @Override
    protected void init() {
        left.syncMode();   // Undo a temporary expansion before the sizes are computed
        layout = Layout.of(this.width, this.height);
        confirm.reposition(this.font, layout, this.width, this.height);
        hasRight = false;
        openDropdown = null;
        ColorPopup.close();
        pressed = null;
        hasWorld = false;
        hasGroup = false;

        // Remember the added widgets, so they can be hidden together
        leftWidgets.clear();
        int before = children().size();
        left.build(layout, this);
        captureWidgets(before, leftWidgets);

        partsWidgets.clear();
        Optional<NpcData> selected = NpcManager.selectedData();
        before = children().size();
        selected.ifPresent(d -> parts.build(layout, this, d));
        captureWidgets(before, partsWidgets);
        if (selected.isEmpty()) dropPartsView();

        buildDock();
        Optional<NpcGroups.Group> group = selected.isEmpty() ? Optional.ofNullable(NpcGroups.selected()) : Optional.empty();
        if (selected.isPresent() || group.isPresent()) CinemaState.worldOpen = false;   // Selecting an NPC or a group closes the world panel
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
            } else if (CinemaState.worldOpen) {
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

    @Override
    public void onFilesDrop(List<Path> files) {
        List<Path> jsons = files.stream()
                .filter(f -> String.valueOf(f.getFileName()).toLowerCase(Locale.ROOT).endsWith(".json"))
                .toList();
        if (jsons.isEmpty()) return;
        String name = String.valueOf(jsons.get(0).getFileName());
        if (name.toLowerCase(Locale.ROOT).endsWith(".json")) name = name.substring(0, name.length() - 5);
        String message = jsons.size() == 1
                ? UserPoses.isPose(jsons.get(0)) ? Tr.get("cinema.ui.parts.preset.import.confirm", name) : Tr.get("cinema.ui.left.import.confirm", name)
                : Tr.get("cinema.ui.left.import.confirm.multi", jsons.size());
        menu.close();
        confirm.open(this.font, layout, this.width, this.height, message, Tr.get("cinema.ui.left.import"), false, () -> {
            for (Path file : jsons) {
                if (UserPoses.isPose(file)) RightPanel.importPose(file);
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

    // Without a selected NPC the parts panel closes and the previous panel returns
    private void dropPartsView() {
        if (CinemaState.leftView != CinemaState.LeftView.PARTS) return;
        CinemaState.leftView = CinemaState.mainWasOpen ? CinemaState.LeftView.MAIN : CinemaState.LeftView.NONE;
        if (CinemaState.leftView != CinemaState.LeftView.NONE) shownView = CinemaState.leftView;
        panelAnim = CinemaState.leftView == CinemaState.LeftView.NONE ? 0f : 1f;
        animFrom = panelAnim;
        animTo = panelAnim;
    }

    /** The main panel is narrower in compact mode */
    private int leftWidth() {
        return shownView == CinemaState.LeftView.PARTS ? layout.leftW() : layout.mainW();
    }

    private static final int DOCK_SLOTS = 7;   // Squares in the dock, with the settings at the bottom

    private int dockSize() {
        // Shrink them to fit on low screens
        int fit = (layout.panelH() - dockGap() * (DOCK_SLOTS - 1)) / DOCK_SLOTS;
        int size = Math.min((Theme.u(28) + 1) & ~1, fit);
        return Math.max(8, size & ~1);   // Keep it even, so that 16 px icons are centered on whole pixels
    }
    // Does not follow the row spacing setting
    private static int dockGap() {
        return Theme.u(4);
    }

    private int[] dockRect(CinemaState.LeftView view) {
        int s = dockSize();
        int y = layout.panelY() + (view == CinemaState.LeftView.PARTS ? s + dockGap() : 0);
        return new int[] {layout.leftX(), y, s, s};
    }

    private int[] slotRect(int slot) {
        int s = dockSize();
        return new int[] {layout.leftX(), layout.panelY() + slot * (s + dockGap()), s, s};
    }

    private int[] cameraDockRect() {
        return slotRect(2);
    }

    private int[] renderDockRect() {
        return slotRect(3);
    }

    private int[] outputDockRect() {
        return slotRect(4);
    }

    private int[] galleryDockRect() {
        return slotRect(5);
    }

    private int[] settingsRect() {
        return slotRect(6);
    }

    private void buildDock() {
        dock.clear();
        int[] main = dockRect(CinemaState.LeftView.MAIN);
        dock.add(add(new DockButton(main[0], main[1], main[2], DockButton.MENU, Tr.get("cinema.dock.menu"),
                () -> setLeftView(CinemaState.LeftView.MAIN))));

        int[] p = dockRect(CinemaState.LeftView.PARTS);
        partsDock = add(new DockButton(p[0], p[1], p[2], DockButton.PARTS, Tr.get("cinema.dock.parts"),
                right::showPartsTab));   // The tab change then opens the left panel
        dock.add(partsDock);

        int[] cd = cameraDockRect();
        DockButton cameraDock = add(new DockButton(cd[0], cd[1], cd[2], DockButton.CAMERA, Tr.get("cinema.dock.camera"),
                () -> {
                    CameraPreview.setOpen(!CameraPreview.isOpen());
                    refresh();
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

        int ms = Theme.u(16);
        minimize = add(new DockButton(layout.leftX() + layout.leftW() - ms - Theme.u(4), layout.panelY() + Theme.u(4),
                ms, DockButton.MINIMIZE, Tr.get("cinema.dock.minimize"), () -> setLeftView(CinemaState.LeftView.NONE)));
    }

    // NONE collapses it. Another open panel closes at once
    private void setLeftView(CinemaState.LeftView view) {
        if (CinemaState.leftView == view) return;
        CinemaState.leftView = view;
        menu.close();
        if (openDropdown != null) openDropdown.close();
        openDropdown = null;
        setFocused(null);

        if (view == CinemaState.LeftView.NONE) {
            animFrom = panelAnim;
            animTo = 0f;
        } else {
            shownView = view;
            panelAnim = 0f;         // The old panel disappears at once, and the new one grows out of its square
            animFrom = 0f;
            animTo = 1f;
            UiSounds.open();
        }
        animStart = System.currentTimeMillis();
    }

    /** Only for NPCs with parts, so not for cameras, blocks and so on */
    private boolean partsUsable() {
        return hasRight && NpcManager.selectedData().map(RightPanel::hasParts).orElse(false);
    }

    // Advances the animation and shows or hides the widgets
    private void updateLeftPanel() {
        // Requested by the right panel when its parts tab opens or closes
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
            b.active = closed && (b != partsDock || partsUsable());
        }
        if (minimize != null) {
            int ms = minimize.getWidth();
            boolean narrow = shownView == CinemaState.LeftView.MAIN && CinemaState.npcCompact;
            minimize.setX(layout.leftX() + (narrow ? (leftWidth() - ms) / 2 : leftWidth() - ms - Theme.u(4)));
            minimize.visible = open;
            minimize.active = open;
        }
    }
    // {x, y, w, h} while it grows from its dock square to the full panel
    private int[] leftRect() {
        int[] from = dockRect(shownView);
        return new int[] {
                Math.round(Mth.lerp(panelAnim, from[0], layout.leftX())),
                Math.round(Mth.lerp(panelAnim, from[1], layout.panelY())),
                Math.round(Mth.lerp(panelAnim, from[2], leftWidth())),
                Math.round(Mth.lerp(panelAnim, from[3], layout.panelH()))};
    }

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

    private void drawLeftBackground(GuiGraphicsExtractor g) {
        if (panelAnim >= 0.999f) {
            if (shownView == CinemaState.LeftView.PARTS) parts.extractBackground(g);
            else left.extractBackground(g);
            return;
        }
        if (panelAnim <= 0.001f && animTo == 0f) {
            int[] m = dockRect(CinemaState.LeftView.MAIN);
            Theme.panel(g, m[0], m[1], m[2], m[3]);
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
            int[] st = settingsRect();
            Theme.panel(g, st[0], st[1], st[2], st[3]);
            return;
        }
        int[] r = leftRect();
        Theme.panel(g, r[0], r[1], r[2], r[3]);
    }

    private static boolean inside(double mx, double my, int[] r) {
        return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
    }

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

    private int refocusPane = -1, refocusInput = -1;   // Input that gets the focus back after a rebuild: which pane, and its index in there

    /** Commits the current input and moves to the next or previous one in the same pane. Returns false if nothing is being edited */
    private boolean moveInput(boolean back) {
        GuiEventListener focused = getFocused();
        if (focused instanceof ScrollPane pane) {
            if (pane.focusedChild() == null) return false;
            NpcManager.beginOperation();   // Separate undo steps for the two inputs
            int index = pane.moveInput(back);
            if (index >= 0) UiSounds.tab();
            if (index >= 0 && pendingRefresh) {   // Committing rebuilt the widgets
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
        for (GuiEventListener child : children()) {   // Stay on the same side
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

    /** If so, Delete and Backspace edit the text */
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
        // Commit text fields before the clicked widget reacts, or they would overwrite its change
        ModernTextField typing = focusedTextField();
        if (typing != null && !typing.isMouseOver(event.x(), event.y())) typing.commit();
        NpcManager.beginOperation();   // Separate undo steps for the committed input and the click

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

        // The preview is behind the panels, so clicks on a panel must not reach it
        CameraPreview.Click camera = overPanel(event.x(), event.y())
                ? CameraPreview.Click.OUTSIDE : CameraPreview.click(event.x(), event.y(), event.button());
        if (camera != CameraPreview.Click.OUTSIDE) {
            pressed = null;
            if (camera == CameraPreview.Click.CHANGED) refresh();
            return true;
        }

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

        if (idleClickable() && Theme.isClick(event.button()) && IdleBrand.click(event.x(), event.y())) {
            pressed = null;
            return true;
        }

        boolean handled = super.mouseClicked(event, doubleClick);

        // Right-clicking a face in the world adds its direction to the rules
        if (!handled && Theme.isRightClick(event.button()) && FaceSelect.active
                && cursorOverWorld() && (FaceLines.drawMode
                ? FaceOverlay.pickLineAtCursor()
                : FaceOverlay.pickAtCursor())) {
            pressed = null;
            return true;
        }

        // While drawing lines, left-drag moves the points
        if (!handled && Theme.isClick(event.button()) && FaceLines.drawMode
                && cursorOverWorld() && FaceOverlay.grabPointAtCursor()) {
            pressed = null;
            return true;
        }

        if (!handled && hasGroup && Theme.isClick(event.button()) && overWorld(event.x(), event.y())) {
            UUID groupId = NpcGroups.selectedId();
            if (groupId != null) {   // Select a clone, or deselect if there is none
                Vec3 from = Minecraft.getInstance().gameRenderer.mainCamera().position();
                boolean had = NpcFill.hasSelection(groupId);
                boolean hit = NpcFill.pick(groupId, from, ViewProjection.ray(event.x(), event.y()));
                if (hit || had) refresh();   // Show or hide the skin field of the selected clone
                if (hit) return true;
            }
        }

        pressed = null;
        if (!handled && hasRight && Theme.isClick(event.button())
                && overWorld(event.x(), event.y()) && right.gizmo().press(event.x(), event.y())) return true;
        if (!handled && Theme.isClick(event.button()) && !FaceSelect.active
                && !overPanel(event.x(), event.y()) && overWorld(event.x(), event.y())) {
            Vec3 from = Minecraft.getInstance().gameRenderer.mainCamera().position();
            if (WorldPick.select(from, ViewProjection.ray(event.x(), event.y()))) {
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

    /** The button passed to the vanilla drag handling can be wrong, so send the drag straight to the pressed widget */
    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (sidePanelAnimating) return true;
        if (confirm.isOpen()) return true;
        if (ColorPopup.dragging()) {
            ColorPopup.drag(event.x(), event.y());
            return true;
        }
        if (FaceLines.dragging()) {
            FaceOverlay.dragPointToCursor();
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
        if (FaceLines.dragging()) {
            FaceLines.endDrag();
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

    /** For a moment after scrolling started, the panel gets the wheel before sliders and number fields */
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
        if (ColorPopup.isOpen() && key == 27) {   // Esc closes only the palette
            ColorPopup.close();
            return true;
        }
        if (menu.isOpen() && key == 27) {
            menu.close();
            return true;
        }

        if (key == 9 && moveInput(event.hasShiftDown())) return true;

        // Give keys straight to the number field, so Esc does not close the screen
        ModernNumberField field = editingField();
        if (field != null) {
            field.keyPressed(event);
            return true;
        }

        // Undo and redo, unless text is being typed or a control is being dragged
        if (!textFieldFocused() && pressed == null && event.hasControlDownWithQuirk()) {
            // Letter keys have the code of the lowercase letter
            boolean undo = key == 'z' && !event.hasShiftDown();
            boolean redo = key == 'y' || (key == 'z' && event.hasShiftDown());
            if (undo || redo) {
                if (undo ? NpcManager.undo() : NpcManager.redo()) {
                    if (undo) UiSounds.undo();
                    else UiSounds.redo();
                    refresh();
                } else {
                    UiSounds.deny();   // Nothing left to undo
                }
                return true;
            }
        }

        // Cinema keys, unless text is being typed
        if (!textFieldFocused()) {
            if (CinemaKeys.isOpenKey(event)) {
                onClose();
                return true;
            }
            if (CinemaKeys.handleCameraKeys(event)) {
                refresh();
                return true;
            }
        }

        // Delete the selected NPC after a confirmation, unless text is being typed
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
        // No hover on widgets below an open menu or dropdown
        boolean covered = modal
                || ColorPopup.contains(mouseX, mouseY)
                || (menu.isOpen() && menu.contains(mouseX, mouseY))
                || (openDropdown != null && openDropdown.isOpen() && openDropdown.popupContains(mouseX, mouseY));
        int mx = covered ? -1 : mouseX;
        int my = covered ? -1 : mouseY;
        int popupX = modal ? -1 : mouseX;   // Menus use the real position
        int popupY = modal ? -1 : mouseY;

        if (hasWorld) world.tick();
        // Only while the brightness tab is open, since that is where it can be turned off
        if (!(hasWorld && WorldPanel.brightnessTabOpen())) {
            FaceSelect.active = false;
            FaceLines.setDrawMode(false);
        }
        updateLeftPanel();
        updateSidePanelAnimation();
        if (modeBar.stale()) refreshWhenIdle();
        modeBar.tick();
        drawIdleBrand(g, mouseX, mouseY);   // Before the panels and the preview, which go on top

        float slide = slideProgress();
        if (slide < 1f) {
            int mid = this.width / 2;
            int fromLeft = -(layout.leftX() + leftWidth());
            int fromRight = this.width - layout.rightX();
            List<AbstractWidget> barHidden = new ArrayList<>();
            for (AbstractWidget widget : modeBarWidgets) {   // They sit near the center and would show up without their background
                if (widget.visible) {
                    widget.visible = false;
                    barHidden.add(widget);
                }
            }
            // The axes come before the panels, but appear together with them
            if (hasRight) right.gizmo().drawAxes(g, layout.rightX(), this.height);
            // Opening the screen: the slide progress is also the opacity on both sides
            extractSide(g, 0, mid, Math.round(fromLeft * (1f - slide)), true, slide, delta);
            extractSide(g, mid, this.width, Math.round(fromRight * (1f - slide)), false, slide, delta);
            for (AbstractWidget widget : barHidden) widget.visible = true;
            // The mode bar slides in from below at the same time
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
            if (hasRight) right.gizmo().drawAxes(g, layout.rightX(), this.height);
            // Only the right side slides and fades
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

        // Before the panel background, which goes on top
        if (hasRight) right.gizmo().drawAxes(g, layout.rightX(), this.height);
        // Between the side panels at the top, below the panels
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
        FaceHint.draw(g, this.font, this.width);
        menu.extract(g, this.font, popupX, popupY);
        ColorPopup.extract(g, popupX, popupY, delta);
        confirm.extract(g, this.width, this.height, mouseX, mouseY, delta);
        if (hasRight) {
            right.gizmo().hover(mouseX, mouseY, !covered && overWorld(mouseX, mouseY));
            right.gizmo().overlay(g, mouseX, mouseY);
        }
        Tooltips.draw(g, this.font, mouseX, mouseY, this.width, this.height);
    }

    /** The right edge of the area not covered by the right panel and its back button */
    public int freeRight() {
        return layout != null && (hasRight || hasWorld || hasGroup) ? layout.rightX() : this.width;
    }

    private float idleShown;   // Current opacity, moving smoothly toward the target
    private long idleTick;

    public float idleAmount() {
        return layout == null ? 0f : idleShown;
    }

    /** Moves toward 0 while anything is open on the right, otherwise toward 1 */
    private void updateIdle() {
        float side = sidePanelAnimating ? sidePanelProgress : hasRight || hasWorld || hasGroup ? 1f : 0f;
        float target = IdleBrand.closed() ? 0f : (1f - side) * slideProgress();
        long now = System.currentTimeMillis();
        float dt = idleTick == 0 ? 0f : Math.min(100, now - idleTick);
        idleTick = now;
        idleShown += (target - idleShown) * (1f - (float) Math.exp(-dt / 110f));
        if (Math.abs(target - idleShown) < 0.005f) idleShown = target;
    }

    /** Nothing is open on the right and the brand is visible enough */
    private boolean idleClickable() {
        return !hasRight && !hasWorld && !hasGroup && (IdleBrand.closed() || idleAmount() > 0.5f);
    }

    /** In pixels. A bit less than half of the screen, but at least as wide as the right panel */
    private int idleLeftPx() {
        return Math.min(layout.rightX() - Theme.u(24), Math.round(this.width * 0.55f));
    }

    /** As a share of the screen width. Reaches further left than the brand */
    public float idleBlurLeft() {
        return (float) Math.min(layout.rightX() - Theme.u(24), Math.round(this.width * 0.38f)) / this.width;
    }

    /** Width of the soft edge as a share of the screen width */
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
        // While it is closed, show the button that opens it again
        if (IdleBrand.closed() && !hasRight && !hasWorld && !hasGroup) {
            IdleBrand.drawReopen(g, this.font, slideProgress() * (1f - amount), mouseX, mouseY, hoverable);
        }
    }

    // Between the dock or left panel and the open right panel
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
        sidePanelProgress = sidePanelOpening ? 1f : 0f;
        if (sidePanelOpening) {
            sidePanelAnimating = false;
            return;
        }
        if (closeWorldAfterAnimation) {
            closeWorldAfterAnimation = false;
            CinemaState.worldOpen = false;
        }
        if (closeGroupAfterAnimation) {
            closeGroupAfterAnimation = false;
            NpcGroups.select(null);
        }
        if (closeRightAfterAnimation) {
            closeRightAfterAnimation = false;
            NpcManager.select(null);
        }
        sidePanelFinishing = true;
        refresh();
    }

    private static float easeOut(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    private static float easeIn(float t) {
        return t * t * t;
    }

    /** Draws only one half of the screen, shifted by dx and clipped */
    private void extractSide(GuiGraphicsExtractor g, int x0, int x1, int dx, boolean leftSide, float alpha, float delta) {
        // Skip widgets of the other side, which would be shifted into view without a background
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


    /** Coming back from the inventory and so on: open without the animation */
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
        setFocused(null);   // Commit the current input before closing
        UiSounds.slideClose();
        super.onClose();
    }

    /** Finish dragging line points and save pending settings */
    @Override
    public void removed() {
        FaceLines.endDrag();
        WorldSettings.saveIfDirty();
        super.removed();
    }

    /** From 0 (off screen) to 1 (in place), slowing down at the end */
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

    // The left panel or its dock squares
    private boolean overLeftPanel(double mx, double my) {
        if (panelAnim <= 0.001f && animTo == 0f) {
            int[] m = dockRect(CinemaState.LeftView.MAIN);
            if (inside(mx, my, m)) return true;
            if (inside(mx, my, settingsRect())) return true;
            if (inside(mx, my, outputDockRect())) return true;
            if (inside(mx, my, galleryDockRect())) return true;
            if (inside(mx, my, renderDockRect())) return true;
            if (inside(mx, my, cameraDockRect())) return true;
            return inside(mx, my, dockRect(CinemaState.LeftView.PARTS));   // Its frame is visible even while disabled, so do not let clicks through
        }
        return inside(mx, my, leftRect());
    }

    // Everything drawn above the camera preview
    private boolean overPanel(double mx, double my) {
        if (overLeftPanel(mx, my) || modeBar.contains(mx, my)) return true;
        if (hasRight && right.contains(mx, my)) return true;
        if (hasGroup && groupPanel.contains(mx, my)) return true;
        return hasWorld && mx >= layout.rightX() && mx < layout.rightX() + layout.panelW()
                && my >= layout.panelY() && my < layout.panelY() + layout.panelH();
    }

    // Outside of the panels, where the world is visible
    private boolean overWorld(double mx, double my) {
        if (overLeftPanel(mx, my)) return false;
        if (modeBar.contains(mx, my)) return false;
        if (CameraPreview.contains(mx, my)) return false;
        if (idleClickable() && IdleBrand.contains(mx, my)) return false;
        if (hasGroup && groupPanel.contains(mx, my)) return false;
        return !(hasRight && right.contains(mx, my));
    }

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
        addWidget(widget);   // For input only, not for drawing
        return widget;
    }
}
