package net.kztmc.mc.cinema.ui.npc;

import java.nio.charset.StandardCharsets;
import java.util.*;

import com.mojang.authlib.GameProfile;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.entity.IconStyle;
import net.kztmc.mc.cinema.npc.EntityIds;
import net.kztmc.mc.cinema.npc.EntityTweaks;
import net.kztmc.mc.cinema.npc.NpcPlayer;
import net.kztmc.mc.cinema.npc.SkinResolver;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** Draws mob icons: the whole entity, or a colored tile with its first letter if that is not possible. */
public final class MobIcons {
    private MobIcons() {}

    /** false shows only tiles, in case drawing entities causes problems */
    public static final boolean RENDER_ENTITIES = true;

    /** How far the clip area extends beyond the icon, relative to its size */
    private static final float CLIP_MARGIN = 1f / 6f;

    /** Flip it if looking up and down are swapped */
    private static final float PITCH_SIGN = -1f;
    /** Flip it if it tilts the wrong way */
    private static final float ROLL_SIGN = 1f;
    /** Flip it if + moves down */
    private static final float HEIGHT_SIGN = -1f;

    private static final String PLAYER_PREFIX = "player:";

    /** "player:<name>", which paint accepts as well */
    public static String playerId(String name) {
        return PLAYER_PREFIX + name;
    }

    public static void paintPlayer(GuiGraphicsExtractor g, Font font, String name, int x, int y, int size) {
        paint(g, font, playerId(name), name.isBlank() ? "NPC" : name, x, y, size);
    }

