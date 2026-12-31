package net.kztmc.mc.cinema.ui.panel.right;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;

import net.kztmc.mc.cinema.npc.GroupTransfer;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.FileDialogs;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.left.GroupIcon;
import net.kztmc.mc.cinema.ui.panel.left.NpcFaces;
import net.kztmc.mc.cinema.ui.widget.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.client.player.LocalPlayer;

/** The right panel for a group: name, mode (Normal, Ride, Fill) and the Fill settings. */
public final class GroupPanel {
    private record Label(String text, int x, int y, int color) {}

    private final List<Label> labels = new ArrayList<>();
    private final List<int[]> cards = new ArrayList<>();   // Top and bottom of each section
    private Layout lay;
    private PanelHost host;
    private UUID id;
    private int x, w;
    private int iconX, iconY, iconSize, nameX, nameY, nameMaxW;
    private int backX, backY, backW, backH;
    private int infoX, infoY = -1;

    private ScrollPane pane;
    private int contentTop, contentBottom;
    private static int scroll;
    private static final Set<String> collapsed = new HashSet<>();   // Collapsed sections ("fill", "mob" and so on)
    private UUID lastGroup;

    private record MobRow(UUID npc, int x, int y, boolean base) {}
    private final List<MobRow> mobRows = new ArrayList<>();
    private int mobW;

