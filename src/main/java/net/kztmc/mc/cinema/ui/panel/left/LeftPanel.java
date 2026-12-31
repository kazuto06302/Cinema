package net.kztmc.mc.cinema.ui.panel.left;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.*;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.npc.MobCatalog;
import net.kztmc.mc.cinema.ui.npc.MobFavorites;
import net.kztmc.mc.cinema.ui.npc.MobIcons;
import net.kztmc.mc.cinema.ui.npc.PlayerFavorites;
import net.kztmc.mc.cinema.ui.panel.FileDialogs;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

public final class LeftPanel {
    public enum Tab { NPCS, MOBS, PLAYERS }

    private static final int MOB_COLS = 3;

    private static Tab tab = Tab.NPCS;
    private static String search = "";
    private static String playerInput = "";

    private record Label(String text, int x, int y, int color) {}

    private final List<Label> labels = new ArrayList<>();
    private ModernCardGrid<MobCatalog.Entry> mobGrid;
    private ModernCardGrid<String> playerGrid;
    private double npcScroll;
    private double mobScroll;
    private double playerScroll;

    private Layout lay;
    private PanelHost host;

    private NpcTreeList npcTree;
    private boolean restoreCompact;   // Temporarily expanded for renaming or adding, back to compact afterwards
    private UUID renamingGroup;
    private UUID renamingCamera;
    private UUID revealGroup;     // The group to scroll to after the rebuild

    public boolean isMobsTab() {
        return tab == Tab.MOBS;
    }

    public void saveScroll() {
        if (npcTree != null) npcScroll = npcTree.getScroll();
        if (mobGrid != null) mobScroll = mobGrid.getScroll();
        if (playerGrid != null) playerScroll = playerGrid.getScroll();
    }

    public void build(Layout lay, PanelHost host) {
        this.lay = lay;
        this.host = host;
        labels.clear();
        mobGrid = null;
        playerGrid = null;

        if (CinemaState.npcCompact) {   // The whole panel becomes a narrow column of icons
            tab = Tab.NPCS;
            buildCompact();
            return;
        }

        int x = lay.leftX() + lay.pad();
        int w = lay.leftW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(8);
        int bottom = lay.panelY() + lay.panelH() - lay.pad();

        labels.add(new Label("CINEMA", x, y, Theme.ACCENT));
        y += lay.th() + Theme.u(5);

        // --- Tabs: the NPC list and +, which opens the add menu ---
        int plusW = lay.btnH() + Theme.u(8);
        int compactW = plusW;
        int listW = w - plusW - compactW - lay.gap() * 2;
        host.add(new ModernButton(x, y, listW, lay.btnH(), Tr.get("cinema.ui.left.npclist"), ModernButton.Style.GHOST, () -> {
            UiSounds.tab();
            select(Tab.NPCS);
        }).setSelected(tab == Tab.NPCS).setSilent(true));
        host.add(new ModernButton(x + listW + lay.gap(), y, compactW, lay.btnH(), "≡", ModernButton.Style.GHOST, () -> {
            UiSounds.tab();
            toggleCompact();
        }).setSelected(CinemaState.npcCompact).setSilent(true).setTooltip(Tr.get("cinema.ui.left.compact.on")));
        int plusX = x + listW + compactW + lay.gap() * 2;
        int plusY = y + lay.btnH();
        host.add(new ModernButton(plusX, y, plusW, lay.btnH(), "+", ModernButton.Style.GHOST, () -> {
            UiSounds.tab();
            openAddMenu(plusX + plusW - Theme.u(80), plusY);
        }).setSelected(tab != Tab.NPCS).setSilent(true).setTooltip(Tr.get("cinema.ui.left.add")));
        y += lay.btnH() + lay.gap();

        switch (tab) {
            case NPCS -> buildNpcs(x, y, w, bottom);
            case PLAYERS -> buildPlayers(x, y, w, bottom);
            case MOBS -> buildMobs(x, y, w, bottom);
        }
    }

