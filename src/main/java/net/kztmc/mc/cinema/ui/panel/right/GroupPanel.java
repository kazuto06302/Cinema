package net.kztmc.mc.cinema.ui.panel.right;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.left.GroupIcon;
import net.kztmc.mc.cinema.ui.widget.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 右パネル: 選択中のグループ。
 *   最上段: 名前と削除(モブと同じ)
 *   基本  : 名前の入力欄(入力は、その場で反映する)
 *   モード: Normal / Ride / Fill(選べるだけで、動作は未実装)
 */
public final class GroupPanel {
    private record Label(String text, int x, int y, int color) {}

    private final List<Label> labels = new ArrayList<>();
    private final List<int[]> cards = new ArrayList<>();   // 各セクションの上と下
    private Layout lay;
    private PanelHost host;
    private UUID id;
    private int x, w;
    private int iconX, iconY, iconSize, nameX, nameY, nameMaxW;
    private int backX, backY, backW, backH;
    private int infoX, infoY = -1;

    public void build(Layout lay, PanelHost host, NpcGroups.Group group) {
        this.lay = lay;
        this.host = host;
        this.id = group.id();
        UUID groupId = group.id();
        labels.clear();
        cards.clear();
        infoY = -1;

        x = lay.rightX() + lay.pad();
        w = lay.panelW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(8);

        // 最上段: アイコンと名前(左)、削除(右)
        int delW = Theme.u(44);
        iconSize = lay.btnH();
        iconX = x;
        iconY = y;
        nameX = x + iconSize + lay.gap();
        nameY = y + (lay.btnH() - lay.th()) / 2;
        nameMaxW = w - delW - iconSize - lay.gap() * 2;
        host.add(new ModernButton(x + w - delW, y, delW, lay.btnH(), Tr.get("cinema.ui.delete"),
                ModernButton.Style.DANGER, () -> host.confirmDeleteGroup(groupId)));

        // ← (戻る): 右パネルの左の外に出す(選択を外して、ワールド設定へ戻る)
        backW = Theme.u(26);
        backH = lay.btnH() + Theme.u(4);
        backX = lay.rightX() - backW - lay.gap();
        backY = lay.panelY();
        host.add(new ModernButton(backX, backY, backW, backH, "←", ModernButton.Style.DEFAULT, host::closeGroupPanel));

        y += lay.btnH() + Theme.u(5);

        int indent = Theme.u(4);
        int cx = x + indent;
        int cw = w - indent;
        int gap = Math.max(1, Theme.u(3));
        int sectionGap = Theme.u(9);

        // --- 基本: 名前 ---
        int top = y;
        labels.add(new Label(Tr.get("cinema.ui.right.basic"), x, y, Theme.SECTION));
        y += lay.th() + Theme.u(3);

        ModernTextField nameBox = new ModernTextField(cx, y, cw, lay.btnH());
        nameBox.setHint(Tr.get("cinema.ui.npc.group.name"));
        nameBox.setMaxLength(32);
        nameBox.setValue(group.name());
        nameBox.setOnChange(s -> NpcGroups.rename(groupId, s));   // 左の一覧は、名前を直接読むので、すぐ変わる
        nameBox.setOnEnter(s -> {
            if (s.isBlank()) {
                NpcGroups.rename(groupId, Tr.get("cinema.ui.npc.group"));
                host.refresh();
            }
        });
        host.add(nameBox);
        y += lay.btnH();
        cards.add(new int[] {top, y});
        y += sectionGap;

        // --- モード: Normal / Ride / Fill ---
        top = y;
        labels.add(new Label(Tr.get("cinema.ui.group.mode"), x, y, Theme.SECTION));
        y += lay.th() + Theme.u(3);

        String[] names = {Tr.get("cinema.ui.group.normal"), Tr.get("cinema.ui.group.ride"), Tr.get("cinema.ui.group.fill")};
        NpcGroups.Mode[] modes = NpcGroups.Mode.values();
        int bw = (cw - gap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            NpcGroups.Mode mode = modes[i];
            host.add(new ModernButton(cx + i * (bw + gap), y, bw, lay.btnH(), names[i],
                    ModernButton.Style.DEFAULT, () -> {
                NpcGroups.setMode(groupId, mode);
                host.refresh();
            }).setSelected(group.mode() == mode));
        }
        y += lay.btnH();
        cards.add(new int[] {top, y});
        if (group.mode() == NpcGroups.Mode.FILL) {
            y += sectionGap;
            buildFill(group, y, cx, cw, gap);
        }
    }

