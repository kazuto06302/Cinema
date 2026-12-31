package net.kztmc.mc.cinema.ui.panel.output;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.ProgressHud;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;

/**
 * 選んだ「カメラ × シェーダー」の全通りで、スクリーンショットを、自動で撮る。
 * シェーダーごとに切り替えて(再コンパイルを待つ)、そのシェーダーのまま、全カメラを撮る。
 * 終わったら、元のシェーダーに戻す。画像は、screenshots/cinema/日時/ に、「カメラN_シェーダー名.png」で保存する。
 * 毎 tick、tick() を呼ぶ(Cinema.java)。
 */
public final class ScreenshotBatch {
    private ScreenshotBatch() {}

    private enum Phase { IDLE, NEXT_SHADER, WAIT_SHADER, WARM, CAMERA, WAIT_SHOT, FLUSH }

    // 設定(出力画面のスライダー)
    private static float shaderWaitSec = 5f;   // シェーダーを替えたあと、最低限待つ(再コンパイル)
    private static float cameraWaitSec = 2f;   // カメラごとに、最低限描き続ける(地形の読み込み)

    /** 自動: 地形が揃ったら、すぐ撮る。上の秒数は使わない */
    private static boolean autoAdvance = true;
    // 自動のとき、地形が揃わなくても先へ進む時間
    private static final float AUTO_SHADER_SEC = 10f;
    private static final float AUTO_CAMERA_SEC = 2f;

    private static float shaderWait() { return autoAdvance ? AUTO_SHADER_SEC : shaderWaitSec; }
    private static float cameraWait() { return autoAdvance ? AUTO_CAMERA_SEC : cameraWaitSec; }

    private static boolean cutOption;   // 出力画面の cut: NPCごとに分けて、地形だけ・空だけの画像も別に出す

    public static boolean cutOption() { return cutOption; }
    public static void setCutOption(boolean v) { cutOption = v; }

    /** cut で出すもの */
    public enum Part { TERRAIN, NPCS, SKY, FULL }

    private static final java.util.EnumSet<Part> cutParts = java.util.EnumSet.allOf(Part.class);

    public static java.util.Set<Part> cutParts() { return java.util.EnumSet.copyOf(cutParts); }
    public static void setCutParts(java.util.Set<Part> parts) {
        cutParts.clear();
        cutParts.addAll(parts);
    }
    public static boolean cutPart(Part part) { return cutParts.contains(part); }
    public static void setCutPart(Part part, boolean on) {
        if (on) cutParts.add(part);
        else cutParts.remove(part);
    }

    // cut の画像を、レイヤーに重ねた1つのファイルにもする(cut のときだけ)
    private static boolean psdOption;
    private static boolean xcfOption;

    public static boolean psdOption() { return psdOption; }
    public static void setPsdOption(boolean v) { psdOption = v; }
    public static boolean xcfOption() { return xcfOption; }
    public static void setXcfOption(boolean v) { xcfOption = v; }

    /** 1回の撮影。part が null なら、分けない(ふつうの画像)。npc と number(1〜)は、NPCだけの撮影のとき */
    private record Job(Part part, NpcData npc, int number) {}

    /** カメラ1つあたりの撮影。地形の読み込みを待つのは、最初の1回だけ */
    private static List<Job> plan(boolean cut) {
        if (!cut) return List.of(new Job(null, null, 0));
        List<Job> out = new ArrayList<>();
        for (Part part : cutParts) {
            if (part != Part.NPCS) {
                out.add(new Job(part, null, 0));
                continue;
            }
            List<NpcData> npcs = cutTargets();
            for (int i = 0; i < npcs.size(); i++) out.add(new Job(part, npcs.get(i), i + 1));
        }
        return out;
    }

    /** いまの設定で始めたときの、カメラ1つあたりのファイルの数。0 なら、撮るものがない */
    static int plannedPerCamera() {
        int shots = plan(cutOption).size();
        return shots == 0 || !cutOption ? shots : shots + layeredOption();
    }

    /** cut で、カメラ1つにつき足される、レイヤーつきのファイルの数 */
    public static int layeredOption() { return (psdOption ? 1 : 0) + (xcfOption ? 1 : 0); }

