package net.kztmc.mc.cinema;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/** キー操作(設定のコントロールで、変えられる)。画面を開いている間は、効かない */
public final class CinemaKeys {
    private CinemaKeys() {}

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "cinema"));

    private static final KeyMapping OPEN_GUI = register("open_gui", InputConstants.KEY_C);
    private static final KeyMapping CAMERA_PREV = register("camera_prev", InputConstants.KEY_LEFT);
    private static final KeyMapping CAMERA_NEXT = register("camera_next", InputConstants.KEY_RIGHT);
    private static final KeyMapping CAMERA_TOGGLE = register("camera_toggle", InputConstants.KEY_Z);

    private static KeyMapping register(String name, int key) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.cinema." + name, key, CATEGORY));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(CinemaKeys::tick);
    }

    /** Cinema の画面の中で、「Cinema を開く」のキーか(画面を閉じる) */
    public static boolean isOpenKey(KeyEvent event) {
        return OPEN_GUI.matches(event);
    }

    /** Cinema の画面の中で、カメラのキー(前・次・プレビューの表示)を処理する。処理したら true */
    public static boolean handleCameraKeys(KeyEvent event) {
        if (CAMERA_PREV.matches(event)) {
            CameraPreview.stepByKey(-1);
            return true;
        }
        if (CAMERA_NEXT.matches(event)) {
            CameraPreview.stepByKey(1);
            return true;
        }
        if (CAMERA_TOGGLE.matches(event)) {
            CameraPreview.togglePreviewByKey();
            return true;
        }
        return false;
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.gui.screen() != null) return;
        while (OPEN_GUI.consumeClick()) {
            mc.gui.setScreen(new CinemaScreen());
            return;
        }
        while (CAMERA_PREV.consumeClick()) CameraPreview.stepByKey(-1);
        while (CAMERA_NEXT.consumeClick()) CameraPreview.stepByKey(1);
        while (CAMERA_TOGGLE.consumeClick()) CameraPreview.togglePreviewByKey();
    }
}
