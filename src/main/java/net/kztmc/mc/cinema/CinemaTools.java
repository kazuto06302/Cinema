package net.kztmc.mc.cinema;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import net.kztmc.mc.cinema.npc.NpcTexts;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.confirm.ToolConfirmScreen;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

/**
 * The tools, available in singleplayer only. They pick NPCs the same way as the wand.
 * Orient: right-click an NPC to make it keep facing you, right-click again to stop. Sneak: face you once.
 * Delete: right-click an NPC to delete it after a confirmation. Sneak: no confirmation.
 * Copy: right-click an NPC to copy it, the ground to paste it. Sneak: clear the copy.
 * Crack: right-click a block to add or advance cracks. Sneak: remove them.
 * Move: right-click an NPC to lift it, right-click again to put it down. The height does not change.
 */
public final class CinemaTools {
    private CinemaTools() {}

    public static Item ORIENT;
    public static Item DELETE;
    public static Item COPY;
    public static Item MOVE;
    public static Item CRACK;

    private static final Identifier EARLY = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "tools");

    private static NpcData copied;
    private static Map<String, String> copiedTexts = Map.of();   // Name tag, cape and other text settings

    private static Item register(String name, int loreLines) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Cinema.MOD_ID, name));
        return Registry.register(BuiltInRegistries.ITEM, key,
                new Item(new Item.Properties().setId(key).stacksTo(1).overrideDescription("cinema.item." + name)
                        .component(DataComponents.LORE, lore("cinema.item." + name + ".lore", loreLines))));
    }

    /** Glyphs of font/click.json. In lore: %1$s = left click, %2$s = right click, %3$s = shift */
    public static Component clickIcon(char glyph) {
        return Component.literal(String.valueOf(glyph)).withStyle(style -> style
                .withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "click")))
                .withColor(0xFFFFFF).withItalic(false));
    }

    /** Built from the keys prefix.1 to prefix.n */
    public static ItemLore lore(String prefix, int lines) {
        List<Component> out = new ArrayList<>();
        for (int i = 1; i <= lines; i++) {
            out.add(Component.translatable(prefix + "." + i, clickIcon('\uE000'), clickIcon('\uE001'), clickIcon('\uE002'))
                    .withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY)));
        }
        return new ItemLore(out);
    }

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
        if (item == ORIENT && tracking != null) {
            stopTracking(true);
            return InteractionResult.SUCCESS;
        }
        UUID target = CinemaWand.pick(player, true);
        if (target == null) return InteractionResult.PASS;
        if (item == ORIENT) orient(player, target);
        else delete(player, target);
        return InteractionResult.SUCCESS;
    }

    private static InteractionResult crackTool(Player player) {
        int done = player.isShiftKeyDown() ? CrackNpc.erase() : CrackNpc.cycle();
        if (done == CrackNpc.LOCKED) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return InteractionResult.SUCCESS;   // Keep vanilla from handling the click, such as opening a chest
        }
        if (done < 0) return InteractionResult.PASS;
        UiSounds.click();
        return InteractionResult.SUCCESS;
    }

    private static void orient(Player player, UUID id) {
        NpcData cur = NpcManager.get(id).orElse(null);
        if (cur == null || ParticleNpc.is(cur)) return;   // Particles have no direction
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
        NpcManager.select(id);
        tracking = id;
        trackByKey = byKey;   // Started by a key: keep going even if the tool is not in the hand
        lastNanos = System.nanoTime();
        say("cinema.tool.orient.start");
        UiSounds.click();
    }

    private static UUID tracking;
    private static boolean trackByKey;
    private static boolean carryByKey;
    private static boolean byKey;   // A tool is being used by a key right now

    /** Does what a click with the tool would do. Pressing the key again ends tracking or carrying. */
    public static void useByKey(Item item) {
        if (!CinemaWand.available()) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || mc.gui.screen() != null) return;
        byKey = true;
        try {
            if (item == COPY) {
                BlockHitResult hit = mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null;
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

    /** Called right before every frame is drawn (LevelRendererSelectionMixin), so the turn is smooth */
    public static void frame() {
        if (tracking == null) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        NpcData cur = NpcManager.get(tracking).orElse(null);
        if (player == null || cur == null || (player.getMainHandItem().getItem() != ORIENT && !trackByKey)) {
            stopTracking(false);
            return;
        }
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastNanos) / 1.0E9);
        lastNanos = now;
        float ease = (float) (1.0 - Math.exp(-dt * TRACK_RATE));   // Based on elapsed time, so the speed does not depend on fps
        double dx = player.getX() - cur.x();
        double dz = player.getZ() - cur.z();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-3) return;   // Directly above or below: no yaw
        float targetYaw = Mth.wrapDegrees((float) (Mth.atan2(dz, dx) * 57.29577951308232) - 90.0f);
        float targetPitch = CameraNpc.isCamera(cur)
                ? (float) (-Mth.atan2(player.getEyeY() - cur.y(), horizontal) * 57.29577951308232)   // Cameras also turn up and down
                : cur.xRot();
        float dYaw = Mth.wrapDegrees(targetYaw - cur.yRot());
        float dPitch = targetPitch - cur.xRot();
        if (Math.abs(dYaw) < 0.05f && Math.abs(dPitch) < 0.05f) return;
        float yaw = Mth.wrapDegrees(cur.yRot() + dYaw * ease);
        float pitch = cur.xRot() + dPitch * ease;
        NpcManager.replace(cur.withTransform(cur.x(), cur.y(), cur.z(), yaw, pitch, yaw, yaw), trackSession);
    }

    private static Object trackSession = new Object();   // Identifies one tracking session for undo
    private static Object carrySession = new Object();   // Identifies one carry session for undo

    /** Per second. Higher catches up faster */
    private static final double TRACK_RATE = 14.0;

    // The carried NPC keeps its height, and the grabbed point follows the crosshair.
    // It moves right before entities are extracted (LevelExtractorCarryMixin). After drawing, it would lag one frame and shake.
    private static UUID carrying;
    private static double carryPlaneY;   // Height of the grabbed point. The view ray is intersected with this horizontal plane
    private static double carryOffX;
    private static double carryOffZ;   // From the grabbed point to the NPC position
    private static boolean carryAnchored;   // False until the view ray first hits the plane

    /** Keeps the NPC from flying away when looking at the horizon */
    private static final double CARRY_MAX = 64.0;

    private static InteractionResult moveTool(Player player) {
        if (carrying != null) {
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
        if (NpcManager.isPositionLocked(target)) {   // Riding or lined-up NPCs cannot be moved
            say("cinema.tool.move.fixed");
            UiSounds.deny();
            return InteractionResult.SUCCESS;
        }
        NpcManager.select(target);
        carrying = target;
        carryByKey = byKey;
        // Use the camera, which is what the player sees
        Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 eye = camera.position();
        Vec3 look = lookOf(camera);
        carryPlaneY = grabHeight(target, cur, eye, look, player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE));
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

    private static Vec3 lookOf(Camera camera) {
        Vector3fc f = camera.forwardVector();
        return new Vec3(f.x(), f.y(), f.z());
    }

    /** Where the view ray hits the hitbox, or its center if it does not */
    private static double grabHeight(UUID id, NpcData cur, Vec3 eye, Vec3 look, double reach) {
        AABB bounds = NpcManager.boundsOf(id);
        if (bounds == null) return cur.y();
        AABB box = bounds.inflate(0.2);
        return box.clip(eye, eye.add(look.scale(reach))).map(h -> h.y).orElse(box.getCenter().y);
    }

    /** Where the view ray hits the horizontal plane at planeY, or null */
    private static Vec3 carryPoint(Vec3 eye, Vec3 look, double planeY) {
        if (Math.abs(look.y) < 1.0E-4) return null;
        double t = (planeY - eye.y) / look.y;
        if (t <= 0.0) return null;   // The plane is behind the view
        double horizontal = t * Math.sqrt(look.x * look.x + look.z * look.z);
        if (horizontal > CARRY_MAX) t *= CARRY_MAX / horizontal;
        return eye.add(look.scale(t));
    }

    /** Called every frame right before entities are extracted (LevelExtractorCarryMixin) */
    public static void carryBeforeExtract(Camera camera) {
        if (carrying == null) return;
        Player player = Minecraft.getInstance().player;
        NpcData cur = NpcManager.get(carrying).orElse(null);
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

    private static void delete(Player player, UUID id) {
        if (NpcManager.isLocked(id)) {
            say("cinema.tool.locked");
            UiSounds.deny();
            return;
        }
        if (player.isShiftKeyDown()) {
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

    private static InteractionResult copyTool(Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) {
            copied = null;
            copiedTexts = Map.of();
            say("cinema.tool.copy.reset");
            UiSounds.clear();
            return InteractionResult.SUCCESS;
        }
        // When pointing at a block, pasting wins over picking, so it works even inside a large NPC
        UUID target = CinemaWand.pick(player, hit == null);
        if (target != null) {
            NpcData src = NpcManager.get(target).orElse(null);
            if (src == null) return InteractionResult.PASS;
            copied = src;
            copiedTexts = NpcTexts.snapshot(target);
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

    /** The clicked point on a top face, otherwise the bottom center of the block next to the clicked face */
    private static Vec3 pastePoint(BlockHitResult hit) {
        if (hit.getDirection() == Direction.UP) return hit.getLocation();
        BlockPos p = hit.getBlockPos().relative(hit.getDirection());
        return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
    }

    public static void reset() {
        tracking = null;
        carrying = null;
        copied = null;
        copiedTexts = Map.of();
    }

    private static void say(String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.translatable(key));
    }
}