    public void build(Layout lay, PanelHost host, NpcGroups.Group group) {
        this.lay = lay;
        this.host = host;
        this.id = group.id();
        UUID groupId = group.id();
        labels.clear();
        cards.clear();
        mobRows.clear();
        infoY = -1;
        if (!groupId.equals(lastGroup)) {
            lastGroup = groupId;
            scroll = 0;
        }

        x = lay.rightX() + lay.pad();
        w = lay.panelW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(8);

        int delW = Theme.u(44);
        iconSize = lay.btnH();
        iconX = x;
        iconY = y;
        nameX = x + iconSize + lay.gap();
        nameY = y + (lay.btnH() - lay.th()) / 2;
        int exportW = Theme.u(52);
        nameMaxW = w - delW - exportW - iconSize - lay.gap() * 3;
        host.add(new ModernButton(x + w - delW, y, delW, lay.btnH(), Tr.get("cinema.ui.delete"),
                ModernButton.Style.DANGER, () -> host.confirmDeleteGroup(groupId)));
        // Exports all NPCs of the group to a json file
        host.add(new ModernButton(x + w - delW - lay.gap() - exportW, y, exportW, lay.btnH(), Tr.get("cinema.ui.group.export"),
                ModernButton.Style.DEFAULT, () -> {
                    boolean choose = Modifiers.shift();   // Whether Shift is held at the click
                    NpcGroups.Group g = NpcGroups.find(groupId);
                    host.confirm(Tr.get("cinema.ui.group.export.confirm", g == null ? "" : g.displayName(),
                                    g == null ? 0 : GroupTransfer.countIn(g)),
                            Tr.get("cinema.ui.group.export"), () -> exportGroup(groupId, choose));
                }).setTooltip(Tr.get("cinema.ui.group.export.tip")));

        // The back button is to the left of the panel
        backW = Theme.u(26);
        backH = lay.btnH() + Theme.u(4);
        backX = lay.rightX() - backW - lay.gap();
        backY = lay.panelY();
        host.add(new ModernButton(backX, backY, backW, backH, "←", ModernButton.Style.DEFAULT, host::closeGroupPanel));

        y += lay.btnH() + Theme.u(5);

        // Everything below scrolls. ScrollPane handles clipping and input
        contentTop = y;
        contentBottom = lay.panelY() + lay.panelH() - lay.pad();
        int barW = Theme.u(3);
        int barX = lay.rightX() + lay.panelW() - barW - Theme.u(2);
        w = barX - Theme.u(2) - x;

        pane = new ScrollPane(lay.rightX(), contentTop, lay.panelW(), contentBottom - contentTop);
        pane.setScrollbar(barX, barW);
        pane.setBackground(this::paintScrollBackground);
        host.add(pane);

        y += Theme.u(4);
        int indent = Theme.u(4);
        int cx = x + indent;
        int cw = w - indent;
        int gap = Theme.rowGap(3);
        int sectionGap = Theme.u(9);

        int top = y;
        labels.add(new Label(Tr.get("cinema.ui.right.basic"), x, y, Theme.SECTION));
        y += lay.th() + Theme.u(3);

        ModernTextField nameBox = new ModernTextField(cx, y, cw, lay.btnH());
        nameBox.setHint(Tr.get("cinema.ui.npc.group.name"));
        nameBox.setMaxLength(32);
        nameBox.setValue(group.name());
        nameBox.setOnChange(s -> NpcGroups.rename(groupId, s));   // The list reads the name directly, so it changes at once
        nameBox.setOnEnter(s -> {
            if (s.isBlank()) {
                NpcGroups.rename(groupId, Tr.get("cinema.ui.npc.group"));
                host.refresh();
            }
        });
        add(nameBox);
        y += lay.btnH();
        cards.add(new int[] {top, y});
        y += sectionGap;

        top = y;
        labels.add(new Label(Tr.get("cinema.ui.group.mode"), x, y, Theme.SECTION));
        y += lay.th() + Theme.u(3);

        String[] names = {Tr.get("cinema.ui.group.normal"), Tr.get("cinema.ui.group.ride"), Tr.get("cinema.ui.group.fill")};
        NpcGroups.Mode[] modes = NpcGroups.Mode.values();
        int bw = (cw - gap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            NpcGroups.Mode mode = modes[i];
            add(new ModernButton(cx + i * (bw + gap), y, bw, lay.btnH(), names[i],
                    ModernButton.Style.DEFAULT, () -> {
                NpcGroups.setMode(groupId, mode);
                host.refresh();
            }).setSelected(group.mode() == mode));
        }
        y += lay.btnH();
        cards.add(new int[] {top, y});

        if (group.mode() == NpcGroups.Mode.FILL && group.isFillSuspended()) {
            y += sectionGap;
            int warnTop = y;
            int red = 0xFFE5534B;
            labels.add(new Label(Tr.get("cinema.ui.group.fill.suspended"), x, y, red));
            y += lay.th() + Theme.u(2);
            labels.add(new Label(Tr.get("cinema.ui.group.fill.suspended.detail", group.fill().estimate(), NpcGroups.FILL_LIMIT), cx, y, Theme.TEXT_DIM));
            y += lay.th() + Theme.u(3);
            add(new ModernButton(cx, y, cw, lay.btnH(), Tr.get("cinema.ui.group.fill.release"), ModernButton.Style.DEFAULT, () -> {
                NpcGroups.setFillSuspended(groupId, false);
                host.refresh();
            }));
            y += lay.btnH();
            cards.add(new int[] {warnTop, y});
        }

        int end = y;
        if (group.mode() == NpcGroups.Mode.FILL && !group.isFillSuspended()) {
            y += sectionGap;
            y = collapsible("fill", y, () -> buildFill(group, y0(), cx, cw, gap));
            y += sectionGap;
            if (membersOf(groupId).stream().anyMatch(d -> NpcData.PLAYER.equals(d.kind()))) {
                y = collapsible("skin", y, () -> buildSkins(group, y0(), cx, cw, gap));
                y += sectionGap;
            }
            end = collapsible("mob", y, () -> buildMobs(group, y0(), cx, cw, gap));
        }

        pane.setContentEnd(end + Theme.u(4));
        pane.setScroll(scroll);              // Keep the position after a rebuild
        scroll = pane.scroll();
        pane.setOnScroll(v -> scroll = v);
    }