    // --- フィル: 形・間隔(X・Z、ロック)・数・半径・中空・スナップ ---
    private void buildFill(NpcGroups.Group group, int y, int cx, int cw, int gap) {
        UUID groupId = group.id();
        NpcGroups.Fill f = group.fill();
        boolean line = f.shape == NpcGroups.FillShape.LINE;
        boolean rect = f.shape == NpcGroups.FillShape.RECT;
        boolean circle = f.shape == NpcGroups.FillShape.CIRCLE;
        int top = y;
        labels.add(new Label(Tr.get("cinema.ui.group.fill"), x, y, Theme.SECTION));
        y += lay.th() + Theme.u(3);

        // 形
        String[] shapeNames = {Tr.get("cinema.ui.group.fill.line"), Tr.get("cinema.ui.group.fill.rect"),
                Tr.get("cinema.ui.group.fill.circle")};
        NpcGroups.FillShape[] shapes = NpcGroups.FillShape.values();
        int bw = (cw - gap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            NpcGroups.FillShape shape = shapes[i];
            host.add(new ModernButton(cx + i * (bw + gap), y, bw, lay.btnH(), shapeNames[i],
                    ModernButton.Style.DEFAULT, () -> {
                NpcGroups.updateFill(groupId, fl -> fl.shape = shape);
                host.refresh();   // 欄の構成が変わるため
            }).setSelected(f.shape == shape));
        }
        y += lay.btnH() + gap;

        int sh = lay.sliderH();
        int half = (cw - gap) / 2;

        // 間隔: 線は X だけ。四角は X・Z と、ロック。円は、半径で決まるので出さない
        if (!circle) {
            labels.add(new Label(Tr.get("cinema.ui.group.fill.spacing"), cx, y, Theme.TEXT_NOTE));
            if (rect) {
                int linkSize = lay.th() + Theme.u(6);
                host.add(new LinkButton(cx + cw - linkSize, y, linkSize, linkSize,
                        () -> {
                            NpcGroups.Group g = NpcGroups.find(groupId);
                            return g != null && g.fill().linked;
                        },
                        on -> NpcGroups.updateFill(groupId, fl -> fl.linked = on)));
            }
            y += lay.th() + Theme.u(2);

            ModernNumberField[] sp = new ModernNumberField[2];
            if (line) {
                host.add(new ModernNumberField(cx, y, cw, sh, "X", 0xFFE5534B, f.spacingX,
                        v -> NpcGroups.updateFill(groupId, fl -> fl.spacingX = NpcGroups.clampSpacing(v)))
                        .framed().dragSpeed(0.05, 0.5).setDefault(2.0));
            } else {
                sp[0] = host.add(new ModernNumberField(cx, y, half, sh, "X", 0xFFE5534B, f.spacingX, v -> {
                    NpcGroups.setSpacing(groupId, 0, v);
                    syncSpacing(sp, groupId);
                }).framed().dragSpeed(0.05, 0.5).setDefault(2.0));
                sp[1] = host.add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh, "Z", 0xFF539BF5,
                        f.spacingZ, v -> {
                    NpcGroups.setSpacing(groupId, 1, v);
                    syncSpacing(sp, groupId);
                }).framed().dragSpeed(0.05, 0.5).setDefault(2.0));
            }
            y += sh + gap;
        }

        // 数: 線は1つ。四角は 横・縦。円は 数・半径
        labels.add(new Label(Tr.get(rect ? "cinema.ui.group.fill.count.rect"
                : circle ? "cinema.ui.group.fill.count.circle" : "cinema.ui.group.fill.count"),
                cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);

        int labelColor = Theme.TEXT_DIM;
        if (line) {
            host.add(new ModernNumberField(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.num"), labelColor, f.count,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.count = clampCount(v)))
                    .framed().integer().range(1, 40).dragSpeed(0.1, 1).setDefault(5));
        } else if (rect) {
            host.add(new ModernNumberField(cx, y, half, sh, Tr.get("cinema.ui.group.fill.w"), labelColor, f.count,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.count = clampCount(v)))
                    .framed().integer().range(1, 40).dragSpeed(0.1, 1).setDefault(5));
            host.add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh,
                    Tr.get("cinema.ui.group.fill.d"), labelColor, f.countZ,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.countZ = clampCount(v)))
                    .framed().integer().range(1, 40).dragSpeed(0.1, 1).setDefault(5));
        } else {
            host.add(new ModernNumberField(cx, y, half, sh, Tr.get("cinema.ui.group.fill.num"), labelColor, f.count,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.count = clampCount(v)))
                    .framed().integer().range(1, 40).dragSpeed(0.1, 1).setDefault(5));
            host.add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh,
                    Tr.get("cinema.ui.group.fill.radius"), labelColor, f.radius,
                    v -> NpcGroups.updateFill(groupId, fl -> fl.radius = Math.clamp(v, 0.5, 50)))
                    .framed().range(0.5, 50).dragSpeed(0.05, 0.5).setDefault(3.0));
        }
        y += sh + gap;

        // 出現のしきい値(%): スロットのうち、mob が出る割合
        labels.add(new Label(Tr.get("cinema.ui.group.fill.threshold"), cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);
        host.add(new ModernNumberField(cx, y, cw, sh, "", Theme.TEXT_DIM, f.threshold,
                v -> NpcGroups.updateFill(groupId, fl -> fl.threshold = Math.clamp((int) Math.round(v), 0, 100)))
                .framed().integer().range(0, 100).dragSpeed(0.5, 5).setDefault(100));
        y += sh + gap;

        // ズレ(X・Z): この範囲で、ランダムにずらす
        labels.add(new Label(Tr.get("cinema.ui.group.fill.jitter"), cx, y, Theme.TEXT_NOTE));
        y += lay.th() + Theme.u(2);
        host.add(new ModernNumberField(cx, y, half, sh, "X", 0xFFE5534B, f.jitterX,
                v -> NpcGroups.updateFill(groupId, fl -> fl.jitterX = Math.clamp(v, 0, 20)))
                .framed().range(0, 20).dragSpeed(0.02, 0.1).setDefault(0));
        host.add(new ModernNumberField(cx + half + gap, y, cw - half - gap, sh, "Z", 0xFF539BF5, f.jitterZ,
                v -> NpcGroups.updateFill(groupId, fl -> fl.jitterZ = Math.clamp(v, 0, 20)))
                .framed().range(0, 20).dragSpeed(0.02, 0.1).setDefault(0));
        y += sh + gap;

        if (!line) {   // 線には、中空がない
            host.add(new ModernCheckbox(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.hollow"), f.hollow,
                    on -> NpcGroups.updateFill(groupId, fl -> fl.hollow = on)));
            y += sh;
        }
        host.add(new ModernCheckbox(cx, y, cw, sh, Tr.get("cinema.ui.group.fill.snap"), f.snap, on -> {
            NpcGroups.updateFill(groupId, fl -> fl.snap = on);
            if (on) NpcManager.snapBase(groupId);
        }));
        y += sh + gap;   // 前回、この1行が抜けていて、次のボタンと重なっていた

        host.add(new ModernButton(cx, y, cw, lay.btnH(), Tr.get("cinema.ui.group.fill.shuffle"),
                ModernButton.Style.DEFAULT,
                () -> NpcGroups.updateFill(groupId,
                        fl -> fl.seed = java.util.concurrent.ThreadLocalRandom.current().nextLong())));
        y += lay.btnH() + gap;

        infoX = cx;
        infoY = y;   // 配置するスロットの数は、毎フレーム描く
        y += lay.th();
        cards.add(new int[] {top, y});
    }

    private static int clampCount(double v) {
        return Math.clamp((int) Math.round(v), 1, 40);
    }

    /** ロックで、もう一方の欄の値が変わったときの、表示の合わせ(作り直すと、ドラッグが切れるので、しない) */
    private static void syncSpacing(ModernNumberField[] fields, UUID groupId) {
        NpcGroups.Group g = NpcGroups.find(groupId);
        if (g == null) return;
        if (fields[0] != null) fields[0].setValueSilently(g.fill().spacingX);
        if (fields[1] != null) fields[1].setValueSilently(g.fill().spacingZ);
    }

    /** パネルの背景と、文字(ウィジェットの前に呼ぶ) */
    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.rightX(), lay.panelY(), lay.panelW(), lay.panelH());
        Theme.panel(g, backX, backY, backW, backH);   // 戻るボタンの背景

        NpcGroups.Group group = NpcGroups.find(id);
        GroupIcon.paint(g, iconX, iconY, iconSize, Theme.SECTION, group == null || group.isOpen());
        if (group != null) {   // 入力中の名前が、すぐ変わるように、毎回読む
            Theme.text(g, host.font(), Theme.fit(host.font(), group.displayName(), nameMaxW), nameX, nameY, Theme.TEXT);
        }

        int padV = Theme.u(2);
        int padH = Theme.u(3);
        for (int[] span : cards) {
            Theme.roundRect(g, x - padH, span[0] - padV, w + padH * 2, span[1] - span[0] + padV, Theme.SECTION_CARD);
        }
        for (Label l : labels) {
            Theme.text(g, host.font(), l.text(), l.x(), l.y(), l.color());
        }
        if (infoY >= 0 && group != null && group.mode() == NpcGroups.Mode.FILL) {
            Theme.text(g, host.font(), Theme.fit(host.font(),
                    Tr.get("cinema.ui.group.fill.info", NpcFill.count(id)), w), infoX, infoY, Theme.TEXT_DIM);
        }
    }
}