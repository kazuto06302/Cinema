package net.kztmc.mc.cinema;

import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Cinema ワンド(専用アイテム cinema:wand)。
 *   シングルプレイ(内部サーバー)だけで使える。サーバーには、出せない・使えない。
 *   リーチ内の NPC をクリック → その NPC を選んで、GUI を開く
 *   リーチ外、または何もない所を右クリック → 選択を外して、ワールド設定の GUI を開く
 */
public final class CinemaWand {
    private CinemaWand() {}

    /** 専用アイテム。init() で登録する */
    public static Item ITEM;

    /** NpcManager が、NPC への右クリックを FAIL で消費するので、それより前の段階で受ける */
    private static final Identifier EARLY = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "wand");

    /** シングルプレイ(内部サーバーのあるワールド)か。マルチプレイのサーバーでは false */
    public static boolean available() {
        return Minecraft.getInstance().hasSingleplayerServer();
    }

    public static void init() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "wand"));
        ITEM = Registry.register(BuiltInRegistries.ITEM, key,
                new Item(new Item.Properties().setId(key).stacksTo(1).overrideDescription("cinema.item.wand")
                        .component(net.minecraft.core.component.DataComponents.LORE, CinemaTools.lore("cinema.item.wand.lore", 3))));
        UseItemCallback.EVENT.register(CinemaWand::handle);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> handle(player, level, hand));
        UseEntityCallback.EVENT.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(EARLY, (player, level, hand, entity, hit) -> handle(player, level, hand));
    }

    public static boolean isWand(ItemStack stack) {
        return ITEM != null && !stack.isEmpty() && stack.is(ITEM);
    }

    public static ItemStack create() {
        return new ItemStack(ITEM);
    }

    /**
     * /cinema wand
     *   クリエイティブ: 手に持っているスロットに入れる。
     *   クリエイティブでなくても、OPなら: /give で渡す(サーバーが、持ち物へ入れる)。
     */
    public static void give() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null) return;

        if (!available()) {
            player.sendOverlayMessage(Component.literal("[Cinema] " + net.kztmc.mc.cinema.ui.core.Tr.get("cinema.message.wand.singleplayer")));
            return;
        }

        if (player.getAbilities().instabuild) {
            int slot = player.getInventory().getSelectedSlot();
            ItemStack stack = create();
            player.getInventory().setItem(slot, stack);
            mc.gameMode.handleCreativeModeItemAdd(stack, 36 + slot);
            player.sendOverlayMessage(Component.literal("[Cinema] " + net.kztmc.mc.cinema.ui.core.Tr.get("cinema.message.wand.added")));
            return;
        }

        if (!hasOp(player)) {
            player.sendOverlayMessage(Component.literal("[Cinema] " + net.kztmc.mc.cinema.ui.core.Tr.get("cinema.message.wand.no_permission")));
            return;
        }
        player.connection.sendCommand(giveCommand());
        player.sendOverlayMessage(Component.literal("[Cinema] " + net.kztmc.mc.cinema.ui.core.Tr.get("cinema.message.wand.give")));
    }

    /**
     * OPの権限(レベル2以上)を持っているか。
     * 権限の調べ方が分からない版では、true にして、コマンドが通るかを、サーバーに決めさせる。
     */
    private static boolean hasOp(LocalPlayer player) {
        return !(EntityReflect.call(player, "hasPermissions", 2) instanceof Boolean b) || b;
    }

    private static String giveCommand() {
        return "give @s cinema:wand";
    }

    private static InteractionResult handle(Player player, Level level, InteractionHand hand) {
        if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !isWand(player.getItemInHand(hand)) || !available()) {
            return InteractionResult.PASS;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) return InteractionResult.PASS;

        UUID target = pick(player, true);
        NpcManager.select(target);   // リーチ外・何もない所は null: 選択を外す(=ワールド設定)
        CinemaState.worldOpen = target == null;
        if (target == null) net.kztmc.mc.cinema.ui.panel.world.WorldPanel.showWorld();
        mc.gui.setScreen(new CinemaScreen());
        return InteractionResult.SUCCESS;
    }

    /** プレイヤーのエンティティのリーチ(バニラは3ブロック)。 */
    private static double reach(Player player) {
        return player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
    }

    /** 視線上で、リーチ内にいる、いちばん近い NPC。なければ null */
    static UUID pick(Player player, boolean allowInside) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(reach(player)));
        UUID best = null;
        double bestDist = Double.MAX_VALUE;
        UUID inside = null;   // 視点が、当たり判定の中にあるNPC(エンダードラゴンなど、大きいモブの中)
        double insideSize = Double.MAX_VALUE;
        for (NpcData d : NpcManager.defs()) {
            if (net.kztmc.mc.cinema.npc.ParticleNpc.is(d)) {   // パーティクルは、1つずつの大きさで当てる(範囲の箱では、大きすぎる)
                Optional<Vec3> particleHit = net.kztmc.mc.cinema.npc.ParticleNpc.hit(d, from, to);
                if (particleHit.isPresent()) {
                    double dist = from.distanceToSqr(particleHit.get());
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = d.id();
                    }
                }
                continue;
            }
            net.minecraft.world.phys.AABB bounds = NpcManager.boundsOf(d.id());
            if (bounds == null) continue;
            AABB box = bounds.inflate(0.2);
            if (box.contains(from)) {   // 中にいると clip は空になるので、別に扱う。いちばん小さいものを選ぶ
                double size = box.getXsize() * box.getYsize() * box.getZsize();
                if (size < insideSize) {
                    insideSize = size;
                    inside = d.id();
                }
                continue;
            }
            Optional<Vec3> hit = box.clip(from, to);
            if (hit.isEmpty()) continue;
            double dist = from.distanceToSqr(hit.get());
            if (dist < bestDist) {
                bestDist = dist;
                best = d.id();
            }
        }
        // 視線の先に別のNPCがあればそちらを、なければ、中にいるNPCを選ぶ
        return best != null ? best : (allowInside ? inside : null);
    }
}