package net.kztmc.mc.cinema.npc;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * バニラのGUI画面(の背景画像)を、ワールドの板に貼るNPC。
 *   entityType : GUIの画像。「minecraft:gui/container/inventory」のように、textures/ と .png を除いた形
 *   options    : width(板の幅。0.1ブロック単位)、region_w / region_h(画像の左上から切り出す大きさ。px)
 * バニラのコンテナ画面は、256x256 の画像の左上 176x166 が背景なので、切り出しの初期値は 176x166。
 * スロットの中身や進行バーは出ない(背景だけ)。位置は板の中心、向きは体の向き(bodyYRot)と rotx / rotz。
 */
public final class GuiNpc {
    private GuiNpc() {}

    public static final String WIDTH = "width";
    public static final String REGION_W = "region_w";
    public static final String REGION_H = "region_h";
    public static final int DEFAULT_WIDTH = 30;   // 3.0 ブロック
    public static final int MIN_WIDTH = 1;
    public static final int MAX_WIDTH = 640;
    public static final int DEFAULT_REGION_W = 176;
    public static final int DEFAULT_REGION_H = 166;
    public static final String DEFAULT_TEXTURE = "minecraft:gui/container/inventory";

    private static final int FULL_BRIGHT = 0xF000F0;

    // ---- 文字入力欄(金床の名前欄): 画像では、真っ赤(255,0,0)に塗られていて、本物は別のスプライトを重ねている ----

    public static final String SPRITE_FIELD = "minecraft:gui/sprites/container/anvil/text_field";
    public static final String FIELD_KEY = "guifield";   // 入力欄に出す文字
    private static final Map<String, int[]> FIELDS = new HashMap<>();

    /** 画像の、真っ赤な長方形(x, y, 幅, 高さ)。なければ null */
    public static synchronized int[] fieldRect(String ref) {
        if (FIELDS.containsKey(ref)) return FIELDS.get(ref);
        int[] rect = null;
        Identifier id = textureId(ref);
        Optional<Resource> r = id == null ? Optional.empty() : Minecraft.getInstance().getResourceManager().getResource(id);
        if (r.isPresent()) {
            try (InputStream in = r.get().open(); NativeImage image = NativeImage.read(in)) {
                int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1, count = 0;
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        if (image.getPixel(x, y) != 0xFFFF0000) continue;   // getPixel は ARGB。不透明な、真っ赤
                        count++;
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
                int w = maxX - minX + 1;
                int h = maxY - minY + 1;
                if (count >= 200 && count == w * h) rect = new int[] {minX, minY, w, h};
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not scan the GUI texture {}", id, ex);
            }
        }
        if (FIELDS.size() > 100) FIELDS.clear();
        FIELDS.put(ref, rect);
        return rect;
    }

    /** HUDの経験値のレベル(緑の数字。バニラと同じく、黒でふちどる)。経験値バーの上、画像の中央 */
    private static void drawHudLevel(PoseStack ps, SubmitNodeCollector out, NpcData d, float hw, float hh, int tint, boolean mask) {
        if (!HudTextures.is(d.entityType())) return;
        HudTextures.Hud h = HudTextures.parse(d.entityType());
        if (!h.on("xp") || h.lv() <= 0) return;
        Font font = Minecraft.getInstance().font;
        String text = Integer.toString(h.lv());
        float s = (float) (width(d) / regionW(d));
        float x = 92f - font.width(text) / 2f;
        float y = HudTextures.HOTBAR_Y - 13f;
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        if (mask) {   // 型: ふちどりも含めて塗る
            for (int[] o : around) maskText(ps, out, text, hw, hh, s, x + o[0], y + o[1], false, 0xFF000000);
            maskText(ps, out, text, hw, hh, s, x, y, false, 0xFF80FF20);
            return;
        }
        for (int i = 0; i < 5; i++) {
            float ox = i < 4 ? around[i][0] : 0f;
            float oy = i < 4 ? around[i][1] : 0f;
            ps.pushPose();
            try {
                ps.translate(hw - (x + ox) * s, hh - (y + oy) * s, i < 4 ? -0.012f : -0.0125f);
                ps.rotate(new Quaternionf().rotateY((float) Math.PI));
                ps.scale(s, -s, s);
                out.submitText(ps, 0f, 0f, Component.literal(text).getVisualOrderText(), false, Font.DisplayMode.POLYGON_OFFSET,
                        FULL_BRIGHT, fade(i < 4 ? 0xFF000000 : 0xFF80FF20, tint), 0, 0);
            } finally {
                ps.popPose();
            }
        }
    }