    /** cut で、1体ずつ出力するNPC(いまのディメンションの、非表示でないもの)。Fill の複製は、元のNPCの画像に入る */
    public static List<NpcData> cutTargets() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        String dimension = mc.level.dimension().identifier().toString();
        List<NpcData> list = new ArrayList<>();
        for (NpcData d : net.kztmc.mc.cinema.npc.NpcManager.defs()) {
            if (!d.dimension().equals(dimension) || net.kztmc.mc.cinema.npc.NpcManager.isHidden(d)) continue;
            String k = d.kind();
            if (NpcData.PLAYER.equals(k) || NpcData.MOB.equals(k) || NpcData.BLOCK.equals(k)
                    || NpcData.MODEL.equals(k) || NpcData.IMAGE.equals(k) || NpcData.GUI.equals(k)
                    || NpcData.PARTICLE.equals(k)) list.add(d);
        }
        return list;
    }

    public static boolean autoAdvance() { return autoAdvance; }
    public static void setAutoAdvance(boolean v) { autoAdvance = v; }
    public static float shaderWaitSec() { return shaderWaitSec; }
    public static void setShaderWaitSec(float v) { shaderWaitSec = Math.max(0f, v); }
    public static float cameraWaitSec() { return cameraWaitSec; }
    public static void setCameraWaitSec(float v) { cameraWaitSec = Math.max(0f, v); }

    private static final int SHADER_TIMEOUT_TICKS = 1200; // 替わらないときは、あきらめる
    private static final int WARM_TICKS = 20;            // 替わったあと、さらに待つ(最初の数フレームは暗い・荒い)
    private static final int SHOT_TIMEOUT_TICKS = 300;

    private static Phase phase = Phase.IDLE;
    private static List<String> shaders = List.of();
    private static List<UUID> cameras = List.of();
    private static int shaderIndex, cameraIndex;
    private static int wait, waited;
    private static String original;                       // 始める前のシェーダー(null は、分からない)
    private static Path dir;
    private static final AtomicInteger savedCount = new AtomicInteger();
    private static final AtomicInteger failedCount = new AtomicInteger();
    private static final AtomicInteger skippedCount = new AtomicInteger();   // NPCが写っていないので、保存しなかった枚数
    private static volatile NativeImage result;
    private static volatile boolean arrived;
    private static volatile int shotToken;   // いま待っている撮影の番号。番号の違う(あきらめた・取り消した)画像は、受け取らない
    private static final AtomicInteger writing = new AtomicInteger();   // 書き込み中の枚数
    private static String currentLabel = "";
    private static String currentCamera = "";

    /** 失敗の記録。count は、まとめて失敗した枚数(シェーダーが替わらないと、全カメラ分) */
    public record Failure(String shader, String camera, String reason, int count) {}

    private static final List<Failure> failures = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static List<Failure> failures() {
        return failures;
    }

    // どこで失敗したかを、記録する(ログ・終了時のチャット・failures.txt に出る)
    private static void fail(String shader, String camera, String reason, int count) {
        failures.add(new Failure(shaderLabel(shader), camera, reason, count));
        failedCount.addAndGet(count);
        Cinema.LOGGER.warn("[Cinema] screenshot failed: [{}] {}: {}", shaderLabel(shader), camera, reason);
    }

    private static String cameraName(UUID id) {
        List<NpcData> list = CameraPreview.cameraList();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(id)) return Tr.get("cinema.ui.npc.camera") + " " + (i + 1);
        }
        return Tr.get("cinema.ui.npc.camera") + " " + id.toString().substring(0, 8);
    }

    private static String allCameras() {
        return Tr.get("cinema.ui.output.fail.all_cameras");
    }

    // ---- 右下の進行状況(ゲーム画面の上に出す。画面を閉じても見える) ----
    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "screenshot_progress"),
                (g, delta) -> drawHud(g));
    }

    private static String phaseLabel() {
        return switch (phase) {
            case NEXT_SHADER, WAIT_SHADER, WARM -> Tr.get("cinema.ui.output.phase.shader");
            case CAMERA, WAIT_SHOT -> Tr.get("cinema.ui.output.phase.shoot");
            case FLUSH -> Tr.get("cinema.ui.output.phase.save");
            default -> "";
        };
    }

    private static void drawHud(GuiGraphicsExtractor g) {
        if (!running()) return;
        int margin = ProgressHud.margin();
        ProgressHud.draw(g, g.guiWidth() - margin, g.guiHeight() - margin,
                Tr.get("cinema.ui.output.hud.title", done(), total()),
                currentLabel + (currentCamera.isEmpty() ? "" : "  " + currentCamera),
                phaseLabel() + (failures.isEmpty() ? "" : "  " + Tr.get("cinema.ui.output.hud.failed", failedCount.get())),
                failures.isEmpty() ? Theme.TEXT_DIM : Theme.CHANGED, done(), total());
    }

    public static boolean running() {
        return phase != Phase.IDLE;
    }

    public static int total() {
        return shaders.size() * cameras.size() * outputsPerCamera();
    }

    public static int done() {
        return savedCount.get() + failedCount.get() + skippedCount.get();
    }

    public static int skipped() {
        return skippedCount.get();
    }

    public static String currentLabel() {
        return currentLabel;
    }

    public static Path directory() {
        return dir;
    }

    /** 全通りを撮り始める。shaders は ShaderControl.OFF(なし)かパックの名前、cameras は定点カメラの id */
    public static boolean start(List<String> shaderList, List<UUID> cameraList) {
        if (running() || shaderList.isEmpty() || cameraList.isEmpty()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        List<Job> planned = plan(cutOption);
        if (planned.isEmpty()) return false;
        cut = cutOption;
        jobs = planned;
        psd = cut && psdOption;
        xcf = cut && xcfOption;
        stack = null;
        jobIndex = 0;
        freeMatte();
        shaders = new ArrayList<>(shaderList);
        cameras = new ArrayList<>(cameraList);
        shaderIndex = 0;
        cameraIndex = 0;
        savedCount.set(0);
        failedCount.set(0);
        skippedCount.set(0);
        failures.clear();
        currentCamera = "";
        original = ShaderControl.current();
        dir = mc.gameDirectory.toPath().resolve("screenshots").resolve("cinema")
                .resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss")));
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not create {}", dir, ex);
            return false;
        }
        phase = Phase.NEXT_SHADER;
        return true;
    }

    public static void cancel() {
        if (!running()) return;
        finish(true);
    }

    public static void tick(Minecraft mc) {
        if (phase == Phase.IDLE) return;
        if (mc.level == null) {   // ワールドを出た
            finish(true);
            return;
        }
        switch (phase) {
            case NEXT_SHADER -> {
                if (shaderIndex >= shaders.size()) {
                    phase = Phase.FLUSH;   // 書き込みの終わりを待つ
                    return;
                }
                String name = shaders.get(shaderIndex);
                currentLabel = shaderLabel(name);
                if (ShaderControl.matches(name)) {
                    wait = 5;
                    phase = Phase.WARM;
                } else {
                    if (!ShaderControl.apply(name)) {
                        // 切り替えられない: このシェーダーの分は、撮らない
                        fail(name, allCameras(), Tr.get("cinema.ui.output.fail.apply"), cameras.size() * outputsPerCamera());
                        shaderIndex++;
                        return;
                    }
                    wait = Math.max(1, Math.round(shaderWait() * 20));
                    waited = 0;
                    phase = Phase.WAIT_SHADER;
                }
            }
            case WAIT_SHADER -> {
                waited++;
                // 地形が揃っていて、パックも替わっていれば、残りの待ちを省く(替わった直後の取り違えを避けて、1秒は待つ)
                if (autoAdvance && waited >= 20 && wait > 0 && ShaderControl.matches(shaders.get(shaderIndex))
                        && mc.levelRenderer.hasRenderedAllSections()) {
                    wait = WARM_TICKS;
                    phase = Phase.WARM;
                    return;
                }
                if (--wait > 0) return;
                String name = shaders.get(shaderIndex);
                if (ShaderControl.matches(name)) {
                    wait = WARM_TICKS;
                    phase = Phase.WARM;
                } else if (waited >= SHADER_TIMEOUT_TICKS) {
                    fail(name, allCameras(), Tr.get("cinema.ui.output.fail.shader_timeout", SHADER_TIMEOUT_TICKS / 20),
                            cameras.size() * outputsPerCamera());
                    shaderIndex++;
                    phase = Phase.NEXT_SHADER;
                } else {
                    wait = 20;   // まだ替わっていない: もう少し待つ
                }
            }
            case WARM -> {
                if (--wait > 0) return;
                cameraIndex = 0;
                jobIndex = 0;
                freeMatte();
                phase = Phase.CAMERA;
            }
            case CAMERA -> {
                if (cameraIndex >= cameras.size()) {
                    shaderIndex++;
                    phase = Phase.NEXT_SHADER;
                    return;
                }
                if (writing.get() >= MAX_WRITING) return;   // 保存が追いつくまで、次を撮らない(大きな画像が、メモリにたまるため)
                List<NpcData> list = CameraPreview.cameraList();
                NpcData camera = null;
                int number = 0;
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).id().equals(cameras.get(cameraIndex))) {
                        camera = list.get(i);
                        number = i + 1;
                        break;
                    }
                }
                if (camera == null) {   // 消された・別のディメンション
                    fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                            Tr.get("cinema.ui.output.fail.no_camera"), outputsPerCamera() - jobIndex);
                    jobIndex = 0;
                    freeMatte();
                    cameraIndex++;
                    return;
                }
                dropShot();
                int token = shotToken;
                wait = SHOT_TIMEOUT_TICKS + Math.round(cameraWait() * 20);
                pendingNumber = number;
                currentCamera = cameraName(cameras.get(cameraIndex));
                // cut: 地形だけ・NPCだけは、形も一緒に読み出して、背景を透明にする。
                // 地形はもう読み込み済みなので、2枚目以降は、待たずに撮る
                boolean first = jobIndex == 0;
                if (first) stack = psd || xcf ? new Stack(camera, number, shaders.get(shaderIndex), jobsPerCamera()) : null;
                Job job = jobs.get(jobIndex);
                switch (job.part()) {
                    case TERRAIN -> CameraPreview.setCut(2, null);
                    case NPCS -> CameraPreview.setCut(1, job.npc().id());
                    case SKY -> CameraPreview.setCut(4, null);
                    case FULL -> CameraPreview.setCut(0, null);   // 全部そろった、ふつうの画像
                    case null -> CameraPreview.setCut(0, null);
                }
                freeMatte();
                if (maskJob()) {
                    CameraPreview.setMaskSink(mask -> {
                        if (token != shotToken) {
                            if (mask != null) mask.close();
                            return;
                        }
                        maskResult = mask;
                        maskArrived = true;
                    });
                }
                CameraPreview.requestShot(camera, first ? Math.round(cameraWait() * 1000) : 0, first ? autoAdvance : true, image -> {
                    if (token != shotToken) {   // もう待っていない: 使わずに、メモリを手放す
                        if (image != null) image.close();
                        return;
                    }
                    result = image;
                    arrived = true;
                });
                phase = Phase.WAIT_SHOT;
            }
            case WAIT_SHOT -> {
                boolean needMask = maskJob();
                Part part = jobs.get(jobIndex).part();
                if (arrived && (!needMask || maskArrived || result == null)) {
                    NativeImage image = result;
                    result = null;
                    if (image == null) {
                        fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                                Tr.get("cinema.ui.output.fail.render"), 1);
                        skipLayer();
                        freeMatte();
                        nextJob();
                    } else if (part == null) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "", null, 0, false);
                        nextJob();
                    } else if (part == Part.TERRAIN) {
                        NativeImage mask = maskResult;
                        maskResult = null;
                        maskArrived = false;
                        boolean soft = CameraPreview.softMask() && mask != null;
                        write(() -> soft ? softCutout(image, mask, 1f) : terrainCutout(image, mask), pendingNumber, shaders.get(shaderIndex), "_terrain",
                                Tr.get("cinema.ui.output.layer.terrain"), Double.MAX_VALUE, false);
                        nextJob();
                    } else if (part == Part.SKY) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "_sky",
                                Tr.get("cinema.ui.output.layer.sky"), Double.POSITIVE_INFINITY, false);
                        nextJob();
                    } else if (part == Part.FULL) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "_full",
                                Tr.get("cinema.ui.output.layer.full"), Double.NEGATIVE_INFINITY, false);
                        nextJob();
                    } else {
                        NpcData npc = jobs.get(jobIndex).npc();
                        String suffix = "_npc" + jobs.get(jobIndex).number() + "_" + fileSafe(net.kztmc.mc.cinema.ui.core.NpcNames.of(npc));
                        NativeImage mask = maskResult;
                        maskResult = null;
                        maskArrived = false;
                        boolean soft = CameraPreview.softMask() && mask != null;
                        boolean particle = NpcData.PARTICLE.equals(npc.kind());
                        boolean flat = particle || NpcData.IMAGE.equals(npc.kind()) || NpcData.GUI.equals(npc.kind());
                        float opacity = particle ? 1f : net.kztmc.mc.cinema.npc.NpcManager.savedOpacity(npc);   // パーティクルは、描くときに透明度が入っている
                        write(() -> soft ? softCutout(image, mask, opacity) : cutout(image, mask, opacity, flat), pendingNumber, shaders.get(shaderIndex), suffix,
                                net.kztmc.mc.cinema.ui.core.NpcNames.of(npc), stack == null ? 0 : stack.distance(npc), true);
                        nextJob();
                    }
                    phase = Phase.CAMERA;
                } else if (--wait <= 0) {
                    dropShot();
                    freeMatte();
                    fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                            Tr.get("cinema.ui.output.fail.timeout"), 1);
                    skipLayer();
                    nextJob();
                    phase = Phase.CAMERA;
                }
            }
            case FLUSH -> {
                if (writing.get() == 0) finish(false);
            }
            default -> {}
        }
    }

    private static final int MAX_WRITING = 3;   // 同時に保存する(切り抜く)枚数
    private static int pendingNumber;

    // ---- cut ----
    private static boolean cut;                       // この撮影は cut か
    private static List<Job> jobs = List.of();        // カメラ1つあたりの撮影
    private static int jobIndex;                      // いまの撮影(jobs の番号)
    private static volatile NativeImage maskResult;   // 形(NPCだけ・地形だけの撮影で、本画像と一緒に読み出す)
    private static volatile boolean maskArrived;

    // いまの撮影で、形も一緒に読み出すか
    private static boolean maskJob() {
        Part part = jobs.get(jobIndex).part();
        return part == Part.TERRAIN || part == Part.NPCS;
    }

    // 撮影の回数(カメラ1つあたり)
    private static int jobsPerCamera() {
        return jobs.size();
    }

    // 保存される画像の枚数(カメラ1つあたり)
    private static int outputsPerCamera() {
        return jobsPerCamera() + (psd ? 1 : 0) + (xcf ? 1 : 0);
    }

    private static void freeMatte() {
        NativeImage m = maskResult;
        maskResult = null;
        maskArrived = false;
        if (m != null) m.close();
    }

    // 次の撮影へ(同じカメラの、次のNPC。全部撮ったら、次のカメラ)
    private static void nextJob() {
        if (++jobIndex >= jobsPerCamera()) {
            jobIndex = 0;
            cameraIndex++;
        }
    }

    /**
     * 撮れた絵(image)から、NPCだけを切り抜く。保存のスレッドで呼ぶ(画素が多いと、時間がかかる)。
     * layer は、NPCだけを別に塗ったもの(色はアルファを掛けた値、アルファは透け具合)。null のときは、NPCが画面に写っていない(全部透明)。
     *   不透明な画素: image の色(シェーダーや光が効いた、実際の見た目)
     *   透けている画素: image の色には背景が混ざっているので、layer の色を、まわりの明るさに合わせて使う
     * flat は、画像・GUI・パーティクル(layer の色が、そのままの見た目になるもの)。縁の1画素も、layer の色で残せる。
     * opacity は、NPCの透明度の設定(撮影では不透明で描いてあるので、ここで掛ける)。image・layer は close する
     */
    private static NativeImage cutout(NativeImage image, NativeImage layer, float opacity, boolean flat) {
        try (image; layer) {
            int width = image.getWidth();
            int height = image.getHeight();
            NativeImage out = new NativeImage(width, height, true);
            if (layer == null || layer.getWidth() != width || layer.getHeight() != height) return out;
            int[] own = new int[width * height];
            boolean[] inner = new boolean[width * height];   // まわりの4画素も、NPCの中
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) own[y * width + x] = layer.getPixel(x, y);
            }
            for (int y = 1; y < height - 1; y++) {
                for (int x = 1; x < width - 1; x++) {
                    int i = y * width + x;
                    inner[i] = own[i - 1] >>> 24 != 0 && own[i + 1] >>> 24 != 0 && own[i - width] >>> 24 != 0 && own[i + width] >>> 24 != 0;
                }
            }
            double[] light = lightOf(image, own, inner);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int i = y * width + x;
                    int a = own[i] >>> 24;
                    // 縁の1画素は、背景と混ざった色なので、削る(flat なら、layer の色で残す)
                    if (a == 0 || !inner[i] && !flat) continue;
                    int rgb = a == 255 && inner[i] || light == null && !flat ? image.getPixel(x, y) & 0xFFFFFF : lit(own[i], light);
                    out.setPixel(x, y, Math.round(a * opacity) << 24 | rgb);
                }
            }
            return out;
        }
    }

    /** 地形だけの画像の、空の所(mask が 0)を透明にする。後ろが空のガラスなど(mask が半透明)は、空の混ざっていない mask の色を使う。縁は削らない(草や葉のような細い物が、消えるため)。mask が null(作れなかった)なら、空もそのまま残す */
    private static NativeImage terrainCutout(NativeImage image, NativeImage mask) {
        if (mask == null) return image;
        try (mask) {
            if (mask.getWidth() != image.getWidth() || mask.getHeight() != image.getHeight()) return image;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int m = mask.getPixel(x, y);
                    int a = m >>> 24;
                    if (a < 255) image.setPixel(x, y, a == 0 ? 0 : a << 24 | lit(m, null));
                }
            }
            return image;
        }
    }

    /** layer の色(アルファを掛けた値)を元に戻して、明るさを掛けた色。light が null なら、そのまま */
    private static int lit(int premultiplied, double[] light) {
        int a = premultiplied >>> 24;
        int rgb = 0;
        for (int c = 0; c < 3; c++) {
            int shift = 16 - c * 8;
            double v = Math.min(255.0, (premultiplied >> shift & 255) * 255.0 / a) * (light == null ? 1.0 : light[c]);
            rgb |= (int) Math.min(255, Math.round(v)) << shift;
        }
        return rgb;
    }

    /** 不透明な画素で、実際の見た目(image)が、layer の色の何倍の明るさかを調べる(R・G・B ごとの中央値)。調べられる画素が少なければ null */
    private static double[] lightOf(NativeImage image, int[] own, boolean[] inner) {
        int width = image.getWidth();
        int[][] histogram = new int[3][257];   // 0〜4倍を、64分の1倍ずつ
        int[] counts = new int[3];
        for (int i = 0; i < own.length; i++) {
            if (!inner[i] || own[i] >>> 24 != 255) continue;
            int seen = image.getPixel(i % width, i / width);
            for (int c = 0; c < 3; c++) {
                int shift = 16 - c * 8;
                int base = own[i] >> shift & 255;
                if (base < 32) continue;   // 暗すぎる色では、倍率が荒れる
                histogram[c][Math.min(256, (int) Math.round((seen >> shift & 255) * 64.0 / base))]++;
                counts[c]++;
            }
        }
        double[] out = new double[3];
        for (int c = 0; c < 3; c++) {
            if (counts[c] < 64) return null;
            int sum = 0;
            for (int k = 0; k <= 256; k++) {
                sum += histogram[c][k];
                if (sum * 2 >= counts[c]) {
                    out[c] = k / 64.0;
                    break;
                }
            }
        }
        return out;
    }

    /**
     * 背景ぼかしをかけたNPCの切り抜き。mask の白さが不透明度、image は色に不透明度がかかっているので、割り戻す。
     * opacity と、呼ぶスレッドは cutout と同じ。image・mask は close する
     */
    private static NativeImage softCutout(NativeImage image, NativeImage mask, float opacity) {
        try (image; mask) {
            int width = image.getWidth();
            int height = image.getHeight();
            NativeImage out = new NativeImage(width, height, true);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int a = x < mask.getWidth() && y < mask.getHeight() ? mask.getPixel(x, y) >> 16 & 0xFF : 0;
                    if (a == 0) {
                        out.setPixel(x, y, 0);
                        continue;
                    }
                    int p = image.getPixel(x, y);
                    int r = Math.min(255, ((p >> 16 & 0xFF) * 255 + a / 2) / a);
                    int g = Math.min(255, ((p >> 8 & 0xFF) * 255 + a / 2) / a);
                    int b = Math.min(255, ((p & 0xFF) * 255 + a / 2) / a);
                    out.setPixel(x, y, Math.round(a * opacity) << 24 | r << 16 | g << 8 | b);
                }
            }
            return out;
        }
    }

    /** 待っている撮影を取り消して、受け取り済みで使っていない画像があれば、手放す */
    private static void dropShot() {
        shotToken++;
        CameraPreview.cancelShot();
        NativeImage unused = result;
        result = null;
        arrived = false;
        if (unused != null) unused.close();
    }

    // ---- レイヤーつきのファイル(PSD・XCF) ----
    private static boolean psd, xcf;   // この撮影で書くか
    private static Stack stack;        // いまのカメラの分

    /** カメラ1つぶんの画像。全部そろったら(失敗した分は飛ばして)、最後の1枚を保存したスレッドが、1つのファイルにまとめる */
    private static final class Stack {
        /** 奥から手前へ並べるため、カメラからの距離も持つ。空はいちばん奥、地形はその手前、完成見本はいちばん手前 */
        private record Layer(String name, Path file, double distance) {}

        private final net.minecraft.world.phys.Vec3 eye;
        private final int number;
        private final String shader;
        private final boolean writePsd = psd, writeXcf = xcf;
        private final List<Layer> parts = new ArrayList<>();
        private int remaining;

        Stack(NpcData camera, int number, String shader, int jobs) {
            this.eye = new net.minecraft.world.phys.Vec3(camera.x(), camera.y(), camera.z());
            this.number = number;
            this.shader = shader;
            this.remaining = jobs;
        }

        double distance(NpcData npc) {
            return eye.distanceTo(new net.minecraft.world.phys.Vec3(npc.x(), npc.y(), npc.z()));
        }

        /** 1枚終わった(part が null なら、失敗)。最後の1枚なら true */
        synchronized boolean finished(Layer part) {
            if (part != null) parts.add(part);
            return --remaining == 0;
        }

        /** 保存した PNG を読み直して、まとめる */
        void write(Path dir) {
            if (parts.isEmpty()) {   // 写っているものがなかった
                skippedCount.addAndGet((writePsd ? 1 : 0) + (writeXcf ? 1 : 0));
                return;
            }
            parts.sort(java.util.Comparator.comparingDouble(Layer::distance).reversed());
            List<LayeredImage.Layer> layers = new ArrayList<>();
            for (Layer p : parts) {   // 完成見本は、見比べられるように、非表示のレイヤーとして入れる
                layers.add(new LayeredImage.Layer(p.name(), p.distance() != Double.NEGATIVE_INFINITY, () -> open(p.file())));
            }
            String base = "camera" + number + "_" + fileSafe(shaderLabel(shader));
            if (writePsd) save(dir.resolve(base + ".psd"), file -> {
                int[] size = size();
                // 全部重ねた絵 = 完成見本。なければ(出さない・撮れなかった)、レイヤーを重ねて作る
                Layer top = parts.getLast();
                LayeredImage.writePsd(file, size[0], size[1], layers,
                        () -> top.distance() == Double.NEGATIVE_INFINITY ? open(top.file()) : flatten(size[0], size[1]));
            });
            if (writeXcf) save(dir.resolve(base + ".xcf"), file -> {
                int[] size = size();
                LayeredImage.writeXcf(file, size[0], size[1], layers);
            });
        }

        private int[] size() throws IOException {
            if (parts.isEmpty()) throw new IOException("no layers");
            try (LayeredImage.Pixels p = open(parts.getFirst().file())) {
                return new int[] {p.width(), p.height()};
            }
        }

        private interface Writer {
            void write(Path file) throws IOException;
        }

        private void save(Path file, Writer writer) {
            try {
                writer.write(file);
                savedCount.incrementAndGet();
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save {}", file, ex);
                fail(shader, Tr.get("cinema.ui.npc.camera") + " " + number, Tr.get("cinema.ui.output.fail.write",
                        file.getFileName().toString(), String.valueOf(ex.getMessage())), 1);
                try {
                    Files.deleteIfExists(file);   // 途中までの、壊れたファイルを残さない
                } catch (IOException ignored) {
                    // 消せなければ、そのまま
                }
            }
        }

        private static LayeredImage.Pixels open(Path file) throws IOException {
            NativeImage image;
            try (java.io.InputStream in = Files.newInputStream(file)) {
                image = NativeImage.read(in);
            }
            return pixels(image);
        }

        /** 奥から順に、白の上に重ねた絵 */
        private LayeredImage.Pixels flatten(int width, int height) throws IOException {
            NativeImage out = new NativeImage(width, height, false);
            try {
                for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) out.setPixel(x, y, 0xFFFFFFFF);
                for (Layer layer : parts) {
                    try (LayeredImage.Pixels p = open(layer.file())) {
                        for (int y = 0; y < Math.min(height, p.height()); y++) {
                            for (int x = 0; x < Math.min(width, p.width()); x++) {
                                int over = p.at(x, y);
                                int a = over >>> 24;
                                if (a == 0) continue;
                                int under = out.getPixel(x, y);
                                int mixed = 0xFF000000;
                                for (int shift = 0; shift <= 16; shift += 8) {
                                    mixed |= ((over >> shift & 255) * a + (under >> shift & 255) * (255 - a) + 127) / 255 << shift;
                                }
                                out.setPixel(x, y, mixed);
                            }
                        }
                    }
                }
                return pixels(out);
            } catch (IOException | RuntimeException ex) {
                out.close();
                throw ex;
            }
        }

        private static LayeredImage.Pixels pixels(NativeImage image) {
            return new LayeredImage.Pixels() {
                @Override public int width() { return image.getWidth(); }
                @Override public int height() { return image.getHeight(); }
                @Override public int at(int x, int y) { return image.getPixel(x, y); }
                @Override public void close() { image.close(); }
            };
        }
    }

    // 撮れなかった画像の分を、飛ばす。それが最後の1枚なら、そこまでの分でまとめる
    private static void skipLayer() {
        Stack s = stack;
        if (s == null || !s.finished(null)) return;
        Path to = dir;
        background(() -> s.write(to));
    }

    // 裏のスレッドで動かす(終わるまで、撮影は終わりにならない)
    private static void background(Runnable work) {
        writing.incrementAndGet();
        Thread t = new Thread(() -> {
            try {
                work.run();
            } finally {
                writing.decrementAndGet();
            }
        }, "Cinema screenshot writer");
        t.setDaemon(true);
        t.start();
    }

    /**
     * source の画像を、裏のスレッドで作って、保存する(切り抜きも、ここでする。描画を止めないため)。
     * layerName と distance は、PSD・XCF にまとめるときの、レイヤーの名前と並び順。skipBlank なら、全部透明の画像(写っていないNPC)は保存しない
     */
    private static void write(java.util.function.Supplier<NativeImage> source, int cameraNumber, String shader, String suffix,
                              String layerName, double distance, boolean skipBlank) {
        String file = "camera" + cameraNumber + "_" + fileSafe(shaderLabel(shader)) + suffix + ".png";
        Path target = dir.resolve(file);
        String cameraLabel = Tr.get("cinema.ui.npc.camera") + " " + cameraNumber;
        Stack layers = stack;
        Path to = dir;
        background(() -> {
            Stack.Layer part = null;
            Path partial = target.resolveSibling(file + ".part");   // 書き終えてから、名前を変える(書きかけを、ギャラリーに読ませないため)
            try (NativeImage image = source.get()) {
                if (skipBlank && blank(image)) {
                    skippedCount.incrementAndGet();
                    Cinema.LOGGER.info("[Cinema] {} is not in view of {}; no image was saved", layerName, cameraLabel);
                } else {
                    image.writeToFile(partial);
                    Files.move(partial, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    savedCount.incrementAndGet();
                    part = new Stack.Layer(layerName, target, distance);
                }
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save {}", target, ex);
                try {
                    Files.deleteIfExists(partial);
                } catch (IOException ignored) {
                    // 消せなければ、そのまま
                }
                fail(shader, cameraLabel, Tr.get("cinema.ui.output.fail.write", target.getFileName().toString(),
                        String.valueOf(ex.getMessage())), 1);
            }
            if (layers != null && layers.finished(part)) layers.write(to);
        });
    }

    /** 全部透明か */
    private static boolean blank(NativeImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) if (image.getPixel(x, y) >>> 24 != 0) return false;
        }
        return true;
    }

    private static void finish(boolean cancelled) {
        phase = Phase.IDLE;
        dropShot();
        freeMatte();
        Minecraft mc = Minecraft.getInstance();
        // 元のシェーダーに戻す(分からないときは、触らない)
        if (original != null && !ShaderControl.matches(original)) ShaderControl.apply(original);
        String message = cancelled
                ? Tr.get("cinema.ui.output.cancelled", savedCount.get())
                : Tr.get("cinema.ui.output.done", savedCount.get(), failedCount.get(), dir == null ? "" : dir.toString());
        if (!cancelled && skippedCount.get() > 0) message += " " + Tr.get("cinema.ui.output.skipped", skippedCount.get());
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] " + message));
        if (!failures.isEmpty()) reportFailures(mc);
        if (!cancelled) UiSounds.success();
    }

    // 失敗が、どこで・なぜかを、チャットに出して、保存先に failures.txt としても残す
    private static void reportFailures(Minecraft mc) {
        List<String> lines = new ArrayList<>();
        for (Failure f : failures) {
            lines.add("[" + f.shader() + "] " + f.camera() + ": " + f.reason()
                    + (f.count() > 1 ? " (" + Tr.get("cinema.ui.output.fail.count", f.count()) + ")" : ""));
        }
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[Cinema] " + Tr.get("cinema.ui.output.fail.header", failedCount.get())));
            int shown = Math.min(lines.size(), 8);
            for (int i = 0; i < shown; i++) mc.player.sendSystemMessage(Component.literal("  - " + lines.get(i)));
            if (lines.size() > shown) {
                mc.player.sendSystemMessage(Component.literal("  - " + Tr.get("cinema.ui.output.fail.more", lines.size() - shown)));
            }
        }
        if (dir != null) {
            try {
                Files.write(dir.resolve("failures.txt"), lines, java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException ex) {
                Cinema.LOGGER.warn("[Cinema] could not write failures.txt", ex);
            }
        }
    }

    private static String shaderLabel(String name) {
        if (ShaderControl.OFF.equals(name)) return Tr.get("cinema.ui.output.shader.off");
        return name.toLowerCase(Locale.ROOT).endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    }

    private static String fileSafe(String s) {
        return s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    /** 画面に出す、進み具合の文字 */
    public static String progress() {
        return Tr.get("cinema.ui.output.progress", done(), total(), currentLabel);
    }
}
