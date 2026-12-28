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

    private static boolean autoAdvance;   // 地形が揃ったら、待ち時間の残りを待たずに、次へ進む

    private static boolean cutOption;   // 出力画面の cut: NPCごとに分けて、地形だけの画像も別に出す

    public static boolean cutOption() { return cutOption; }
    public static void setCutOption(boolean v) { cutOption = v; }

    /** cut で、1体ずつ出力するNPC(いまのディメンションの、非表示でないもの)。Fill の複製は、元のNPCの画像に入る。パーティクルは、地形の画像に入る */
    public static List<NpcData> cutTargets() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        String dimension = mc.level.dimension().identifier().toString();
        List<NpcData> list = new ArrayList<>();
        for (NpcData d : net.kztmc.mc.cinema.npc.NpcManager.defs()) {
            if (!d.dimension().equals(dimension) || net.kztmc.mc.cinema.npc.NpcManager.isHidden(d)) continue;
            String k = d.kind();
            if (NpcData.PLAYER.equals(k) || NpcData.MOB.equals(k) || NpcData.BLOCK.equals(k)
                    || NpcData.MODEL.equals(k) || NpcData.IMAGE.equals(k) || NpcData.GUI.equals(k)) list.add(d);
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
        Minecraft mc = Minecraft.getInstance();
        var font = mc.font;
        int pad = Math.max(3, Theme.u(6));
        int th = Theme.textH();
        int gap = Math.max(2, Theme.u(3));
        int barH = Math.max(3, Theme.u(4));
        int w = Math.min(g.guiWidth() / 2, Theme.u(190));
        int h = pad * 2 + th * 3 + gap * 3 + barH;
        int margin = Math.max(4, Theme.u(8));
        int x = g.guiWidth() - w - margin;
        int y = g.guiHeight() - h - margin;
        int inner = w - pad * 2;
        Theme.panel(g, x, y, w, h);
        int done = done();
        int all = Math.max(1, total());
        int ty = y + pad;
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.output.hud.title", done, total()), inner), x + pad, ty,
                Theme.ACCENT);
        Theme.textRight(g, font, Math.round(done * 100f / all) + "%", x + w - pad, ty, Theme.TEXT);
        ty += th + gap;
        Theme.text(g, font, Theme.fit(font, currentLabel + (currentCamera.isEmpty() ? "" : "  " + currentCamera), inner),
                x + pad, ty, Theme.TEXT);
        ty += th + gap;
        Theme.text(g, font, Theme.fit(font, phaseLabel() + (failures.isEmpty() ? ""
                : "  " + Tr.get("cinema.ui.output.hud.failed", failedCount.get())), inner), x + pad, ty,
                failures.isEmpty() ? Theme.TEXT_DIM : Theme.CHANGED);
        ty += th + gap;
        Theme.roundRect(g, x + pad, ty, inner, barH, Theme.SURFACE);
        int fill = Math.round(inner * Math.min(1f, done / (float) all));
        if (fill > 0) Theme.roundRect(g, x + pad, ty, Math.max(fill, barH), barH, Theme.ACCENT);
    }

    public static boolean running() {
        return phase != Phase.IDLE;
    }

    public static int total() {
        return shaders.size() * cameras.size() * outputsPerCamera();
    }

    public static int done() {
        return savedCount.get() + failedCount.get();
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
        cut = cutOption;
        cutNpcs = cut ? cutTargets() : List.of();
        jobIndex = 0;
        freeMatte();
        shaders = new ArrayList<>(shaderList);
        cameras = new ArrayList<>(cameraList);
        shaderIndex = 0;
        cameraIndex = 0;
        savedCount.set(0);
        failedCount.set(0);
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
                    wait = Math.max(1, Math.round(shaderWaitSec * 20));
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
                            Tr.get("cinema.ui.output.fail.no_camera"), outputsPerCamera());
                    jobIndex = 0;
                    freeMatte();
                    cameraIndex++;
                    return;
                }
                dropShot();
                int token = shotToken;
                wait = SHOT_TIMEOUT_TICKS + Math.round(cameraWaitSec * 20);
                pendingNumber = number;
                currentCamera = cameraName(cameras.get(cameraIndex));
                // cut: 0番 = 地形だけ、1番〜 = NPCだけ(NPCの形も一緒に読み出して、背景を透明にする)。
                // 地形はもう読み込み済みなので、2枚目以降は、待たずに撮る
                boolean first = jobIndex == 0;
                if (cut && jobIndex == 0) CameraPreview.setCut(2, null);
                else if (cut) CameraPreview.setCut(1, cutNpcs.get(jobIndex - 1).id());
                else CameraPreview.setCut(0, null);
                freeMatte();
                if (cut && jobIndex > 0) {
                    CameraPreview.setMaskSink(mask -> {
                        if (token != shotToken) {
                            if (mask != null) mask.close();
                            return;
                        }
                        maskResult = mask;
                        maskArrived = true;
                    });
                }
                CameraPreview.requestShot(camera, first ? Math.round(cameraWaitSec * 1000) : 0, first ? autoAdvance : true, image -> {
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
                boolean needMask = cut && jobIndex > 0;
                if (arrived && (!needMask || maskArrived || result == null)) {
                    NativeImage image = result;
                    result = null;
                    if (image == null) {
                        fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                                Tr.get("cinema.ui.output.fail.render"), 1);
                        freeMatte();
                        nextJob();
                    } else if (!cut) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "");
                        nextJob();
                    } else if (jobIndex == 0) {
                        write(() -> image, pendingNumber, shaders.get(shaderIndex), "_terrain");
                        nextJob();
                    } else {
                        NpcData npc = cutNpcs.get(jobIndex - 1);
                        String suffix = "_npc" + jobIndex + "_" + fileSafe(net.kztmc.mc.cinema.ui.core.NpcNames.of(npc));
                        NativeImage mask = maskResult;
                        maskResult = null;
                        maskArrived = false;
                        boolean soft = CameraPreview.softMask() && mask != null;
                        float opacity = net.kztmc.mc.cinema.npc.NpcManager.savedOpacity(npc);
                        write(() -> soft ? softCutout(image, mask, opacity) : cutout(image, mask, opacity), pendingNumber, shaders.get(shaderIndex), suffix);
                        nextJob();
                    }
                    phase = Phase.CAMERA;
                } else if (--wait <= 0) {
                    dropShot();
                    freeMatte();
                    fail(shaders.get(shaderIndex), cameraName(cameras.get(cameraIndex)),
                            Tr.get("cinema.ui.output.fail.timeout"), 1);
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
    private static List<NpcData> cutNpcs = List.of();  // cut で、1体ずつ撮るNPC
    private static int jobIndex;                      // 通常は 0 のみ。cut: 0 = 地形だけ、1〜 = NPC
    private static volatile NativeImage maskResult;   // NPCの形(NPCだけの撮影で、本画像と一緒に読み出す)
    private static volatile boolean maskArrived;

    // 撮影の回数(カメラ1つあたり)
    private static int jobsPerCamera() {
        return cut ? 1 + cutNpcs.size() : 1;
    }

    // 保存される画像の枚数(カメラ1つあたり)
    private static int outputsPerCamera() {
        return cut ? 1 + cutNpcs.size() : 1;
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
     * 撮れた絵(image)の背景を、NPCの形(mask: NPCのある画素が白、ほかは黒)で、透明にする。保存のスレッドで呼ぶ(画素が多いと、時間がかかる)。
     * 形はシェーダーに関係なく、NPCそのものを塗ったものなので、背景をシェーダーが描いていても、きれいに切れる。
     * opacity は、NPCの透明度の設定(撮影では不透明で描いてあるので、ここで掛ける)。
     * mask が null のときは、NPCが画面に写っていない(全部透明)。image・mask は close する
     */
    private static NativeImage cutout(NativeImage image, NativeImage mask, float opacity) {
        try (image; mask) {
            int width = image.getWidth();
            int height = image.getHeight();
            int alpha = Math.round(255f * opacity) << 24;
            boolean[] in = new boolean[width * height];
            if (mask != null) {
                int mw = Math.min(width, mask.getWidth());
                int mh = Math.min(height, mask.getHeight());
                for (int y = 0; y < mh; y++) {
                    for (int x = 0; x < mw; x++) in[y * width + x] = (mask.getPixel(x, y) & 0xFFFFFF) != 0;
                }
            }
            NativeImage out = new NativeImage(width, height, true);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int i = y * width + x;
                    // 縁の1画素は、背景と混ざった色なので、型の縁から1画素は、削る(まわりが全部型の中のときだけ残す)
                    boolean solid = in[i] && x > 0 && y > 0 && x < width - 1 && y < height - 1
                            && in[i - 1] && in[i + 1] && in[i - width] && in[i + width];
                    out.setPixel(x, y, solid ? alpha | (image.getPixel(x, y) & 0xFFFFFF) : 0);
                }
            }
            return out;
        }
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

    /** source の画像を、裏のスレッドで作って、保存する(切り抜きも、ここでする。描画を止めないため) */
    private static void write(java.util.function.Supplier<NativeImage> source, int cameraNumber, String shader, String suffix) {
        String file = "camera" + cameraNumber + "_" + fileSafe(shaderLabel(shader)) + suffix + ".png";
        Path target = dir.resolve(file);
        String cameraLabel = Tr.get("cinema.ui.npc.camera") + " " + cameraNumber;
        writing.incrementAndGet();
        Thread t = new Thread(() -> {
            try (NativeImage image = source.get()) {
                image.writeToFile(target);
                savedCount.incrementAndGet();
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save {}", target, ex);
                fail(shader, cameraLabel, Tr.get("cinema.ui.output.fail.write", target.getFileName().toString(),
                        String.valueOf(ex.getMessage())), 1);
            } finally {
                writing.decrementAndGet();
            }
        }, "Cinema screenshot writer");
        t.setDaemon(true);
        t.start();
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
