package net.kztmc.mc.cinema.ui.panel.right;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernCheckbox;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.RegistryOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.kztmc.mc.cinema.entity.RegistryHolders;

/**
 * 装備の装飾の設定画面(スロットの右クリックで開く)。
 * エンチャント光沢のオン/オフと、防具のトリム(模様と素材)。変更は、すぐNPCに反映される。
 */
public class EquipmentMenuScreen extends Screen {
    private static final List<String> PATTERNS = List.of("sentry", "dune", "coast", "wild", "ward", "eye", "vex",
            "tide", "snout", "rib", "spire", "wayfinder", "shaper", "silence", "raiser", "host", "flow", "bolt");
    /** トリム素材のID、アイコンにするアイテムのID、表示名 */
    private static final List<String> MATERIALS = List.of("quartz", "iron", "netherite", "redstone", "copper", "gold",
            "emerald", "diamond", "lapis", "amethyst", "resin");
    private static final List<String> MATERIAL_ITEMS = List.of("quartz", "iron_ingot", "netherite_ingot", "redstone",
            "copper_ingot", "gold_ingot", "emerald", "diamond", "lapis_lazuli", "amethyst_shard", "resin_brick");

    /** ポーションの種類(延長・強化は、別に選ぶ) */
    private static final List<String> POTIONS = List.of("water", "mundane", "thick", "awkward", "night_vision",
            "invisibility", "leaping", "fire_resistance", "swiftness", "slowness", "turtle_master", "water_breathing",
            "healing", "harming", "poison", "regeneration", "strength", "weakness", "luck", "slow_falling",
            "wind_charged", "weaving", "oozing", "infested");

    private static final int COLS = 6;

    private final Screen parent;
    private final String slotLabel;
    private final Supplier<ItemStack> getter;
    private final Consumer<ItemStack> setter;

    private String pattern;    // 選択中の模様(なければ null)
    private String material;   // 選択中の素材(なければ null)
    private String potionBase;      // 選択中のポーション(なければ null)
    private String potionVariant = "";   // ""(通常)・"long"(延長)・"strong"(強化)

    /** 入力欄の中身は、スロットごとに覚えておく(画面を閉じても残る) */
    private static final java.util.Map<String, String> SAVED = new java.util.HashMap<>();
    private String nbtText = "";    // コンポーネント入力欄の中身
    private int[] nbtBox;           // 入力欄の枠(x, y, w, h)
    private String nbtError;        // 直前の適用の失敗理由(なければ null)
    private int nbtErrorY = -1;     // エラー行の位置