    /** 赤い所を、入力欄のスプライトで隠して、文字を出す */
    private static void drawField(PoseStack ps, SubmitNodeCollector out, NpcData d, float hw, float hh, int tint, boolean mask) {
        int[] f = fieldRect(d.entityType());
        Identifier sprite = textureId(SPRITE_FIELD);
        if (f == null || sprite == null) return;
        float s = (float) (width(d) / regionW(d));
        float xl = hw - f[0] * s, xr = hw - (f[0] + f[2]) * s;
        float yt = hh - f[1] * s, yb = hh - (f[1] + f[3]) * s;
        ps.pushPose();
        try {
            ps.translate(0f, 0f, -0.004f);
            out.submitCustomGeometry(ps, mask ? RenderTypes.outline(sprite) : RenderTypes.entityTranslucent(sprite), (pose, vc) -> {
                vertex(pose, vc, xl, yt, 0f, 0f, tint);
                vertex(pose, vc, xl, yb, 0f, 1f, tint);
                vertex(pose, vc, xr, yb, 1f, 1f, tint);
                vertex(pose, vc, xr, yt, 1f, 0f, tint);
            });
        } finally {
            ps.popPose();
        }
        String text = NpcTexts.get(d.id(), FIELD_KEY);
        if (text.isEmpty()) return;
        if (mask) {
            maskText(ps, out, text, hw, hh, s, f[0] + 4, f[1] + (f[3] - 8) / 2f, true, 0xFFFFFFFF);
            return;
        }
        ps.pushPose();
        try {
            ps.translate(hw - (f[0] + 4) * s, hh - (f[1] + (f[3] - 8) / 2f) * s, -0.012f);
            ps.rotate(new Quaternionf().rotateY((float) Math.PI));
            ps.scale(s, -s, s);
            out.submitText(ps, 0f, 0f, Component.literal(text).getVisualOrderText(), true, Font.DisplayMode.POLYGON_OFFSET,
                    FULL_BRIGHT, fade(0xFFFFFFFF, tint), 0, 0);
        } finally {
            ps.popPose();
        }
    }

    // ---- インベントリのプレイヤー(バニラの、左のキャラの位置) ----

    public static final String SHOW_PLAYER = "showplayer";
    public static final String PLAYER_KEY = "guiplayer";   // 表示するプレイヤー名(空なら、自分)
    private static final Map<UUID, NpcPlayer> PLAYERS = new HashMap<>();
    private static final Map<UUID, String> PLAYER_NAMES = new HashMap<>();
    private static int nextPlayerId = -1_000_000;

    /** インベントリの画像か(プレイヤーを出せるのは、このときだけ) */
    public static boolean isInventory(NpcData d) {
        Identifier id = textureId(d.entityType());
        return id != null && id.getPath().equals("textures/gui/container/inventory.png");
    }

    public static boolean showPlayer(NpcData d) {
        return isInventory(d) && d.option(SHOW_PLAYER, 1) == 1;
    }

