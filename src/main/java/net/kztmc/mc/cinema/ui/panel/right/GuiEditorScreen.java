package net.kztmc.mc.cinema.ui.panel.right;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kztmc.mc.cinema.npc.GuiNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * GUI画面NPCの、アイテム・文字の編集画面。バニラのインベントリのように、アイテムを持って、スロットに置く。
 *   左: アイテムの一覧(検索つき)。クリックで持つ。
 *   右: GUIの画像。スロットは画像から自動で見つける。クリックで置く・取る(持ったままなら、続けて置ける)。
 *   右クリック: 置いたアイテムを消す(何もなければ、持っているアイテムを手放す)。
 *   ホイール: 持っているアイテムの個数。
 *   「+文字」: 次にクリックした位置に、文字を置く。文字は、ドラッグで動かせる。
 * 変更は、すぐ保存される。
 */
public class GuiEditorScreen extends Screen {
    private final Screen parent;
    private final UUID npcId;

    private String heldId;          // 持っているアイテム(なければ null)
    private int heldCount = 1;
    private boolean lifted;         // ボタンを押して持ち上げた直後(離したときに、置く)
    private boolean moved;          // 持ち上げてから、動かしたか
    private double pressX, pressY;
    private int dragIndex = -1;     // ドラッグ中の文字
    private double dragDx, dragDy;

    // 画面の配置
    private int palX, palY, palW, palH, cell, cols;
    private int viewX, viewY, viewW, viewH;
    private float k;                // 画像の1ピクセルの、画面での大きさ
    private int x0, y0;             // 画像の左上(画面)
    private int rw, rh;
    private int paletteScroll;      // 一覧の、先頭の行

    private ModernTextField search;
    private String query = "";

    private static List<Item> allItems;
    private static List<String> allIds;
    private static final Map<Item, String> NAMES = new HashMap<>();
    private List<Item> shown = List.of();

    public GuiEditorScreen(Screen parent, UUID npcId) {
        super(Component.literal(Tr.get("cinema.ui.gui.editor")));
        this.parent = parent;
        this.npcId = npcId;
        loadItems();
        filter();
    }