    public EquipmentMenuScreen(Screen parent, String slotLabel, Supplier<ItemStack> getter, Consumer<ItemStack> setter) {
        super(Component.literal(Tr.get("cinema.ui.equip.title")));
        this.parent = parent;
        this.slotLabel = slotLabel;
        this.getter = getter;
        this.setter = setter;
        this.nbtText = SAVED.getOrDefault(slotLabel, "");
        UiSounds.tab();   // 開く音

        // いまのポーションを、選択状態にする
        var contents = getter.get().get(DataComponents.POTION_CONTENTS);
        if (contents != null) {
            contents.potion().flatMap(h -> h.unwrapKey()).map(k -> k.identifier().getPath()).ifPresent(path -> {
                if (path.startsWith("long_")) {
                    potionVariant = "long";
                    potionBase = path.substring(5);
                } else if (path.startsWith("strong_")) {
                    potionVariant = "strong";
                    potionBase = path.substring(7);
                } else {
                    potionBase = path;
                }
            });
        }

        // いまのトリムを、選択状態にする
        var trim = getter.get().get(DataComponents.TRIM);
        if (trim != null) {
            pattern = trim.pattern().unwrapKey().map(k -> k.identifier().getPath()).orElse(null);
            material = trim.material().unwrapKey().map(k -> k.identifier().getPath()).orElse(null);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    private static ItemStack itemOf(String path) {
        return BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(path))
                .map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    @Override
    protected void init() {
        titles.clear();
        titleTexts.clear();
        ItemStack stack = getter.get();
        int pad = Theme.u(10);
        int w = Theme.u(240);
        int x = (width - w) / 2;
        int y = 0;   // いったん 0 から並べて、最後に、画面の中央へ寄せる
        int btnH = Math.max(Theme.u(22), 22);
        int gap = Math.max(1, Theme.u(3));
        int cell = Math.max(Theme.u(26), 26);
        panelW = w + pad * 2;

        // 見出し(アイテムのアイコンと名前)
        headerY = y;
        y += Theme.u(28) + gap * 2;

        titles.add(new int[] {x, y, w});
        titleTexts.add(Tr.get("cinema.ui.equip.glint.section"));
        y += Theme.textH() + Theme.u(4);

        addRenderableWidget(new ModernCheckbox(x, y, w, btnH, Tr.get("cinema.ui.equip.glint"),
                stack.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE) != null, on -> {
            ItemStack s = getter.get().copy();
            if (on) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            else s.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
            UiSounds.click();
            setter.accept(s);
        }));
        y += btnH + gap * 3;

        if (stack.has(DataComponents.POTION_CONTENTS)) {
            y = addGrid(x, y, w, cell, gap, Tr.get("cinema.ui.equip.potion.section"), POTIONS.size(),
                    i -> potionIcon(stack, POTIONS.get(i)),
                    i -> Tr.get("cinema.ui.equip.potion." + POTIONS.get(i)), i -> POTIONS.get(i).equals(potionBase), i -> {
                        potionBase = POTIONS.get(i);
                        if (!potionExists(potionId(potionBase, potionVariant))) potionVariant = "";
                        UiSounds.click();
                        applyPotion();
                    });
            int vw = (w - gap) / 2;
            for (int k = 0; k < 2; k++) {
                final String variant = k == 0 ? "long" : "strong";
                boolean available = potionBase != null && potionExists(variant + "_" + potionBase);
                ModernButton vb = new ModernButton(x + k * (vw + gap), y, vw, btnH, Tr.get("cinema.ui.equip.potion." + variant),
                        ModernButton.Style.DEFAULT, () -> {
                            potionVariant = potionVariant.equals(variant) ? "" : variant;
                            UiSounds.click();
                            applyPotion();
                            rebuildWidgets();
                        });
                vb.setSelected(potionVariant.equals(variant));
                vb.active = available;
                addRenderableWidget(vb);
            }
            y += btnH + gap * 3;
        }

        if (stack.is(ItemTags.TRIMMABLE_ARMOR)) {
            y = addGrid(x, y, w, cell, gap, Tr.get("cinema.ui.equip.trim.pattern"), PATTERNS.size(),
                    i -> itemOf(PATTERNS.get(i) + "_armor_trim_smithing_template"),
                    i -> Tr.get("cinema.ui.equip.pattern." + PATTERNS.get(i)), i -> PATTERNS.get(i).equals(pattern), i -> {
                        pattern = PATTERNS.get(i).equals(pattern) ? null : PATTERNS.get(i);
                        UiSounds.click();
                        applyTrim();
                    });
            y = addGrid(x, y, w, cell, gap, Tr.get("cinema.ui.equip.trim.material"), MATERIALS.size(),
                    i -> itemOf(MATERIAL_ITEMS.get(i)),
                    i -> Tr.get("cinema.ui.equip.material." + MATERIALS.get(i)), i -> MATERIALS.get(i).equals(material), i -> {
                        material = MATERIALS.get(i).equals(material) ? null : MATERIALS.get(i);
                        UiSounds.click();
                        applyTrim();
                    });
        }

        // コンポーネントを、NBTで直接設定する。例: {"custom_model_data":{floats:[1]}}  外すときは "!名前":{}
        titles.add(new int[] {x, y, w});
        titleTexts.add(Tr.get("cinema.ui.equip.nbt"));
        y += Theme.textH() + Theme.u(4);
        int applyW = Theme.u(52);
        ModernTextField nbt = new ModernTextField(x, y, w - applyW - gap, btnH);
        nbt.setHint("{\"custom_model_data\":{...}}");
        nbt.setMaxLength(4000);
        nbt.setValue(nbtText);
        nbt.setOnChange(t -> {
            nbtText = t;
            SAVED.put(slotLabel, t);
        });
        nbt.setOnEnter(t -> {
            nbtText = t;
            SAVED.put(slotLabel, t);
            applyNbt();
        });
        addRenderableWidget(nbt);
        nbtBox = new int[] {x, y, w - applyW - gap, btnH};
        addRenderableWidget(new ModernButton(x + w - applyW, y, applyW, btnH, Tr.get("cinema.ui.equip.nbt.apply"), ModernButton.Style.PRIMARY, this::applyNbt));
        y += btnH + gap;
        nbtErrorY = y;
        y += Theme.textH() + gap * 3;

        addRenderableWidget(new ModernButton(x, y, w, btnH, Tr.get("cinema.ui.equip.close"), ModernButton.Style.DEFAULT, this::onClose));
        y += btnH;

        // 画面の中央へ寄せる(高さが足りなければ、上に詰める)
        int dy = Math.max(pad, (height - y) / 2);
        for (var child : children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget aw) aw.setY(aw.getY() + dy);
        }
        for (int[] t : titles) t[1] += dy;
        headerY += dy;
        nbtErrorY += dy;
        nbtBox[1] += dy;
        panelX = x - pad;
        panelY = dy - pad;
        panelH = y + pad * 2;
        contentX = x;
        contentW = w;
    }