    private static NpcPlayer playerFor(NpcData d, Minecraft mc) {
        String name = NpcTexts.get(d.id(), PLAYER_KEY).strip();
        if (name.isEmpty()) name = mc.getUser().getName();
        NpcPlayer p = PLAYERS.get(d.id());
        if (p == null || !name.equals(PLAYER_NAMES.get(d.id())) || p.level() != mc.level) {
            UUID uuid = UUID.nameUUIDFromBytes(("cinema-gui:" + d.id()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            p = new NpcPlayer(mc.level, new GameProfile(uuid, name), SkinResolver.forName(name));
            p.setId(nextPlayerId--);   // ワールドには入れないので、重ならない負のIDを自分で振る(IDがないと、描画の準備で落ちる)
            PLAYERS.put(d.id(), p);
            PLAYER_NAMES.put(d.id(), name);
        }
        return p;
    }

    /** 置いたアイテムの位置から、装備を決める(インベントリのスロット: 防具 x=8 / オフハンド(77,62) / メインハンドはホットバーの1つ目(8,142)) */
    private static void equip(NpcPlayer p, List<Entry> list) {
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
                EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
            p.setItemSlot(slot, ItemStack.EMPTY);
        }
        for (Entry e : list) {
            if (!e.item()) continue;
            EquipmentSlot slot = null;
            if (e.x() == 8 && e.y() == 8) slot = EquipmentSlot.HEAD;
            else if (e.x() == 8 && e.y() == 26) slot = EquipmentSlot.CHEST;
            else if (e.x() == 8 && e.y() == 44) slot = EquipmentSlot.LEGS;
            else if (e.x() == 8 && e.y() == 62) slot = EquipmentSlot.FEET;
            else if (e.x() == 77 && e.y() == 62) slot = EquipmentSlot.OFFHAND;
            else if (e.x() == 8 && e.y() == 142) slot = EquipmentSlot.MAINHAND;
            if (slot == null) continue;
            ItemStack stack = stackOf(e);
            if (!stack.isEmpty()) p.setItemSlot(slot, stack);
        }
    }

    /** バニラのインベントリの、キャラの位置(足元は x=51, y=72、大きさは 1ブロック=30px)に、まっすぐ前を向けて出す */
    private static void drawPlayer(PoseStack ps, SubmitNodeCollector out, LevelRenderState levelState, NpcData d, float hw, float hh, int tint) {
        if (!showPlayer(d)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        try {
            float s = (float) (width(d) / regionW(d));
            float scale = 30f * s;
            NpcPlayer p = playerFor(d, mc);
            equip(p, entries(d.id()));
            // 位置は原点に固定する。マントは「前回の位置との差」で揺れるので、位置がずれていると、はためいて浮いてしまう
            p.setPos(0.0, 0.0, 0.0);
            p.xo = p.xOld = 0.0;
            p.yo = p.yOld = 0.0;
            p.zo = p.zOld = 0.0;
            p.setYRot(0f);
            p.yRotO = 0f;
            p.setXRot(0f);
            p.xRotO = 0f;
            p.yBodyRot = 0f;
            p.yBodyRotO = 0f;
            p.yHeadRot = 0f;
            p.yHeadRotO = 0f;
            EntityRenderState st = mc.getEntityRenderDispatcher().extractEntity(p, 1f);
            st.nameTag = null;
            st.scoreText = null;
            st.shadowRadius = 0f;
            st.shadowPieces.clear();
            st.displayFireAnimation = false;
            st.lightCoords = FULL_BRIGHT;
            ps.pushPose();
            try {
                ps.translate(hw - 51f * s, hh - 72f * s, -0.03f);   // 板のすぐ手前(カメラ側)。浮いて見えないように、奥行きをつぶして貼りつける
                ps.rotate(new Quaternionf().rotateY((float) Math.PI));      // 板の向き(前=-Z)に合わせて、手前を向かせる
                ps.scale(scale, scale, scale * 0.08f);
                Float opacity = tint >>> 24 < 255 ? (tint >>> 24) / 255f : null;
                mc.getEntityRenderDispatcher().submit(st, levelState.cameraRenderState, 0.0, 0.0, 0.0, ps,
                        opacity == null ? out : FadedCollector.of(out, opacity));
            } finally {
                ps.popPose();
            }
        } catch (RuntimeException ex) {
            if (!warnedRender) {
                warnedRender = true;
                Cinema.LOGGER.warn("[Cinema] could not render the inventory player", ex);
            }
        }
    }
    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;

    private record Size(int width, int height) {}

    private static final Map<String, Size> SIZES = new HashMap<>();
    private static List<String> listed;
    private static boolean warnedRender;

    public static boolean is(NpcData d) {
        return NpcData.GUI.equals(d.kind());
    }

    /** ワールドを出入りしたとき・リソースを読み直したとき */
    public static void reset() {
        SIZES.clear();
        SLOTS.clear();
        listed = null;
    }

    public static String shortName(String ref) {
        if (HudTextures.is(ref)) return net.kztmc.mc.cinema.ui.core.Tr.get("cinema.ui.hud.all");
        int slash = ref.lastIndexOf('/');
        return slash >= 0 ? ref.substring(slash + 1) : ref;
    }

    /** バニラ・リソースパックにある、コンテナのGUI画像の一覧(「名前空間:gui/container/…」) */
    public static synchronized List<String> textures() {
        if (listed != null) return listed;
        TreeSet<String> out = new TreeSet<>();
        out.add(DEFAULT_TEXTURE);
        try {
            Map<Identifier, Resource> found = Minecraft.getInstance().getResourceManager()
                    .listResources("textures/gui/container", id -> id.getPath().endsWith(".png"));
            for (Identifier id : found.keySet()) {
                String path = id.getPath();
                out.add(id.getNamespace() + ":" + path.substring("textures/".length(), path.length() - 4));
            }
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list the GUI textures", ex);
        }
        List<String> all = new ArrayList<>(out);
        all.add(HudTextures.preset());   // ゲーム画面(HUD): ホットバー・体力・満腹度など
        listed = List.copyOf(all);
        return listed;
    }

    /** 一覧の中の位置。ゲーム画面の部品は、設定が違っても、同じ部品の位置を返す */
    public static int indexOfRef(List<String> list, String ref) {
        if (HudTextures.is(ref)) {
            for (int i = 0; i < list.size(); i++) {
                if (HudTextures.is(list.get(i))) return i;
            }
        }
        return Math.max(0, list.indexOf(ref));
    }

    public static Identifier textureId(String ref) {
        if (HudTextures.is(ref)) return HudTextures.idOf(ref);   // ゲーム画面の部品は、まとめて作った画像
        Identifier id = Identifier.tryParse(ref);
        return id == null ? null : id.withPath("textures/" + id.getPath() + ".png");
    }

    public static double width(NpcData d) {
        return Math.clamp(d.option(WIDTH, DEFAULT_WIDTH), MIN_WIDTH, MAX_WIDTH) / 10.0;
    }

    public static int regionW(NpcData d) {
        if (HudTextures.is(d.entityType())) {   // ゲーム画面の部品は、画像ぜんぶ
            int[] size = HudTextures.sizeOf(d.entityType());
            if (size != null) return size[0];
        }
        return Math.clamp(d.option(REGION_W, DEFAULT_REGION_W), 1, 1024);
    }

    public static int regionH(NpcData d) {
        if (HudTextures.is(d.entityType())) {
            int[] size = HudTextures.sizeOf(d.entityType());
            if (size != null) return size[1];
        }
        return Math.clamp(d.option(REGION_H, DEFAULT_REGION_H), 1, 1024);
    }

    /** 画像の大きさ。読めなければ null */
    private static Size sizeOf(String ref) {
        if (SIZES.containsKey(ref)) return SIZES.get(ref);
        if (HudTextures.is(ref)) {   // 作った画像は、作り直されることがあるので、覚えない
            int[] hs = HudTextures.sizeOf(ref);
            return hs == null ? null : new Size(hs[0], hs[1]);
        }
        Size size = null;
        Identifier id = textureId(ref);
        if (id != null) {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(id);
            if (r.isPresent()) {
                try (InputStream in = r.get().open(); NativeImage image = NativeImage.read(in)) {
                    size = new Size(image.getWidth(), image.getHeight());
                } catch (IOException | RuntimeException ex) {
                    Cinema.LOGGER.warn("[Cinema] could not read the GUI texture {}", id, ex);
                }
            }
        }
        if (SIZES.size() > 200) SIZES.clear();
        SIZES.put(ref, size);
        return size;
    }

    /** 画像の大きさ(横, 縦)。読めなければ null */
    public static int[] textureSize(String ref) {
        Size s = sizeOf(ref);
        return s == null ? null : new int[] {s.width(), s.height()};
    }

    private static final Map<String, List<int[]>> SLOTS = new HashMap<>();

    /**
     * 画像の中の、バニラ風のスロット(18x18の枠: 左上が濃い灰色、右下が白、中が灰色)を探して、
     * アイテムを置く位置(枠の1ピクセル内側の左上)の一覧を返す。切り出しの範囲の中だけを見る。
     */
    public static synchronized List<int[]> slots(String ref, int rw, int rh) {
        if (HudTextures.is(ref)) return HudTextures.hotbarSlots(ref);
        String key = ref + "|" + rw + "|" + rh;
        List<int[]> cached = SLOTS.get(key);
        if (cached != null) return cached;
        List<int[]> out = new ArrayList<>();
        Identifier id = textureId(ref);
        Optional<Resource> r = id == null ? Optional.empty() : Minecraft.getInstance().getResourceManager().getResource(id);
        if (r.isPresent()) {
            try (InputStream in = r.get().open(); NativeImage image = NativeImage.read(in)) {
                // 18x18 の普通のスロットと、26x26 の大きな枠(作業台・かまどの完成品スロット)
                for (int n : new int[] {18, 26}) {
                    int off = (n - 16) / 2;
                    int maxX = Math.min(rw, image.getWidth()) - n;
                    int maxY = Math.min(rh, image.getHeight()) - n;
                    for (int y = 0; y <= maxY; y++) {
                        for (int x = 0; x <= maxX; x++) {
                            if (isSlot(image, x, y, n)) out.add(new int[] {x + off, y + off});
                        }
                    }
                }
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not scan the GUI slots {}", id, ex);
            }
        }
        if (SLOTS.size() > 100) SLOTS.clear();
        List<int[]> result = List.copyOf(out);
        SLOTS.put(key, result);
        return result;
    }

    private static boolean isSlot(NativeImage img, int x, int y, int n) {
        int h = n / 2;
        return near(img.getPixel(x + h - 1, y), 55) && near(img.getPixel(x, y + h - 1), 55)
                && near(img.getPixel(x + h, y + n - 1), 255) && near(img.getPixel(x + n - 1, y + h), 255)
                && near(img.getPixel(x + h, y + h), 139) && near(img.getPixel(x + n / 4, y + n / 4), 139);
    }


    /** 色(ABGR)が、不透明で、R・G・B のどれも v に近い */
    private static boolean near(int abgr, int v) {
        if ((abgr >>> 24) < 200) return false;
        return Math.abs((abgr & 255) - v) <= 6 && Math.abs(((abgr >> 8) & 255) - v) <= 6 && Math.abs(((abgr >> 16) & 255) - v) <= 6;
    }

    public static boolean isFailed(String ref) {
        return sizeOf(ref) == null;
    }

    private static Quaternionf rotationOf(NpcData d) {
        float rx = (float) Math.toRadians(d.option(EntityRotation.X, 0) / 100.0);
        float rz = (float) Math.toRadians(d.option(EntityRotation.Z, 0) / 100.0);
        return new Quaternionf().rotateY((float) Math.toRadians(180.0 - d.bodyYRot()))
                .mul(new Quaternionf().rotateX(rx).rotateZ(rz));
    }

    private static double halfHeight(NpcData d) {
        return width(d) / 2.0 * regionH(d) / regionW(d);
    }

    private static Vec3 corner(NpcData d, Quaternionf q, double hw, double hh) {
        Vector3f v = q.transform(new Vector3f((float) hw, (float) hh, 0f));
        return new Vec3(d.x() + v.x, d.y() + v.y, d.z() + v.z);
    }

    private static Vec3[] corners(NpcData d) {
        double hw = width(d) / 2.0;
        double hh = halfHeight(d);
        Quaternionf q = rotationOf(d);
        return new Vec3[] {corner(d, q, hw, hh), corner(d, q, hw, -hh), corner(d, q, -hw, -hh), corner(d, q, -hw, hh)};
    }

    static AABB bounds(NpcData d) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Vec3 v : corners(d)) {
            minX = Math.min(minX, v.x);
            minY = Math.min(minY, v.y);
            minZ = Math.min(minZ, v.z);
            maxX = Math.max(maxX, v.x);
            maxY = Math.max(maxY, v.y);
            maxZ = Math.max(maxZ, v.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.05);
    }

    public static void submit(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 cam = levelState.cameraRenderState.pos;
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            Size size = sizeOf(d.entityType());
            Identifier id = textureId(d.entityType());
            if (size == null || id == null) continue;
            float hw = (float) (width(d) / 2.0);
            float hh = (float) halfHeight(d);
            float u1 = Math.min(1f, (float) regionW(d) / size.width());
            float v1 = Math.min(1f, (float) regionH(d) / size.height());
            int tint = NpcManager.whiteAlpha(d);   // 描くのは後なので、値を渡しておく
            if (tint >>> 24 < 4) continue;   // ほぼ透明: 何も描かない(文字は、アルファが小さすぎると、不透明に戻ってしまう)
            ps.pushPose();
            try {
                ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
                ps.rotate(rotationOf(d));
                out.submitCustomGeometry(ps, RenderTypes.entityTranslucent(id), (pose, vc) -> quad(pose, vc, hw, hh, u1, v1, tint));
                drawField(ps, out, d, hw, hh, tint, false);
                drawHudLevel(ps, out, d, hw, hh, tint, false);
                drawPlayer(ps, out, levelState, d, hw, hh, tint);
                drawOverlay(ps, out, d, hw, hh, tint, false);
            } catch (RuntimeException ex) {
                if (!warnedRender) {
                    warnedRender = true;
                    Cinema.LOGGER.warn("[Cinema] could not render a GUI plane", ex);
                }
            } finally {
                ps.popPose();
            }
        }
    }

