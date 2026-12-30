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
import net.kztmc.mc.cinema.npc.CrackNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.confirm.ToolConfirmScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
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
 *   向きの道具   NPCを右クリック → そのNPCを選んで、自分の方を向き続ける(なめらかに回る)。
 *                もう一度右クリック(どこでも) → 終わる。シフト+右クリック → 自分の位置の方を、すぐ向かせる
 *   削除の道具   NPCを右クリック → 確認ダイアログのあとで消す。シフト+右クリックは、確認なしで消す(ロック中は消えない)
 *   コピーの道具 NPCを右クリック → コピー / 地面を右クリック → 貼り付け / シフト+右クリック → コピーを空にする
 *   ひび割れの道具 ブロックを右クリック → ひび割れを付ける・段階を進める / シフト+右クリック → 外す
 *   移動の道具   NPCを右クリック → 持ち上げる(高さは、そのまま。視線の先について来る)。もう一度右クリック(どこでも) → そこに置く
 */
public final class CinemaTools {
    private CinemaTools() {}

    public static Item ORIENT;
    public static Item DELETE;
    public static Item COPY;
    public static Item MOVE;
    public static Item CRACK;

    private static final Identifier EARLY = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "tools");

    // コピーしたNPC(コピーした時点の内容)。ワールドを出入りしたら、空にする
    private static NpcData copied;
    private static java.util.Map<String, String> copiedTexts = java.util.Map.of();   // 名札・ケープなど、文字の設定

    private static Item register(String name, int loreLines) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Cinema.MOD_ID, name));
        return Registry.register(BuiltInRegistries.ITEM, key,
                new Item(new Item.Properties().setId(key).stacksTo(1).overrideDescription("cinema.item." + name)
                        .component(DataComponents.LORE, lore("cinema.item." + name + ".lore", loreLines))));
    }

    /** クリックの画像(font/click.json の文字)。説明の中では、%1$s = 左クリック / %2$s = 右クリック / %3$s = シフト */
    public static Component clickIcon(char glyph) {
        return Component.literal(String.valueOf(glyph)).withStyle(style -> style
                .withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "click")))
                .withColor(0xFFFFFF).withItalic(false));
    }

    /** 概要と使い方の説明(ロア)。キーは prefix.1 から prefix.n まで。1行目が概要で、残りが操作。クリックは、画像で出す */
    public static ItemLore lore(String prefix, int lines) {
        List<Component> out = new ArrayList<>();
        for (int i = 1; i <= lines; i++) {
            out.add(Component.translatable(prefix + "." + i, clickIcon('\uE000'), clickIcon('\uE001'), clickIcon('\uE002'))
                    .withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY)));
        }
        return new ItemLore(out);
    }

    /** Cinema の道具(ワンドは含まない)か */
    public static boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Item item = stack.getItem();
        return item == ORIENT || item == DELETE || item == COPY || item == MOVE || item == CRACK;
    }

    public static void init() {
        ORIENT = register("orient_tool", 4);
        DELETE = register("delete_tool", 3);
        COPY = register("copy_tool", 4);
        MOVE = register("move_tool", 3);
        CRACK = register("crack_tool", 3);
        UseItemCallback.EVENT.register((player, level, hand) -> handle(player, level, hand, null));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> handle(player, level, hand, hit));
        UseEntityCallback.EVENT.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(EARLY, (player, level, hand, entity, hit) -> handle(player, level, hand, null));
    }

    /** クリエイティブタブに並べる道具 */
    public static void displayItems(Consumer<ItemStack> out) {
        List<Item> items = new ArrayList<>(List.of(ORIENT, DELETE, COPY, MOVE, CRACK));
        for (Item item : items) out.accept(new ItemStack(item));
    }

    private static InteractionResult handle(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !CinemaWand.available()) return InteractionResult.PASS;
        Item item = player.getItemInHand(hand).getItem();
        if (item != ORIENT && item != DELETE && item != COPY && item != MOVE && item != CRACK) return InteractionResult.PASS;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null) return InteractionResult.PASS;

        if (item == CRACK) return crackTool(player);
        if (item == COPY) return copyTool(player, hit);
        if (item == MOVE) return moveTool(player);
        if (item == ORIENT && tracking != null) {   // 追従中は、もう一度クリックで終わる(どこをクリックしても)
            stopTracking(true);
            return InteractionResult.SUCCESS;
        }
        UUID target = CinemaWand.pick(player, true);
        if (target == null) return InteractionResult.PASS;
        if (item == ORIENT) orient(player, target);
        else delete(player, target);
        return InteractionResult.SUCCESS;
    }

    // ---- ひび割れ ----

    private static InteractionResult crackTool(Player player) {
        int done = player.isShiftKeyDown() ? CrackNpc.erase() : CrackNpc.cycle();
        if (done == CrackNpc.LOCKED) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return InteractionResult.SUCCESS;   // バニラの右クリック(チェストを開くなど)は、通さない
        }
        if (done < 0) return InteractionResult.PASS;
        UiSounds.click();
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
            UiSounds.click();
            return;
        }
        // 1回目のクリック: 選んで、追従を始める
        NpcManager.select(id);
        tracking = id;
        trackByKey = byKey;   // キーで始めたときは、道具を手に持っていなくても続ける
        lastNanos = System.nanoTime();
        say("cinema.tool.orient.start");
        UiSounds.click();
    }

    // 追従中のNPC。自分の位置の方へ、なめらかに向き続ける
    private static UUID tracking;
    private static boolean trackByKey;
    private static boolean carryByKey;
    private static boolean byKey;   // いま、キーから道具を使っている最中か(始めた動作が、手の道具に頼るかを決める)

    /**
     * 道具を、手に持たずに、キーで使う(向き: V / 削除: B / コピー: N / 移動: M)。
     * 手に持ってクリックしたのと同じ動作を、視線の先のNPC・ブロックに対して行う。
     * 向きの追従・移動の持ち上げは、キーをもう一度押すと終わる。
     */
    public static void useByKey(Item item) {
        if (!CinemaWand.available()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || mc.gui.screen() != null) return;
        byKey = true;
        try {
            if (item == COPY) {
                BlockHitResult hit = mc.hitResult instanceof BlockHitResult b && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? b : null;
                copyTool(player, hit);
            } else if (item == MOVE) {
                moveTool(player);
            } else if (item == ORIENT) {
                if (tracking != null) {
                    stopTracking(true);
                    return;
                }
                UUID target = CinemaWand.pick(player, true);
                if (target != null) orient(player, target);
            } else if (item == DELETE) {
                UUID target = CinemaWand.pick(player, true);
                if (target != null) delete(player, target);
            }
        } finally {
            byKey = false;
        }
    }

    private static void stopTracking(boolean announce) {
        if (tracking == null) return;
        tracking = null;
        trackSession = new Object();
        if (announce) {
            say("cinema.tool.orient.end");
            UiSounds.click();
        }
    }

    private static long lastNanos;

    /** 毎フレーム、描画の直前に呼ぶ(LevelRendererSelectionMixin から)。フレームごとに回すので、なめらかに回る */
    public static void frame() {
        if (tracking == null) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        NpcData cur = NpcManager.get(tracking).orElse(null);
        // NPCが消えた・手から道具が外れた・ワールドを出た: 終わる
        if (player == null || cur == null || (player.getMainHandItem().getItem() != ORIENT && !trackByKey)) {
            stopTracking(false);
            return;
        }
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastNanos) / 1.0E9);
        lastNanos = now;
        float ease = (float) (1.0 - Math.exp(-dt * TRACK_RATE));   // 経過時間で決めるので、fpsが違っても、同じ速さ
        // 自分の位置の方を向く(自分の視点を動かしても、NPCは、自分の方を向いたまま)
        double dx = player.getX() - cur.x();
        double dz = player.getZ() - cur.z();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-3) return;   // 真上・真下: 向きが決まらない
        float targetYaw = Mth.wrapDegrees((float) (Mth.atan2(dz, dx) * 57.29577951308232) - 90.0f);
        float targetPitch = CameraNpc.isCamera(cur)
                ? (float) (-Mth.atan2(player.getEyeY() - cur.y(), horizontal) * 57.29577951308232)   // カメラは、上下も自分の方へ
                : cur.xRot();
        float dYaw = Mth.wrapDegrees(targetYaw - cur.yRot());
        float dPitch = targetPitch - cur.xRot();
        if (Math.abs(dYaw) < 0.05f && Math.abs(dPitch) < 0.05f) return;
        float yaw = Mth.wrapDegrees(cur.yRot() + dYaw * ease);
        float pitch = cur.xRot() + dPitch * ease;
        NpcManager.replace(cur.withTransform(cur.x(), cur.y(), cur.z(), yaw, pitch, yaw, yaw), trackSession);
    }

    private static Object trackSession = new Object();   // 追従の1回分(終わるたびに、作り直す)
    private static Object carrySession = new Object();   // 持ち上げの1回分

    /** 追従の速さ(1秒あたり)。大きいほど、自分の向きにすばやく追いつく */
    private static final double TRACK_RATE = 14.0;

    // ---- 移動 ----

    // 持ち上げ中のNPC。高さ(Y)はそのままで、つかんだ点が、画面の中央(クロスヘア)の下に来るように動く。
    // 動かすのは、エンティティを描画用に取り出す直前(LevelExtractorCarryMixin)。描画のあとだと、1フレーム遅れて、ずれて・震えて見える
    private static UUID carrying;
    private static double carryPlaneY;   // つかんだ点の高さ。視線が、この高さの水平な面に当たる点へ動かす
    private static double carryOffX;
    private static double carryOffZ;   // つかんだ点と、NPCの位置のずれ
    private static boolean carryAnchored;   // ずれを決めたか(最初に視線が面に当たらないときは、当たるまで待つ)

    /** 持ち上げた点の、自分からの水平な最大の距離(地平線を見ても、NPCが遠くへ飛ばない) */
    private static final double CARRY_MAX = 64.0;

    private static InteractionResult moveTool(Player player) {
        if (carrying != null) {   // 持ち上げ中は、もう一度クリックで置く(どこをクリックしても)
            stopCarrying(true);
            return InteractionResult.SUCCESS;
        }
        UUID target = CinemaWand.pick(player, true);
        if (target == null) return InteractionResult.PASS;
        NpcData cur = NpcManager.get(target).orElse(null);
        if (cur == null) return InteractionResult.PASS;
        if (NpcManager.isLocked(cur)) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return InteractionResult.SUCCESS;
        }
        if (NpcManager.isPositionLocked(target)) {   // 乗っているNPC・並べたNPCは、位置を変えられない
            say("cinema.tool.move.fixed");
            UiSounds.deny();
            return InteractionResult.SUCCESS;
        }
        NpcManager.select(target);
        carrying = target;
        carryByKey = byKey;   // キーで始めたときは、道具を手に持っていなくても続ける
        // 画面に映っているとおりの視線(カメラ)で、つかんだ点(視線がNPCの当たり判定に当たった点)を決める
        net.minecraft.client.Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        Vec3 look = lookOf(camera);
        carryPlaneY = grabHeight(target, cur, eye, look, player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ENTITY_INTERACTION_RANGE));
        Vec3 at = carryPoint(eye, look, carryPlaneY);
        carryAnchored = at != null;
        carryOffX = at == null ? 0.0 : cur.x() - at.x;
        carryOffZ = at == null ? 0.0 : cur.z() - at.z;
        say("cinema.tool.move.start");
        UiSounds.equip();
        return InteractionResult.SUCCESS;
    }

    private static void stopCarrying(boolean announce) {
        if (carrying == null) return;
        carrying = null;
        carrySession = new Object();
        if (announce) {
            say("cinema.tool.move.end");
            UiSounds.click();
        }
    }

    private static Vec3 lookOf(net.minecraft.client.Camera camera) {
        org.joml.Vector3fc f = camera.forwardVector();
        return new Vec3(f.x(), f.y(), f.z());
    }

    /** つかんだ点の高さ。視線が当たり判定に当たった点の高さ(当たらない・中にいるときは、当たり判定の中央) */
    private static double grabHeight(UUID id, NpcData cur, Vec3 eye, Vec3 look, double reach) {
        net.minecraft.world.phys.AABB bounds = NpcManager.boundsOf(id);
        if (bounds == null) return cur.y();
        net.minecraft.world.phys.AABB box = bounds.inflate(0.2);
        return box.clip(eye, eye.add(look.scale(reach))).map(h -> h.y).orElse(box.getCenter().y);
    }

    /** 視線が、高さ planeY の水平な面に当たる点(X・Zだけ使う)。当たらないときは null */
    private static Vec3 carryPoint(Vec3 eye, Vec3 look, double planeY) {
        if (Math.abs(look.y) < 1.0E-4) return null;
        double t = (planeY - eye.y) / look.y;
        if (t <= 0.0) return null;   // 面が、視線の反対側
        double horizontal = t * Math.sqrt(look.x * look.x + look.z * look.z);
        if (horizontal > CARRY_MAX) t *= CARRY_MAX / horizontal;
        return eye.add(look.scale(t));
    }

    /** 毎フレーム、エンティティを描画用に取り出す直前に呼ぶ(LevelExtractorCarryMixin から)。持ち上げ中のNPCを、視線の先へ動かす */
    public static void carryBeforeExtract(net.minecraft.client.Camera camera) {
        if (carrying == null) return;
        Player player = Minecraft.getInstance().player;
        NpcData cur = NpcManager.get(carrying).orElse(null);
        // NPCが消えた・ロックされた・手から道具が外れた・ワールドを出た: 終わる
        if (player == null || cur == null || (player.getMainHandItem().getItem() != MOVE && !carryByKey)
                || NpcManager.isLocked(cur) || NpcManager.isPositionLocked(carrying)) {
            stopCarrying(false);
            return;
        }
        Vec3 at = carryPoint(camera.position(), lookOf(camera), carryPlaneY);
        if (at == null) return;
        if (!carryAnchored) {
            carryOffX = cur.x() - at.x;
            carryOffZ = cur.z() - at.z;
            carryAnchored = true;
            return;
        }
        double nx = at.x + carryOffX;
        double nz = at.z + carryOffZ;
        if (Math.abs(nx - cur.x()) < 1.0E-6 && Math.abs(nz - cur.z()) < 1.0E-6) return;
        NpcManager.replace(cur.withCoords(nx, cur.y(), nz), carrySession);
    }

    // ---- 削除 ----

    private static void delete(Player player, UUID id) {
        if (NpcManager.isLocked(id)) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return;
        }
        if (player.isShiftKeyDown()) {   // シフト: 確認なしで消す
            NpcManager.remove(id);
            UiSounds.unequip();
            return;
        }
        String name = NpcManager.get(id).map(NpcNames::of).orElse("NPC");
        Minecraft.getInstance().gui.setScreen(new ToolConfirmScreen(
                Tr.get("cinema.ui.confirm.delete", name), Tr.get("cinema.ui.delete"), () -> {
                    NpcManager.remove(id);
                    UiSounds.unequip();
                }));
    }

    // ---- コピー ----

    private static InteractionResult copyTool(Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) {   // 空にする
            copied = null;
            copiedTexts = java.util.Map.of();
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
            copiedTexts = net.kztmc.mc.cinema.npc.NpcTexts.snapshot(target);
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
        NpcManager.paste(copied, copiedTexts, mc.level.dimension().identifier().toString(), at.x, at.y, at.z);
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
        tracking = null;
        carrying = null;
        copied = null;
        copiedTexts = java.util.Map.of();
    }

    private static void say(String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.translatable(key));
    }
}