    private int panelX, panelY, panelW, panelH, headerY, contentX, contentW;

    /** 背景: 画面全体を少し暗くして、中央にパネルを敷く */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Theme.fill(g, 0, 0, width, height, 0x66000000);   // 確認ダイアログと同じ暗さ
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    /** アイコンの格子を、見出しつきで追加して、次の y を返す */
    private int addGrid(int x, int y, int w, int cell, int gap, String title, int count,
                        java.util.function.IntFunction<ItemStack> icon, java.util.function.IntFunction<String> name,
                        java.util.function.IntPredicate selected, java.util.function.IntConsumer onPick) {
        titles.add(new int[] {x, y, w});
        titleTexts.add(title);
        y += Theme.textH() + Theme.u(4);
        int cw = (w - gap * (COLS - 1)) / COLS;
        for (int i = 0; i < count; i++) {
            int cx = x + (i % COLS) * (cw + gap);
            int cy = y + (i / COLS) * (cell + gap);
            final int index = i;
            addRenderableWidget(new ItemButton(cx, cy, cw, cell, icon.apply(i), ItemStack.EMPTY, b -> {
                onPick.accept(index);
                rebuildWidgets();
            }).setSelected(selected.test(i)).tip(name.apply(i)));
        }
        int rows = (count + COLS - 1) / COLS;
        return y + rows * (cell + gap) + gap * 2;
    }

    private final java.util.List<int[]> titles = new java.util.ArrayList<>();
    private final java.util.List<String> titleTexts = new java.util.ArrayList<>();

    @Override
    protected void rebuildWidgets() {
        titles.clear();
        titleTexts.clear();
        super.rebuildWidgets();
    }

    private static String potionId(String base, String variant) {
        return variant.isEmpty() ? base : variant + "_" + base;
    }

    private static boolean potionExists(String path) {
        var level = Minecraft.getInstance().level;
        if (level == null) return false;
        return level.registryAccess().lookupOrThrow(Registries.POTION)
                .get(ResourceKey.create(Registries.POTION, Identifier.withDefaultNamespace(path))).isPresent();
    }

    /** 一覧のアイコン: 持っているアイテムと同じ種類で、そのポーションが入ったもの */
    private static ItemStack potionIcon(ItemStack like, String base) {
        ItemStack icon = new ItemStack(like.getItem());
        var holder = RegistryHolders.get(Minecraft.getInstance().level.registryAccess(), Registries.POTION, base);
        if (holder != null) icon.set(DataComponents.POTION_CONTENTS, new PotionContents(holder));
        return icon;
    }

