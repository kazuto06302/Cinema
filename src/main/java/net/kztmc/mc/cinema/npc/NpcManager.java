package net.kztmc.mc.cinema.npc;

import com.mojang.authlib.GameProfile;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.CinemaTools;
import net.kztmc.mc.cinema.entity.*;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.MissingModsScreen;
import net.kztmc.mc.cinema.ui.panel.world.FaceLines;
import net.kztmc.mc.cinema.ui.panel.world.RenderToggles;
import net.kztmc.mc.cinema.ui.panel.world.WorldColors;
import net.kztmc.mc.cinema.ui.panel.world.WorldSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Holds the NPC definitions and spawns them as client-side entities.
 * The definitions are what counts and entities are disposable: they are spawned again in tick after a chunk unload or a dimension
 * change.
 */
public final class NpcManager {
    private static final List<NpcData> DEFS = new ArrayList<>();
    private static final Map<UUID, Entity> LIVE = new HashMap<>();
    /** Entity (and its parts) to NPC id, or the id of the original NPC for clones. Avoids searching all NPCs on every draw */
    private static final Map<Entity, UUID> OWNERS = Collections.synchronizedMap(new IdentityHashMap<>());
    /** NPC id to index in DEFS. find corrects outdated entries */
    private static final Map<UUID, Integer> INDEX = new ConcurrentHashMap<>();

    private static ClientLevel liveLevel;
    private static HolderLookup.Provider registries;
    private static String worldKey;
    private static boolean dirty;
    private static int saveCooldown;
    private static UUID selected;
    public static final String LOCK = "locked";
    public static final String RIM_ON = "rimon";   // 1 = on
    public static final String RIM = "rim";   // Strength (0 to 100), 0 = invisible, 100 if missing
    public static final String RIM_RANGE = "rimrange";   // 0 to 100
    public static final String RIM_TAPER = "rimtaper";   // Thinner toward the ends (0 to 200). Above 100 it fades out on the way
    public static final String RIM_BLUR = "rimblur";   // 0 to 100
    public static final String RIM_COLOR = "rimcolor";   // 0xRRGGBB, white if missing
    public static final String RIM_GLOW = "rimglow";   // Strength of the glow (0 to 100), 0 = none, 15 by default
    public static final String RIM_GLOW_WIDTH = "rimglowwidth";   // Width of the glow (0 to 100)
    public static final String RIM_ANGLE = "rimangle";   // On-screen angle in degrees, 0 = right, 90 = up
    public static final String OPACITY = "opacity";   // 0 to 100, 100 if missing
    public static final String HIDE = "hidden";   // 1 = hidden

    private static int nextEntityId = 0x40000000;
    private static final Set<String> UNKNOWN_TYPES = new HashSet<>();   // Already warned about in this world
    private static boolean transientApply;   // Do not rebuild Ride groups while applying clones

    private static final Set<EntityRenderState> NPC_STATES = Collections.newSetFromMap(new IdentityHashMap<>());

