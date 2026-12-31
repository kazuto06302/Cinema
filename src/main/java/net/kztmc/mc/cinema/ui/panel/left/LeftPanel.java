package net.kztmc.mc.cinema.ui.panel.left;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.kztmc.mc.cinema.npc.*;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.npc.MobCatalog;
import net.kztmc.mc.cinema.ui.npc.MobFavorites;
import net.kztmc.mc.cinema.ui.npc.MobIcons;
import net.kztmc.mc.cinema.ui.npc.PlayerFavorites;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernList;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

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
    private boolean restoreCompact;   // 名前の編集・モブ追加のために、一時的に広げている(終わったら、コンパクトへ戻す)
    private UUID renamingGroup;   // 名前を編集中のグループ
    private UUID renamingCamera;  // 名前を編集中のカメラ
    private UUID revealGroup;     // 作り直したあと、見える位置までスクロールするグループ

    public boolean isMobsTab() {
        return tab == Tab.MOBS;
    }

    /** 作り直す前に、リストのスクロール位置を保存する */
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

        if (CinemaState.npcCompact) {   // 左パネルごと、アイコンだけの細い形にする(文字は、描かない)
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

        // --- タブ行: [NPC一覧] [+](+ を押すと、追加のメニューが開く) ---
        int plusW = lay.btnH() + Theme.u(8);
        int compactW = plusW;
        int listW = w - plusW - compactW - lay.gap() * 2;
        host.add(new ModernButton(x, y, listW, lay.btnH(), Tr.get("cinema.ui.left.npclist"), ModernButton.Style.GHOST, () -> {
            UiSounds.tab();
            select(Tab.NPCS);
        }).setSelected(tab == Tab.NPCS).setSilent(true));
        // コンパクト表示(NPC一覧を、アイコンだけにする)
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

    /** コンパクト: 上から「≡(広げる)」とNPCのアイコンが、縦に一列 */
    private void buildCompact() {
        int x = lay.leftX() + lay.pad();
        int w = lay.mainW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(4) + Theme.u(16) + lay.gap();   // 上の「小さくする」ボタンの下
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

    /** 画面を作り直す前(寸法を決める前)に呼ぶ。一時的に広げていたのが終わったら、コンパクトへ戻す */
    public void syncMode() {
        if (restoreCompact && tab == Tab.NPCS && renamingGroup == null && renamingCamera == null) {
            restoreCompact = false;
            CinemaState.npcCompact = true;
        }
    }

    /** コンパクトのままでは、名前の入力やモブの一覧が出せないので、そのあいだだけ広げる */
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

    // ---- NPC一覧 ----

    private void buildNpcs(int x, int y, int w, int bottom) {
        npcTree = new NpcTreeList(x, y, w, bottom - y, Tr.get("cinema.ui.left.nonpc"),
                d -> d.id().equals(NpcManager.selectedId()),
                d -> {   // NPCの選択(トグル)。グループの選択は、NpcManager.select が外す
                    renamingGroup = null;
                    renamingCamera = null;
                    NpcManager.select(d.id().equals(NpcManager.selectedId()) ? null : d.id());
                    host.refresh();
                },
                group -> group.id().equals(NpcGroups.selectedId()),
                group -> {   // グループの選択(トグル)。右パネルが開く
                    renamingGroup = null;
                    NpcGroups.select(group.id().equals(NpcGroups.selectedId()) ? null : group.id());
                    host.refresh();
                },
                group -> {   // ▼ を押したときの、開閉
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

        // 名前の編集中: そのグループの行の上に、入力欄を重ねる(入力は、その場で反映する。Enter で閉じる)
        if (renamingGroup != null) {
            NpcGroups.Group group = NpcGroups.find(renamingGroup);
            int[] r = group == null ? null : npcTree.rectOfGroup(group.id());
            if (r == null) {
                renamingGroup = null;   // 行が無い・見えない: 編集を終える
            } else {
                UUID groupId = group.id();
                npcTree.setEditingGroup(groupId);
                int fx = npcTree.groupNameX(NpcGroups.depthOf(groupId));   // アイコンのあと(矢印とアイコンの分を、一覧と揃える)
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

    /** カメラの名前の編集中は、その行の上に入力欄を重ねる(グループの名前と同じ。入力はその場で反映して、Enter で閉じる) */
    private void buildCameraRename() {
        if (renamingCamera == null) return;
        NpcData cam = NpcManager.get(renamingCamera).orElse(null);
        int[] r = cam == null ? null : npcTree.rectOfNpc(cam.id());
        if (r == null) {
            renamingCamera = null;   // 行が無い・見えない: 編集を終える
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

    /** グループの行と、中の行(入れ子のグループ → NPC。開いているときだけ) */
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

    /** 一覧の行: グループ(作った順)と、その中のNPC(開いているときだけ)→ グループに入っていないカメラ → グループに入っていないNPC */
    private static List<NpcTreeList.Row> treeRows() {
        List<NpcData> all = NpcManager.defs();
        List<NpcTreeList.Row> rows = new ArrayList<>();
        for (NpcGroups.Group group : NpcGroups.groups()) {
            if (NpcGroups.parentOf(group.id()) == null) addGroupRows(rows, group, all, 0);
        }
        for (NpcData d : all) {   // カメラは、グループの下・NPCの上に、決まった位置で並べる
            if (NpcData.CAMERA.equals(d.kind()) && NpcGroups.groupOf(d.id()) == null) rows.add(new NpcTreeList.NpcRow(d, false));
        }
        for (NpcData d : all) {
            if (NpcData.CAMERA.equals(d.kind())) continue;
            if (NpcGroups.groupOf(d.id()) == null) rows.add(new NpcTreeList.NpcRow(d, false));
        }
        return rows;
    }

    // ---- モブ追加 ----

    private void buildMobs(int x, int y, int w, int bottom) {
        // EditBox は標準部品で文字が8px固定のため、検索欄だけ他より少し大きくなる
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
            mobGrid.setItems(MobCatalog.filter(search));   // お気に入りが先頭に来るように並べ直す(位置は保つ)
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

    // ---- プレイヤー追加 ----

    private void buildPlayers(int x, int y, int w, int bottom) {
        int addW = Theme.u(44);
        int fieldW = w - addW - lay.gap();

        ModernTextField box = new ModernTextField(x, y, fieldW, lay.btnH());
        box.setHint(Tr.get("cinema.ui.left.username"));
        box.setMaxLength(16);
        box.setCharFilter(cp -> cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_'));
        box.setValue(playerInput);
        box.setOnChange(s -> playerInput = s);
        box.setOnEnter(this::addPlayer);   // Enterで追加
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
            playerGrid.setItems(PlayerFavorites.withHistory());   // お気に入りが先頭に来るように並べ直す(位置は保つ)
        });
        playerGrid.setRemove(name -> {
            if (PlayerFavorites.is(name)) {   // お気に入りは消せない(先に星を外す)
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

    /** ランダムなスキンのプレイヤーを足す。スキンが見つかってから(ふつうは1秒ほど)置く */
    private void addRandomPlayer() {
        overlay(Tr.get("cinema.ui.skin.random.searching"));
        var level = Minecraft.getInstance().level;
        net.kztmc.mc.cinema.npc.RandomSkins.find(name -> {
            if (Minecraft.getInstance().level != level) return;   // 探している間に、ワールドを移った
            if (name == null) {
                overlay(Tr.get("cinema.ui.skin.random.fail"));
                return;
            }
            NpcManager.separately(() -> NpcManager.spawnAtPlayer(NpcData.PLAYER, "minecraft:player", name));
            overlay(Tr.get("cinema.ui.skin.random.found", name));
            host.refreshWhenIdle();   // タブは変えない(待っている間に、名前を打っていることがある)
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
        tab = Tab.NPCS;   // 追加したNPCがすぐ見えるように一覧へ
        host.refresh();
    }

    /**
     * NPC一覧の上の右クリック。NPCなら、選択して、メニュー(複製・グループから出す・削除)を開く。
     * グループなら、メニュー(名前を変更・グループを削除)を開く。
     * @return 一覧の上の右クリックなら true(画面は、それ以上処理しない)
     */
    public boolean rightClick(net.minecraft.client.input.MouseButtonEvent event) {
        if (tab != Tab.NPCS || npcTree == null || !npcTree.isMouseOver(event.x(), event.y())) return false;

        NpcTreeList.Row row = npcTree.rowAt(event.y());
        if (row == null) return true;   // 行のない所: 何もしない
        openRowMenu(row, (int) event.x(), (int) event.y());
        return true;
    }

    /** 行のメニュー(右クリックと、行の右の「⋮」ボタンで、同じものを開く) */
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
            if (NpcData.CAMERA.equals(nr.data().kind())) {   // カメラ: 名前をつけられる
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
            entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.duplication"), () -> {   // 中のNPC・入れ子のグループごと
                NpcGroups.Group copy = NpcManager.duplicateGroup(groupId);
                if (copy != null) {
                    revealGroup = copy.id();
                    expandTemporarily();
                }
                host.refresh();
            }, false));
            if (gr.group().isFillSuspended()) {   // 数が多くて生成を止めている: 解除する
                entries.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.fillrelease"), () -> {
                    NpcGroups.setFillSuspended(groupId, false);
                    host.refresh();
                }, false));
            }
            if (NpcGroups.depthOf(groupId) < NpcGroups.MAX_DEPTH) {   // 入れ子のグループ(深さの上限まで)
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
                host.confirmDeleteGroup(groupId);   // 中のNPCも消えるので、確認を出す
            }, true));
        }
        UiSounds.tab();
        host.openContextMenu(ex, ey, entries);
    }

    /** + のメニュー(モブ・プレイヤー・グループ)。右クリックのメニューと、同じ見た目 */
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

    /** インポート: config/cinema/groups/ のファイルの一覧(新しい順)。選ぶと、グループごと足す */
    private void openImportMenu(int mx, int my) {
        List<ContextMenu.Entry> list = new ArrayList<>();
        List<java.nio.file.Path> files = GroupTransfer.files();
        for (java.nio.file.Path file : files.subList(0, Math.min(files.size(), 12))) {
            String name = file.getFileName().toString();
            list.add(new ContextMenu.Entry(name.substring(0, name.length() - ".json".length()),
                    () -> importGroup(file), false));
        }
        if (files.isEmpty()) list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.import.empty"), () -> {}, false));
        list.add(ContextMenu.Entry.separator());   // ファイルと、「フォルダを開く」を、線で分ける
        list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.import.folder"), () -> {
            try {
                java.nio.file.Files.createDirectories(GroupTransfer.dir());
            } catch (java.io.IOException ignored) {
                // 開けなければ、何も起きない
            }
            openFolder(GroupTransfer.dir());
        }, false));
        if (net.kztmc.mc.cinema.ui.panel.FileDialogs.supported()) {   // 「フォルダを開く」の下: OSの「開く」画面で、ファイルを選ぶ
            list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.import.pick"), () -> {
                java.nio.file.Path picked = net.kztmc.mc.cinema.ui.panel.FileDialogs.open(
                        Tr.get("cinema.ui.left.import.dialog"), GroupTransfer.dir());
                if (picked != null) importGroup(picked);
            }, false));
        }
        host.openContextMenu(mx, my, list);
    }

    /** フォルダを、OSの標準の方法で開く */
    public static void openFolder(java.nio.file.Path dir) {
        try {
            String path = dir.toAbsolutePath().toString();
            String[] cmd = switch (net.minecraft.util.Util.getPlatform()) {
                case WINDOWS -> new String[] {"explorer.exe", path};
                case OSX -> new String[] {"open", path};
                default -> new String[] {"xdg-open", path};
            };
            new ProcessBuilder(cmd).start();
        } catch (java.io.IOException ex) {
            net.kztmc.mc.cinema.Cinema.LOGGER.warn("[Cinema] could not open {}", dir, ex);
        }
    }

    /** ファイルを読み込んで、グループごと足す(メニュー・OSの画面・ドラッグ&ドロップ共通) */
    public void importGroup(java.nio.file.Path file) {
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

    /** グループを足して、すぐ名前を編集できるようにする */
    private void addGroup() {
        NpcGroups.Group group = NpcGroups.add(NpcGroups.nextDefaultName());
        tab = Tab.NPCS;
        renamingGroup = group.id();
        revealGroup = group.id();
        expandTemporarily();
        host.refresh();
    }

    /** 「グループに追加」で開く、グループの一覧のメニュー */
    private void openGroupMenu(UUID npc, int mx, int my) {
        NpcGroups.Group current = NpcGroups.groupOf(npc);
        List<ContextMenu.Entry> list = new ArrayList<>();
        for (NpcGroups.Group group : NpcGroups.groups()) {
            if (current != null && current.id().equals(group.id())) continue;   // いまのグループは、出さない
            UUID groupId = group.id();
            list.add(new ContextMenu.Entry(group.displayName(), () -> {
                NpcGroups.assign(npc, groupId);
                host.refresh();
            }, false));
        }
        list.add(new ContextMenu.Entry(Tr.get("cinema.ui.left.newgroup"), () -> {
            NpcGroups.Group created = NpcGroups.add(NpcGroups.nextDefaultName());
            NpcGroups.assign(npc, created.id());
            renamingGroup = created.id();   // すぐ、名前を編集できる
            revealGroup = created.id();
            expandTemporarily();
            host.refresh();
        }, false));
        host.openContextMenu(mx, my, list);
    }

    /** 定点カメラを、いまの視点に足す */
    private void addCamera() {
        NpcManager.spawnCamera();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** パーティクルを足す。種類・数・範囲は、右パネルで変える */
    private void addParticle() {
        NpcManager.spawnParticle();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** ゲーム画面の部品(ホットバー・ハートなど)を足す。最初はホットバー */
    private void addHud() {
        NpcManager.spawnHud();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** GUI画面を足す。最初はインベントリ */
    private void addGui() {
        NpcManager.spawnGui();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** JSONモデルを足す。最初はバニラのかまど */
    private void addModel() {
        NpcManager.spawnModel();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** 画像を足す。OSの画面で、画像を選ぶ */
    private void addImage() {
        NpcManager.spawnImage();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** ブロックのひび割れを足す。見ているブロックに付ける */
    private void addCrack() {
        net.kztmc.mc.cinema.npc.CrackNpc.spawn();
        tab = Tab.NPCS;
        host.refresh();
    }

    /** ブロックを足す。最初はチェスト。右パネルのスロットで、好きなブロックに入れ替える */
    private void addBlock() {
        NpcManager.spawnAtPlayer(NpcData.BLOCK, "minecraft:chest", null);
        tab = Tab.NPCS;
        host.refresh();
    }

    /** 一覧でのドラッグの結果(グループへ入れる・順番を変える)。NPCの順番は NpcManager、グループの順番は NpcGroups が持つ */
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
                    if (last != null) NpcManager.move(id, last, false);   // グループの中の、いちばん後ろへ
                }
                case BEFORE, AFTER -> {
                    UUID targetId = ((NpcTreeList.NpcRow) target).data().id();
                    NpcGroups.Group group = NpcGroups.groupOf(targetId);
                    NpcGroups.assign(id, group == null ? null : group.id());   // 相手と同じグループへ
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
                case INTO_GROUP -> {   // 入れ子にする
                    if (NpcGroups.setParent(did, targetId)) NpcGroups.setOpen(targetId, true);
                }
                case BEFORE, AFTER -> {   // 相手と同じ階層で、前・後ろへ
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

    /** グループの中の、いちばん後ろのNPC(exclude は除く)。いなければ null */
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