    /** 選んだ種類と、延長・強化を、アイテムへ入れる(色の指定や追加の効果は、そのまま残す) */
    private void applyPotion() {
        if (potionBase == null) return;
        var holder = RegistryHolders.get(Minecraft.getInstance().level.registryAccess(), Registries.POTION,
                potionId(potionBase, potionVariant));
        if (holder == null) return;
        ItemStack s = getter.get().copy();
        PotionContents cur = s.get(DataComponents.POTION_CONTENTS);
        s.set(DataComponents.POTION_CONTENTS, cur == null ? new PotionContents(holder) : cur.withPotion(holder));
        setter.accept(s);
    }

    /** 入力欄のNBT(コンポーネントのパッチ)を、アイテムへ適用する。失敗したら、理由を出す */
    private void applyNbt() {
        if (nbtText.isBlank()) return;
        try {
            CompoundTag tag = TagParser.parseCompoundFully(nbtText);
            var ops = RegistryOps.create(NbtOps.INSTANCE, Minecraft.getInstance().level.registryAccess());
            DataComponentPatch patch = DataComponentPatch.CODEC.parse(ops, tag)
                    .getOrThrow(msg -> new IllegalArgumentException(msg));
            ItemStack s = getter.get().copy();
            s.applyComponents(patch);
            setter.accept(s);
            nbtError = null;
            UiSounds.click();
        } catch (CommandSyntaxException | RuntimeException e) {
            String m = String.valueOf(e.getMessage()).replace('\n', ' ');
            nbtError = m.length() > 90 ? m.substring(0, 90) + "…" : m;
        }
    }

    /** 模様と素材が両方あればトリムを付け、どちらかが欠ければ外す */
    private void applyTrim() {
        ItemStack s = getter.get().copy();
        var access = Minecraft.getInstance().level.registryAccess();
        var patternHolder = pattern == null ? null : RegistryHolders.get(access, Registries.TRIM_PATTERN, pattern);
        var materialHolder = material == null ? null : RegistryHolders.get(access, Registries.TRIM_MATERIAL, material);
        if (patternHolder != null && materialHolder != null) {
            s.set(DataComponents.TRIM, new ArmorTrim(materialHolder, patternHolder));
        } else {
            s.remove(DataComponents.TRIM);
        }
        setter.accept(s);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int x = contentX;

        // 見出し: アイテムのアイコン(枠つき)と、名前・スロット名
        ItemStack stack = getter.get();
        int box = Theme.u(28);
        Theme.roundRect(g, x, headerY, box, box, Theme.SLOT);
        Theme.outline(g, x, headerY, box, box, Theme.BORDER);
        g.item(stack, x + (box - 16) / 2, headerY + (box - 16) / 2);
        int tx = x + box + Theme.u(7);
        int maxW = contentW - box - Theme.u(7);
        Theme.text(g, font, Theme.fit(font, stack.getHoverName().getString(), maxW), tx, headerY + Theme.u(5), Theme.TEXT);
        Theme.text(g, font, slotLabel, tx, headerY + box - Theme.textH() - Theme.u(4), Theme.TEXT_DIM);

        // 区切りの見出し: 文字と、その下の線
        for (int i = 0; i < titles.size(); i++) {
            int[] t = titles.get(i);
            Theme.text(g, font, titleTexts.get(i), t[0], t[1], Theme.SECTION);
            int ly = t[1] + Theme.textH() + Theme.u(1);
            Theme.fill(g, t[0], ly, t[0] + t[2], ly + 1, Theme.SECTION_LINE);
        }

        // NBT 入力欄: 黒い枠、下に、書き方かエラー
        if (nbtBox != null) Theme.outline(g, nbtBox[0], nbtBox[1], nbtBox[2], nbtBox[3], 0xFF000000);
        if (nbtError != null) {
            Theme.text(g, font, Theme.fit(font, nbtError, contentW), x, nbtErrorY, 0xFFFF6B6B);
        } else {
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.equip.nbt.example", "{\"custom_model_data\":{floats:[1]}}"), contentW),
                    x, nbtErrorY, Theme.TEXT_DIM);
        }
    }
}
