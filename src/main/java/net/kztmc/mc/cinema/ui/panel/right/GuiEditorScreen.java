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
    private long pressTime;         // 持ち上げた時刻(素早いクリックを、ドラッグと間違えないため)
    private double pressX, pressY;
    private int dragIndex = -1;     // ドラッグ中の文字
    private double dragDx, dragDy;

    // 画面の配置
    private int palX, palY, palW, palH, cell, cols;
    private int viewX, viewY, viewW, viewH;
    private int txtX, txtW, listY, listH, rowH;   // 文字の一覧(アイテム一覧の右)
    private int textScroll;
    private int posLabelY = -1;   // 「おすすめの位置」の見出し(文字を選んでいるとき)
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
        List<GuiNpc.Entry> all = GuiNpc.entries(npcId);
        if (sel < 0 || sel >= all.size()) return null;
        GuiNpc.Entry e = all.get(sel);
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

        // 文字の一覧(アイテム一覧の右): 上に「+文字」、真ん中に一覧、下に選んだ文字の編集
        txtX = palX + palW + m;
        txtW = palW;
        rowH = Math.max(font.lineHeight + 4, Theme.u(14));
        addRenderableWidget(new ModernButton(txtX, m, txtW, btnH, Tr.get("cinema.ui.gui.add_text"),
                ModernButton.Style.PRIMARY, this::addText));

        viewX = txtX + txtW + m;
        viewY = m;
        viewW = width - viewX - m;
        viewH = height - barH - m * 2;

        NpcData d = data();
        rw = d == null ? 176 : GuiNpc.regionW(d);
        rh = d == null ? 166 : GuiNpc.regionH(d);
        k = Math.max(0.5f, Math.min((float) (viewW - 4) / rw, (float) (viewH - 4) / rh) * 0.75f);   // 余白を多めに、小さめに出す
        x0 = viewX + (int) ((viewW - rw * k) / 2);
        y0 = viewY + (int) ((viewH - rh * k) / 2);

        // 下の帯: 閉じる
        int by = height - btnH - m;
        int closeW = Theme.u(56);
        addRenderableWidget(new ModernButton(width - m - closeW, by, closeW, btnH, Tr.get("cinema.ui.settings.close"),
                ModernButton.Style.PRIMARY, this::onClose));

        posLabelY = -1;
        int pb = palY + palH;   // 一覧の下端
        listY = palY;
        GuiNpc.Entry text = selectedText();
        if (text == null) {
            listH = Math.max(rowH, pb - listY - font.lineHeight - gap * 2);
            return;
        }
        int step = btnH + gap;
        int labelH = font.lineHeight + gap;
        int editH = step * 2 + labelH + step * 4 - gap;
        int ey = pb - editH;
        listH = Math.max(rowH, ey - gap - listY);

        ModernTextField field = new ModernTextField(txtX, ey, txtW, btnH);
        field.setHint(Tr.get("cinema.ui.gui.text_hint"));
        field.setMaxLength(120);
        field.setValue(text.text());
        field.setOnChange(s -> updateSelected(e -> e.withText(s)));
        addRenderableWidget(field);

        int colorW = (txtW - gap) * 3 / 5;
        ModernTextField color = new ModernTextField(txtX, ey + step, colorW, btnH);
        color.setHint(Tr.get("cinema.ui.gui.color_hint"));
        color.setMaxLength(7);
        color.setValue(text.color());
        color.setOnChange(s -> updateSelected(e -> e.withColor(s.strip())));
        addRenderableWidget(color);
        addRenderableWidget(new ModernButton(txtX + colorW + gap, ey + step, txtW - colorW - gap, btnH, Tr.get("cinema.ui.gui.remove"),
                ModernButton.Style.DEFAULT, () -> {
                    int sel = GuiNpc.selected(npcId);
                    List<GuiNpc.Entry> list = entries();
                    if (sel >= 0 && sel < list.size()) {
                        list.remove(sel);
                        save(list);
                        GuiNpc.select(npcId, -1);
                        UiSounds.click();
                        rebuildWidgets();
                    }
                }));

        // おすすめの位置: 左上(タイトル)、持ち物のラベル、上の中央
        posLabelY = ey + step * 2;
        String[] kinds = {"title", "inventory", "crafting", "center"};
        String[] labels = {Tr.get("cinema.ui.gui.pos.title"), Tr.get("cinema.ui.gui.pos.inventory"), Tr.get("cinema.ui.gui.pos.crafting"),
                Tr.get("cinema.ui.gui.pos.center")};
        for (int i = 0; i < 4; i++) {
            String kind = kinds[i];
            addRenderableWidget(new ModernButton(txtX, posLabelY + labelH + i * step, txtW, btnH, labels[i], ModernButton.Style.GHOST, () -> {
                moveSelectedTo(kind);
                UiSounds.click();
            }).setTooltip(Tr.get("cinema.ui.gui.pos.tip")));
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
            case "crafting" -> updateSelected(e -> e.at(97, 8));                  // インベントリの「クラフト」の文字の位置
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
        Theme.panel(g, txtX - 2, listY - 2, txtW + 4, listH + 4);
        Theme.panel(g, viewX, viewY, viewW, viewH);
    }

    /** 置いてある文字の一覧。クリックで選ぶ(選ぶと、下で編集できる) */
    private void renderTextList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        List<GuiNpc.Entry> list = GuiNpc.entries(npcId);
        int sel = GuiNpc.selected(npcId);
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).item()) idx.add(i);
        }
        if (idx.isEmpty()) {
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.gui.text_empty"), txtW - 6), txtX + 3, listY + 4, Theme.TEXT_DIM);
        }
        int rows = Math.max(1, listH / rowH);
        textScroll = Math.clamp(textScroll, 0, Math.max(0, idx.size() - rows));
        g.enableScissor(txtX, listY, txtX + txtW, listY + listH);
        for (int r = 0; r < rows; r++) {
            int n = textScroll + r;
            if (n >= idx.size()) break;
            int i = idx.get(n);
            GuiNpc.Entry e = list.get(i);
            int ry = listY + r * rowH;
            boolean hover = mouseX >= txtX && mouseX < txtX + txtW && mouseY >= ry && mouseY < ry + rowH && mouseY < listY + listH;
            if (i == sel) Theme.fill(g, txtX, ry, txtX + txtW, ry + rowH, 0x55FFFFFF);
            else if (hover) Theme.fill(g, txtX, ry, txtX + txtW, ry + rowH, 0x25FFFFFF);
            Theme.fill(g, txtX + 3, ry + (rowH - 6) / 2, txtX + 9, ry + (rowH - 6) / 2 + 6, 0xFF000000 | parseColor(e.color()));
            String label = e.text().isEmpty() ? "…" : e.text();
            Theme.text(g, font, Theme.fit(font, label, txtW - 16), txtX + 13, ry + (rowH - font.lineHeight) / 2 + 1, i == sel ? 0xFFFFFFFF : Theme.TEXT);
        }
        g.disableScissor();
        if (selectedText() == null) {   // 何も選んでいないとき: 編集のしかたを案内する
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.gui.text_pick"), txtW - 4), txtX + 2, listY + listH + 4, Theme.TEXT_DIM);
        } else if (posLabelY >= 0) {
            Theme.text(g, font, Tr.get("cinema.ui.gui.pos.title_label"), txtX + 2, posLabelY, Theme.TEXT_DIM);
        }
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

        renderTextList(g, mouseX, mouseY);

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
            if (net.kztmc.mc.cinema.npc.HudTextures.is(ref)) {   // 出していない部品は、薄い枠で位置を示す(右クリックで出せる)
                var hud = net.kztmc.mc.cinema.npc.HudTextures.parse(ref);
                for (String part : net.kztmc.mc.cinema.npc.HudTextures.PARTS) {
                    if (hud.on(part)) continue;
                    int[] r = net.kztmc.mc.cinema.npc.HudTextures.rect(hud, part);
                    Theme.outline(g, r[0], r[1], r[2], r[3], 0x80FFFFFF);
                }
            }
            if (net.kztmc.mc.cinema.npc.HudTextures.is(ref)) {   // 経験値のレベル
                var hud = net.kztmc.mc.cinema.npc.HudTextures.parse(ref);
                if (hud.on("xp") && hud.lv() > 0) {
                    String lvText = Integer.toString(hud.lv());
                    int lx = 92 - font.width(lvText) / 2;
                    int ly = net.kztmc.mc.cinema.npc.HudTextures.HOTBAR_Y - 13;
                    g.text(font, lvText, lx + 1, ly, 0xFF000000, false);
                    g.text(font, lvText, lx - 1, ly, 0xFF000000, false);
                    g.text(font, lvText, lx, ly + 1, 0xFF000000, false);
                    g.text(font, lvText, lx, ly - 1, 0xFF000000, false);
                    g.text(font, lvText, lx, ly, 0xFF80FF20, false);
                }
            }
            int[] fr = GuiNpc.fieldRect(ref);   // 赤く塗られた入力欄を、スプライトで隠す
            Identifier sprite = GuiNpc.textureId(GuiNpc.SPRITE_FIELD);
            int[] ss = GuiNpc.textureSize(GuiNpc.SPRITE_FIELD);
            if (fr != null && sprite != null && ss != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, sprite, fr[0], fr[1], 0f, 0f, fr[2], fr[3], fr[2], fr[3], ss[0], ss[1]);
                String ft = net.kztmc.mc.cinema.npc.NpcTexts.get(npcId, GuiNpc.FIELD_KEY);
                if (!ft.isEmpty()) g.text(font, ft, fr[0] + 4, fr[1] + (fr[3] - 8) / 2, 0xFFFFFFFF, true);
            }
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
        NpcData hudData = data();
        if (hudData != null && net.kztmc.mc.cinema.npc.HudTextures.is(hudData.entityType())) hint += "   " + Tr.get("cinema.ui.gui.hint.hud");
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
        NpcData d = data();
        if (d == null) return false;
        if (Theme.isRightClick(event.button())) {   // HUD: 右クリックで、部品を出す/出さない
            if (net.kztmc.mc.cinema.npc.HudTextures.is(d.entityType()) && inView(mx, my)) {
                String part = net.kztmc.mc.cinema.npc.HudTextures.partAt(d.entityType(), (mx - x0) / k, (my - y0) / k);
                if (part != null) {
                    var hud = net.kztmc.mc.cinema.npc.HudTextures.parse(d.entityType());
                    NpcManager.replace(d.withEntityType(net.kztmc.mc.cinema.npc.HudTextures.ref(hud.toggle(part))));
                    UiSounds.click();
                    return true;
                }
            }
            return false;
        }
        if (!Theme.isClick(event.button())) return false;

        if (mx >= txtX && mx < txtX + txtW && my >= listY && my < listY + listH) {   // 文字の一覧: 選ぶ
            int n = textScroll + (int) ((my - listY) / rowH);
            List<GuiNpc.Entry> all = GuiNpc.entries(npcId);
            int c = 0;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).item()) continue;
                if (c++ == n) {
                    GuiNpc.select(npcId, i);
                    UiSounds.click();
                    rebuildWidgets();
                    break;
                }
            }
            return true;
        }
        if (inPalette(mx, my)) {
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

        if (hit >= 0 && event.hasShiftDown()) {   // Shiftクリック: 消す
            if (hit >= 0) {
                list.remove(hit);
                save(list);
                UiSounds.unequip();   // モブの装備を外すときと同じ音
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
        pressTime = System.currentTimeMillis();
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
            if (Math.abs(event.x() - pressX) + Math.abs(event.y() - pressY) > 8) moved = true;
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
            boolean longPress = System.currentTimeMillis() - pressTime >= 250;   // 短いクリックの途中で少し動いても、ドラッグ扱いにしない
            if (moved && longPress && heldId != null) {   // ドラッグして離した: その位置に置く(画像の外なら、捨てる)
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
        if (mx >= txtX && mx < txtX + txtW && my >= listY && my < listY + listH) {
            textScroll -= (int) Math.signum(scrollY);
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
            NpcData hd = data();
            if (hd != null && net.kztmc.mc.cinema.npc.HudTextures.is(hd.entityType())) {   // HUD: ホイールで、部品の値を変える
                String part = net.kztmc.mc.cinema.npc.HudTextures.partAt(hd.entityType(), gx, gy);
                if (part != null) {
                    var hud = net.kztmc.mc.cinema.npc.HudTextures.parse(hd.entityType());
                    String next = net.kztmc.mc.cinema.npc.HudTextures.ref(hud.step(part, step));
                    if (!next.equals(net.kztmc.mc.cinema.npc.HudTextures.ref(hud))) {
                        NpcManager.replace(hd.withEntityType(next));
                        scrollSound();
                    }
                    return true;
                }
            }
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }
}