    /** cut の型用に、このGUI画面の形(画像の透明でない画素と、上に置いたアイテム・文字)を、color で塗る描画に出す */
    public static void submitMask(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out, NpcData d, int color) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !is(d) || !d.dimension().equals(mc.level.dimension().identifier().toString())) return;
        Size size = sizeOf(d.entityType());
        Identifier id = textureId(d.entityType());
        if (size == null || id == null) return;
        Vec3 cam = levelState.cameraRenderState.pos;
        float hw = (float) (width(d) / 2.0);
        float hh = (float) halfHeight(d);
        float u1 = Math.min(1f, (float) regionW(d) / size.width());
        float v1 = Math.min(1f, (float) regionH(d) / size.height());
        ps.pushPose();
        try {
            ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
            ps.rotate(rotationOf(d));
            out.submitCustomGeometry(ps, RenderTypes.outline(id), (pose, vc) -> quad(pose, vc, hw, hh, u1, v1, color));
            drawField(ps, out, d, hw, hh, color, true);
            drawHudLevel(ps, out, d, hw, hh, color, true);
            drawOverlay(ps, out, d, hw, hh, color, true);
        } finally {
            ps.popPose();
        }
    }

    private static final Identifier ASCII = Identifier.withDefaultNamespace("textures/font/ascii.png");

    /** 型用に、文字の形を塗る。輪郭の描画には文字を出せないので、フォントの画像から直接貼る(英数字・記号だけ。画像は16×16文字) */
    private static void maskText(PoseStack ps, SubmitNodeCollector out, String text, float hw, float hh, float s,
                                 float x, float y, boolean shadow, int color) {
        Font font = Minecraft.getInstance().font;
        out.submitCustomGeometry(ps, RenderTypes.outline(ASCII), (pose, vc) -> {
            float at = x;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                int advance = font.width(String.valueOf(c));
                if (c > 32 && c < 127 && advance > 0) {
                    float w = Math.min(8f, advance);
                    float u0 = (c % 16) / 16f, v0 = (c / 16) / 16f;
                    float u1 = u0 + w / 128f, v1 = v0 + 8f / 128f;
                    for (int k = shadow ? 1 : 0; k >= 0; k--) {
                        int ink = k == 0 ? color : 0xFF000000 | (color & 0xFCFCFC) >> 2;   // 影は、文字の色の4分の1
                        float xl = hw - (at + k) * s, xr = hw - (at + k + w) * s;
                        float yt = hh - (y + k) * s, yb = hh - (y + k + 8) * s;
                        vertex(pose, vc, xl, yt, u0, v0, ink);
                        vertex(pose, vc, xl, yb, u0, v1, ink);
                        vertex(pose, vc, xr, yb, u1, v1, ink);
                        vertex(pose, vc, xr, yt, u1, v0, ink);
                    }
                }
                at += advance;
            }
        });
    }

    // ---- アイテム・文字(板の上に重ねる) ----

    /**
     * 板の上のアイテム(i)と文字(t)。NPCごとの文字の設定(NpcTexts)に、1行ずつ保存する。
     *   i|x|y|アイテムID|個数
     *   t|x|y|色(RRGGBB)|文字
     * x・y は、切り出した画像の左上からのピクセル(スロットの左上)。
     */
    public static final String OVERLAY_KEY = "guioverlay";
    public static final String DEFAULT_TEXT_COLOR = "404040";

    public record Entry(boolean item, int x, int y, String id, int count, String color, String text) {
        public static Entry newItem() { return new Entry(true, 8, 18, "minecraft:diamond", 1, DEFAULT_TEXT_COLOR, ""); }
        public static Entry newText() { return new Entry(false, 8, 6, "", 1, DEFAULT_TEXT_COLOR, "Inventory"); }
        public Entry at(int nx, int ny) { return new Entry(item, nx, ny, id, count, color, text); }
        public Entry withId(String v) { return new Entry(item, x, y, v, count, color, text); }
        public Entry withCount(int v) { return new Entry(item, x, y, id, v, color, text); }
        public Entry withColor(String v) { return new Entry(item, x, y, id, count, v, text); }
        public Entry withText(String v) { return new Entry(item, x, y, id, count, color, v); }

        String format() {
            String body = item ? id + "|" + count : color + "|" + text.replace('\n', ' ');
            return (item ? "i|" : "t|") + x + "|" + y + "|" + body;
        }
    }

    private static final Map<String, List<Entry>> PARSED = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> SELECTED = new ConcurrentHashMap<>();
    private static final Map<String, ItemStack> STACKS = new HashMap<>();

    public static List<Entry> entries(UUID id) {
        String raw = NpcTexts.get(id, OVERLAY_KEY);
        if (raw.isEmpty()) return List.of();
        List<Entry> cached = PARSED.get(raw);
        if (cached != null) return cached;
        List<Entry> out = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String[] p = line.split("\\|", 5);
            if (p.length < 5) continue;
            try {
                int x = Integer.parseInt(p[1].strip());
                int y = Integer.parseInt(p[2].strip());
                if (p[0].equals("i")) {
                    out.add(new Entry(true, x, y, p[3], Math.clamp(Integer.parseInt(p[4].strip()), 1, 99), DEFAULT_TEXT_COLOR, ""));
                } else if (p[0].equals("t")) {
                    out.add(new Entry(false, x, y, "", 1, p[3], p[4]));
                }
            } catch (NumberFormatException ignored) {
                // 読めない行は、飛ばす
            }
        }
        if (PARSED.size() > 100) PARSED.clear();
        List<Entry> result = List.copyOf(out);
        PARSED.put(raw, result);
        return result;
    }

    public static void setEntries(UUID id, List<Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) sb.append(sb.isEmpty() ? "" : "\n").append(e.format());
        NpcTexts.set(id, OVERLAY_KEY, sb.toString());
    }

    public static int selected(UUID id) {
        int n = entries(id).size();
        int v = SELECTED.getOrDefault(id, 0);
        return n == 0 || v < 0 ? -1 : Math.min(v, n - 1);   // -1 は、何も選んでいない
    }

    public static void select(UUID id, int index) {
        SELECTED.put(id, index);
    }

    public static ItemStack stackOf(Entry e) {
        String key = e.id() + "*" + e.count();
        ItemStack cached = STACKS.get(key);
        if (cached != null) return cached;
        Identifier ident = Identifier.tryParse(e.id().contains(":") ? e.id() : "minecraft:" + e.id());
        ItemStack stack = ident == null ? ItemStack.EMPTY
                : BuiltInRegistries.ITEM.getOptional(ident).map(i -> new ItemStack(i, e.count())).orElse(ItemStack.EMPTY);
        if (STACKS.size() > 300) STACKS.clear();
        STACKS.put(key, stack);
        return stack;
    }

    private static int colorOf(String hex) {
        try {
            return 0xFF000000 | (Integer.parseInt(hex.strip().replace("#", ""), 16) & 0xFFFFFF);
        } catch (NumberFormatException ex) {
            return 0xFF404040;
        }
    }

    /** 板の左上を原点にした、ピクセルの位置で重ねる。板のすぐ手前(カメラ側)に出す */
    private static void drawOverlay(PoseStack ps, SubmitNodeCollector out, NpcData d, float hw, float hh, int tint, boolean mask) {
        List<Entry> list = entries(d.id());
        if (list.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        float s = (float) (width(d) / regionW(d));   // 1ピクセルの、ワールドでの大きさ
        float opacity = (tint >>> 24) / 255f;
        for (Entry e : list) {
            if (mask && !e.item()) {
                maskText(ps, out, e.text(), hw, hh, s, e.x(), e.y(), false, colorOf(e.color()));
                continue;
            }
            ps.pushPose();
            try {
                if (e.item()) {
                    ItemStack stack = stackOf(e);
                    if (stack.isEmpty()) continue;
                    ps.translate(hw - (e.x() + 8) * s, hh - (e.y() + 8) * s, -0.01f);
                    ps.rotate(new Quaternionf().rotateY((float) Math.PI));
                    ps.scale(16 * s, 16 * s, 16 * s * 0.01f);   // 厚みをつぶして、立体ではなく、アイコンのように平らに出す
                    ItemStackRenderState state = new ItemStackRenderState();
                    mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, mc.level, null, 0);
                    state.submit(ps, !mask && opacity < 1f ? FadedCollector.of(out, opacity) : out, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, mask ? tint : 0);
                    if (e.count() > 1) {   // 個数は、スロットの右下
                        String n = Integer.toString(e.count());
                        ps.popPose();
                        ps.pushPose();
                        if (mask) {
                            maskText(ps, out, n, hw, hh, s, e.x() + 17 - mc.font.width(n), e.y() + 9, true, 0xFFFFFFFF);
                            continue;
                        }
                        ps.translate(hw - (e.x() + 17 - mc.font.width(n)) * s, hh - (e.y() + 9) * s, -0.02f);
                        ps.rotate(new Quaternionf().rotateY((float) Math.PI));
                        ps.scale(s, -s, s);
                        out.submitText(ps, 0f, 0f, Component.literal(n).getVisualOrderText(), true, Font.DisplayMode.POLYGON_OFFSET,
                                FULL_BRIGHT, fade(0xFFFFFFFF, tint), 0, 0);
                    }
                } else if (!e.text().isEmpty()) {
                    ps.translate(hw - e.x() * s, hh - e.y() * s, -0.012f);
                    ps.rotate(new Quaternionf().rotateY((float) Math.PI));
                    ps.scale(s, -s, s);
                    out.submitText(ps, 0f, 0f, Component.literal(e.text()).getVisualOrderText(), false, Font.DisplayMode.POLYGON_OFFSET,
                            FULL_BRIGHT, fade(colorOf(e.color()), tint), 0, 0);
                }
            } catch (RuntimeException ex) {
                if (!warnedRender) {
                    warnedRender = true;
                    Cinema.LOGGER.warn("[Cinema] could not render a GUI plane overlay", ex);
                }
            } finally {
                ps.popPose();
            }
        }
    }

    // 前(-Z)から見て、左上・左下・右下・右上。左が +X
    private static void quad(PoseStack.Pose pose, VertexConsumer vc, float hw, float hh, float u1, float v1, int tint) {
        vertex(pose, vc, hw, hh, 0f, 0f, tint);
        vertex(pose, vc, hw, -hh, 0f, v1, tint);
        vertex(pose, vc, -hw, -hh, u1, v1, tint);
        vertex(pose, vc, -hw, hh, u1, 0f, tint);
    }

    /** 色のアルファに、板の不透明度を掛ける */
    private static int fade(int argb, int tint) {
        return (Math.round((argb >>> 24) * ((tint >>> 24) / 255f)) << 24) | (argb & 0xFFFFFF);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float u, float v, int tint) {
        vc.addVertex(pose, x, y, 0f).setColor(tint).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(FULL_BRIGHT).setNormal(pose, 0f, 0f, -1f);
    }

    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        UUID selected = NpcManager.highlightedId();
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            int color = d.id().equals(selected) ? SELECTED_COLOR : COLOR;
            Vec3[] c = corners(d);
            for (int i = 0; i < 4; i++) Gizmos.line(c[i], c[(i + 1) % 4], color, 2f);
            if (sizeOf(d.entityType()) == null) {
                Gizmos.line(c[0], c[2], color, 2f);
                Gizmos.line(c[1], c[3], color, 2f);
            }
        }
    }
}
