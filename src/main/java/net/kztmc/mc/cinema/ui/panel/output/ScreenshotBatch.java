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
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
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
    private static final AtomicInteger writing = new AtomicInteger();   // 書き込み中の枚数
    private static String currentLabel = "";

    public static boolean running() {
        return phase != Phase.IDLE;
    }

    public static int total() {
        return shaders.size() * cameras.size();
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
        shaders = new ArrayList<>(shaderList);
        cameras = new ArrayList<>(cameraList);
        shaderIndex = 0;
        cameraIndex = 0;
        savedCount.set(0);
        failedCount.set(0);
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
                        failedCount.addAndGet(cameras.size());   // 切り替えられない: このシェーダーの分は、撮らない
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
                    failedCount.addAndGet(cameras.size());
                    shaderIndex++;
                    phase = Phase.NEXT_SHADER;
                } else {
                    wait = 20;   // まだ替わっていない: もう少し待つ
                }
            }
            case WARM -> {
                if (--wait > 0) return;
                cameraIndex = 0;
                phase = Phase.CAMERA;
            }
            case CAMERA -> {
                if (cameraIndex >= cameras.size()) {
                    shaderIndex++;
                    phase = Phase.NEXT_SHADER;
                    return;
                }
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
                    failedCount.incrementAndGet();
                    cameraIndex++;
                    return;
                }
                arrived = false;
                result = null;
                wait = SHOT_TIMEOUT_TICKS + Math.round(cameraWaitSec * 20);
                pendingNumber = number;
                CameraPreview.requestShot(camera, Math.round(cameraWaitSec * 1000), autoAdvance, image -> {
                    result = image;
                    arrived = true;
                });
                phase = Phase.WAIT_SHOT;
            }
            case WAIT_SHOT -> {
                if (arrived) {
                    NativeImage image = result;
                    result = null;
                    if (image == null) {
                        failedCount.incrementAndGet();
                    } else {
                        write(image, pendingNumber, shaders.get(shaderIndex));
                    }
                    cameraIndex++;
                    phase = Phase.CAMERA;
                } else if (--wait <= 0) {
                    failedCount.incrementAndGet();
                    cameraIndex++;
                    phase = Phase.CAMERA;
                }
            }
            case FLUSH -> {
                if (writing.get() == 0) finish(false);
            }
            default -> {}
        }
    }

    private static int pendingNumber;

    private static void write(NativeImage image, int cameraNumber, String shader) {
        String file = "camera" + cameraNumber + "_" + fileSafe(shaderLabel(shader)) + ".png";
        Path target = dir.resolve(file);
        writing.incrementAndGet();
        Thread t = new Thread(() -> {
            boolean ok = false;
            try (image) {
                image.writeToFile(target);
                ok = true;
            } catch (IOException | RuntimeException ex) {
                Cinema.LOGGER.warn("[Cinema] could not save {}", target, ex);
            } finally {
                if (ok) savedCount.incrementAndGet();
                else failedCount.incrementAndGet();
                writing.decrementAndGet();
            }
        }, "Cinema screenshot writer");
        t.setDaemon(true);
        t.start();
    }

    private static void finish(boolean cancelled) {
        phase = Phase.IDLE;
        Minecraft mc = Minecraft.getInstance();
        // 元のシェーダーに戻す(分からないときは、触らない)
        if (original != null && !ShaderControl.matches(original)) ShaderControl.apply(original);
        String message = cancelled
                ? Tr.get("cinema.ui.output.cancelled", savedCount.get())
                : Tr.get("cinema.ui.output.done", savedCount.get(), failedCount.get(), dir == null ? "" : dir.toString());
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] " + message));
        if (!cancelled) UiSounds.success();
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
