package net.kztmc.mc.cinema.ui.panel.left;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kztmc.mc.cinema.entity.ModelPartTree;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.PanelHost;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.PartSelection;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernList;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

// The parts list on the left with all parts of the selected NPC's model. The right panel edits the selected one.
public final class PartsPanel {
    private record Entry(String path, String label, int depth) {}

    private Layout lay;
    private PanelHost host;
    private ModernList<Entry> list;
    private double scroll;
    private int titleX, titleY;

    public void saveScroll() {
        if (list != null) scroll = list.getScroll();
    }

    public void build(Layout lay, PanelHost host, NpcData d) {
        this.lay = lay;
        this.host = host;
        list = null;

        int x = lay.leftX() + lay.pad();
        int w = lay.leftW() - lay.pad() * 2;
        int y = lay.panelY() + Theme.u(8);
        int bottom = lay.panelY() + lay.panelH() - lay.pad();

        titleX = x;
        titleY = y;
        y += lay.th() + Theme.u(5);

        // The part tree and the held items
        List<Entry> entries = new ArrayList<>();
        Entity live = NpcManager.entityOf(d.id());
        if (live != null) {
            for (ModelPartTree.Node n : ModelPartTree.of(live)) {
                entries.add(new Entry(n.path(), ModelPartTree.label(n.name()), n.depth()));
            }
            if (live instanceof LivingEntity living) {
                boolean rightHanded = living.getMainArm() == HumanoidArm.RIGHT;
                addItem(entries, PartEdits.ITEM_MAIN, rightHanded ? "right_arm" : "left_arm");
                addItem(entries, PartEdits.ITEM_OFF, rightHanded ? "left_arm" : "right_arm");
            }
        }

        int btnH = lay.btnH();
        list = new ModernList<>(x, y, w, bottom - y - btnH - lay.gap(), Tr.get("cinema.ui.parts.empty"),
                e -> "  ".repeat(e.depth()) + e.label(),
                e -> PartEdits.isEdited(d, e.path()) ? "●" : "",
                e -> e.path().equals(PartSelection.selected()),
                e -> {
                    PartSelection.select(e.path());
                    host.refresh();
                });
        list.setColor(e -> PartEdits.isEdited(d, e.path()) ? Theme.CHANGED : null);
        list.setItems(entries);
        list.setScroll(scroll);
        host.add(list);

        UUIDHolder.id = d.id();
        host.add(new ModernButton(x, bottom - btnH, w, btnH, Tr.get("cinema.ui.parts.reset_all"),
                ModernButton.Style.DEFAULT, () -> {
            NpcManager.get(UUIDHolder.id).ifPresent(cur -> NpcManager.replace(PartEdits.reset(cur, null)));
            host.refresh();
        }));
    }

    /** Held items go below the arm that holds them, or to the end if the model has no such arm */
    private static void addItem(List<Entry> entries, String item, String arm) {
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (!ModelPartTree.lastName(e.path()).equals(arm)) continue;
            int end = i + 1;
            while (end < entries.size() && entries.get(end).depth() > e.depth()) end++;   // After the children of the arm, such as sleeves
            entries.add(end, new Entry(item, ModelPartTree.label(item), e.depth() + 1));
            return;
        }
        entries.add(new Entry(item, ModelPartTree.label(item), 0));
    }

    // Call it before the widgets are drawn
    public void extractBackground(GuiGraphicsExtractor g) {
        Theme.panel(g, lay.leftX(), lay.panelY(), lay.leftW(), lay.panelH());
        Theme.text(g, host.font(), Tr.get("cinema.ui.parts.list"), titleX, titleY, Theme.ACCENT);
    }

    // Lets the buttons read the current NPC id
    private static final class UUIDHolder {
        static UUID id;
    }
}