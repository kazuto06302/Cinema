package net.kztmc.mc.cinema.ui.panel.inventory;

import net.minecraft.network.chat.Component;
import net.kztmc.mc.cinema.CinemaTools;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.npc.EquipmentRules;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentMenuScreen;
import net.kztmc.mc.cinema.ui.panel.right.ItemButton;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 標準のインベントリ画面(クリエイティブ含む)の左に重ねる、装備パネル。
 * アイテムを「つかんで」(カーソルについた状態)、スロットをクリックすると、そのスロットに入る。
 * 標準のスロットで押して、ここまでドラッグして離しても、離した場所のスロットに入る。
 * つかんでいなければ、クリックで外す。右クリックは、装飾(エンチャント光沢・トリム)。
 * 持ち物がそのまま内容物になるエンティティ(落下ブロック・額縁)は、メインハンドだけを出す。
 *
 * 重要: 標準の画面は、マウスを離したとき、位置がインベントリの枠の外なら、つかんでいるアイテムを投げる。
 * このパネルは枠の外にあるので、パネルの中のクリックと離しは、標準の画面に渡さない(handleClick / handleRelease)。
 */
public final class InventoryOverlay {
    private static final EquipmentSlot[] ORDER = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int COLS = 3;

    /** ドラッグして離したときに、スロットを当てるための領域 */
    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Screen host;
    private final Supplier<ItemStack> carried;
    private final List<AbstractWidget> own = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private int x, y, w, h, pad, statusY;
    private boolean hasNpc;
    private boolean pressInside;   // 押したのが、パネルの中か
    private String entityType = "";
    private String title = "";
    private String status = "";
    private long statusUntil;
    private boolean rebuild;

    private boolean isBlock;   // ブロックのNPC(メインハンドのスロットに、ブロックを入れる)

    private boolean noEquipment;   // 装備欄のないエンティティ(equipment が none)

    public InventoryOverlay(Screen host, Supplier<ItemStack> carried) {
        this.host = host;
        this.carried = carried;
    }

    /** 画面の再構築が必要か(装備が変わって、アイコンを更新するとき)。画面が描画の頭で確認する */
    public boolean consumeRebuild() {
        boolean r = rebuild;
        rebuild = false;
        return r;
    }

