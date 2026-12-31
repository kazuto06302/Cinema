package net.kztmc.mc.cinema.ui.panel.left;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.Draggable;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ScrollFade;
import net.kztmc.mc.cinema.ui.widget.Tooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * The NPC list with groups. Clicking a group opens or closes it, and clicking an NPC selects it.
 * Dropping a row on a group or on an NPC in it moves the row into that group, and dropping it outside takes it out.
 */
public class NpcTreeList extends AbstractWidget implements Draggable {
    public sealed interface Row permits GroupRow, NpcRow {}

    /** depth: 0 = outermost */
    public record GroupRow(NpcGroups.Group group, int count, int depth) implements Row {
        public GroupRow(NpcGroups.Group group, int count) {
            this(group, count, 0);
        }
    }

    /** member: inside a group, so it is indented */
    public record NpcRow(NpcData data, boolean member, int depth) implements Row {
        public NpcRow(NpcData data, boolean member) {
            this(data, member, member ? 1 : 0);
        }
    }

    private static final int INDENT = 12;   // Per level, before Theme.u

    /** Up to this distance in pixels it counts as a click */
    private static final double CLICK_SLOP = 6.0;

    private final String emptyText;
    private final Predicate<NpcData> isSelected;
    private final Consumer<NpcData> onSelectNpc;
    private final Consumer<NpcGroups.Group> onToggleGroup;
    private final Predicate<NpcGroups.Group> isGroupSelected;
    private final Consumer<NpcGroups.Group> onSelectGroup;
    private double pressX;

    private List<Row> rows = List.of();
    private double scroll;

    private boolean pressing;
    private boolean dragging;
    private double moved;
    private Row pressRow;

    private final ScrollFade fade = new ScrollFade();
    private boolean compact;   // Icons only, with the names in tooltips

    public void setCompact(boolean compact) {
        this.compact = compact;
    }

    /** Opens the same menu as a right-click at x, y */
    public interface MenuOpener {
        void open(NpcRow row, int x, int y);
    }

    private MenuOpener onMenu;
    private float dotsHover;

    public void setOnMenu(MenuOpener onMenu) {
        this.onMenu = onMenu;
    }

