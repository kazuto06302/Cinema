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
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.world.WorldPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Cinema wand (cinema:wand), available in singleplayer only.
 * Clicking an NPC in reach selects it and opens the editor. Clicking anything else opens the world settings.
 */
public final class CinemaWand {
    private CinemaWand() {}

    public static Item ITEM;

    /** Runs before NpcManager, which consumes right-clicks on NPCs */
    private static final Identifier EARLY = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "wand");

    public static boolean available() {
        return Minecraft.getInstance().hasSingleplayerServer();
    }

    public static void init() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "wand"));
        ITEM = Registry.register(BuiltInRegistries.ITEM, key,
                new Item(new Item.Properties().setId(key).stacksTo(1).overrideDescription("cinema.item.wand")
                        .component(DataComponents.LORE, CinemaTools.lore("cinema.item.wand.lore", 3))));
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

    /** Puts the wand in the held slot in creative mode, otherwise runs /give, which needs OP */
    public static void give() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null) return;

        if (!available()) {
            player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get("cinema.message.wand.singleplayer")));
            return;
        }

        if (player.getAbilities().instabuild) {
            int slot = player.getInventory().getSelectedSlot();
            ItemStack stack = create();
            player.getInventory().setItem(slot, stack);
            mc.gameMode.handleCreativeModeItemAdd(stack, 36 + slot);
            player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get("cinema.message.wand.added")));
            return;
        }

        if (!hasOp(player)) {
            player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get("cinema.message.wand.no_permission")));
            return;
        }
        player.connection.sendCommand(giveCommand());
        player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get("cinema.message.wand.give")));
    }

    /** If the permission cannot be read in this version, returns true and lets the server decide */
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
        NpcManager.select(target);
        CinemaState.worldOpen = target == null;
        if (target == null) WorldPanel.showWorld();
        mc.gui.setScreen(new CinemaScreen());
        return InteractionResult.SUCCESS;
    }

    private static double reach(Player player) {
        return player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
    }

    /** The closest NPC in reach along the view ray, or null */
    static UUID pick(Player player, boolean allowInside) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(reach(player)));
        UUID best = null;
        double bestDist = Double.MAX_VALUE;
        UUID inside = null;   // An NPC whose hitbox contains the eye, such as a large ender dragon
        double insideSize = Double.MAX_VALUE;
        for (NpcData d : NpcManager.defs()) {
            if (ParticleNpc.is(d)) {   // The range box would be too large, so test each particle
                Optional<Vec3> particleHit = ParticleNpc.hit(d, from, to);
                if (particleHit.isPresent()) {
                    double dist = from.distanceToSqr(particleHit.get());
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = d.id();
                    }
                }
                continue;
            }
            AABB bounds = NpcManager.boundsOf(d.id());
            if (bounds == null) continue;
            AABB box = bounds.inflate(0.2);
            if (box.contains(from)) {   // clip() returns nothing from inside, so prefer the smallest one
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
        return best != null ? best : (allowInside ? inside : null);
    }
}