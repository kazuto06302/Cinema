package net.kztmc.mc.cinema.ui.panel.right;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.ModernTextField;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.widget.ModernCheckbox;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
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
 * Decorations of an equipped item, opened by right-clicking its slot: glint, armor trims, potions and components. Changes apply
 * at once.
 */
public class EquipmentMenuScreen extends Screen {
    private static final List<String> PATTERNS = List.of("sentry", "dune", "coast", "wild", "ward", "eye", "vex",
            "tide", "snout", "rib", "spire", "wayfinder", "shaper", "silence", "raiser", "host", "flow", "bolt");
    private static final List<String> MATERIALS = List.of("quartz", "iron", "netherite", "redstone", "copper", "gold",
            "emerald", "diamond", "lapis", "amethyst", "resin");
    private static final List<String> MATERIAL_ITEMS = List.of("quartz", "iron_ingot", "netherite_ingot", "redstone",
            "copper_ingot", "gold_ingot", "emerald", "diamond", "lapis_lazuli", "amethyst_shard", "resin_brick");

    /** Long and strong versions are chosen separately */
    private static final List<String> POTIONS = List.of("water", "mundane", "thick", "awkward", "night_vision",
            "invisibility", "leaping", "fire_resistance", "swiftness", "slowness", "turtle_master", "water_breathing",
            "healing", "harming", "poison", "regeneration", "strength", "weakness", "luck", "slow_falling",
            "wind_charged", "weaving", "oozing", "infested");

    private static final int COLS = 6;

    private final Screen parent;
    private final String slotLabel;
    private final Supplier<ItemStack> getter;
    private final Consumer<ItemStack> setter;

    private String pattern;    // Null if none
    private String material;
    private String potionBase;
    private String potionVariant = "";   // "", "long" or "strong"

    /** Input text per slot, kept after closing */
    private static final Map<String, String> SAVED = new HashMap<>();
    private String nbtText = "";    // Text of the components field
    private int[] nbtBox;           // Frame of the input (x, y, w, h)
    private String nbtError;        // Why the last apply failed, or null
    private int nbtErrorY = -1;

    public EquipmentMenuScreen(Screen parent, String slotLabel, Supplier<ItemStack> getter, Consumer<ItemStack> setter) {
        super(Component.literal(Tr.get("cinema.ui.equip.title")));
        this.parent = parent;
        this.slotLabel = slotLabel;
        this.getter = getter;
        this.setter = setter;
        this.nbtText = SAVED.getOrDefault(slotLabel, "");
        UiSounds.tab();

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
        int y = 0;   // Lay it out from 0 and center it at the end
        int btnH = Math.max(Theme.u(22), 22);
        int gap = Math.max(1, Theme.u(3));
        int cell = Math.max(Theme.u(26), 26);
        panelW = w + pad * 2;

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

        // Sets components directly, for example {"custom_model_data":{floats:[1]}}. "!name":{} removes one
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

        // Center it, or start at the top if there is not enough room
        int dy = Math.max(pad, (height - y) / 2);
        for (var child : children()) {
            if (child instanceof AbstractWidget aw) aw.setY(aw.getY() + dy);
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

    /** Darkens the screen and draws the panel */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Theme.fill(g, 0, 0, width, height, 0x66000000);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    /** Adds a grid of icons with a heading and returns the next y */
    private int addGrid(int x, int y, int w, int cell, int gap, String title, int count,
                        IntFunction<ItemStack> icon, IntFunction<String> name,
                        IntPredicate selected, IntConsumer onPick) {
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

    private final List<int[]> titles = new ArrayList<>();
    private final List<String> titleTexts = new ArrayList<>();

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

    /** The same kind of item, filled with the potion */
    private static ItemStack potionIcon(ItemStack like, String base) {
        ItemStack icon = new ItemStack(like.getItem());
        var holder = RegistryHolders.get(Minecraft.getInstance().level.registryAccess(), Registries.POTION, base);
        if (holder != null) icon.set(DataComponents.POTION_CONTENTS, new PotionContents(holder));
        return icon;
    }

    /** Keeps custom colors and extra effects */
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

    /** Applies the component patch from the input, or shows why it failed */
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

    /** Sets the trim if both pattern and material are chosen, otherwise removes it */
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

        ItemStack stack = getter.get();
        int box = Theme.u(28);
        Theme.roundRect(g, x, headerY, box, box, Theme.SLOT);
        Theme.outline(g, x, headerY, box, box, Theme.BORDER);
        g.item(stack, x + (box - 16) / 2, headerY + (box - 16) / 2);
        int tx = x + box + Theme.u(7);
        int maxW = contentW - box - Theme.u(7);
        Theme.text(g, font, Theme.fit(font, stack.getHoverName().getString(), maxW), tx, headerY + Theme.u(5), Theme.TEXT);
        Theme.text(g, font, slotLabel, tx, headerY + box - Theme.textH() - Theme.u(4), Theme.TEXT_DIM);

        for (int i = 0; i < titles.size(); i++) {
            int[] t = titles.get(i);
            Theme.text(g, font, titleTexts.get(i), t[0], t[1], Theme.SECTION);
            int ly = t[1] + Theme.textH() + Theme.u(1);
            Theme.fill(g, t[0], ly, t[0] + t[2], ly + 1, Theme.SECTION_LINE);
        }

        // A hint or the error below the input
        if (nbtBox != null) Theme.outline(g, nbtBox[0], nbtBox[1], nbtBox[2], nbtBox[3], 0xFF000000);
        if (nbtError != null) {
            Theme.text(g, font, Theme.fit(font, nbtError, contentW), x, nbtErrorY, 0xFFFF6B6B);
        } else {
            Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.equip.nbt.example", "{\"custom_model_data\":{floats:[1]}}"), contentW),
                    x, nbtErrorY, Theme.TEXT_DIM);
        }
    }
}