    /** Styles for single ids. They win over SUFFIX_STYLES */
    private static final Map<String, IconStyle> STYLES = Map.ofEntries(
            Map.entry("minecraft:acacia_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:acacia_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:allay", IconStyle.of(0.70f, 20f, 0f)),
            Map.entry("minecraft:armadillo", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:arrow", IconStyle.of(0.50f, 80f, 0f, 150f, -40f)),
            Map.entry("minecraft:axolotl", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:bamboo_raft", IconStyle.of(0.75f, 45f, 25f, 0f, -10f)),
            Map.entry("minecraft:bamboo_chest_raft", IconStyle.of(0.75f, 45f, 25f, 0f, -10f)),
            Map.entry("minecraft:bat", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:bee", IconStyle.of(0.60f, 20f, -5f, 5f, -5f)),
            Map.entry("minecraft:birch_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:birch_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:camel", IconStyle.of(0.85f, 20f, 0f)),
            Map.entry("minecraft:camel_husk", IconStyle.of(0.85f, 20f, 0f)),
            Map.entry("minecraft:cat", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:cave_spider", IconStyle.of(0.70f, 20f, 0f)),
            Map.entry("minecraft:cherry_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:cherry_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:chicken", IconStyle.of(0.65f, 20f, 0f)),
            Map.entry("minecraft:cod", IconStyle.of(0.70f, 90f, 20f, 0f, 15f)),
            Map.entry("minecraft:copper_golem", IconStyle.of(0.60f, 20f, 0f, 0f, -10f)),
            Map.entry("minecraft:cow", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:creaking", IconStyle.of(1.20f, 20f, 0f)),
            Map.entry("minecraft:cushion", IconStyle.of(1.00f, 0f, 30f)),
            Map.entry("minecraft:dark_oak_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:dark_oak_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:dolphin", IconStyle.of(0.80f, 30f, 15f)),
            Map.entry("minecraft:donkey", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:dragon_fireball", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:elder_guardian", IconStyle.of(0.70f, 30f, 0f)),
            Map.entry("minecraft:ender_dragon", IconStyle.of(2.00f, 0f, -15f, 0f, 15f)),
            Map.entry("minecraft:endermite", IconStyle.of(0.50f, 20f, 15f)),
            Map.entry("minecraft:eye_of_ender", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:falling_block", IconStyle.of(0.70f, 0f, 15f)),
            Map.entry("minecraft:fireball", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:firework_rocket", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:fox", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:frog", IconStyle.of(0.60f, 20f, 0f)),
            Map.entry("minecraft:ghast", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:glow_item_frame", IconStyle.of(0.50f, 20f, 0f, 0f, 30f)),
            Map.entry("minecraft:glow_squid", IconStyle.of(0.60f, 20f, 0f)),
            Map.entry("minecraft:goat", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:guardian", IconStyle.of(0.70f, 30f, 0f)),
            Map.entry("minecraft:happy_ghast", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:hoglin", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:horse", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:iron_golem", IconStyle.of(1.30f, 20f, 0f)),
            Map.entry("minecraft:item_frame", IconStyle.of(0.50f, 20f, 0f, 0f, 30f)),
            Map.entry("minecraft:jungle_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:jungle_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:leash_knot", IconStyle.of(0.60f, 20f, 15f)),
            Map.entry("minecraft:lingering_potion", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:llama", IconStyle.of(0.90f, 20f, 0f)),
            Map.entry("minecraft:llama_spit", IconStyle.of(0.40f, 20f, 0f)),
            Map.entry("minecraft:magma_cube", IconStyle.of(0.75f, 20f, 15f)),
            Map.entry("minecraft:mangrove_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:mangrove_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:chest_minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:command_block_minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:furnace_minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:hopper_minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:spawner_minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:tnt_minecart", IconStyle.of(0.80f, 45f, 25f)),
            Map.entry("minecraft:mooshroom", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:mule", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:nautilus", IconStyle.of(0.70f, 20f, 0f)),
            Map.entry("minecraft:oak_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:oak_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:ocelot", IconStyle.of(0.70f, 20f, 0f)),
            Map.entry("minecraft:painting", IconStyle.of(0.40f, 20f, 180f, 0f, 15f)),
            Map.entry("minecraft:pale_oak_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:pale_oak_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:panda", IconStyle.of(0.85f, 20f, 0f)),
            Map.entry("minecraft:phantom", IconStyle.of(0.70f, 20f, 0f)),
            Map.entry("minecraft:pig", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:poplar_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:poplar_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:tnt", IconStyle.of(0.70f, 0f, 15f)),
            Map.entry("minecraft:pufferfish", IconStyle.of(0.85f, 20f, 15f)),
            Map.entry("minecraft:rabbit", IconStyle.of(0.50f, 20f, 30f, -10f, -5f)),
            Map.entry("minecraft:ravager", IconStyle.of(0.85f, 20f, 0f)),
            Map.entry("minecraft:salmon", IconStyle.of(0.70f, 90f, 20f, 0f, 10f)),
            Map.entry("minecraft:sheep", IconStyle.of(0.85f, 20f, 0f)),
            Map.entry("minecraft:shulker", IconStyle.of(0.70f, 20f, 0f)),
            Map.entry("minecraft:shulker_bullet", IconStyle.of(0.40f, 20f, 0f)),
            Map.entry("minecraft:silverfish", IconStyle.of(0.50f, 20f, 15f)),
            Map.entry("minecraft:skeleton_horse", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:slime", IconStyle.of(0.85f, 20f, 0f)),
            Map.entry("minecraft:small_fireball", IconStyle.of(0.60f, 20f, 0f, 0f, 15f)),
            Map.entry("minecraft:sniffer", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:snowball", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:spectral_arrow", IconStyle.of(0.50f, 80f, 0f, 150f, -40f)),
            Map.entry("minecraft:spider", IconStyle.of(0.90f, 20f, 0f)),
            Map.entry("minecraft:splash_potion", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:spruce_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:spruce_chest_boat", IconStyle.of(0.75f, 45f, 25f)),
            Map.entry("minecraft:squid", IconStyle.of(0.60f, 20f, 0f)),
            Map.entry("minecraft:sulfur_cube", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:tadpole", IconStyle.of(0.85f, 20f, 15f)),
            Map.entry("minecraft:experience_bottle", IconStyle.of(0.45f, 20f, 0f)),
            Map.entry("minecraft:egg", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:ender_pearl", IconStyle.of(0.50f, 20f, 0f)),
            Map.entry("minecraft:evoker_fangs", IconStyle.of(0.40f, -70f, 0f)),
            Map.entry("minecraft:trader_llama", IconStyle.of(0.90f, 20f, 0f)),
            Map.entry("minecraft:trident", IconStyle.of(0.75f, 60f, 10f, 140f, -50f)),
            Map.entry("minecraft:tropical_fish", IconStyle.of(0.70f, 90f, 20f, 0f, 25f)),
            Map.entry("minecraft:turtle", IconStyle.of(0.85f, 20f, 15f)),
            Map.entry("minecraft:vex", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:warden", IconStyle.of(0.90f, 20f, 0f)),
            Map.entry("minecraft:breeze_wind_charge", IconStyle.of(0.50f, 20f, -15f, 0f, 35f)),
            Map.entry("minecraft:wind_charge", IconStyle.of(0.50f, 20f, -15f, 0f, 35f)),
            Map.entry("minecraft:wither_skull", IconStyle.of(0.30f, -160f, 15f)),
            Map.entry("minecraft:wolf", IconStyle.of(0.75f, 20f, 0f)),
            Map.entry("minecraft:zoglin", IconStyle.of(0.80f, 20f, 0f)),
            Map.entry("minecraft:zombie_horse", IconStyle.of(0.80f, 20f, 0f, 0f, -10f)),
            Map.entry("minecraft:zombie_nautilus", IconStyle.of(0.70f, 20f, 0f))
    );

    /** Styles by the end of the id, checked from the top */
    private static final List<Map.Entry<String, IconStyle>> SUFFIX_STYLES = List.of();

    public static IconStyle styleOf(String id) {
        IconStyle fromProfile = EntityProfiles.of(id).iconStyle();
        if (fromProfile != null) return fromProfile;
        IconStyle s = STYLES.get(id);
        if (s != null) return s;
        for (Map.Entry<String, IconStyle> en : SUFFIX_STYLES) {
            if (id.endsWith(en.getKey())) return en.getValue();
        }
        return IconStyle.DEFAULT;
    }

    /** A line to paste into STYLES */
    /** A line to paste into STYLES */
    public static String styleLine(String id) {
        IconStyle s = styleOf(id);
        if (s.roll() == 0f && s.height() == 0f) {
            return String.format(Locale.ROOT, "Map.entry(\"%s\", IconStyle.of(%.2ff, %.0ff, %.0ff)),",
                    id, s.fit(), s.yaw(), s.pitch());
        }
        return String.format(Locale.ROOT, "Map.entry(\"%s\", IconStyle.of(%.2ff, %.0ff, %.0ff, %.0ff, %.0ff)),",
                id, s.fit(), s.yaw(), s.pitch(), s.roll(), s.height());
    }

    private static final Map<String, Optional<Entity>> CACHE = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static Level cachedLevel;

    /** A range that clashes neither with NPCs (from 0x40000000) nor with server ids */
    private static int nextIconId = 0x50000000;

    /** One entity per type, only for drawing and never added to the level */
    private static Entity entityOf(String id) {
        Level level = Minecraft.getInstance().level;
        if (level == null) return null;
        if (level != cachedLevel) {
            CACHE.clear();
            FAILED.clear();
            cachedLevel = level;
        }
        return CACHE.computeIfAbsent(id, k -> create(level, k)).orElse(null);
    }

    private static Optional<Entity> create(Level level, String id) {
        try {
            if (id.startsWith(PLAYER_PREFIX)) {
                if (!(level instanceof ClientLevel clientLevel)) return Optional.empty();
                String name = id.substring(PLAYER_PREFIX.length());
                UUID uuid = UUID.nameUUIDFromBytes(("cinema:" + name).getBytes(StandardCharsets.UTF_8));
                NpcPlayer p = new NpcPlayer(clientLevel,
                        new GameProfile(uuid, name.isBlank() ? "NPC" : name), SkinResolver.forName(name));
                p.setId(nextIconId++);
                return Optional.of(p);
            }
            Identifier typeId = Identifier.tryParse(id);
            if (typeId == null) return Optional.empty();
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(typeId).orElse(null);
            if (type == null) return Optional.empty();
            Entity e = type.create(level, EntitySpawnReason.LOAD);
            if (e == null) return Optional.empty();
            nextIconId = EntityIds.assign(e, nextIconId);
            EntityTweaks.prepare(e);
            return Optional.of(e);
        } catch (Throwable t) {
            Cinema.LOGGER.warn("Failed to create icon entity for {}", id, t);
            return Optional.empty();
        }
    }

    public static void paint(GuiGraphicsExtractor g, Font font, String entityId, String name,
                             int x, int y, int size) {
        if (RENDER_ENTITIES && !EntityProfiles.of(entityId).isNoRender() && !FAILED.contains(entityId)) {
            Entity e = entityOf(entityId);
            if (e != null && drawEntity(g, e, entityId, x, y, size)) return;
        }

        // Not drawable: a tile with a color based on the id
        float hue = (Math.abs(entityId.hashCode()) % 360) / 360f;
        int color = 0xFF000000 | Mth.hsvToRgb(hue, 0.45f, 0.55f);
        Theme.roundRect(g, x, y, size, size, color);
        String initial = name.isEmpty() ? "?" : new String(Character.toChars(name.codePointAt(0)));
        Theme.textCentered(g, font, initial, x + size / 2, y + (size - Theme.textH()) / 2, 0xFFFFFFFF);
    }

    private static boolean drawEntity(GuiGraphicsExtractor g, Entity e, String id, int x, int y, int size) {
        try {
            IconStyle style = styleOf(id);
            float extent = Math.max(0.1f, Math.max(e.getBbHeight(), e.getBbWidth()));
            float scale = size * style.fit() / extent;

            int margin = Math.round(size * CLIP_MARGIN);
            drawEntity(g, e, scale, style, size,
                    x - margin, y - margin, x + size + margin, y + size + margin);
            return true;
        } catch (Throwable t) {
            FAILED.add(id);
            Cinema.LOGGER.warn("Failed to draw icon entity for {}", id, t);
            return false;
        }
    }

    /** The same steps as drawing the player in the inventory, but for any entity */
    private static void drawEntity(GuiGraphicsExtractor g, Entity e, float scale, IconStyle style, int size,
                                   int x0, int y0, int x1, int y1) {
        float rollRad = ROLL_SIGN * (float) Math.toRadians(style.roll());

        // Tilt of the camera, and roll on the screen
        Quaternionf rotX = new Quaternionf().rotateX(PITCH_SIGN * (float) Math.toRadians(style.pitch()));
        Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI + rollRad).mul(rotX);

        // Turn it only while the render state is created
        LivingEntity living = e instanceof LivingEntity l ? l : null;
        float oYRot = e.getYRot(), oXRot = e.getXRot(), oYRotO = e.yRotO, oXRotO = e.xRotO;
        float oBody = 0, oBodyO = 0, oHead = 0, oHeadO = 0;
        if (living != null) {
            oBody = living.yBodyRot;
            oBodyO = living.yBodyRotO;
            oHead = living.yHeadRot;
            oHeadO = living.yHeadRotO;
        }

        // 180 = facing the viewer. Body and head point the same way
        float facing = 180f + style.yaw();
        e.setYRot(facing);
        e.setXRot(0f);
        e.yRotO = facing;
        e.xRotO = 0f;
        if (living != null) {
            living.yBodyRot = facing;
            living.yBodyRotO = facing;
            living.yHeadRot = facing;
            living.yHeadRotO = facing;
        }

        try {
            float entityScale = living != null ? living.getScale() : 1f;
            float paramScale = scale / entityScale;

            // The vanilla position, used as it is when roll and height are 0
            Vector3f translation = new Vector3f(0f, e.getBbHeight() / 2f + 0.0625f * entityScale, 0f);
            // Roll turns around the center of the screen, so rotate the offset too
            new Quaternionf().rotateZ(rollRad).transform(translation);
            // height is relative to the icon, so convert it to blocks
            translation.y += HEIGHT_SIGN * (style.height() / 100f * size) / paramScale;

            EntityRenderState state = createState(e);
            // g.entity ignores the pose, so apply it here. Otherwise icons would not move with a sliding panel
            Vector2f p0 = g.pose().transformPosition(x0, y0, new Vector2f());
            Vector2f p1 = g.pose().transformPosition(x1, y1, new Vector2f());
            g.entity(state, paramScale, translation, rotation, rotX, Math.round(p0.x), Math.round(p0.y), Math.round(p1.x), Math.round(p1.y));
        } finally {
            e.setYRot(oYRot);
            e.setXRot(oXRot);
            e.yRotO = oYRotO;
            e.xRotO = oXRotO;
            if (living != null) {
                living.yBodyRot = oBody;
                living.yBodyRotO = oBodyO;
                living.yHeadRot = oHead;
                living.yHeadRotO = oHeadO;
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static EntityRenderState createState(Entity e) {
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        EntityRenderer renderer = dispatcher.getRenderer(e);
        EntityRenderState state = renderer.createRenderState(e, 0.0f);
        EntityTweaks.adjustRenderState(e, state, 0.0f);
        return state;
    }
}