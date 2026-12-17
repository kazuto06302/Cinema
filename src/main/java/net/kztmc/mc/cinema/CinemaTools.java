package net.kztmc.mc.cinema;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Cinema の道具(シングルプレイだけ。ワンドと同じ)。NPCは、ワンドと同じ選び方(視線上・リーチ内)で選ぶ。
 *   向きの道具   NPCを右クリック → 自分の向いている方向へ回転。シフト+右クリック → 自分の方を向かせる
 *   削除の道具   NPCを右クリック → 消す(ロック中は消えない)
 *   コピーの道具 NPCを右クリック → コピー / 地面を右クリック → 貼り付け / シフト+右クリック → コピーを空にする
 */
public final class CinemaTools {
    private CinemaTools() {}

    public static Item ORIENT;
    public static Item DELETE;
    public static Item COPY;

    private static final Identifier EARLY = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "tools");

    // コピーしたNPC(コピーした時点の内容)。ワールドを出入りしたら、空にする
    private static NpcData copied;
    private static UUID copiedFrom;

    private static Item register(String name) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Cinema.MOD_ID, name));
        return Registry.register(BuiltInRegistries.ITEM, key,
                new Item(new Item.Properties().setId(key).stacksTo(1).overrideDescription("cinema.item." + name)));
    }

    public static void init() {
        ORIENT = register("orient_tool");
        DELETE = register("delete_tool");
        COPY = register("copy_tool");
        UseItemCallback.EVENT.register((player, level, hand) -> handle(player, level, hand, null));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> handle(player, level, hand, hit));
        UseEntityCallback.EVENT.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(EARLY, (player, level, hand, entity, hit) -> handle(player, level, hand, null));
    }

    /** クリエイティブタブに並べる道具 */
    public static void displayItems(Consumer<ItemStack> out) {
        List<Item> items = new ArrayList<>(List.of(ORIENT, DELETE, COPY));
        for (Item item : items) out.accept(new ItemStack(item));
    }

    private static InteractionResult handle(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !CinemaWand.available()) return InteractionResult.PASS;
        Item item = player.getItemInHand(hand).getItem();
        if (item != ORIENT && item != DELETE && item != COPY) return InteractionResult.PASS;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) return InteractionResult.PASS;

        if (item == COPY) return copyTool(player, hit);
        UUID target = CinemaWand.pick(player, true);
        if (target == null) return InteractionResult.PASS;
        if (item == ORIENT) orient(player, target);
        else delete(player, target);
        return InteractionResult.SUCCESS;
    }

    // ---- 向き ----

    private static void orient(Player player, UUID id) {
        NpcData cur = NpcManager.get(id).orElse(null);
        if (cur == null || ParticleNpc.is(cur)) return;   // パーティクルには、向きがない
        if (NpcManager.isLocked(cur)) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return;
        }
        if (player.isShiftKeyDown()) {
            NpcManager.faceToPlayer(id);
        } else {
            float yaw = Mth.wrapDegrees(player.getYRot());
            float pitch = CameraNpc.isCamera(cur) ? player.getXRot() : cur.xRot();   // カメラは、上下も合わせる
            NpcManager.replace(cur.withTransform(cur.x(), cur.y(), cur.z(), yaw, pitch, yaw, yaw));
        }
        UiSounds.click();
    }

    // ---- 削除 ----

    private static void delete(Player player, UUID id) {
        if (NpcManager.isLocked(id)) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return;
        }
        NpcManager.remove(id);
        UiSounds.unequip();
    }

    // ---- コピー ----

    private static InteractionResult copyTool(Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) {   // 空にする
            copied = null;
            copiedFrom = null;
            say("cinema.tool.copy.reset");
            UiSounds.clear();
            return InteractionResult.SUCCESS;
        }
        // 地面(ブロック)を指しているときは、NPCより、貼り付けを先にする(大きなNPCの中にいても、貼れるように)
        UUID target = CinemaWand.pick(player, hit == null);
        if (target != null) {
            NpcData src = NpcManager.get(target).orElse(null);
            if (src == null) return InteractionResult.PASS;
            copied = src;
            copiedFrom = target;
            say("cinema.tool.copy.copied");
            UiSounds.equip();
            return InteractionResult.SUCCESS;
        }
        if (hit == null) return InteractionResult.PASS;
        if (copied == null) {
            say("cinema.tool.copy.empty");
            UiSounds.deny();
            return InteractionResult.SUCCESS;
        }
        Vec3 at = pastePoint(hit);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return InteractionResult.PASS;
        NpcManager.paste(copied, copiedFrom, mc.level.dimension().identifier().toString(), at.x, at.y, at.z);
        say("cinema.tool.copy.pasted");
        UiSounds.equip();
        return InteractionResult.SUCCESS;
    }

    /** 貼る位置。上の面は、指した点。横・下の面は、その向こう側のブロックの、底の中央 */
    private static Vec3 pastePoint(BlockHitResult hit) {
        if (hit.getDirection() == Direction.UP) return hit.getLocation();
        net.minecraft.core.BlockPos p = hit.getBlockPos().relative(hit.getDirection());
        return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
    }

    /** ワールドの出入りで、コピーを空にする */
    public static void reset() {
        copied = null;
        copiedFrom = null;
    }

    private static void say(String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.translatable(key));
    }
}
