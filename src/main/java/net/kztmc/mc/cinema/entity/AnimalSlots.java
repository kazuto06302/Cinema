package net.kztmc.mc.cinema.entity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.npc.NpcData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 動物(乗り物)の装備欄の形。馬・ロバ・ラバ・ラマ・ナウティルスなどは2つ、ストライダー・豚・ラクダ・狼・ハッピーガストは1つ。
 *
 * 保存の場所は、今までと同じ(NpcData の装備): 鞍 = 「脚」(legs)、胴(馬鎧・カーペット・狼の鎧・ハーネス) = 「胴」(chest)。
 * ラマのチェストだけは、鞍のないぶん、「脚」の場所に入れる。チェストは、アイテムのチェストを入れるとチェスト付きで描く(ロバ・ラバ・ラマ)。
 * 一覧にないモブは、今までの6スロット(胴=動物の胴、脚=鞍)のまま。
 */
public final class AnimalSlots {
    private AnimalSlots() {}

    public enum Role { SADDLE, BODY, CHEST }

    /** key: 保存に使う装備のキー。labelKey: スロットの名前。ghost: 空のときに薄く出す見本のアイテム(登録名) */
    public record Slot(EquipmentSlot key, Role role, String labelKey, String ghost) {}

    private static final Map<String, List<Slot>> LAYOUTS = new HashMap<>();

    private static Slot saddle() {
        return new Slot(EquipmentSlot.LEGS, Role.SADDLE, "cinema.ui.equip.slot.saddle", "saddle");
    }

    private static Slot body(String labelKey, String ghost) {
        return new Slot(EquipmentSlot.CHEST, Role.BODY, labelKey, ghost);
    }

    private static void put(List<Slot> layout, String... types) {
        for (String t : types) LAYOUTS.put("minecraft:" + t, layout);
    }

    static {
        // 2つ
        put(List.of(saddle(), body("cinema.ui.equip.slot.horse_armor", "iron_horse_armor")),
                "horse", "skeleton_horse", "zombie_horse");
        put(List.of(saddle(), new Slot(EquipmentSlot.CHEST, Role.CHEST, "cinema.ui.equip.slot.storage", "chest")),
                "donkey", "mule");
        put(List.of(new Slot(EquipmentSlot.LEGS, Role.CHEST, "cinema.ui.equip.slot.storage", "chest"),
                body("cinema.ui.equip.slot.carpet", "white_carpet")),
                "llama", "trader_llama");
        put(List.of(saddle(), body("cinema.ui.equip.slot.nautilus_armor", "iron_nautilus_armor")),
                "nautilus", "zombie_nautilus");
        // 1つ
        put(List.of(saddle()), "pig", "strider", "camel", "camel_husk");
        put(List.of(body("cinema.ui.equip.slot.wolf_armor", "wolf_armor")), "wolf");
        put(List.of(body("cinema.ui.equip.slot.harness", "white_harness")), "happy_ghast");
    }

    /** その種類の装備欄の形。一覧にないときは null */
    public static List<Slot> of(String entityType) {
        return entityType == null ? null : LAYOUTS.get(entityType);
    }

    /** 右パネルのスロット(保存のキー)の並び。一覧にないときは null */
    public static EquipmentSlot[] keys(String entityType) {
        List<Slot> layout = of(entityType);
        if (layout == null) return null;
        EquipmentSlot[] out = new EquipmentSlot[layout.size()];
        for (int i = 0; i < out.length; i++) out[i] = layout.get(i).key();
        return out;
    }

    /** 保存のキーに当たるスロット。なければ null */
    public static Slot find(String entityType, EquipmentSlot key) {
        List<Slot> layout = of(entityType);
        if (layout == null) return null;
        for (Slot s : layout) if (s.key() == key) return s;
        return null;
    }

    /** 見本のアイテム(登録名から。なければ空) */
    public static ItemStack ghost(Slot slot) {
        var item = BuiltInRegistries.ITEM.getOptional(Identifier.fromNamespaceAndPath("minecraft", slot.ghost()));
        return item.map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    /** そのスロットに入れられるアイテムか(空は、常に可) */
    public static boolean accepts(Slot slot, ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (slot.role() == Role.CHEST) return stack.is(Items.CHEST);
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null) return false;
        return equippable.slot() == (slot.role() == Role.SADDLE ? EquipmentSlot.SADDLE : EquipmentSlot.BODY);
    }

    /** エンティティの本物のスロット(鞍・胴)に入れるアイテム。それ以外のスロットは空 */
    public static ItemStack stackFor(NpcData d, List<Slot> layout, EquipmentSlot real) {
        Role want = real == EquipmentSlot.SADDLE ? Role.SADDLE : real == EquipmentSlot.BODY ? Role.BODY : null;
        if (want == null) return ItemStack.EMPTY;
        for (Slot s : layout) {
            if (s.role() != want) continue;
            ItemStack stack = d.equipment().get(s.key().getName());
            return stack == null ? ItemStack.EMPTY : stack.copy();
        }
        return ItemStack.EMPTY;
    }

    /** チェストのスロットに、チェストを入れているか(ロバ・ラバ・ラマの、チェスト付きの描画) */
    public static void applyChest(Entity e, NpcData d, List<Slot> layout) {
        if (!(e instanceof AbstractChestedHorse horse)) return;
        boolean has = false;
        for (Slot s : layout) {
            if (s.role() != Role.CHEST) continue;
            ItemStack stack = d.equipment().get(s.key().getName());
            has = stack != null && stack.is(Items.CHEST);
        }
        if (horse.hasChest() != has) horse.setChest(has);
    }
}