    private static final Identifier DOTS = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "textures/gui/icon/dots.png");

    private int dotsW() {
        return Theme.u(12);
    }

    /** Left edge of the dots button at the end of a row */
    private int dotsLeft() {
        boolean overflow = maxScroll() > 0;
        int bar = Math.max(1, Theme.u(2));
        int right = getX() + getWidth() - (overflow ? bar + Theme.u(3) : Theme.u(3));
        return right - dotsW();
    }

    private UUID editingGroup;   // Its name is not drawn, because the input is on top
    private UUID editingNpc;     // The same for a camera
    private boolean scrollLocked;

    /** INTO_GROUP: into the group, BEFORE / AFTER: next to target, END: to the end */
    public enum DropKind { INTO_GROUP, BEFORE, AFTER, END }
    public record Drop(DropKind kind, Row target) {}
    private final BiConsumer<Row, Drop> onDrop;

    public NpcTreeList(int x, int y, int w, int h, String emptyText, Predicate<NpcData> isSelected,
                       Consumer<NpcData> onSelectNpc, Predicate<NpcGroups.Group> isGroupSelected,
                       Consumer<NpcGroups.Group> onSelectGroup, Consumer<NpcGroups.Group> onToggleGroup,
                       BiConsumer<Row, Drop> onDrop) {
        super(x, y, w, h, Component.empty());
        this.emptyText = emptyText;
        this.isSelected = isSelected;
        this.onSelectNpc = onSelectNpc;
        this.isGroupSelected = isGroupSelected;
        this.onSelectGroup = onSelectGroup;
        this.onToggleGroup = onToggleGroup;
        this.onDrop = onDrop;
    }

    private int rowH() {
        if (compact) return Theme.u(26);   // Larger in compact mode, so it is easier to click
        return Math.max(Theme.textH() + 3, Theme.u(14));
    }

    private double maxScroll() {
        return Math.max(0, rows.size() * rowH() - getHeight());
    }

    public void setRows(List<Row> rows) {
        this.rows = rows;
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    public double getScroll() {
        return scroll;
    }

    public void setScroll(double scroll) {
        this.scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    /** Rows stay in place while a name is edited, since the input lies on top of one */
    public void setEditingGroup(UUID id) {
        this.editingGroup = id;
        this.scrollLocked = id != null;
    }

    public void setEditingNpc(UUID id) {
        this.editingNpc = id;
        this.scrollLocked = id != null || editingGroup != null;
    }

    /** {x, y, w, h}, or null if it is not fully visible */
    public int[] rectOfNpc(UUID npcId) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof NpcRow nr && nr.data().id().equals(npcId)) {
                int ry = getY() + i * rowH() - (int) scroll;
                if (ry < getY() || ry + rowH() > getY() + getHeight()) return null;
                return new int[] {getX() + 1, ry, getWidth() - 2, rowH()};
            }
        }
        return null;
    }

    /** Same formula as drawNpc. The rename input goes there */
    public int npcNameX(int depth) {
        int size = rowH() - Theme.u(4);
        return getX() + Theme.u(8) + depth * Theme.u(INDENT) + size + Theme.u(3);
    }

    /** Null if there is none */
    public Row rowAt(double my) {
        if (my < getY() || my >= getY() + getHeight()) return null;
        int index = (int) ((my - getY() + scroll) / rowH());
        return index >= 0 && index < rows.size() ? rows.get(index) : null;
    }

    private int indexOfGroup(UUID id) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof GroupRow gr && gr.group().id().equals(id)) return i;
        }
        return -1;
    }

    public void scrollTo(UUID groupId) {
        int i = indexOfGroup(groupId);
        if (i < 0) return;
        double top = (double) i * rowH();
        double bottom = top + rowH();
        if (top < scroll) scroll = top;
        else if (bottom > scroll + getHeight()) scroll = bottom - getHeight();
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    /** {x, y, w, h}, or null if it is not fully visible */
    public int[] rectOfGroup(UUID groupId) {
        int i = indexOfGroup(groupId);
        if (i < 0) return null;
        int ry = getY() + i * rowH() - (int) scroll;
        if (ry < getY() || ry + rowH() > getY() + getHeight()) return null;
        return new int[] {getX() + 1, ry, getWidth() - 2, rowH()};
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = Minecraft.getInstance().font;
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        int rowH = rowH();
        int th = Theme.textH();
        lastMx = mx;
        lastMy = my;

        Theme.roundRect(g, x, y, w, h, Theme.SURFACE);
        if (rows.isEmpty()) {
            Theme.textCentered(g, font, emptyText, x + w / 2, y + (h - th) / 2, Theme.TEXT_DIM);
            return;
        }

        if (dragging) autoScroll(my);

        boolean overflow = maxScroll() > 0;
        int bar = Math.max(1, Theme.u(2));
        int padL = Theme.u(8);
        int textRight = x + w - (overflow ? bar + Theme.u(6) : Theme.u(6));
        boolean inside = mx >= x && mx < x + w && my >= y && my < y + h;
        Drop dropTarget = dragging && inside && pressRow != null ? dropAt(pressRow, my) : null;

        g.enableScissor(x, y + 1, x + w, y + h - 1);
        for (int i = 0; i < rows.size(); i++) {
            int ry = y + i * rowH - (int) scroll;
            if (ry + rowH < y || ry > y + h) continue;
            Row row = rows.get(i);
            boolean hov = inside && !dragging && my >= ry && my < ry + rowH;
            if (compact && hov) Tooltips.request(row, ghostName(row));
            if (row instanceof GroupRow gr) {
                boolean into = dropTarget != null && dropTarget.kind() == DropKind.INTO_GROUP && dropTarget.target() == row;
                drawGroup(g, font, gr, ry, padL, textRight, hov, into);
            } else if (row instanceof NpcRow nr) {
                drawNpc(g, font, nr, ry, padL, textRight, hov, bar);
            }
        }
        if (dropTarget != null && dropTarget.kind() != DropKind.INTO_GROUP) drawInsertLine(g, dropTarget);
        g.disableScissor();

        float barAlpha = fade.alpha(scroll);   // Fades out while not scrolling
        if (overflow && barAlpha > 0f) {
            int trackX = compact ? x + w + Theme.u(1) : x + w - bar - Math.max(1, Theme.u(3));   // In compact mode it is in the margin to the right of the list
            int thumbH = Math.max(Theme.u(12), (int) ((double) h * h / (rows.size() * rowH)));
            int thumbY = y + 2 + (int) ((h - 4 - thumbH) * (scroll / maxScroll()));
            Theme.fill(g, trackX, y + 2, trackX + bar, y + h - 2, scaleAlpha(Theme.BORDER, barAlpha));
            Theme.fill(g, trackX, thumbY, trackX + bar, thumbY + thumbH, scaleAlpha(Theme.ACCENT, barAlpha));
        }

        if (dragging && pressRow != null) drawGhost(g, font, ghostName(pressRow), mx, my);
    }

    private static int scaleAlpha(int argb, float k) {
        int a = Math.round((argb >>> 24) * k);
        return (a << 24) | (argb & 0xFFFFFF);
    }

    private void drawGroup(GuiGraphicsExtractor g, Font font, GroupRow gr, int ry, int padL, int textRight,
                           boolean hov, boolean drop) {
        int x = getX(), w = getWidth(), rowH = rowH(), th = Theme.textH();
        int bar = Math.max(1, Theme.u(2));
        boolean sel = isGroupSelected.test(gr.group());
        Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, GROUP_TINT);
        if (drop) {
            Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, Theme.SELECTED);
            Theme.outline(g, x + 1, ry + 1, w - 2, rowH - 2, Theme.ACCENT);
        } else if (sel) {
            Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, Theme.SELECTED);
            Theme.fill(g, x + 1, ry + 1, x + 1 + bar, ry + rowH - 1, Theme.ACCENT);
        } else if (hov) {
            Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, Theme.SURFACE_HOVER);
        } else if (compact) {   // In compact mode a tint sets groups apart from NPCs
            Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, scaleAlpha(Theme.SURFACE_HOVER, 0.7f));
        }

        int s = Math.max(3, Theme.u(3));
        int off = gr.depth() * Theme.u(INDENT);
        if (compact) {
            off = gr.depth() * Theme.u(3);
            if (gr.depth() > 0) Theme.fill(g, x + Theme.u(3), ry, x + Theme.u(3) + 1, ry + rowH, Theme.SECTION_LINE);
            triangle(g, x + Theme.u(6) + off, ry + rowH / 2, s, gr.group().isOpen(), Theme.SECTION);
            int zone = Theme.u(11);
            int size = Math.min(rowH - Theme.u(6), w - zone - Theme.u(3));
            int gix = x + zone + (w - zone - size) / 2 + off;
            int giy = ry + (rowH - size) / 2;
            GroupIcon.paint(g, gix, giy, size, gr.group().isFillSuspended() ? SUSPENDED : (sel ? 0xFFFFFFFF : Theme.SECTION), gr.group().isOpen() || drop);
            String n = String.valueOf(gr.count());
            int nw = Theme.textWidth(font, n);
            int nx = gix + size - nw + 1;
            int ny = giy - 1;
            Theme.fill(g, nx - 1, ny - 1, nx + nw + 1, ny + th, Theme.SURFACE);
            Theme.text(g, font, n, nx, ny, sel ? 0xFFFFFFFF : Theme.TEXT);
            return;
        }
        drawGuides(g, ry, gr.depth(), padL);
        triangle(g, x + padL + s + off, ry + rowH / 2, s, gr.group().isOpen(), Theme.SECTION);

        // The folder opens while something is dragged over it
        int ix = x + padL + s * 2 + Theme.u(4) + off;
        int iconSize = rowH - Theme.u(4);
        GroupIcon.paint(g, ix, ry + (rowH - iconSize) / 2, iconSize, gr.group().isFillSuspended() ? SUSPENDED : (sel ? 0xFFFFFFFF : Theme.SECTION),
                gr.group().isOpen() || drop);
        int tx = ix + iconSize + Theme.u(3);
        int ty = ry + (rowH - th) / 2;

        String count = String.valueOf(gr.count());
        int countW = Theme.textWidth(font, count) + Theme.u(6);
        boolean ghosted = dragging && pressRow == gr;
        boolean editing = gr.group().id().equals(editingGroup);
        if (!editing) {
            Theme.text(g, font, Theme.fit(font, gr.group().displayName(), textRight - tx - countW), tx, ty,
                    gr.group().isFillSuspended() ? SUSPENDED : (ghosted ? Theme.TEXT_DIM : (sel ? 0xFFFFFFFF : Theme.SECTION))
            );
            Theme.textRight(g, font, count, textRight, ty, Theme.TEXT_DIM);
        }
    }

    private static final int SUSPENDED = 0xFFE5534B;   // Red, for a Fill that was stopped
    private static final int GROUP_TINT = 0x244A7BE0;
    private static final int CAMERA_TINT = 0x24E6B800;
    private static final int PARTICLE_TINT = 0x244CAF50;
    private static final int IMAGE_TINT = 0x24B070F0;
    private static final int MODEL_TINT = 0x24F08040;
    private static final int GUI_TINT = 0x2440C0E0;

    /** 0 for normal NPCs */
    private static int kindTint(NpcData d) {
        if (NpcData.CAMERA.equals(d.kind())) return CAMERA_TINT;
        if (NpcData.PARTICLE.equals(d.kind())) return PARTICLE_TINT;
        if (NpcData.IMAGE.equals(d.kind())) return IMAGE_TINT;
        if (NpcData.MODEL.equals(d.kind())) return MODEL_TINT;
        if (NpcData.GUI.equals(d.kind())) return GUI_TINT;
        return 0;
    }

    private void drawGuides(GuiGraphicsExtractor g, int ry, int depth, int padL) {
        for (int k = 1; k <= depth; k++) {
            int gx = getX() + padL + Theme.u(3) + (k - 1) * Theme.u(INDENT);
            Theme.fill(g, gx, ry, gx + 1, ry + rowH(), Theme.SECTION_LINE);
        }
    }

    private void drawNpc(GuiGraphicsExtractor g, Font font, NpcRow nr, int ry, int padL, int textRight,
                         boolean hov, int bar) {
        int x = getX(), w = getWidth(), rowH = rowH(), th = Theme.textH();
        NpcData d = nr.data();
        boolean sel = isSelected.test(d);
        int tint = kindTint(d);
        if (tint != 0) Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, tint);
        if (sel) {
            Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, Theme.SELECTED);
            Theme.fill(g, x + 1, ry + 1, x + 1 + bar, ry + rowH - 1, Theme.ACCENT);
        } else if (hov) {
            Theme.fill(g, x + 1, ry + 1, x + w - 1, ry + rowH - 1, Theme.SURFACE_HOVER);
        }

        if (compact) {   // One large icon. Inside a group, with a line on the left and a small indent
            int size = Math.min(rowH - Theme.u(6), w - Theme.u(6));
            int shift = nr.depth() * Theme.u(3);
            if (nr.member()) Theme.fill(g, x + Theme.u(3), ry, x + Theme.u(3) + 1, ry + rowH, Theme.SECTION_LINE);
            NpcFaces.paint(g, d, x + (w - size) / 2 + shift, ry + (rowH - size) / 2, size);
            return;
        }
        int indent = nr.depth() * Theme.u(INDENT);
        drawGuides(g, ry, nr.depth(), padL);

        int size = rowH - Theme.u(4);
        int textX = x + padL + indent;
        NpcFaces.paint(g, d, textX - Theme.u(3), ry + (rowH - size) / 2, size);
        textX += size + Theme.u(3);

        int dotsL = dotsLeft();
        int ty = ry + (rowH - th) / 2;
        boolean ghosted = dragging && pressRow == nr;
        boolean hiddenNpc = NpcManager.isHidden(d);
        int color = ghosted || hiddenNpc ? Theme.TEXT_DIM : (sel ? 0xFFFFFFFF : Theme.TEXT);
        drawDots(g, ry, dotsL, rowH, hov);
        if (d.id().equals(editingNpc)) return;   // The input is on top of the name
        Theme.text(g, font, Theme.fit(font, NpcNames.of(d), dotsL - textX - Theme.u(2)), textX, ty, color);
    }

    /** The dots button opens the same menu as a right-click */
    private void drawDots(GuiGraphicsExtractor g, int ry, int left, int rowH, boolean rowHover) {
        int mx = lastMx, my = lastMy;
        boolean over = rowHover && mx >= left && mx < left + dotsW();
        dotsHover += ((over ? 1f : 0f) - dotsHover) * (over ? 0.35f : 0.02f);
        if (over) {
            Theme.fill(g, left, ry + 1, left + dotsW(), ry + rowH - 1, Theme.SURFACE_HOVER);
            Tooltips.request(this, Tr.get("cinema.ui.left.menu"));
        }
        int size = Math.min(rowH - Theme.u(2), Theme.u(12));
        int color = over ? Theme.TEXT : Theme.TEXT_DIM;
        g.blit(RenderPipelines.GUI_TEXTURED, DOTS, left + (dotsW() - size) / 2, ry + (rowH - size) / 2, 0f, 0f,
                size, size, 16, 16, 16, 16, Theme.faded(color));
    }

    private int lastMx, lastMy;

    private static String ghostName(Row row) {
        return row instanceof NpcRow nr ? NpcNames.of(nr.data()) : ((GroupRow) row).group().displayName();
    }

    private void drawGhost(GuiGraphicsExtractor g, Font font, String name, int mx, int my) {
        int pad = Theme.u(5);
        int gw = Theme.textWidth(font, name) + pad * 2;
        int gh = Theme.textH() + pad * 2;
        int gx = mx + Theme.u(10);
        int gy = my + Theme.u(6);
        g.nextStratum();   // Above the other widgets
        Theme.fill(g, gx, gy, gx + gw, gy + gh, Theme.POPUP);
        Theme.outline(g, gx, gy, gw, gh, Theme.ACCENT);
        Theme.text(g, font, name, gx + pad, gy + pad, Theme.TEXT);
    }

    /** A line between two rows where it would go */
    private void drawInsertLine(GuiGraphicsExtractor g, Drop drop) {
        int lineIndex;   // The line is above this row, or below the last one
        switch (drop.kind()) {
            case BEFORE -> lineIndex = indexOf(drop.target());
            case AFTER -> lineIndex = blockEnd(indexOf(drop.target())) + 1;   // For a group, below its NPCs
            default -> {
                if (pressRow instanceof GroupRow) {
                    // The end of the groups, above the NPCs without a group
                    int last = -1;
                    for (int i = 0; i < rows.size(); i++) {
                        if (rows.get(i) instanceof GroupRow gr0 && gr0.depth() == 0) last = blockEnd(i);
                    }
                    lineIndex = last + 1;
                } else {
                    lineIndex = rows.size();
                }
            }
        }
        int ly = getY() + lineIndex * rowH() - (int) scroll;
        Theme.fill(g, getX() + 2, ly - 1, getX() + getWidth() - 2, ly + 1, Theme.ACCENT);
    }

    private static void triangle(GuiGraphicsExtractor g, int cx, int cy, int s, boolean open, int color) {
        for (int i = 0; i < s; i++) {
            int half = s - i;
            if (open) {
                Theme.fill(g, cx - half + 1, cy - s / 2 + i, cx + half, cy - s / 2 + i + 1, color);
            } else {
                Theme.fill(g, cx - s / 2 + i, cy - half + 1, cx - s / 2 + i + 1, cy + half, color);
            }
        }
    }

    /** Scrolls while dragging near the top or bottom */
    private void autoScroll(int my) {
        int edge = rowH() / 2 + Theme.u(4);
        if (my < getY() + edge) scroll = Mth.clamp(scroll - 3, 0, maxScroll());
        else if (my > getY() + getHeight() - edge) scroll = Mth.clamp(scroll + 3, 0, maxScroll());
    }

    /** -1 if there is none */
    private int indexAt(double my) {
        if (my < getY() || my >= getY() + getHeight()) return -1;
        int index = (int) ((my - getY() + scroll) / rowH());
        return index >= 0 && index < rows.size() ? index : -1;
    }

    private int indexOf(Row row) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) == row) return i;
        }
        return -1;
    }

    /** Index of the last row that belongs to the group */
    private int blockEnd(int index) {
        if (!(rows.get(index) instanceof GroupRow top)) return index;
        int i = index;
        while (i + 1 < rows.size() && depthOfRow(rows.get(i + 1)) > top.depth()) i++;
        return i;
    }

    private static int depthOfRow(Row row) {
        return row instanceof GroupRow gr ? gr.depth() : ((NpcRow) row).depth();
    }

    private GroupRow groupRowOf(NpcRow npc) {
        NpcGroups.Group group = NpcGroups.groupOf(npc.data().id());
        if (group == null) return null;
        for (Row r : rows) {
            if (r instanceof GroupRow gr && gr.group().id().equals(group.id())) return gr;
        }
        return null;
    }

    /** What would happen if it were dropped here, or null for nothing */
    private Drop dropAt(Row dragged, double my) {
        int index = indexAt(my);
        Row over = index < 0 ? null : rows.get(index);
        double rowTop = getY() + index * rowH() - scroll;
        boolean upper = over != null && my < rowTop + rowH() / 2.0;

        if (dragged instanceof NpcRow) {
            if (over instanceof GroupRow) return new Drop(DropKind.INTO_GROUP, over);
            if (over instanceof NpcRow) {
                if (over == dragged) return null;
                return new Drop(upper ? DropKind.BEFORE : DropKind.AFTER, over);
            }
            return new Drop(DropKind.END, null);
        }

        if (dragged instanceof GroupRow dg) {
            GroupRow target = null;
            if (over instanceof GroupRow gr) target = gr;
            else if (over instanceof NpcRow nr && nr.member()) target = groupRowOf(nr);   // On an NPC in a group: after that group
            if (target == null) return new Drop(DropKind.END, null);
            UUID did = dg.group().id();
            UUID tid = target.group().id();
            if (tid.equals(did) || NpcGroups.isDescendant(tid, did)) return null;   // Not into itself or a group inside it
            double frac = (my - rowTop) / rowH();
            if (over instanceof GroupRow && frac >= 0.25 && frac <= 0.75 && NpcGroups.canNest(did, tid)) {
                return new Drop(DropKind.INTO_GROUP, target);   // On the middle of a row: nest it
            }
            NpcGroups.Group parent = NpcGroups.parentOf(tid);
            if (!NpcGroups.canNest(did, parent == null ? null : parent.id())) return null;
            boolean before = over instanceof GroupRow && upper;
            return new Drop(before ? DropKind.BEFORE : DropKind.AFTER, target);
        }
        return null;
    }

    /** Right edge of the arrow, computed the same way as it is drawn */
    private int arrowZoneRight(int depth) {
        if (compact) return getX() + Theme.u(11) + depth * Theme.u(3);
        int s = Math.max(3, Theme.u(3));
        return getX() + Theme.u(8) + s * 2 + Theme.u(4) + depth * Theme.u(INDENT);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
        Row hit = rowAt(event.y());
        if (!compact && onMenu != null && hit instanceof NpcRow nr && event.x() >= dotsLeft()) {
            UiSounds.click();
            onMenu.open(nr, (int) event.x(), (int) event.y());
            return true;
        }
        pressing = true;
        dragging = false;
        moved = 0;
        pressX = event.x();
        pressRow = hit;
        return true;
    }

    @Override
    public void dragBy(double dx, double dy) {
        if (!pressing) return;
        moved += Math.abs(dx) + Math.abs(dy);
        if (moved > CLICK_SLOP && pressRow != null) dragging = true;
    }

    @Override
    public void dragEnd(double mouseX, double mouseY) {
        if (!pressing) return;
        boolean wasDragging = dragging;
        Row row = pressRow;
        pressing = false;
        dragging = false;
        pressRow = null;

        if (wasDragging) {
            // Dropped outside of the list: do nothing
            if (row != null && isMouseOver(mouseX, mouseY)) {
                Drop drop = dropAt(row, mouseY);
                if (drop != null) onDrop.accept(row, drop);
            }
            return;
        }
        if (moved > CLICK_SLOP) return;   // It was dragged, so this is not a click
        if (row instanceof NpcRow nr) {
            UiSounds.click();
            onSelectNpc.accept(nr.data());
        } else if (row instanceof GroupRow gr) {
            UiSounds.click();
            if (pressX < arrowZoneRight(gr.depth())) onToggleGroup.accept(gr.group());   // Only the arrow opens or closes it
            else onSelectGroup.accept(gr.group());
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollLocked || !isMouseOver(mx, my) || maxScroll() <= 0) return false;
        scroll = Mth.clamp(scroll - scrollY * rowH(), 0, maxScroll());
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {}

    /** Same formula as when drawing. The rename input goes there */
    public int groupNameX(int depth) {
        int s = Math.max(3, Theme.u(3));
        return getX() + Theme.u(8) + depth * Theme.u(INDENT) + s * 2 + Theme.u(4) + (rowH() - Theme.u(4)) + Theme.u(3);
    }
}