    private static void loadItems() {
        if (allItems != null) return;
        List<Item> items = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            items.add(item);
            ids.add(BuiltInRegistries.ITEM.getKey(item).toString());
        }
        allItems = items;
        allIds = ids;
    }

    private void filter() {
        String q = query.strip().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            shown = allItems;
        } else {
            List<Item> out = new ArrayList<>();
            for (int i = 0; i < allItems.size(); i++) {
                Item item = allItems.get(i);
                String name = NAMES.computeIfAbsent(item, it -> new ItemStack(it).getHoverName().getString().toLowerCase(Locale.ROOT));
                if (allIds.get(i).contains(q) || name.contains(q)) out.add(item);
            }
            shown = out;
        }
        paletteScroll = 0;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void added() {
        UiSounds.open();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    private NpcData data() {
        return NpcManager.get(npcId).orElse(null);
    }

    private List<GuiNpc.Entry> entries() {
        return new ArrayList<>(GuiNpc.entries(npcId));
    }

    private void save(List<GuiNpc.Entry> list) {
        GuiNpc.setEntries(npcId, list);
    }

    private GuiNpc.Entry selectedText() {
        int sel = GuiNpc.selected(npcId);
        if (sel < 0) return null;
        GuiNpc.Entry e = GuiNpc.entries(npcId).get(sel);
        return e.item() ? null : e;
    }

    // ---- 配置 ----

    @Override
    protected void init() {
        int m = Math.max(3, Theme.u(6));
        int gap = Math.max(1, Theme.u(3));
        int btnH = Math.max(Theme.u(18), 18);
        int barH = btnH + m;

        palW = Math.max(Theme.u(120), Math.min(Theme.u(160), width / 4));
        palX = m;
        search = new ModernTextField(palX, m, palW, btnH);
        search.setHint(Tr.get("cinema.ui.gui.search"));
        search.setMaxLength(40);
        search.setValue(query);
        search.setOnChange(s -> {
            query = s;
            filter();
        });
        addRenderableWidget(search);
        palY = m + btnH + gap;
        palH = height - palY - barH - m;
        cell = Math.max(18, Theme.u(18));
        cols = Math.max(1, palW / cell);

        viewX = palX + palW + m;
        viewY = m;
        viewW = width - viewX - m;
        viewH = height - barH - m * 2;

        NpcData d = data();
        rw = d == null ? 176 : GuiNpc.regionW(d);
        rh = d == null ? 166 : GuiNpc.regionH(d);
        k = Math.max(0.5f, Math.min((float) (viewW - 4) / rw, (float) (viewH - 4) / rh) * 0.75f);   // 余白を多めに、小さめに出す
        x0 = viewX + (int) ((viewW - rw * k) / 2);
        y0 = viewY + (int) ((viewH - rh * k) / 2);

        // 下の帯: 文字の追加・文字の編集・閉じる
        int by = height - btnH - m;
        int bx = m;
        int addW = Theme.u(64);
        addRenderableWidget(new ModernButton(bx, by, addW, btnH, Tr.get("cinema.ui.gui.add_text"),
                ModernButton.Style.DEFAULT, this::addText));
        bx += addW + gap;
        int closeW = Theme.u(56);
        addRenderableWidget(new ModernButton(width - m - closeW, by, closeW, btnH, Tr.get("cinema.ui.settings.close"),
                ModernButton.Style.PRIMARY, this::onClose));

        GuiNpc.Entry text = selectedText();
        if (text != null) {
            int delW = Theme.u(48);
            int colorW = Theme.u(54);
            String[] labels = {Tr.get("cinema.ui.gui.pos.title"), Tr.get("cinema.ui.gui.pos.inventory"), Tr.get("cinema.ui.gui.pos.center")};
            int[] presetWs = new int[3];
            int presetSum = 0;
            for (int i = 0; i < 3; i++) {
                presetWs[i] = Math.max(Theme.u(42), font.width(labels[i]) + Theme.u(14));   // 文字が入り切る幅
                presetSum += presetWs[i] + gap;
            }
            int textW = Math.max(Theme.u(60), width - m - closeW - gap - delW - gap - colorW - gap - presetSum - bx);
            ModernTextField field = new ModernTextField(bx, by, textW, btnH);
            field.setHint(Tr.get("cinema.ui.gui.text_hint"));
            field.setMaxLength(120);
            field.setValue(text.text());
            field.setOnChange(s -> updateSelected(e -> e.withText(s)));
            addRenderableWidget(field);
            bx += textW + gap;
            ModernTextField color = new ModernTextField(bx, by, colorW, btnH);
            color.setHint(Tr.get("cinema.ui.gui.color_hint"));
            color.setMaxLength(7);
            color.setValue(text.color());
            color.setOnChange(s -> updateSelected(e -> e.withColor(s.strip())));
            addRenderableWidget(color);
            bx += colorW + gap;
            // おすすめの位置: 左上(タイトル)、持ち物のラベル、上の中央
            String[] kinds = {"title", "inventory", "center"};
            for (int i = 0; i < 3; i++) {
                int presetW = presetWs[i];
                String kind = kinds[i];
                addRenderableWidget(new ModernButton(bx, by, presetW, btnH, labels[i], ModernButton.Style.GHOST, () -> {
                    moveSelectedTo(kind);
                    UiSounds.click();
                }).setTooltip(Tr.get("cinema.ui.gui.pos.tip")));
                bx += presetW + gap;
            }
            addRenderableWidget(new ModernButton(bx, by, delW, btnH, Tr.get("cinema.ui.gui.remove"), ModernButton.Style.DEFAULT, () -> {
                int sel = GuiNpc.selected(npcId);
                List<GuiNpc.Entry> list = entries();
                if (sel >= 0 && sel < list.size()) {
                    list.remove(sel);
                    save(list);
                    GuiNpc.select(npcId, Math.max(0, sel - 1));
                    rebuildWidgets();
                }
            }));
        }
    }

    /** 文字を、先に置く。おすすめの位置(左上のタイトル)に出して、選んだ状態にする。あとから、動かしたり、位置を選び直したりできる */
    private void addText() {
        List<GuiNpc.Entry> list = entries();
        // すでに左上に文字があれば、少し下にずらして、重ならないようにする
        int y = 6;
        for (GuiNpc.Entry e : list) {
            if (!e.item() && e.x() == 8 && e.y() == y) y += 12;
        }
        list.add(new GuiNpc.Entry(false, 8, y, "", 1, GuiNpc.DEFAULT_TEXT_COLOR, Tr.get("cinema.ui.gui.new_text")));
        save(list);
        GuiNpc.select(npcId, list.size() - 1);
        UiSounds.click();
        rebuildWidgets();
    }

    /** 選んでいる文字を、おすすめの位置へ動かす */
    private void moveSelectedTo(String kind) {
        int w = font.width(selectedText() == null ? "" : selectedText().text());
        switch (kind) {
            case "title" -> updateSelected(e -> e.at(8, 6));                      // 左上(バニラのタイトルの位置)
            case "inventory" -> updateSelected(e -> e.at(8, rh - 94));            // 「持ち物」のラベルの位置(バニラと同じ)
            default -> updateSelected(e -> e.at((rw - w) / 2, 6));                // 上の中央
        }
    }

    private void updateSelected(java.util.function.UnaryOperator<GuiNpc.Entry> fn) {
        int sel = GuiNpc.selected(npcId);
        List<GuiNpc.Entry> list = entries();
        if (sel < 0 || sel >= list.size()) return;
        list.set(sel, fn.apply(list.get(sel)));
        save(list);
    }

    // ---- 描画 ----

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Theme.fill(g, 0, 0, width, height, 0x99000000);
        Theme.panel(g, palX - 2, palY - 2, palW + 4, palH + 4);
        Theme.panel(g, viewX, viewY, viewW, viewH);
    }

    private ItemStack heldStack() {
        return heldId == null ? ItemStack.EMPTY : GuiNpc.stackOf(GuiNpc.Entry.newItem().withId(heldId).withCount(heldCount));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        NpcData d = data();
        if (d == null) return;
        ItemStack tooltip = ItemStack.EMPTY;

        // 一覧
        int rows = Math.max(1, palH / cell);
        int maxScroll = Math.max(0, (shown.size() + cols - 1) / cols - rows);
        paletteScroll = Math.clamp(paletteScroll, 0, maxScroll);
        g.enableScissor(palX, palY, palX + palW, palY + palH);
        for (int i = 0; i < rows * cols; i++) {
            int index = paletteScroll * cols + i;
            if (index >= shown.size()) break;
            int cx = palX + (i % cols) * cell;
            int cy = palY + (i / cols) * cell;
            boolean hover = mouseX >= cx && mouseX < cx + cell && mouseY >= cy && mouseY < cy + cell
                    && mouseY < palY + palH;
            if (hover) Theme.fill(g, cx, cy, cx + cell, cy + cell, 0x55FFFFFF);
            ItemStack stack = new ItemStack(shown.get(index));
            if (heldId != null && heldId.equals(allIdOf(shown.get(index)))) Theme.outline(g, cx, cy, cell, cell, Theme.SELECTED);
            g.item(stack, cx + (cell - 16) / 2, cy + (cell - 16) / 2);
            if (hover) tooltip = stack;
        }
        g.disableScissor();

        // GUIの画像と、置いたもの
        String ref = d.entityType();
        Identifier tex = GuiNpc.textureId(ref);
        int[] size = GuiNpc.textureSize(ref);
        if (tex == null || size == null) {
            Theme.textCentered(g, font, Tr.get("cinema.ui.gui.failed"), viewX + viewW / 2, viewY + viewH / 2, 0xFFFF6B6B);
        } else {
            g.enableScissor(viewX, viewY, viewX + viewW, viewY + viewH);
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate((float) x0, (float) y0);
            pose.scale(k, k);
            g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0f, 0f, rw, rh, rw, rh, size[0], size[1]);

            double gx = (mouseX - x0) / k;
            double gy = (mouseY - y0) / k;
            int[] slot = slotAt(ref, gx, gy);
            if (slot != null) Theme.fill(g, slot[0], slot[1], slot[0] + 16, slot[1] + 16, 0x80FFFFFF);

            List<GuiNpc.Entry> list = GuiNpc.entries(npcId);
            int sel = GuiNpc.selected(npcId);
            for (int i = 0; i < list.size(); i++) {
                GuiNpc.Entry e = list.get(i);
                if (e.item()) {
                    ItemStack stack = GuiNpc.stackOf(e);
                    if (stack.isEmpty()) continue;
                    g.item(stack, e.x(), e.y());
                    g.itemDecorations(font, stack, e.x(), e.y());
                } else {
                    int color = 0xFF000000 | parseColor(e.color());
                    g.text(font, e.text(), e.x(), e.y(), color, false);
                    if (i == sel) Theme.outline(g, e.x() - 1, e.y() - 1, font.width(e.text()) + 2, 10, Theme.SELECTED);
                }
            }
            pose.popMatrix();
            g.disableScissor();

            // 持っていないときに、置いたアイテムの上にいたら、名前を出す
            if (heldId == null) {
                int hit = entryAt(list, gx, gy);
                if (hit >= 0 && list.get(hit).item()) tooltip = GuiNpc.stackOf(list.get(hit));
            }
        }

        // 持っているアイテム(カーソルについてくる)
        ItemStack held = heldStack();
        if (!held.isEmpty()) {
            g.item(held, mouseX - 8, mouseY - 8);
            g.itemDecorations(font, held, mouseX - 8, mouseY - 8);
        } else if (!tooltip.isEmpty()) {
            g.setTooltipForNextFrame(font, tooltip, mouseX, mouseY);
        }

        // 案内
        String hint = Tr.get("cinema.ui.gui.hint");
        int lineH = Math.max(Theme.textH(), net.kztmc.mc.cinema.ui.widget.Tooltips.iconSize()) + Theme.u(3);
        int hintW = net.kztmc.mc.cinema.ui.widget.Tooltips.lineWidth(font, hint) + Theme.u(8);
        int hintX = viewX + 3;
        int hintY = viewY + viewH - lineH - 3;
        Theme.fill(g, hintX, hintY, hintX + hintW, hintY + lineH, 0x99000000);
        net.kztmc.mc.cinema.ui.widget.Tooltips.drawLine(g, font, hint, hintX + Theme.u(4), hintY, lineH);
    }

    private static String allIdOf(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static int parseColor(String hex) {
        try {
            return Integer.parseInt(hex.strip().replace("#", ""), 16) & 0xFFFFFF;
        } catch (NumberFormatException ex) {
            return 0x404040;
        }
    }

    // ---- 当たり判定(画像の座標) ----

    private int[] slotAt(String ref, double gx, double gy) {
        for (int[] s : GuiNpc.slots(ref, rw, rh)) {
            if (gx >= s[0] - 1 && gx < s[0] + 17 && gy >= s[1] - 1 && gy < s[1] + 17) return s;
        }
        return null;
    }

    private int entryAt(List<GuiNpc.Entry> list, double gx, double gy) {
        for (int i = list.size() - 1; i >= 0; i--) {
            GuiNpc.Entry e = list.get(i);
            int w = e.item() ? 16 : Math.max(4, font.width(e.text()));
            int h = e.item() ? 16 : 9;
            if (gx >= e.x() && gx < e.x() + w && gy >= e.y() && gy < e.y() + h) return i;
        }
        return -1;
    }

    private boolean inView(double mx, double my) {
        return mx >= viewX && mx < viewX + viewW && my >= viewY && my < viewY + viewH;
    }

    private boolean inPalette(double mx, double my) {
        return mx >= palX && mx < palX + palW && my >= palY && my < palY + palH;
    }

    // ---- 入力 ----

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        double mx = event.x();
        double my = event.y();
        // このプロジェクトでは、右クリックはボタン番号 2・3(左は 0・1)。必ず Theme の判定を使う
        boolean right = Theme.isRightClick(event.button());
        if (!right && !Theme.isClick(event.button())) return false;
        NpcData d = data();
        if (d == null) return false;

        if (inPalette(mx, my)) {
            if (right) {
                heldId = null;
                return true;
            }
            if (heldId != null) {   // 何か持っているときに、一覧をクリック: ドロップ(捨てる)
                heldId = null;
                UiSounds.click();
                return true;
            }
            int col = (int) ((mx - palX) / cell);
            int row = (int) ((my - palY) / cell);
            int index = (paletteScroll + row) * cols + col;
            if (col < cols && index >= 0 && index < shown.size()) {
                String id = allIdOf(shown.get(index));
                if (!id.equals(heldId)) heldCount = 1;
                heldId = id;
                beginLift(mx, my);
                UiSounds.click();
            }
            return true;
        }
        if (!inView(mx, my)) return false;

        double gx = (mx - x0) / k;
        double gy = (my - y0) / k;
        if (gx < 0 || gy < 0 || gx >= rw || gy >= rh) return true;
        List<GuiNpc.Entry> list = entries();
        int hit = entryAt(list, gx, gy);

        if (right || (hit >= 0 && event.hasShiftDown())) {   // 右クリック・Shiftクリック: 消す
            if (hit >= 0) {
                list.remove(hit);
                save(list);
                UiSounds.click();
                rebuildWidgets();
            } else {
                heldId = null;
            }
            return true;
        }

        if (hit >= 0) {
            GuiNpc.Entry e = list.get(hit);
            if (!e.item()) {   // 文字: 選んで、ドラッグで動かせる
                GuiNpc.select(npcId, hit);
                dragIndex = hit;
                dragDx = gx - e.x();
                dragDy = gy - e.y();
                rebuildWidgets();
            } else if (heldId != null) {   // 持っているものと、置いてあるものを入れ替える(マイクラと同じ)
                String oldId = e.id();
                int oldCount = e.count();
                list.set(hit, e.withId(heldId).withCount(heldCount));
                save(list);
                heldId = oldId;
                heldCount = oldCount;
                UiSounds.click();
            } else {   // 手に取る
                heldId = e.id();
                heldCount = e.count();
                list.remove(hit);
                save(list);
                beginLift(mx, my);   // 持ち上げ: ドラッグして離した位置に置ける
                UiSounds.click();
                rebuildWidgets();
            }
            return true;
        }

        if (heldId == null) return true;
        placeHeld(list, d, gx, gy);
        heldId = null;   // 置いたら、手は空になる(複製はしない)
        UiSounds.click();
        return true;
    }

    private long lastScrollSound;

    /** ホイールで個数を変えたときの音(回しつづけても、うるさくならないように、間隔をあける) */
    private void scrollSound() {
        long now = System.currentTimeMillis();
        if (now - lastScrollSound < 60) return;
        lastScrollSound = now;
        UiSounds.tab();
    }

    private void beginLift(double mx, double my) {
        lifted = true;
        moved = false;
        pressX = mx;
        pressY = my;
    }

    /** 持っているアイテムを、その位置に置く(スロットの上なら、スロットに合わせる) */
    private void placeHeld(List<GuiNpc.Entry> list, NpcData d, double gx, double gy) {
        int[] slot = slotAt(d.entityType(), gx, gy);
        int px = slot != null ? slot[0] : (int) Math.round(gx - 8);
        int py = slot != null ? slot[1] : (int) Math.round(gy - 8);
        list.add(GuiNpc.Entry.newItem().withId(heldId).withCount(heldCount).at(px, py));
        save(list);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (lifted) {
            if (Math.abs(event.x() - pressX) + Math.abs(event.y() - pressY) > 4) moved = true;
            return true;
        }
        if (dragIndex >= 0) {
            List<GuiNpc.Entry> list = entries();
            if (dragIndex < list.size()) {
                double gx = (event.x() - x0) / k;
                double gy = (event.y() - y0) / k;
                list.set(dragIndex, list.get(dragIndex).at((int) Math.round(gx - dragDx), (int) Math.round(gy - dragDy)));
                save(list);
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragIndex = -1;
        if (lifted) {
            lifted = false;
            if (moved && heldId != null) {   // ドラッグして離した: その位置に置く(画像の外なら、捨てる)
                NpcData d = data();
                double gx = (event.x() - x0) / k;
                double gy = (event.y() - y0) / k;
                if (d != null && inView(event.x(), event.y()) && gx >= 0 && gy >= 0 && gx < rw && gy < rh) {
                    placeHeld(entries(), d, gx, gy);
                    UiSounds.click();
                }
                heldId = null;
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (inPalette(mx, my)) {
            paletteScroll -= (int) Math.signum(scrollY);
            return true;
        }
        if (inView(mx, my)) {
            int step = (int) Math.signum(scrollY);
            // 置いてあるアイテムの上なら、そのアイテムの個数(持ち上げなくても変えられる)
            double gx = (mx - x0) / k;
            double gy = (my - y0) / k;
            List<GuiNpc.Entry> list = entries();
            int hit = entryAt(list, gx, gy);
            if (hit >= 0 && list.get(hit).item()) {
                GuiNpc.Entry e = list.get(hit);
                int next = Math.clamp(e.count() + step, 1, 99);
                if (next != e.count()) {
                    list.set(hit, e.withCount(next));
                    save(list);
                    scrollSound();
                }
                return true;
            }
            if (heldId != null) {
                int next = Math.clamp(heldCount + step, 1, 99);
                if (next != heldCount) {
                    heldCount = next;
                    scrollSound();
                }
                return true;
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }
}