    /** The expand button, then the NPC icons in one column */
    private void buildCompact() {
        int x = lay.leftX() + lay.pad();
        int w = lay.mainW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(4) + Theme.u(16) + lay.gap();
        int bottom = lay.panelY() + lay.panelH() - lay.pad();
        host.add(new ModernButton(x, y, w, lay.btnH(), "≡", ModernButton.Style.GHOST, () -> {
            UiSounds.tab();
            toggleCompact();
        }).setSelected(true).setSilent(true).setTooltip(Tr.get("cinema.ui.left.compact.off")));
        y += lay.btnH() + lay.gap();
        buildNpcs(x, y, w, bottom);
    }

    private void toggleCompact() {
        CinemaState.npcCompact = !CinemaState.npcCompact;
        restoreCompact = false;
        UiSettings.save();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** Call it before the sizes are computed. Returns to compact mode when a temporary expansion is over */
    public void syncMode() {
        if (restoreCompact && tab == Tab.NPCS && renamingGroup == null && renamingCamera == null) {
            restoreCompact = false;
            CinemaState.npcCompact = true;
        }
    }

    /** Text input and the mob list do not fit in compact mode */
    private void expandTemporarily() {
        if (CinemaState.npcCompact) {
            CinemaState.npcCompact = false;
            restoreCompact = true;
        }
    }

    private void select(Tab t) {
        if (t != Tab.NPCS) expandTemporarily();
        if (tab != t) UiSounds.tab();
        tab = t;
        host.refresh();
    }

    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.leftX(), lay.panelY(), lay.mainW(), lay.panelH());
        for (Label l : labels) {
            Theme.text(g, host.font(), l.text(), l.x(), l.y(), l.color());
        }
    }

    private void buildNpcs(int x, int y, int w, int bottom) {
        npcTree = new NpcTreeList(x, y, w, bottom - y, Tr.get("cinema.ui.left.nonpc"),
                d -> d.id().equals(NpcManager.selectedId()),
                d -> {   // Toggles the selection. NpcManager.select deselects the group
                    renamingGroup = null;
                    renamingCamera = null;
                    NpcManager.select(d.id().equals(NpcManager.selectedId()) ? null : d.id());
                    host.refresh();
                },
                group -> group.id().equals(NpcGroups.selectedId()),
                group -> {   // Toggles the selection and opens the right panel
                    renamingGroup = null;
                    NpcGroups.select(group.id().equals(NpcGroups.selectedId()) ? null : group.id());
                    host.refresh();
                },
                group -> {
                    renamingGroup = null;
                    NpcGroups.setOpen(group.id(), !group.isOpen());
                    host.refresh();
                },
                this::handleDrop);
        npcTree.setCompact(CinemaState.npcCompact);
        npcTree.setOnMenu(this::openRowMenu);
        npcTree.setRows(treeRows());
        npcTree.setScroll(npcScroll);
        if (revealGroup != null) {
            npcTree.scrollTo(revealGroup);
            revealGroup = null;
        }
        host.add(npcTree);
        buildCameraRename();

        // Put the input on the row of the group. Changes apply at once, and Enter closes it
        if (renamingGroup != null) {
            NpcGroups.Group group = NpcGroups.find(renamingGroup);
            int[] r = group == null ? null : npcTree.rectOfGroup(group.id());
            if (r == null) {
                renamingGroup = null;   // The row is gone or not visible, so stop
            } else {
                UUID groupId = group.id();
                npcTree.setEditingGroup(groupId);
                int fx = npcTree.groupNameX(NpcGroups.depthOf(groupId));
                ModernTextField box = new ModernTextField(fx, r[1], r[0] + r[2] - fx, r[3]);
                box.setMaxLength(32);
                box.setValue(group.name());
                box.setOnChange(s -> NpcGroups.rename(groupId, s));
                box.setOnEnter(s -> {
                    if (s.isBlank()) NpcGroups.rename(groupId, Tr.get("cinema.ui.npc.group"));
                    renamingGroup = null;
                    host.refresh();
                });
                host.add(box);
                host.focus(box);
            }
        }
    }

    /** The same for the name of a camera */
    private void buildCameraRename() {
        if (renamingCamera == null) return;
        NpcData cam = NpcManager.get(renamingCamera).orElse(null);
        int[] r = cam == null ? null : npcTree.rectOfNpc(cam.id());
        if (r == null) {
            renamingCamera = null;
            return;
        }
        UUID id = cam.id();
        npcTree.setEditingNpc(id);
        NpcGroups.Group og = NpcGroups.groupOf(id);
        int fx = npcTree.npcNameX(og == null ? 0 : NpcGroups.depthOf(og.id()) + 1);
        ModernTextField box = new ModernTextField(fx, r[1], r[0] + r[2] - fx, r[3]);
        box.setMaxLength(32);
        box.setHint(Tr.get("cinema.ui.npc.camera"));
        box.setValue(NpcTexts.get(id, NpcTexts.NAME));
        box.setOnChange(s -> NpcTexts.set(id, NpcTexts.NAME, s));
        box.setOnEnter(s -> {
            renamingCamera = null;
            host.refresh();
        });
        host.add(box);
        host.focus(box);
    }

    /** The row of a group and, if it is open, nested groups and then NPCs */
    private static void addGroupRows(List<NpcTreeList.Row> rows, NpcGroups.Group group, List<NpcData> all, int depth) {
        int total = 0;
        List<NpcData> direct = new ArrayList<>();
        for (NpcData d : all) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g == null) continue;
            if (g.id().equals(group.id())) {
                direct.add(d);
                total++;
            } else if (NpcGroups.isDescendant(g.id(), group.id())) {
                total++;
            }
        }
        rows.add(new NpcTreeList.GroupRow(group, total, depth));
        if (!group.isOpen()) return;
        for (NpcGroups.Group child : NpcGroups.childrenOf(group.id())) addGroupRows(rows, child, all, depth + 1);
        for (NpcData d : direct) rows.add(new NpcTreeList.NpcRow(d, true, depth + 1));
    }

    /** Groups first, then cameras and NPCs without a group */
    private static List<NpcTreeList.Row> treeRows() {
        List<NpcData> all = NpcManager.defs();
        List<NpcTreeList.Row> rows = new ArrayList<>();
        for (NpcGroups.Group group : NpcGroups.groups()) {
            if (NpcGroups.parentOf(group.id()) == null) addGroupRows(rows, group, all, 0);
        }
        for (NpcData d : all) {   // Cameras always come between groups and NPCs
            if (NpcData.CAMERA.equals(d.kind()) && NpcGroups.groupOf(d.id()) == null) rows.add(new NpcTreeList.NpcRow(d, false));
        }
        for (NpcData d : all) {
            if (NpcData.CAMERA.equals(d.kind())) continue;
            if (NpcGroups.groupOf(d.id()) == null) rows.add(new NpcTreeList.NpcRow(d, false));
        }
        return rows;
    }

    private void buildMobs(int x, int y, int w, int bottom) {
        // EditBox always uses an 8 px font, so the search field is a little larger than the rest
        ModernTextField box = new ModernTextField(x, y, w, lay.btnH());
        box.setHint(Tr.get("cinema.ui.left.search"));
        box.setMaxLength(60);
        box.setValue(search);
        host.add(box);
        if (CinemaState.focusSearch) {
            CinemaState.focusSearch = false;
            host.focus(box);
        }
        y += lay.btnH() + lay.gap();

        mobGrid = new ModernCardGrid<>(x, y, w, bottom - y, MOB_COLS, Tr.get("cinema.ui.left.nohit"),
                MobCatalog.Entry::name,
                (g, e, ix, iy, size) -> MobIcons.paint(g, host.font(), e.id(), e.name(), ix, iy, size),
                e -> {
                    NpcManager.spawnAtPlayer(NpcData.MOB, e.id(), null);
                    tab = Tab.NPCS;
                    host.refresh();
                });
        mobGrid.setFavorite(e -> MobFavorites.is(e.id()), e -> {
            MobFavorites.toggle(e.id());
            mobGrid.setItems(MobCatalog.filter(search));   // Sort favorites to the front and keep the scroll position
        });
        mobGrid.setItems(MobCatalog.filter(search));
        mobGrid.setScroll(mobScroll);
        mobGrid.setLabelScale(0.85f);
        box.setOnChange(s -> {
            search = s;
            mobGrid.setItems(MobCatalog.filter(s));
            mobGrid.setScroll(0);
        });
        host.add(mobGrid);
    }

    private void buildPlayers(int x, int y, int w, int bottom) {
        int addW = Theme.u(44);
        int fieldW = w - addW - lay.gap();

        ModernTextField box = new ModernTextField(x, y, fieldW, lay.btnH());
        box.setHint(Tr.get("cinema.ui.left.username"));
        box.setMaxLength(16);
        box.setCharFilter(cp -> cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_'));
        box.setValue(playerInput);
        box.setOnChange(s -> playerInput = s);
        box.setOnEnter(this::addPlayer);
        host.add(box);
        host.focus(box);

        host.add(new ModernButton(x + fieldW + lay.gap(), y, addW, lay.btnH(), Tr.get("cinema.ui.add"),
                ModernButton.Style.PRIMARY, () -> addPlayer(playerInput)));
        y += lay.btnH() + lay.gap();

        host.add(new ModernButton(x, y, w, lay.btnH(), Tr.get("cinema.ui.skin.random.add"),
                ModernButton.Style.DEFAULT, this::addRandomPlayer).setTooltip(Tr.get("cinema.ui.skin.random.tip")));
        y += lay.btnH() + lay.gap();

        labels.add(new Label(Tr.get("cinema.ui.left.history"), x, y, Theme.TEXT_DIM));
        y += lay.th() + Theme.u(3);

        playerGrid = new ModernCardGrid<String>(x, y, w, bottom - y, MOB_COLS, Tr.get("cinema.ui.left.nohistory"),
                name -> name,
                (g, name, ix, iy, size) -> MobIcons.paintPlayer(g, host.font(), name, ix, iy, size),
                this::addPlayer);
        playerGrid.setFavorite(PlayerFavorites::is, name -> {
            PlayerFavorites.toggle(name);
            playerGrid.setItems(PlayerFavorites.withHistory());   // Sort favorites to the front and keep the scroll position
        });
        playerGrid.setRemove(name -> {
            if (PlayerFavorites.is(name)) {   // Favorites cannot be removed until the star is taken off
                UiSounds.deny();
                return;
            }
            PlayerHistory.remove(name);
            UiSounds.click();
            playerGrid.setItems(PlayerFavorites.withHistory());
        }, Tr.get("cinema.ui.left.history.remove"));
        playerGrid.setItems(PlayerFavorites.withHistory());
        playerGrid.setScroll(playerScroll);
        host.add(playerGrid);
    }

    /** Placed once a skin was found, usually after about a second */
    private void addRandomPlayer() {
        overlay(Tr.get("cinema.ui.skin.random.searching"));
        var level = Minecraft.getInstance().level;
        RandomSkins.find(name -> {
            if (Minecraft.getInstance().level != level) return;   // The world changed while searching
            if (name == null) {
                overlay(Tr.get("cinema.ui.skin.random.fail"));
                return;
            }
            NpcManager.separately(() -> NpcManager.spawnAtPlayer(NpcData.PLAYER, "minecraft:player", name));
            overlay(Tr.get("cinema.ui.skin.random.found", name));
            host.refreshWhenIdle();   // Keep the tab, since the player may be typing a name meanwhile
        });
    }

    private static void overlay(String message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(message));
    }

    private void addPlayer(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (!name.isEmpty() && !name.matches("[A-Za-z0-9_]{1,16}")) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.sendOverlayMessage(Component.literal(Tr.get("cinema.ui.left.missname")));}
            return;
        }
        NpcManager.spawnAtPlayer(NpcData.PLAYER, "minecraft:player", name.isEmpty() ? null : name);
        if (!name.isEmpty()) PlayerHistory.add(name);
        tab = Tab.NPCS;
        host.refresh();
    }

    /** Opens the menu of the clicked row and selects the NPC. Returns true if the click was on the list */
    public boolean rightClick(MouseButtonEvent event) {
        if (tab != Tab.NPCS || npcTree == null || !npcTree.isMouseOver(event.x(), event.y())) return false;

        NpcTreeList.Row row = npcTree.rowAt(event.y());
        if (row == null) return true;
        openRowMenu(row, (int) event.x(), (int) event.y());
        return true;
    }

    /** Shared by right-click and the dots button */
    public void openRowMenu(NpcTreeList.Row row, int ex, int ey) {
        List<ContextMenu.Entry> entries = new ArrayList<>();
        if (row instanceof NpcTreeList.NpcRow nr) {
            UUID id = nr.data().id();
            NpcManager.select(id);
            host.refresh();
            int mx = ex;
            int my = ey;
            boolean hiddenNow = NpcManager.isHidden(nr.data());
            entries.add(new ContextMenu.Entry(Tr.get(hiddenNow ? "cinema.ui.left.show" : "cinema.ui.left.hide"), () -> {
                NpcManager.setHidden(id, !hiddenNow);
                host.refresh();
            }, false));
            if (NpcData.CAMERA.equals(nr.data().kind())) {
                entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.rename"), () -> {
                    renamingGroup = null;
                    renamingCamera = id;
                    expandTemporarily();
                    host.refresh();
                }, false));
            }
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.duplication"), () -> {
                NpcManager.duplicate(id);
                host.refresh();
            }, false));
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.right.movetomyself"), () -> {
                NpcManager.moveToPlayer(id);
                host.refresh();
            }, false));
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.right.facetome"), () -> {
                NpcManager.faceToPlayer(id);
                host.refresh();
            }, false));
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.tptonpc"), () -> NpcManager.teleportPlayerTo(id), false));
            entries.add(new ContextMenu.Entry(Tr.get("cinama.ui.left.addtogroup"), () -> openGroupMenu(id, mx, my), false));
            if (NpcGroups.groupOf(id) != null) {
                entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.removefromgroup"), () -> {
                    NpcGroups.assign(id, null);
                    host.refresh();
                }, false));
            }
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.delete"), () -> host.confirmDelete(id), true));
        } else if (row instanceof NpcTreeList.GroupRow gr) {
            UUID groupId = gr.group().id();
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.rename"), () -> {
                renamingGroup = groupId;
                revealGroup = groupId;
                expandTemporarily();
                host.refresh();
            }, false));
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.duplication"), () -> {
                NpcGroups.Group copy = NpcManager.duplicateGroup(groupId);
                if (copy != null) {
                    revealGroup = copy.id();
                    expandTemporarily();
                }
                host.refresh();
            }, false));
            if (gr.group().isFillSuspended()) {   // It was stopped for being too large, so offer to allow it
                entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.fillrelease"), () -> {
                    NpcGroups.setFillSuspended(groupId, false);
                    host.refresh();
                }, false));
            }
            if (NpcGroups.depthOf(groupId) < NpcGroups.MAX_DEPTH) {   // A nested group, up to the maximum depth
                entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.newsubgroup"), () -> {
                    NpcGroups.Group sub = NpcGroups.add(NpcGroups.nextDefaultName());
                    NpcGroups.setParent(sub.id(), groupId);
                    NpcGroups.setOpen(groupId, true);
                    renamingGroup = sub.id();
                    revealGroup = sub.id();
                    expandTemporarily();
                    host.refresh();
                }, false));
            }
            if (NpcGroups.parentOf(groupId) != null) {
                entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.removefromgroup"), () -> {
                    NpcGroups.setParent(groupId, null);
                    host.refresh();
                }, false));
            }
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.removegroup"), () -> {
                renamingGroup = null;
                host.confirmDeleteGroup(groupId);   // Deletes the NPCs too, so ask first
            }, true));
        }
        UiSounds.tab();
        host.openContextMenu(ex, ey, entries);
    }

    private void openAddMenu(int mx, int my) {
        host.openContextMenu(mx, my, List.of(
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.mob"), () -> select(Tab.MOBS), false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.player"), () -> select(Tab.PLAYERS), false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.group"), this::addGroup, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.block"), this::addBlock, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.crack"), this::addCrack, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.camera"), this::addCamera, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.particle"), this::addParticle, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.image"), this::addImage, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.model"), this::addModel, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.gui"), this::addGui, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.npc.hud"), this::addHud, false),
                new ContextMenu.Entry(Tr.get("cinema.ui.left.import"), () -> openImportMenu(mx, my), false))
        );
    }

    /** Files in config/cinema/groups/, newest first. Choosing one adds the group */
    private void openImportMenu(int mx, int my) {
        List<ContextMenu.Entry> list = new ArrayList<>();
        List<Path> files = GroupTransfer.files();
        for (Path file : files.subList(0, Math.min(files.size(), 12))) {
            String name = file.getFileName().toString();
            list.add(new ContextMenu.Entry(name.substring(0, name.length() - ".json".length()),
                    () -> importGroup(file), false));
        }
        if (files.isEmpty()) list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.import.empty"), () -> {}, false));
        list.add(ContextMenu.Entry.separator());
        list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.import.folder"), () -> {
            try {
                Files.createDirectories(GroupTransfer.dir());
            } catch (IOException ignored) {
                // Nothing happens if it cannot be opened
            }
            openFolder(GroupTransfer.dir());
        }, false));
        if (FileDialogs.supported()) {   // Choose a file in the dialog of the OS
            list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.import.pick"), () -> {
                Path picked = FileDialogs.open(
                        Tr.get("cinema.ui.left.import.dialog"), GroupTransfer.dir());
                if (picked != null) importGroup(picked);
            }, false));
        }
        host.openContextMenu(mx, my, list);
    }

    public static void openFolder(Path dir) {
        try {
            String path = dir.toAbsolutePath().toString();
            String[] cmd = switch (Util.getPlatform()) {
                case WINDOWS -> new String[] {"explorer.exe", path};
                case OSX -> new String[] {"open", path};
                default -> new String[] {"xdg-open", path};
            };
            new ProcessBuilder(cmd).start();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not open {}", dir, ex);
        }
    }

    /** Used by the menu, the file dialog and drag and drop */
    public void importGroup(Path file) {
        NpcGroups.Group group = GroupTransfer.importFile(file);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            String message = group == null
                    ? Tr.get("cinema.ui.left.import.fail", file.getFileName().toString())
                    : Tr.get("cinema.ui.left.import.done", group.displayName(), GroupTransfer.countIn(group));
            mc.player.sendOverlayMessage(Component.literal(message));
        }
        if (group != null) {
            tab = Tab.NPCS;
            revealGroup = group.id();
        }
        host.refresh();
    }

    /** The name can be edited right away */
    private void addGroup() {
        NpcGroups.Group group = NpcGroups.add(NpcGroups.nextDefaultName());
        tab = Tab.NPCS;
        renamingGroup = group.id();
        revealGroup = group.id();
        expandTemporarily();
        host.refresh();
    }

    private void openGroupMenu(UUID npc, int mx, int my) {
        NpcGroups.Group current = NpcGroups.groupOf(npc);
        List<ContextMenu.Entry> list = new ArrayList<>();
        for (NpcGroups.Group group : NpcGroups.groups()) {
            if (current != null && current.id().equals(group.id())) continue;
            UUID groupId = group.id();
            list.add(new ContextMenu.Entry(group.displayName(), () -> {
                NpcGroups.assign(npc, groupId);
                host.refresh();
            }, false));
        }
        list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.newgroup"), () -> {
            NpcGroups.Group created = NpcGroups.add(NpcGroups.nextDefaultName());
            NpcGroups.assign(npc, created.id());
            renamingGroup = created.id();
            revealGroup = created.id();
            expandTemporarily();
            host.refresh();
        }, false));
        host.openContextMenu(mx, my, list);
    }

    /** At the current view of the player */
    private void addCamera() {
        NpcManager.spawnCamera();
        tab = Tab.NPCS;
        host.refresh();
    }

    private void addParticle() {
        NpcManager.spawnParticle();
        tab = Tab.NPCS;
        host.refresh();
    }

    private void addHud() {
        NpcManager.spawnHud();
        tab = Tab.NPCS;
        host.refresh();
    }

    private void addGui() {
        NpcManager.spawnGui();
        tab = Tab.NPCS;
        host.refresh();
    }

    private void addModel() {
        NpcManager.spawnModel();
        tab = Tab.NPCS;
        host.refresh();
    }

    private void addImage() {
        NpcManager.spawnImage();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** On the block the player is looking at */
    private void addCrack() {
        CrackNpc.spawn();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** Starts with a chest. The slot in the right panel changes the block */
    private void addBlock() {
        NpcManager.spawnAtPlayer(NpcData.BLOCK, "minecraft:chest", null);
        tab = Tab.NPCS;
        host.refresh();
    }

    /** Applies a drop. The order of NPCs is kept in NpcManager, that of groups in NpcGroups */
    private void handleDrop(NpcTreeList.Row dragged, NpcTreeList.Drop drop) {
        renamingGroup = null;
        NpcTreeList.Row target = drop.target();

        if (dragged instanceof NpcTreeList.NpcRow nr) {
            UUID id = nr.data().id();
            switch (drop.kind()) {
                case INTO_GROUP -> {
                    NpcGroups.Group group = ((NpcTreeList.GroupRow) target).group();
                    NpcGroups.assign(id, group.id());
                    UUID last = lastMemberOf(group.id(), id);
                    if (last != null) NpcManager.move(id, last, false);   // To the end of the group
                }
                case BEFORE, AFTER -> {
                    UUID targetId = ((NpcTreeList.NpcRow) target).data().id();
                    NpcGroups.Group group = NpcGroups.groupOf(targetId);
                    NpcGroups.assign(id, group == null ? null : group.id());   // Into the same group as the target
                    NpcManager.move(id, targetId, drop.kind() == NpcTreeList.DropKind.BEFORE);
                }
                case END -> {
                    NpcGroups.assign(id, null);
                    NpcManager.move(id, null, false);
                }
            }
        } else if (dragged instanceof NpcTreeList.GroupRow gr) {
            UUID did = gr.group().id();
            UUID targetId = target == null ? null : ((NpcTreeList.GroupRow) target).group().id();
            switch (drop.kind()) {
                case INTO_GROUP -> {
                    if (NpcGroups.setParent(did, targetId)) NpcGroups.setOpen(targetId, true);
                }
                case BEFORE, AFTER -> {
                    NpcGroups.Group parent = NpcGroups.parentOf(targetId);
                    if (NpcGroups.setParent(did, parent == null ? null : parent.id())) {
                        NpcGroups.move(did, targetId, drop.kind() == NpcTreeList.DropKind.BEFORE);
                    }
                }
                case END -> {
                    NpcGroups.setParent(did, null);
                    NpcGroups.move(did, null, false);
                }
            }
        }
        host.refresh();
    }

    /** The last NPC of the group other than exclude, or null */
    private static UUID lastMemberOf(UUID groupId, UUID exclude) {
        UUID last = null;
        for (NpcData d : NpcManager.defs()) {
            if (d.id().equals(exclude)) continue;
            NpcGroups.Group group = NpcGroups.groupOf(d.id());
            if (group != null && group.id().equals(groupId)) last = d.id();
        }
        return last;
    }
}