    private NpcManager() {}

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            leave();   // Finish leaving the previous world first, which also saves pending changes
            registries = handler.registryAccess();
            worldKey = NpcStorage.worldKey(client);
            SkinResolver.retryAll();   // Try skins again that were given up on
            DEFS.clear();
            boolean known = NpcStorage.visited(worldKey);
            DEFS.addAll(NpcStorage.load(worldKey, registries));
            NpcTexts.load(worldKey);
            NpcGroups.load(worldKey);
            RenderToggles.loadWorld(worldKey);
            WorldSettings.loadWorld(worldKey, known);
            WorldColors.loadWorld(worldKey, known);
            FaceLines.loadWorld(worldKey);
            WorldSettings.resetHistory();
            client.execute(WorldSettings::applyOnJoin);
            clearHistory();
            NpcGroups.suspendOversized();
            LIVE.clear();
            OWNERS.clear();
            NpcFill.reset();
            BlockProps.reset();
            CrackNpc.reset();
            ParticleNpc.reset();
            CinemaTools.reset();
            SceneFreeze.clearRegistry();
            liveLevel = null;
            selected = null;
            Cinema.LOGGER.info("Loaded {} NPC(s) for {}", DEFS.size(), worldKey);
            UNKNOWN_TYPES.clear();
            MissingModsScreen.joined(hasNpc());
        });
        // DISCONNECT fires on the network thread, so tick cleans up once the level is gone
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (dirty) saveNow();
            WorldSettings.saveIfDirty();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            long start = System.nanoTime();
            tick(client);
            Dev.npcTick(System.nanoTime() - start);
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                SceneFreeze.isFrozenNpc(entity) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    /** Render thread only. Saves pending changes before clearing */
    private static void leave() {
        if (worldKey == null) return;
        Dev.log("World", "leaving {} with {} entries", worldKey, DEFS.size());
        if (dirty) saveNow();
        WorldSettings.saveIfDirty();
        LIVE.clear();
        OWNERS.clear();
        NpcFill.reset();
        BlockProps.reset();
        CrackNpc.reset();
        ParticleNpc.reset();
        CinemaTools.reset();
        SceneFreeze.clearRegistry();
        DEFS.clear();
        clearHistory();
        NpcTexts.clear();
        NpcGroups.clear();
        RenderToggles.leaveWorld();
        WorldSettings.leaveWorld();
        WorldColors.leaveWorld();
        FaceLines.leaveWorld();
        liveLevel = null;
        worldKey = null;
        selected = null;
    }

    /** Needed by the codecs. Null outside of a world */
    public static HolderLookup.Provider registries() {
        return registries;
    }

    public static List<NpcData> defs() {
        return List.copyOf(DEFS);
    }

    public static Optional<NpcData> get(UUID id) {
        return Optional.ofNullable(find(id));
    }

    private static NpcData find(UUID id) {
        if (id == null) return null;
        Integer at = INDEX.get(id);
        if (at != null && at < DEFS.size()) {
            NpcData d = DEFS.get(at);
            if (d.id().equals(id)) return d;
        }
        for (int i = 0; i < DEFS.size(); i++) {   // The order changed, so search and remember
            NpcData d = DEFS.get(i);
            if (!d.id().equals(id)) continue;
            INDEX.put(id, i);
            return d;
        }
        INDEX.remove(id);
        return null;
    }

    /** Includes hitbox parts. For clones, id is the original NPC */
    static void own(Entity e, UUID id) {
        OWNERS.put(e, id);
        for (Entity part : EntityIds.subEntities(e)) OWNERS.put(part, id);
    }

    static void disown(Entity e) {
        OWNERS.remove(e);
        for (Entity part : EntityIds.subEntities(e)) OWNERS.remove(part);
    }

    /** Null if it is not an NPC */
    private static NpcData dataOf(Entity e) {
        return find(OWNERS.get(e));
    }

    public static UUID selectedId() {
        return selected;
    }

    /** The NPC outlined as selected. Unlike selectedId, only while the editor is open */
    public static UUID highlightedId() {
        return Minecraft.getInstance().gui.screen() instanceof CinemaScreen ? selected : null;
    }

    public static Optional<NpcData> selectedData() {
        return selected == null ? Optional.empty() : get(selected);
    }

    public static void select(UUID id) {
        selected = id;
        if (id != null) NpcGroups.select(null);
    }

    private static boolean hasNpc() {
        for (NpcData d : DEFS) if (!CameraNpc.isCamera(d)) return true;
        return false;
    }

    public static void add(NpcData data) {
        if (!CameraNpc.isCamera(data) && !hasNpc()) MissingModsScreen.request();
        record(null);
        DEFS.add(data);
        Dev.log("NPC", "added {} {} {}", data.kind(), data.entityType(), data.id());
        selected = data.id();
        NpcGroups.select(null);
        dirty = true;
    }

    public static NpcData spawnAtPlayer(String kind, String entityType, String skin) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return null;
        float faceYaw = p.getYRot() + 180f;
        NpcData data = NpcData.create(kind, entityType, skin,
                mc.level.dimension().identifier().toString(),
                p.getX(), p.getY(), p.getZ(), faceYaw);
        add(data);
        return data;
    }

    /** Also applies it to the living entity at once */
    public static void replace(NpcData data) {
        replace(data, null);
    }

    /** For tools that keep changing an NPC. Changes with the same session are one undo step */
    public static void replace(NpcData data, Object session) {
        for (int i = 0; i < DEFS.size(); i++) {
            if (DEFS.get(i).id().equals(data.id())) {
                NpcData old = DEFS.get(i);
                if (isLocked(old) && isLocked(data) && !old.equals(data)) return;
                if (!old.equals(data)) record(session);
                DEFS.set(i, data);
                if (NpcData.BLOCK.equals(data.kind()) && liveLevel != null) BlockProps.sync(liveLevel, data);
                if (CrackNpc.is(data) && liveLevel != null) CrackNpc.sync(liveLevel, data);
                if (ParticleNpc.is(data) && liveLevel != null) ParticleNpc.sync(liveLevel, data);
                Entity e = LIVE.get(data.id());
                if (e != null && !e.isRemoved()) applyState(e, data);
                dirty = true;
                return;
            }
        }
    }

    public static void setSkin(UUID id, String name) {
        NpcData old = get(id).orElse(null);
        if (old == null || !NpcData.PLAYER.equals(old.kind()) || isLocked(old)) return;
        NpcData data = old.withSkin(name);
        if (data.equals(old)) return;
        replace(data);
        respawn(id);
    }

    public static void respawn(UUID id) {
        despawn(id);
    }

    public static void remove(UUID id) {
        if (isLocked(id)) return;
        forceRemove(id);
    }

    /** Also deletes locked NPCs in it */
    public static void removeGroup(UUID groupId) {
        List<NpcGroups.Group> subs = NpcGroups.descendantsOf(groupId);
        Set<UUID> ids = new HashSet<>();
        ids.add(groupId);
        for (NpcGroups.Group s : subs) ids.add(s.id());
        for (NpcData d : List.copyOf(DEFS)) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && ids.contains(g.id())) forceRemove(d.id());
        }
        for (int i = subs.size() - 1; i >= 0; i--) NpcGroups.remove(subs.get(i).id());
        NpcGroups.remove(groupId);
    }

    private static void forceRemove(UUID id) {
        if (get(id).isPresent()) record(null);
        DEFS.removeIf(d -> d.id().equals(id));
        Dev.log("NPC", "removed {}", id);
        NpcTexts.remove(id);
        NpcGroups.forgetNpc(id);
        despawn(id);
        if (id.equals(selected)) selected = null;
        dirty = true;
        NpcRides.refresh();
    }

    /** For example after leaving a Ride group, to return to the saved position */
    static void reapply(UUID id) {
        NpcData d = get(id).orElse(null);
        Entity e = LIVE.get(id);
        if (d != null && e != null && !e.isRemoved()) applyState(e, d);
    }

    // ---- Undo and redo: NPCs, groups, texts and the render panel, up to 20 steps per world ----

    private static final int UNDO_MAX = 20;

    private record Snapshot(List<NpcData> defs, UUID selected, NpcGroups.Memento groups, Map<UUID, Map<String, String>> texts,
                            WorldSettings.State world) {}

    private static final ArrayDeque<Snapshot> UNDO = new ArrayDeque<>();
    private static final ArrayDeque<Snapshot> REDO = new ArrayDeque<>();
    // Counts clicks and key presses. Changes within the same operation are merged into one step
    private static long operation;
    private static long recordedOperation = -1;
    private static Object recordedSession;   // Session of the last recorded change
    private static boolean restoring;

    private static void clearHistory() {
        UNDO.clear();
        REDO.clear();
        forgetMerge();
    }

    private static void forgetMerge() {
        recordedOperation = -1;
        recordedSession = null;
    }

    /** Later changes become a separate undo step */
    public static void beginOperation() {
        operation++;
    }

    /** Call it before changing several things, such as texts too, so that one undo restores all of them */
    public static void recordOperation() {
        record(null);
    }

    /** For results that arrive later, such as random skins. Keeps them apart from what the player did meanwhile */
    public static void separately(Runnable change) {
        beginOperation();
        try {
            change.run();
        } finally {
            beginOperation();
        }
    }

    private static int heldButtons;   // Mouse buttons held down, as bits
    private static long presses;

    public static void mouseButton(int button, boolean down) {
        int bit = 1 << (button & 31);
        if (down) {
            heldButtons |= bit;
            presses++;
            beginOperation();
        } else {
            heldButtons &= ~bit;
        }
    }

    /** Keys pressed during a drag, such as modifiers, do not split it */
    public static void keyOperation() {
        if (heldButtons == 0) beginOperation();
    }

    private static Snapshot snapshot() {
        Map<UUID, Map<String, String>> texts = new HashMap<>();
        for (NpcData d : DEFS) {
            Map<String, String> t = NpcTexts.snapshot(d.id());
            if (!t.isEmpty()) texts.put(d.id(), t);
        }
        return new Snapshot(List.copyOf(DEFS), selected, NpcGroups.snapshot(), texts, WorldSettings.state());
    }

    /**
     * Call it right before a change. Only the first change of an operation is recorded.
     * session: for tools whose changes stay together even if keys are pressed meanwhile, such as while walking
     */
    private static void record(Object session) {
        if (restoring || worldKey == null) return;
        if (recordedSession == null && operation == recordedOperation) return;
        if (session != null && session.equals(recordedSession)) return;
        UNDO.addLast(snapshot());
        while (UNDO.size() > UNDO_MAX) UNDO.removeFirst();
        REDO.clear();
        Dev.log("Undo", "recorded step {} of {} (session {})", UNDO.size(), UNDO_MAX, session);
        recordedOperation = operation;
        recordedSession = session;
    }

    static void recordChange() {
        record(null);
    }

    /** Call it right before changing a text. Typing in one field is one step until the mouse is pressed again */
    static void recordText(UUID id, String key) {
        record(id + ":" + key + ":" + presses);
    }

    public static boolean canUndo() {
        return !UNDO.isEmpty();
    }

    public static boolean canRedo() {
        return !REDO.isEmpty();
    }

    public static boolean undo() {
        if (UNDO.isEmpty() || worldKey == null) return false;
        REDO.addLast(snapshot());
        while (REDO.size() > UNDO_MAX) REDO.removeFirst();
        restore(UNDO.removeLast());
        Dev.log("Undo", "undone, {} steps left", UNDO.size());
        return true;
    }

    public static boolean redo() {
        if (REDO.isEmpty() || worldKey == null) return false;
        UNDO.addLast(snapshot());
        while (UNDO.size() > UNDO_MAX) UNDO.removeFirst();
        restore(REDO.removeLast());
        Dev.log("Undo", "redone, {} steps left", REDO.size());
        return true;
    }

    private static void restore(Snapshot s) {
        restoring = true;
        try {
            Map<UUID, NpcData> before = new HashMap<>();
            for (NpcData d : DEFS) before.put(d.id(), d);
            Set<UUID> next = new HashSet<>();
            for (NpcData d : s.defs()) next.add(d.id());
            for (UUID id : before.keySet()) {
                if (next.contains(id)) continue;
                despawn(id);   // Not in the restored state
                NpcTexts.remove(id);
            }
            DEFS.clear();
            DEFS.addAll(s.defs());
            for (NpcData d : s.defs()) {
                NpcData old = before.get(d.id());
                if (old == null) {   // It is back: restore its texts. tick spawns the entity
                    NpcTexts.restore(d.id(), s.texts().getOrDefault(d.id(), Map.of()));
                    continue;
                }
                Map<String, String> texts = s.texts().getOrDefault(d.id(), Map.of());
                boolean textsChanged = !NpcTexts.snapshot(d.id()).equals(texts);
                if (textsChanged) NpcTexts.replaceAll(d.id(), texts);
                if (old.equals(d) && !textsChanged) continue;
                if (!old.kind().equals(d.kind()) || !old.entityType().equals(d.entityType()) || !old.skin().equals(d.skin())) {
                    despawn(d.id());   // Another type or skin, so let tick spawn it again
                    continue;
                }
                if (NpcData.BLOCK.equals(d.kind()) && liveLevel != null) BlockProps.sync(liveLevel, d);
                if (CrackNpc.is(d) && liveLevel != null) CrackNpc.sync(liveLevel, d);
                if (ParticleNpc.is(d) && liveLevel != null) ParticleNpc.sync(liveLevel, d);
                Entity e = LIVE.get(d.id());
                if (e != null && !e.isRemoved()) applyState(e, d);
            }
            NpcGroups.restore(s.groups());   // Also brings back deleted groups
            selected = s.selected() != null && next.contains(s.selected()) ? s.selected() : null;
            if (selected != null) NpcGroups.select(null);
            NpcRides.refresh();
            WorldSettings.restore(s.world());
            dirty = true;
        } finally {
            restoring = false;
            forgetMerge();   // Later changes become a separate step
        }
    }

    private static void tick(Minecraft mc) {
        Cinema.level = mc.level;
        ClientLevel level = Cinema.level;
        if (level == null) {
            leave();
            return;
        }
        if (mc.player == null || worldKey == null) return;

        if (level != liveLevel) {
            LIVE.clear();
            OWNERS.clear();
            NpcFill.reset();
            BlockProps.reset();
            CrackNpc.reset();
            ParticleNpc.reset();
            liveLevel = level;
            SceneFreeze.clearRegistry();
        }

        String dim = level.dimension().identifier().toString();
        for (NpcData def : DEFS) {
            if (NpcData.BLOCK.equals(def.kind())) {
                if (def.dimension().equals(dim)) BlockProps.sync(level, def);
                else BlockProps.remove(def.id());
                continue;
            }
            if (CrackNpc.is(def)) {   // Vanilla removes it after a while, so set it again on every tick
                if (def.dimension().equals(dim)) CrackNpc.sync(level, def);
                else CrackNpc.remove(def.id());
                continue;
            }
            if (CameraNpc.isCamera(def) || ImageNpc.is(def) || ModelNpc.is(def) || GuiNpc.is(def)) continue;
            if (ParticleNpc.is(def)) {
                if (def.dimension().equals(dim)) ParticleNpc.sync(level, def);
                else ParticleNpc.remove(def.id());
                continue;
            }
            if (!def.dimension().equals(dim)) {
                despawn(def.id());
                continue;
            }
            Entity e = LIVE.get(def.id());
            if (e != null && !e.isRemoved()) continue;

            int cx = SectionPos.blockToSectionCoord(def.x());
            int cz = SectionPos.blockToSectionCoord(def.z());
            if (!level.hasChunk(cx, cz)) continue;
            spawn(level, def);
        }

        NpcRides.refresh();
        NpcFill.refresh(level);

        if (dirty) {   // Saves 40 ticks after the first change
            if (saveCooldown <= 0) saveCooldown = 40;
            if (--saveCooldown <= 0) saveNow();
        }
    }

    private static void saveNow() {
        if (worldKey != null && registries != null) {
            long start = System.nanoTime();
            NpcStorage.save(worldKey, registries, DEFS);
            NpcTexts.save(worldKey);
            NpcGroups.save(worldKey);
            Dev.log("Save", "{} entries to {} in {} ms", DEFS.size(), worldKey, Dev.ms(start));
        }
        dirty = false;
        saveCooldown = 0;
    }

    private static void spawn(ClientLevel level, NpcData def) {
        Entity e = createEntity(level, def);
        if (e == null) return;
        nextEntityId = EntityIds.assign(e, nextEntityId);
        SceneFreeze.register(e);   // Register first, so there is a place for the partial tick
        EntityTweaks.prepare(e);
        applyState(e, def);
        level.addEntity(e);
        Entity old = LIVE.put(def.id(), e);
        Dev.log("NPC", "spawned {} {} as entity {} at {}, {}, {}{}", def.entityType(), def.id(), e.getId(), def.x(), def.y(), def.z(),
                old != null ? " (again)" : "");
        if (old != null) {   // Its chunk was unloaded
            disown(old);
            SceneFreeze.unregister(old);
        }
        own(e, def.id());
        NpcRides.refresh();
    }

    private static void despawn(UUID id) {
        BlockProps.remove(id);
        CrackNpc.remove(id);
        ParticleNpc.remove(id);
        Entity e = LIVE.remove(id);
        if (e != null) Dev.log("NPC", "despawned {} (entity {})", id, e.getId());
        if (e != null) disown(e);
        if (e != null) SceneFreeze.unregister(e);
        if (e != null && liveLevel != null) {
            liveLevel.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
        }
    }

    /** For clones: spawns the entity without adding it to LIVE */
    static Entity spawnTransient(ClientLevel level, NpcData def) {
        Entity e = createEntity(level, def);
        if (e == null) return null;
        nextEntityId = EntityIds.assign(e, nextEntityId);
        SceneFreeze.register(e);
        EntityTweaks.prepare(e);
        applyTransient(e, def);
        level.addEntity(e);
        return e;
    }

    static void applyTransient(Entity e, NpcData d) {
        transientApply = true;
        try {
            applyState(e, d);
        } finally {
            transientApply = false;
        }
    }

    static void despawnTransient(Entity e) {
        SceneFreeze.unregister(e);
        if (liveLevel != null) liveLevel.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
    }

    private static Entity createEntity(ClientLevel level, NpcData def) {
        if (NpcData.BLOCK.equals(def.kind()) || CrackNpc.is(def) || CameraNpc.isCamera(def) || ParticleNpc.is(def) || ImageNpc.is(def) || ModelNpc.is(def) || GuiNpc.is(def)) return null;
        if (NpcData.PLAYER.equals(def.kind())) {
            String name = def.skin().orElse("");
            GameProfile profile = new GameProfile(def.id(), name.isBlank() ? "NPC" : name);
            return new NpcPlayer(level, profile, SkinResolver.forName(name));
        }
        Identifier typeId = Identifier.tryParse(def.entityType());
        Optional<EntityType<?>> type = typeId == null
                ? Optional.empty()
                : BuiltInRegistries.ENTITY_TYPE.getOptional(typeId);
        if (type.isEmpty()) {
            // tick tries again every time, so only warn once per type
            if (UNKNOWN_TYPES.add(def.entityType())) Cinema.LOGGER.warn("Unknown entity type: {}", def.entityType());
            return null;
        }
        return type.get().create(level, EntitySpawnReason.LOAD);
    }

    /** Used both for spawning and editing. Calling it again changes nothing */
    private static void applyState(Entity e, NpcData d) {
        d = NpcFill.arrange(d);
        EntityProfiles.of(e).applyOptions(e, d.options());
        EntityFlags.apply(e, d.options());
        e.setPos(d.x(), d.y(), d.z());
        for (Entity part : EntityIds.subEntities(e)) {
            part.setPos(e.getX(), e.getY(), e.getZ());
            part.setOldPosAndRot();
        }
        e.noPhysics = true;
        e.xo = e.xOld = e.getX();
        e.yo = e.yOld = e.getY();
        e.zo = e.zOld = e.getZ();
        e.setYRot(d.yRot());
        e.setXRot(d.xRot());
        e.yRotO = d.yRot();
        e.xRotO = d.xRot();
        e.setNoGravity(true);

        NpcPose pose = d.npcPose();
        pose.apply(e, EntityProfiles.of(e).poses().contains(NpcPose.SITTING));

        if (e instanceof NpcPlayer player) {
            player.setModelName(d.model().orElse(null));
        }
        if (e instanceof Mob mob) {
            mob.setNoAi(true);
        }
        if (e instanceof LivingEntity living) {
            living.yHeadRot = d.headYRot();
            living.yHeadRotO = d.headYRot();
            living.yBodyRot = d.bodyYRot();
            living.yBodyRotO = d.bodyYRot();
            boolean animalGear = EntityProfiles.of(e).hasAnimalGear();
            var animalLayout = AnimalSlots.of(d.entityType());   // Horses, pigs, wolves and so on have their own slots
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                living.setItemSlot(slot, animalLayout != null
                        ? AnimalSlots.stackFor(d, animalLayout, slot)
                        : stackFor(d, slot, animalGear));
            }
            if (animalLayout != null) AnimalSlots.applyChest(e, d, animalLayout);
        }
        EntityProfiles.of(e).applyTransform(e);
        EntityTweaks.applyAnim(e, d.animTickOrDefault(), d.options());
        EntityMotion.apply(e, d.options(), SceneFreeze.partialTickOf(e));
        EntityProfiles.of(e).applyData(e, d);
        EntityRotation.set(e, d.option(EntityRotation.X, 0), d.option(EntityRotation.Z, 0));
        PartEdits.set(e, d);
        if (!transientApply) NpcRides.refresh();
        NpcRides.refresh();
    }

    public static Entity entityOf(UUID id) {
        return LIVE.get(id);
    }

    /** For mobs with animal gear, chest means the body item and legs the saddle, and the real chest and legs slots stay empty */
    private static ItemStack stackFor(NpcData d, EquipmentSlot slot, boolean animalGear) {
        EquipmentSlot source = slot;
        if (animalGear) {
            switch (slot) {
                case BODY -> source = EquipmentSlot.CHEST;
                case SADDLE -> source = EquipmentSlot.LEGS;
                case CHEST, LEGS -> {
                    return ItemStack.EMPTY;
                }
                default -> { }
            }
        }
        ItemStack stack = d.equipment().get(source.getName());
        return stack == null ? ItemStack.EMPTY : stack.copy();
    }

    public static void duplicate(UUID id) {
        get(id).ifPresent(src -> {
            record(null);
            UUID newId = UUID.randomUUID();
            NpcData copy = src.withId(newId).withOption(LOCK, 0).withTransform(src.x() + 1.0, src.y(), src.z(),
                    src.yRot(), src.xRot(), src.headYRot(), src.bodyYRot());
            NpcTexts.copy(id, newId);
            NpcGroups.copyMembership(id, newId);
            add(copy);   // tick spawns the entity
        });
    }

    /**
     * Copies a group with its NPCs and nested groups, at the same position and right after the original. "_copied" is added to
     * the name
     */
    public static NpcGroups.Group duplicateGroup(UUID groupId) {
        NpcGroups.Group g = duplicateGroupInner(groupId);
        if (g == null) return null;
        NpcGroups.Group parent = NpcGroups.parentOf(groupId);
        NpcGroups.setParent(g.id(), parent == null ? null : parent.id());
        NpcGroups.move(g.id(), groupId, false);
        return g;
    }

    private static NpcGroups.Group duplicateGroupInner(UUID groupId) {
        NpcGroups.Group src = NpcGroups.find(groupId);
        if (src == null) return null;
        List<NpcData> members = new ArrayList<>();
        Map<UUID, UUID> idMap = new HashMap<>();
        for (NpcData d : DEFS) {
            NpcGroups.Group mg = NpcGroups.groupOf(d.id());
            if (mg != null && mg.id().equals(groupId)) {
                members.add(d);
                idMap.put(d.id(), UUID.randomUUID());
            }
        }
        NpcGroups.Group g = NpcGroups.importJson(NpcGroups.toJson(groupId), idMap, true);
        if (g == null) return null;
        NpcGroups.rename(g.id(), src.displayName() + "_copied");
        for (NpcData d : members) {
            UUID newId = idMap.get(d.id());
            NpcData copy = d.withId(newId).withOption(LOCK, 0);
            NpcTexts.copy(d.id(), newId);
            add(copy);
            NpcGroups.assign(newId, g.id());
        }
        for (NpcGroups.Group child : NpcGroups.childrenOf(groupId)) {
            NpcGroups.Group sub = duplicateGroupInner(child.id());
            if (sub != null) NpcGroups.setParent(sub.id(), g.id());
        }
        NpcGroups.select(g.id());
        return g;
    }

    /** Keeps the rotation, unlocks the copy and puts it in no group */
    public static void paste(NpcData src, Map<String, String> texts, String dimension, double x, double y, double z) {
        record(null);
        UUID newId = UUID.randomUUID();
        NpcData copy = new NpcData(newId, src.kind(), src.entityType(), src.skin(), dimension, x, y, z,
                src.yRot(), src.xRot(), src.headYRot(), src.bodyYRot(), src.equipment(), src.style())
                .withOption(LOCK, 0);
        NpcTexts.restore(newId, texts);
        add(copy);
    }

    public static void markDirty() {
        dirty = true;
        NpcRides.refresh();
    }

    public static boolean isNpc(Entity entity) {
        return OWNERS.containsKey(entity);
    }

    /** Whether a Ride or Fill group sets its position */
    public static boolean isPositionLocked(UUID id) {
        if (CameraNpc.isCamera(id)) return false;
        return NpcRides.isRider(id) || NpcFill.isArranged(id);
    }

    public static void registerState(EntityRenderState state) {
        NPC_STATES.add(state);
    }

    public static boolean isNpcState(EntityRenderState state) {
        return NPC_STATES.contains(state);
    }

    public static void clearStates() {
        NPC_STATES.clear();
    }

    /** Keeps the rotation, but changes the dimension if needed */
    public static void moveToPlayer(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (NpcRides.isRider(id)) return;
        if (isPositionLocked(id)) return;
        if (p == null || mc.level == null) return;
        String dimension = mc.level.dimension().identifier().toString();
        get(id).ifPresent(cur -> replace(CameraNpc.isCamera(cur)
                ? atEyes(cur.withDimension(dimension), p)   // A camera takes over the view of the player
                : cur.withDimension(dimension).withTransform(p.getX(), p.getY(), p.getZ(),
                        cur.yRot(), cur.xRot(), cur.headYRot(), cur.bodyYRot())));
    }

    private static NpcData atEyes(NpcData d, LocalPlayer p) {
        float yaw = Mth.wrapDegrees(p.getYRot());
        return d.withTransform(p.getX(), p.getEyeY(), p.getZ(), yaw, p.getXRot(), yaw, yaw);
    }

    public static void spawnCamera() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        add(atEyes(NpcData.create(NpcData.CAMERA, CameraNpc.TYPE, null,
                mc.level.dimension().identifier().toString(), 0, 0, 0, 0f), p));
    }

    /** The center of the area is at eye level */
    public static void spawnParticle() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        add(NpcData.create(NpcData.PARTICLE, ParticleNpc.DEFAULT_TYPE, null,
                mc.level.dimension().identifier().toString(), p.getX(), p.getY() + 1.0, p.getZ(), 0f)
                .withOption(ParticleNpc.COUNT, ParticleNpc.DEFAULT_COUNT)
                .withOption(ParticleNpc.SIZE_X, ParticleNpc.DEFAULT_SIZE)
                .withOption(ParticleNpc.SIZE_Y, ParticleNpc.DEFAULT_SIZE)
                .withOption(ParticleNpc.SIZE_Z, ParticleNpc.DEFAULT_SIZE));
    }

    /** Starts with the inventory, 2 blocks ahead at eye level, facing the player */
    public static void spawnGui() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.GUI, GuiNpc.DEFAULT_TEXTURE, null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.5, p.getEyeY(), p.getZ() + Math.cos(yaw) * 2.5, p.getYRot() + 180f)
                .withOption(GuiNpc.WIDTH, GuiNpc.DEFAULT_WIDTH));
    }

    /** The HUD is a special image of a GUI panel, with the hotbar, health, food and experience in one */
    public static void spawnHud() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.GUI, HudTextures.preset(), null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.5, p.getEyeY(), p.getZ() + Math.cos(yaw) * 2.5, p.getYRot() + 180f)
                .withOption(GuiNpc.WIDTH, 18));
    }

    /** Starts with a vanilla furnace */
    public static void spawnModel() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.MODEL, ModelNpc.DEFAULT_REF, null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.0, p.getY(), p.getZ() + Math.cos(yaw) * 2.0, p.getYRot() + 180f));
    }

    /** Places the chosen image 2 blocks ahead at eye level, facing the player. Does nothing if canceled */
    public static void spawnImage() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        String file = ImageNpc.choose();
        if (file == null) return;
        double yaw = Math.toRadians(p.getYRot());
        add(NpcData.create(NpcData.IMAGE, file, null, mc.level.dimension().identifier().toString(),
                p.getX() - Math.sin(yaw) * 2.0, p.getEyeY(), p.getZ() + Math.cos(yaw) * 2.0, p.getYRot() + 180f)
                .withOption(ImageNpc.WIDTH, ImageNpc.DEFAULT_WIDTH));
    }

    public static void faceToPlayer(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        get(id).ifPresent(cur -> {
            double dx = p.getX() - cur.x();
            double dz = p.getZ() - cur.z();
            if (dx * dx + dz * dz < 1.0E-6) return;   // Directly above or below: no yaw
            float yaw = Mth.wrapDegrees(
                    (float) (Mth.atan2(dz, dx) * 57.29577951308232) - 90.0f);
            // Cameras also turn up and down
            float pitch = CameraNpc.isCamera(cur)
                    ? (float) (-Mth.atan2(p.getEyeY() - cur.y(), Math.sqrt(dx * dx + dz * dz)) * 57.29577951308232)
                    : cur.xRot();
            replace(cur.withTransform(cur.x(), cur.y(), cur.z(), yaw, pitch, yaw, yaw));
        });
    }

    /** Sets the client position directly. The server learns it from the usual movement packets. Does not work across dimensions */
    public static void teleportPlayerTo(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        get(id).ifPresent(d -> {
            if (!d.dimension().equals(mc.level.dimension().identifier().toString())) {
                p.sendOverlayMessage(Component.literal(
                        "[Cinema] " + Tr.get("cinema.message.teleport.dimension")));
                return;
            }
            if (CameraNpc.isCamera(d)) {   // Match the eye position and view of the camera
                p.setPos(d.x(), d.y() - p.getEyeHeight(), d.z());
                p.setYRot(d.yRot());
                p.setXRot(d.xRot());
            } else {
                p.setPos(d.x(), d.y(), d.z());
            }
            p.setDeltaMovement(Vec3.ZERO);   // Stop falling and other motion
            p.setOldPosAndRot();   // Avoids sliding across the distance
        });
    }

    /** Moves the last NPC of the group to the nearest .5, once when snapping is turned on */
    public static void snapBase(UUID groupId) {
        NpcData base = null;
        for (NpcData d : DEFS) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && g.id().equals(groupId)) base = d;   // Last in the list
        }
        if (base == null) return;
        replace(base.withCoords(Math.floor(base.x()) + 0.5, base.y(), Math.floor(base.z()) + 0.5));
    }

    /** target = null moves it to the end */
    public static void move(UUID id, UUID target, boolean before) {
        NpcData moving = get(id).orElse(null);
        if (moving == null) return;
        record(null);
        DEFS.remove(moving);
        int index = DEFS.size();
        if (target != null) {
            for (int i = 0; i < DEFS.size(); i++) {
                if (DEFS.get(i).id().equals(target)) {
                    index = before ? i : i + 1;
                    break;
                }
            }
        }
        DEFS.add(index, moving);
        dirty = true;
    }

    public static boolean isLocked(NpcData d) {
        return d.option(LOCK, 0) == 1;
    }

    public static boolean isLocked(UUID id) {
        return get(id).map(NpcManager::isLocked).orElse(false);
    }

    /** 0 to 1. With cut, NPCs are drawn opaque and the opacity is applied to the image, so the background color does not mix in */
    public static float opacity(NpcData d) {
        if (CameraPreview.cuttingNpc()) return 1f;
        return savedOpacity(d);
    }

    public static float savedOpacity(NpcData d) {
        return Math.clamp(d.option(OPACITY, 100), 0, 100) / 100f;
    }

    /** White with the opacity as alpha, for vertex colors */
    public static int whiteAlpha(NpcData d) {
        return (Math.round(opacity(d) * 255f) << 24) | 0xFFFFFF;
    }

    /**
     * The rim settings packed into 24 bits of color, 0 = no rim. Alpha is always 255 and marks the inside of the shape.
     * From the lowest bit: strength 5, angle 7, range 4, blur 4, taper 4. rim_edge.fsh reads the same layout.
     * The opacity also lowers the strength.
     */
    public static int rimTint(NpcData d) {
        if (!rimOn(d)) return 0;
        int strength = Math.clamp(d.option(RIM, 60), 0, 100);
        if (strength <= 0) return 0;
        int s = Math.round(31f * strength / 100f * opacity(d));
        if (s <= 0) return 0;
        int angle = Math.round(127f * Math.floorMod(d.option(RIM_ANGLE, 0), 360) / 360f) & 127;
        int range = Math.round(15f * Math.clamp(d.option(RIM_RANGE, 40), 0, 100) / 100f);
        int blur = Math.round(15f * Math.clamp(d.option(RIM_BLUR, 10), 0, 100) / 100f);
        int taper = Math.round(15f * Math.clamp(d.option(RIM_TAPER, 100), 0, 200) / 200f);   // Above 100 it fades out along the edge
        int bits = s | angle << 5 | range << 12 | blur << 16 | taper << 20;
        return 0xFF000000 | bits;
    }

    public static boolean rimGlowOn(NpcData d) {
        return rimOn(d) && d.option(RIM_GLOW, 15) > 0;
    }

    /** The glow settings as a color: R = strength, G = width, B = angle */
    public static int rimGlowTint(NpcData d) {
        int strength = Math.round(255f * Math.clamp(d.option(RIM_GLOW, 15), 0, 100) / 100f * opacity(d));
        int width = Math.round(255f * Math.clamp(d.option(RIM_GLOW_WIDTH, 50), 0, 100) / 100f);
        int angle = Math.round(255f * Math.floorMod(d.option(RIM_ANGLE, 0), 360) / 360f) & 255;
        return 0xFF000000 | strength << 16 | width << 8 | angle;
    }

    public static int rimColor(NpcData d) {
        return d.option(RIM_COLOR, 0xFFFFFF) & 0xFFFFFF;
    }

    /** NPCs whose strength was raised before the switch existed count as on */
    public static boolean rimOn(NpcData d) {
        return d.option(RIM_ON, d.option(RIM, 0) > 0 ? 1 : 0) == 1;
    }

    /** Passes the NPC and its rimTint. Hidden ones are skipped */
    public static void forEachRim(BiConsumer<NpcData, Integer> action) {
        for (NpcData d : DEFS) {
            if (!rimOn(d) || isHidden(d)) continue;
            int tint = rimTint(d);
            if (tint != 0) action.accept(d, tint);
        }
    }

    /** 1 if it is not an NPC */
    static float opacityOfEntity(Entity entity) {
        NpcData d = dataOf(entity);
        return d == null ? 1f : opacity(d);
    }

    public static boolean isHidden(NpcData d) {
        // During cut, hide all NPCs for the terrain, or all but one for an NPC
        if (CameraPreview.cuttingNoNpc()) return true;
        if (CameraPreview.cuttingNpc()) return !NpcFill.sourceOf(d.id()).equals(CameraPreview.cutNpc());   // Clones are captured together with their NPC
        return d.option(HIDE, 0) == 1;
    }

    public static boolean isHidden(UUID id) {
        return get(id).map(NpcManager::isHidden).orElse(false);
    }

    /** Also works for locked NPCs, because it is not an edit */
    public static void setHidden(UUID id, boolean hidden) {
        for (int i = 0; i < DEFS.size(); i++) {
            NpcData old = DEFS.get(i);
            if (!old.id().equals(id)) continue;
            NpcData next = old.withOption(HIDE, hidden ? 1 : 0);
            if (!old.equals(next)) record(null);
            DEFS.set(i, next);
            if (NpcData.BLOCK.equals(next.kind()) && liveLevel != null) BlockProps.sync(liveLevel, next);
            if (CrackNpc.is(next) && liveLevel != null) CrackNpc.sync(liveLevel, next);
            if (ParticleNpc.is(next) && liveLevel != null) ParticleNpc.sync(liveLevel, next);
            dirty = true;
            return;
        }
    }

    static boolean isHiddenEntity(Entity entity) {
        NpcData d = dataOf(entity);
        return d != null && isHidden(d);
    }

    /** Bounds of the entity, or of the scaled block. Null if there are none */
    public static AABB boundsOf(UUID id) {
        Entity e = LIVE.get(id);
        if (e != null) return e.getBoundingBox();
        NpcData d = get(id).orElse(null);
        if (d != null && CrackNpc.is(d)) return CrackNpc.bounds(d);
        if (d != null && CameraNpc.isCamera(d)) return CameraNpc.bounds(d);
        if (d != null && ParticleNpc.is(d)) return ParticleNpc.bounds(d);
        if (d != null && ImageNpc.is(d)) return ImageNpc.bounds(d);
        if (d != null && ModelNpc.is(d)) return ModelNpc.bounds(d);
        if (d != null && GuiNpc.is(d)) return GuiNpc.bounds(d);
        return BlockProps.bounds(id);
    }
}