    /**
     * @param inventoryLeft インベントリ本体の左端のx
     * @param top           インベントリ本体の上端のy
     */
    public void init(int inventoryLeft, int top, Consumer<AbstractWidget> add) {
        own.clear();
        hits.clear();
        Consumer<AbstractWidget> register = widget -> {
            own.add(widget);
            add.accept(widget);
        };

        pad = Math.max(3, Theme.u(6));
        int gap = Math.max(1, Theme.u(3));
        int th = Theme.textH();
        int btn = Math.max(Theme.u(26), 26);
        int btnH = Math.max(th + 3, Theme.u(14));

        // カメラには装備欄がないので、選んでいないのと同じ扱い
        Optional<NpcData> selected = NpcManager.selectedData().filter(n -> !NpcData.CAMERA.equals(n.kind()) && !NpcData.PARTICLE.equals(n.kind()) && !NpcData.IMAGE.equals(n.kind()) && !NpcData.MODEL.equals(n.kind()) && !NpcData.GUI.equals(n.kind()) && !NpcData.CRACK.equals(n.kind()));
        hasNpc = selected.isPresent();

        // スロット: 装備欄の形(entities.csv の equipment 列)で決まる
        EquipmentSlot[] slots = ORDER;
        EntityProfile profile = null;
        NpcData d = null;
        noEquipment = false;
        isBlock = false;
        if (hasNpc) {
            d = selected.get();
            entityType = d.entityType();
            profile = EntityProfiles.of(entityType);
            isBlock = NpcData.BLOCK.equals(d.kind());
            slots = isBlock ? new EquipmentSlot[] {EquipmentSlot.MAINHAND}
                    : switch (profile.equipmentMode()) {
                case MAIN -> new EquipmentSlot[] {EquipmentSlot.MAINHAND};
                case NONE -> new EquipmentSlot[0];
                case ANIMAL -> {   // 馬・豚・狼など: 動物ごとの、1〜2個のスロット(一覧にないモブは、6スロット)
                    EquipmentSlot[] animal = net.kztmc.mc.cinema.entity.AnimalSlots.keys(entityType);
                    yield animal != null ? animal : ORDER;
                }
                default -> ORDER;
            };
            noEquipment = slots.length == 0;
        }

        // 枠の幅は、スロットの数に合わせる(文字が入る最低の幅は残す)。スロットが0個でも、列は1以上にする
        int cols = Math.clamp(slots.length, 1, COLS);
        int gridW = btn * cols + gap * (cols - 1);
        w = Math.max(gridW + pad * 2, Theme.u(110));
        x = Math.max(Theme.u(6), inventoryLeft - w - Theme.u(8));
        y = top;

        if (!hasNpc) {
            h = pad * 2 + th * 2;
            return;
        }
        UUID id = d.id();
        boolean animalGear = profile.hasAnimalGear();
        title = NpcNames.of(d);

        int gx = x + (w - gridW) / 2;   // スロットの格子は、枠の中央に置く
        int cy = y + pad + th + Theme.u(5);
        for (int i = 0; i < slots.length; i++) {
            EquipmentSlot slot = slots[i];
            int bx = gx + (i % cols) * (btn + gap);
            int by = cy + (i / cols) * (btn + gap);
            ItemStack stack = EquipmentEdit.stackOf(d, slot);
            String label = isBlock ? Tr.get("cinema.ui.right.block")
                    : profile.isMainHandOnly() && slot == EquipmentSlot.MAINHAND
                    ? profile.heldItemLabelOrDefault()
                    : EquipmentEdit.label(entityType, slot, animalGear);
            ItemButton button = new ItemButton(bx, by, btn, btn, stack,
                    isBlock ? new ItemStack(Items.CHEST) : EquipmentEdit.ghostOf(entityType, slot),
                    b -> onSlot(id, slot, animalGear, label, b));
            button.tip(stack.isEmpty() ? label : label + ": " + stack.getHoverName().getString());
            register.accept(button);
            hits.add(new Hit(bx, by, btn, btn, () -> onSlot(id, slot, animalGear, label, 0)));
        }

        int slotRows = (slots.length + cols - 1) / cols;
        int by = cy + slotRows * (btn + gap);
        int bw = w - pad * 2;
        if (slots.length > 1) {   // スロットが2つ以上のときだけ、「すべて外す」(1つなら、スロットを押して外せる)
            register.accept(new ModernButton(x + pad, by, bw, btnH, Tr.get("cinema.ui.inv.clearall"),
                    ModernButton.Style.DEFAULT, () -> {
                for (EquipmentSlot s : EquipmentEdit.SLOTS) EquipmentEdit.set(id, s, ItemStack.EMPTY);
                rebuild = true;
            }));
            by += btnH + gap;
        }
        register.accept(new ModernButton(x + pad, by, bw, btnH, Tr.get("cinema.ui.inv.back"),
                ModernButton.Style.PRIMARY, host::onClose));

        statusY = by + btnH + gap;
        h = statusY - y + (th + 2) * 4 + pad;   // メッセージ用に4行ぶん
    }

    // ---- マウス: パネルの中のクリックと離しは、標準の画面に渡さない ----