    private static void exportGroup(UUID groupId, boolean choose) {
        Minecraft mc = Minecraft.getInstance();
        NpcGroups.Group group = NpcGroups.find(groupId);
        Path target = null;
        // With Shift, choose the place in the dialog of the OS. Otherwise save to config/cinema/groups/
        if (choose && FileDialogs.supported()) {
            target = FileDialogs.save(Tr.get("cinema.ui.group.export.dialog"),
                    GroupTransfer.defaultFile(groupId));
            if (target == null) return;
        }
        Path file = GroupTransfer.export(groupId, target);
        String message = file == null || group == null
                ? Tr.get("cinema.ui.group.export.fail")
                : Tr.get("cinema.ui.group.export.done", file.getFileName().toString(),
                        GroupTransfer.countIn(group));
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(message));
    }

    private <T extends AbstractWidget> T add(T widget) {
        return pane.add(widget);
    }

    // --- Fill: shape, spacing, count, radius, hollow, snap ---
    private int buildFill(NpcGroups.Group group, int y, int cx, int cw, int gap) {
        UUID groupId = group.id();
        NpcGroups.Fill f = group.fill();
        boolean line = f.shape == NpcGroups.FillShape.LINE;
        boolean rect = f.shape == NpcGroups.FillShape.RECT;
        boolean circle = f.shape == NpcGroups.FillShape.CIRCLE;
        int top = y;
        add(new SectionHeader(x, y, w, "fill", Tr.get("cinema.ui.group.fill")));
        y += lay.th() + Theme.u(3);

        // The current count, drawn every frame
        infoX = cx;
        infoY = y;
        y += lay.th() + Theme.u(3);

        String[] shapeNames = {Tr.get("cinema.ui.group.fill.line"), Tr.get("cinema.ui.group.fill.rect"),
                Tr.get("cinema.ui.group.fill.circle")};
        NpcGroups.FillShape[] shapes = NpcGroups.FillShape.values();
        int bw = (cw - gap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            NpcGroups.FillShape shape = shapes[i];
            add(new ModernButton(cx + i * (bw + gap), y, bw, lay.btnH(), shapeNames[i],
                    ModernButton.Style.DEFAULT, () -> {
                NpcGroups.updateFill(groupId, fl -> {
                    fl.shape = shape;
                    fl.removed.clear();
                    fl.chosen.clear();   // The cell numbers mean something else now
                });
                host.refresh();
            }).setSelected(f.shape == shape));
        }
        y += lay.btnH() + gap;

        int sh = lay.sliderH();
        int half = (cw - gap) / 2;

        // A line only has X. A circle uses its radius instead
        if (!circle) {
            labels.add(new Label(Tr.get("cinema.ui.group.fill.spacing"), cx, y, Theme.TEXT_NOTE));
            if (rect) {
                int linkSize = lay.th() + Theme.u(6);
                add(new LinkButton(cx + cw - linkSize, y, linkSize, linkSize,
                        () -> {
                            NpcGroups.Group g = NpcGroups.find(groupId);
                            return g != null && g.fill().linked;
                        },
                        on -> NpcGroups.updateFill(groupId, fl -> fl.linked = on)));
            }
            y += lay.th() + Theme.u(2);

            ModernNumberField[] sp = new ModernNumberField[2];
            if (line) {
                add(new ModernNumberField(cx, y, cw, sh, "X", 0xFFE5534B, f.spacingX,
                        v -> NpcGroups.updateFill(groupId, fl -> fl.spacingX = NpcGroups.clampSpacing(v)))
                        .framed().dragSpeed(0.05, 0.5).setDefault(2.0));
            } else {
                sp[0] = add(new ModernNumberField(cx, y, half, sh, "X", 0xFFE5534B, f.spacingX, v -> {
                    NpcGroups.setSpacing(groupId, 0, v);
                    syncSpacing(sp, groupId);
                }).framed().dragSpeed(0.05, 0.5).setDefault(2.0));
                sp[1] = add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh, "Z", 0xFF539BF5,
                        f.spacingZ, v -> {
                    NpcGroups.setSpacing(groupId, 1, v);
                    syncSpacing(sp, groupId);
                }).framed().dragSpeed(0.05, 0.5).setDefault(2.0));
            }
            y += sh + gap;
        }

        // Line: one count. Square: columns and rows. Circle: count and radius
        labels.add(new Label(Tr.get(rect ? "cinema.ui.group.fill.count.rect"
                : circle ? "cinema.ui.group.fill.count.circle" : "cinema.ui.group.fill.count"),
                cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);

        int labelColor = Theme.TEXT_DIM;
        if (line) {
            add(new ModernNumberField(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.num"), labelColor, f.count,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.count = clampCount(v)))
                    .framed().integer().range(1, Integer.MAX_VALUE).dragSpeed(0.1, 1).setDefault(5));
        } else if (rect) {
            add(new ModernNumberField(cx, y, half, sh, Tr.get("cinema.ui.group.fill.w"), labelColor, f.count,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.count = clampCount(v)))
                    .framed().integer().range(1, Integer.MAX_VALUE).dragSpeed(0.1, 1).setDefault(5));
            add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh,
                    Tr.get("cinema.ui.group.fill.d"), labelColor, f.countZ,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.countZ = clampCount(v)))
                    .framed().integer().range(1, Integer.MAX_VALUE).dragSpeed(0.1, 1).setDefault(5));
        } else {
            add(new ModernNumberField(cx, y, half, sh, Tr.get("cinema.ui.group.fill.num"), labelColor, f.count,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.count = clampCount(v)))
                    .framed().integer().range(1, Integer.MAX_VALUE).dragSpeed(0.1, 1).setDefault(5));
            add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh,
                    Tr.get("cinema.ui.group.fill.radius"), labelColor, f.radius,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.radius = Math.clamp(v, 0.5, 50)))
                    .framed().range(0.5, 50).dragSpeed(0.05, 0.5).setDefault(3.0));
        }
        y += sh + gap;

        // Random offset within this range
        labels.add(new Label(Tr.get("cinema.ui.group.fill.jitter"), cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);
        add(new ModernNumberField(cx, y, half, sh, "X", 0xFFE5534B, f.jitterX,
                v -> NpcGroups.updateFill(groupId, fl -> fl.jitterX = Math.clamp(v, 0, 20)))
                .framed().range(0, 20).dragSpeed(0.02, 0.1).setDefault(0));
        add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh, "Z", 0xFF539BF5, f.jitterZ,
                v -> NpcGroups.updateFill(groupId, fl -> fl.jitterZ = Math.clamp(v, 0, 20)))
                .framed().range(0, 20).dragSpeed(0.02, 0.1).setDefault(0));
        y += sh + gap;

        if (!line) {
            add(new ModernCheckbox(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.hollow"), f.hollow,
                    on -> NpcGroups.updateFill(groupId, fl -> {
                        fl.hollow = on;
                        fl.removed.clear();
                    })));
            y += sh;
        }
        add(new ModernCheckbox(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.snap"), f.snap, on -> {
            NpcGroups.updateFill(groupId, fl -> fl.snap = on);
            if (on) NpcManager.snapBase(groupId);
        }));
        y += sh + gap;

        // Everyone faces the look-at point
        add(new ModernCheckbox(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.look"), f.lookAt, on -> {
            NpcGroups.updateFill(groupId, fl -> fl.lookAt = on);
            host.refresh();
        }));
        y += sh + (f.lookAt ? 0 : gap);
        if (f.lookAt) {
        labels.add(new Label(Tr.get("cinema.ui.group.fill.look.point"), cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);
        add(new ModernNumberField(cx, y, half, sh, "X", 0xFFE5534B, f.lookX,
                v -> NpcGroups.updateFill(groupId, fl -> fl.lookX = Math.clamp(v, -3.0E7, 3.0E7)))
                .framed().range(-3.0E7, 3.0E7).dragSpeed(0.05, 0.5).setDefault(0));
        add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh, "Z", 0xFF539BF5, f.lookZ,
                v -> NpcGroups.updateFill(groupId, fl -> fl.lookZ = Math.clamp(v, -3.0E7, 3.0E7)))
                .framed().range(-3.0E7, 3.0E7).dragSpeed(0.05, 0.5).setDefault(0));
        y += sh + gap;
        add(new ModernButton(cx, y, cw, lay.btnH(), Tr.get("cinema.ui.group.fill.look.me"),
                ModernButton.Style.DEFAULT, () -> {
            LocalPlayer p = Minecraft.getInstance().player;
            if (p == null) return;
            NpcGroups.updateFill(groupId, fl -> {
                fl.lookX = p.getX();
                fl.lookZ = p.getZ();
                fl.lookAt = true;
            });
            host.refresh();
        }));
        y += lay.btnH() + gap;
        }

        add(new ModernButton(cx, y, cw, lay.btnH(), Tr.get("cinema.ui.group.fill.shuffle"),
                ModernButton.Style.DEFAULT,
                () -> NpcGroups.updateFill(groupId,
                        fl -> fl.seed = ThreadLocalRandom.current().nextLong())));
        y += lay.btnH() + gap;

        // Delete on the left. The number of deleted ones on the right restores them
        labels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.group.fill.clone.hint"), cw),
                cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(3);

        int removed = NpcFill.removedCount(groupId);
        int restoreW = Math.min(Theme.u(40), cw / 3);
        int deleteW = cw - restoreW - gap;
        add(new ModernButton(cx, y, deleteW, lay.btnH(), Tr.get("cinema.ui.group.fill.clone.delete"),
                ModernButton.Style.DANGER, () -> {
            if (NpcFill.deleteSelected()) host.refresh();   // Clones and real NPCs alike: the slot counts as deleted
            else UiSounds.deny();
        }));
        add(new ModernButton(cx + deleteW + gap, y, restoreW, lay.btnH(), String.valueOf(removed),
                ModernButton.Style.DEFAULT, () -> {
            NpcFill.restoreAll(groupId);
            host.refresh();
        }).setDisabled(removed == 0));
        y += lay.btnH();

        cards.add(new int[] {top, y});
        return y;
    }

    // --- Player skins: random for all, choose again, or only the selected one ---
    private int buildSkins(NpcGroups.Group group, int y, int cx, int cw, int gap) {
        UUID groupId = group.id();
        boolean random = group.fill().randomSkins;
        int top = y;
        add(new SectionHeader(x, y, w, "skin", Tr.get("cinema.ui.group.skin")));
        y += lay.th() + Theme.u(3);

        int sh = lay.sliderH();
        add(new ModernCheckbox(cx, y, cw, sh, Tr.get("cinema.ui.group.skin.random"), random, on -> {
            NpcGroups.updateFill(groupId, fl -> fl.randomSkins = on);
            host.refresh();
        }));
        y += sh + gap;
        add(new ModernButton(cx, y, cw, lay.btnH(), Tr.get("cinema.ui.group.skin.reroll"),
                ModernButton.Style.DEFAULT, () -> NpcFill.rerollSkins(groupId)).setDisabled(!random));
        y += lay.btnH() + gap;

        // Without a selection, only explain how to select
        String current = NpcFill.selectedSkin(groupId);
        labels.add(new Label(Theme.fit(host.font(), Tr.get(current == null
                ? "cinema.ui.group.skin.pick" : "cinema.ui.group.skin.selected"), cw), cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(3);
        if (current != null) {
            int randomW = Math.min(Theme.u(56), cw / 3);
            ModernTextField field = new ModernTextField(cx, y, cw - randomW - gap, lay.btnH());
            field.setHint(Tr.get("cinema.ui.left.username"));
            field.setMaxLength(16);
            field.setCharFilter(cp -> cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_'));
            field.setValue(current);
            field.setOnCommit(s -> {
                NpcFill.setSelectedSkin(groupId, s);
                host.refresh();
            });
            add(field);
            add(new ModernButton(cx + cw - randomW, y, randomW, lay.btnH(), Tr.get("cinema.ui.skin.random"),
                    ModernButton.Style.DEFAULT, () -> NpcFill.rerollSelected(groupId, name -> {
                LocalPlayer me = Minecraft.getInstance().player;
                if (name == null && me != null) me.sendOverlayMessage(Component.literal(Tr.get("cinema.ui.skin.random.fail")));
                host.refreshWhenIdle();
            })).setTooltip(Tr.get("cinema.ui.skin.random.tip")));
            y += lay.btnH();
        }
        cards.add(new int[] {top, y});
        return y;
    }

    // --- Weight per mob, from the base upward ---
    private int buildMobs(NpcGroups.Group group, int y, int cx, int cw, int gap) {
        UUID groupId = group.id();
        List<NpcData> members = membersOf(groupId);
        if (members.isEmpty()) return y;

        int top = y;
        add(new SectionHeader(x, y, w, "mob", Tr.get("cinema.ui.group.fill.mob")));
        y += lay.th() + Theme.u(3);
        labels.add(new Label(Theme.fit(host.font(), Tr.get("cinema.ui.group.fill.mob.hint"), cw),
                cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(3);

        mobW = cw;
        int sh = lay.sliderH();
        int icon = lay.btnH();
        for (int i = members.size() - 1; i >= 0; i--) {
            UUID npc = members.get(i).id();
            NpcGroups.MobFill m = group.fill().mobOf(npc);
            mobRows.add(new MobRow(npc, cx, y, i == members.size() - 1));
            y += icon + Theme.u(2);

            add(new ModernNumberField(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.mob.weight"), Theme.TEXT_DIM,
                    m.weight, v -> NpcGroups.updateMob(groupId, npc, mm -> mm.weight = Math.clamp(Math.round(v), 0, 1000)))
                    .framed().integer().range(0, 1000).dragSpeed(0.5, 5).setDefault(100));
            y += sh + gap;
        }

        labels.add(new Label(Tr.get("cinema.ui.group.fill.mob.hidden"), cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);
        add(new ModernNumberField(cx, y, cw, sh, "", Theme.TEXT_DIM, group.fill().hidden,
                v -> NpcGroups.updateFill(groupId, fl -> fl.hidden = Math.clamp(Math.round(v), 0, 100)))
                .framed().integer().range(0, 100).dragSpeed(0.5, 5).setDefault(0));
        y += sh + gap;

        cards.add(new int[] {top, y});
        return y;
    }

    /** From the top of the list. The last one is the base */
    private static List<NpcData> membersOf(UUID groupId) {
        List<NpcData> out = new ArrayList<>();
        for (NpcData d : NpcManager.defs()) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(groupId)) out.add(d);
        }
        return out;
    }

    private static int clampCount(double v) {
        return Math.clamp(Math.round(v), 1, Integer.MAX_VALUE);
    }

    /** Updates the linked field without a rebuild, which would interrupt the drag */
    private static void syncSpacing(ModernNumberField[] fields, UUID groupId) {
        NpcGroups.Group g = NpcGroups.find(groupId);
        if (g == null) return;
        if (fields[0] != null) fields[0].setValueSilently(g.fill().spacingX);
        if (fields[1] != null) fields[1].setValueSilently(g.fill().spacingZ);
    }

    /** Background and fixed parts. Call it before the widgets are drawn */
    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.rightX(), lay.panelY(), lay.panelW(), lay.panelH());
        Theme.panel(g, backX, backY, backW, backH);

        NpcGroups.Group group = NpcGroups.find(id);
        GroupIcon.paint(g, iconX, iconY, iconSize, Theme.SECTION, group == null || group.isOpen());
        if (group != null) {   // Read the name every time, so typing shows at once
            Theme.text(g, host.font(), Theme.fit(host.font(), group.displayName(), nameMaxW), nameX, nameY, Theme.TEXT);
        }
    }

    // Called inside the clip of ScrollPane before the widgets, for everything that scrolls along
    private void paintScrollBackground(GuiGraphicsExtractor g, int scroll) {
        int padV = Theme.u(2);
        int padH = Theme.cardPad();
        for (int[] span : cards) {
            int top = span[0] - scroll - padV;
            Theme.roundRect(g, x - padH, top, w + padH * 2, span[1] - scroll - top, Theme.SECTION_CARD);
        }
        for (Label l : labels) {
            int ly = l.y() - scroll;
            if (ly + lay.th() * 2 < contentTop || ly > contentBottom) continue;
            Theme.text(g, host.font(), l.text(), l.x(), ly, l.color());
        }
        NpcGroups.Group group = NpcGroups.find(id);
        if (infoY >= 0 && group != null && group.mode() == NpcGroups.Mode.FILL) {
            String info = Tr.get("cinema.ui.group.fill.info", NpcFill.count(id));
            int searching = NpcFill.searchingSkins(id);
            if (searching > 0) info += " / " + Tr.get("cinema.ui.group.skin.searching", searching);
            if (NpcFill.hasSelection(id)) info += " / " + Tr.get("cinema.ui.group.fill.clone.selected");
            Theme.text(g, host.font(), Theme.fit(host.font(), info, w), infoX, infoY - scroll, Theme.TEXT_DIM);
        }
        if (group != null && group.mode() == NpcGroups.Mode.FILL && !mobRows.isEmpty()) {
            long total = 0;
            for (NpcData m : membersOf(id)) total += group.fill().mobOf(m.id()).weight;
            double visible = 100 - group.fill().hidden;   // Includes empty slots
            int icon = lay.btnH();
            for (MobRow r : mobRows) {
                int ry = r.y() - scroll;
                if (ry + icon < contentTop || ry > contentBottom) continue;
                NpcData d = NpcManager.get(r.npc()).orElse(null);
                if (d == null) continue;

                NpcFaces.paint(g, d, r.x(), ry, icon);
                String name = NpcNames.of(d) + (r.base() ? Tr.get("cinema.ui.group.fill.mob.base") : "");
                // The actual chance
                String pct = total > 0
                        ? String.format(Locale.ROOT, "%.0f%%",
                        group.fill().mobOf(r.npc()).weight * visible / total)
                        : "0%";
                int ty = ry + (icon - lay.th()) / 2;
                int tx = r.x() + icon + lay.gap();
                int room = mobW - icon - lay.gap() * 2 - Theme.textWidth(host.font(), pct);
                Theme.text(g, host.font(), Theme.fit(host.font(), name, room), tx, ty, Theme.TEXT);
                Theme.textRight(g, host.font(), pct, r.x() + mobW, ty, Theme.TEXT_DIM);
            }
        }
    }

    private int pendingY;
    private int y0() { return pendingY; }

    /** Builds a section. A collapsed one hides everything except its heading and takes no more room than that */
    private int collapsible(String key, int y, IntSupplier build) {
        int itemsBefore = pane.count();
        int labelsBefore = labels.size(), cardsBefore = cards.size(), mobsBefore = mobRows.size();
        pendingY = y;
        int next = build.getAsInt();
        if (collapsed.contains(key) && pane.count() > itemsBefore) {
            for (int i = itemsBefore + 1; i < pane.count(); i++) pane.setHidden(i, true);
            labels.subList(labelsBefore, labels.size()).clear();
            cards.subList(cardsBefore, cards.size()).clear();
            mobRows.subList(mobsBefore, mobRows.size()).clear();
            if (key.equals("fill")) infoY = -1;
            next = y + lay.th() + Theme.u(3);
            cards.add(new int[] {y, next});
        }
        return next;
    }

    // A clickable heading with an arrow
    private final class SectionHeader extends AbstractWidget {
        private final String key;
        private final String text;

        SectionHeader(int hx, int hy, int hw, String key, String text) {
            super(hx, hy, hw, lay.th() + Theme.u(3), Component.literal(text));
            this.key = key;
            this.text = text;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
            boolean hov = active && isMouseOver(mx, my);
            int color = hov ? 0xFFFFFFFF : Theme.SECTION;
            int s = Math.max(3, Theme.u(4));
            int cy = getY() + lay.th() / 2;
            boolean down = !collapsed.contains(key);
            for (int i = 0; i < s; i++) {
                int half = s - i;
                if (down) Theme.fill(g, getX() + s - half + 1, cy - s / 2 + i, getX() + s + half, cy - s / 2 + i + 1, color);
                else Theme.fill(g, getX() + s - s / 2 + i, cy - half + 1, getX() + s - s / 2 + i + 1, cy + half, color);
            }
            int tx = getX() + s * 2 + Theme.u(4);
            String shown = Theme.fit(host.font(), text, getWidth() - (tx - getX()));
            Theme.text(g, host.font(), shown, tx, getY(), color);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (!active || !visible || !Theme.isClick(event.button()) || !isMouseOver(event.x(), event.y())) return false;
            if (!collapsed.remove(key)) collapsed.add(key);
            UiSounds.tab();
            host.refresh();
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {}
    }

    public boolean contains(double mx, double my) {
        return lay != null && mx >= lay.rightX() && mx < lay.rightX() + lay.panelW()
                && my >= lay.panelY() && my < lay.panelY() + lay.panelH();
    }
}