    public boolean contains(double mx, double my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** 画面の mouseClicked の先頭で呼ぶ。true なら、画面は何もせずに true を返す */
    public boolean handleClick(MouseButtonEvent event, boolean doubleClick) {
        if (!contains(event.x(), event.y())) {
            pressInside = false;
            return false;
        }
        pressInside = true;
        for (AbstractWidget widget : own) {
            if (widget.mouseClicked(event, doubleClick)) break;
        }
        return true;   // ボタンの隙間でも、標準に渡さない(標準は「枠の外」とみなして、つかんだアイテムを投げる)
    }

    /** 画面の mouseReleased の先頭で呼ぶ。true なら、画面は何もせずに true を返す */
    public boolean handleRelease(MouseButtonEvent event) {
        boolean inside = contains(event.x(), event.y());
        if (inside && !pressInside && Theme.isClick(event.button())) {
            // 標準のスロットで押して、ここまでドラッグして離した: 離した場所のスロットに入れる
            for (Hit hit : hits) {
                if (hit.contains(event.x(), event.y())) {
                    hit.action().run();
                    break;
                }
            }
        }
        pressInside = false;
        return inside;
    }

    // ---- スロットの操作 ----

    private void onSlot(UUID id, EquipmentSlot slot, boolean animalGear, String label, int button) {
        ItemStack current = NpcManager.get(id).map(cur -> EquipmentEdit.stackOf(cur, slot)).orElse(ItemStack.EMPTY);

        if (button == 1) {   // 右クリック: 装飾(ItemButton 独自の番号: 0 = 左、1 = 右。マウスのボタン番号ではない)
            if (current.isEmpty()) {
                say(Tr.get("cinema.ui.inv.empty", label));
                return;
            }
            Minecraft.getInstance().gui.setScreen(new EquipmentMenuScreen(host, label,
                    () -> NpcManager.get(id).map(cur -> EquipmentEdit.stackOf(cur, slot)).orElse(ItemStack.EMPTY),
                    s -> EquipmentEdit.set(id, slot, s)));
            return;
        }

        ItemStack in = carried.get();
        if (!in.isEmpty()) {   // つかんでいれば、入れる(合わないアイテムは、入れない)
            boolean ok = Modifiers.shift()   // Shift を押しながらなら、本来入らないアイテムも入れられる
                    || (isBlock ? in.getItem() instanceof BlockItem
                    : EquipmentRules.accepts(entityType, slot, in, animalGear, EntityProfiles.of(entityType)));
            if (!ok) {
                say(Tr.get("cinema.ui.inv.reject", label, in.getHoverName().getString()));
                return;
            }
            EquipmentEdit.set(id, slot, in.copy());
            UiSounds.equip();
            rebuild = true;
        } else if (!current.isEmpty()) {   // つかんでいなければ、外す
            EquipmentEdit.set(id, slot, ItemStack.EMPTY);
            UiSounds.unequip();
            rebuild = true;
        } else {
            say(Tr.get("cinema.ui.inv.grab"));
        }
    }

    private void say(String text) {
        status = text;
        statusUntil = System.currentTimeMillis() + 4000;
        UiSounds.deny();
    }

    /** 標準の描画の前に呼ぶ(パネルの背景と文字。ボタンは、画面のウィジェットとして描かれる) */
    public void extractBefore(GuiGraphicsExtractor g, Font font) {
        Theme.panel(g, x, y, w, h);
        if (!hasNpc) {
            Theme.text(g, font, Tr.get("cinema.ui.inv.pick"), x + pad, y + pad, Theme.TEXT_DIM);
            return;
        }
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.inv.target", title), w - pad * 2), x + pad, y + pad, Theme.TEXT);

        boolean showStatus = System.currentTimeMillis() < statusUntil;
        int ly = statusY;
        if (!showStatus && !noEquipment) {   // 操作の説明: クリックの画像で、短く(3行)
            for (int i = 1; i <= 3; i++) {
                Component line = Component.translatable("cinema.ui.inv.hint." + i,
                        CinemaTools.clickIcon('\uE000'), CinemaTools.clickIcon('\uE001'), CinemaTools.clickIcon('\uE002'));
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate((float) (x + pad), (float) ly);
                pose.scale(Theme.fontScale(), Theme.fontScale());
                g.text(font, line, 0, 0, Theme.TEXT_DIM, Theme.TEXT_SHADOW);
                pose.popMatrix();
                ly += Theme.textH() + 2;
            }
            return;
        }
        String text = showStatus ? status : Tr.get("cinema.ui.inv.noslot");
        int color = showStatus ? 0xFFE5A04B : Theme.TEXT_DIM;
        for (String line : wrap(font, text, w - pad * 2)) {
            Theme.text(g, font, line, x + pad, ly, color);
            ly += Theme.textH() + 2;
        }
    }

    private static List<String> wrap(Font font, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            line.append(text.charAt(i));
            if (Theme.textWidth(font, line.toString()) > maxWidth && line.length() > 1) {
                char last = line.charAt(line.length() - 1);
                line.setLength(line.length() - 1);
                lines.add(line.toString());
                line = new StringBuilder().append(last);
            }
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }
}