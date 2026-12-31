package net.kztmc.mc.cinema;

import java.util.UUID;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

public final class CinemaKeys {
    private CinemaKeys() {}

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "cinema"));

    private static final int UNASSIGNED = InputConstants.UNKNOWN.getValue();

    private static final KeyMapping OPEN_GUI = register("open_gui", InputConstants.KEY_C);
    private static final KeyMapping CAMERA_PREV = register("camera_prev", InputConstants.KEY_LEFT);
    private static final KeyMapping CAMERA_NEXT = register("camera_next", InputConstants.KEY_RIGHT);
    private static final KeyMapping CAMERA_TOGGLE = register("camera_toggle", InputConstants.KEY_X);
    // Use a tool on whatever the crosshair points at, without holding it. Not assigned by default
    private static final KeyMapping TOOL_ORIENT = register("tool_orient", UNASSIGNED);
    private static final KeyMapping TOOL_DELETE = register("tool_delete", UNASSIGNED);
    private static final KeyMapping TOOL_COPY = register("tool_copy", UNASSIGNED);
    private static final KeyMapping TOOL_MOVE = register("tool_move", UNASSIGNED);

    private static KeyMapping register(String name, int key) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.cinema." + name, key, CATEGORY));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(CinemaKeys::tick);
    }

    public static boolean isOpenKey(KeyEvent event) {
        return OPEN_GUI.matches(event);
    }

    public static boolean handleCameraKeys(KeyEvent event) {
        if (CAMERA_PREV.matches(event)) {
            step(-1);
            return true;
        }
        if (CAMERA_NEXT.matches(event)) {
            step(1);
            return true;
        }
        if (CAMERA_TOGGLE.matches(event)) {
            toggle();
            return true;
        }
        return false;
    }

    private static void step(int direction) {
        if (!CameraPreview.isOpen()) return;
        CameraPreview.stepByKey(direction);
        UiSounds.click();
    }

    private static void toggle() {
        CameraPreview.togglePreviewByKey();
        UiSounds.click();
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || mc.gui.screen() != null) return;
        while (OPEN_GUI.consumeClick()) {
            // Like the wand, open with the NPC under the crosshair selected
            if (CinemaWand.available()) {
                UUID target = CinemaWand.pick(mc.player, true);
                if (target != null) {
                    NpcManager.select(target);
                    CinemaState.worldOpen = false;
                }
            }
            mc.gui.setScreen(new CinemaScreen());
            return;
        }
        while (TOOL_ORIENT.consumeClick()) CinemaTools.useByKey(CinemaTools.ORIENT);
        while (TOOL_DELETE.consumeClick()) CinemaTools.useByKey(CinemaTools.DELETE);
        while (TOOL_COPY.consumeClick()) CinemaTools.useByKey(CinemaTools.COPY);
        while (TOOL_MOVE.consumeClick()) CinemaTools.useByKey(CinemaTools.MOVE);
        while (CAMERA_PREV.consumeClick()) step(-1);
        while (CAMERA_NEXT.consumeClick()) step(1);
        while (CAMERA_TOGGLE.consumeClick()) toggle();
    }
}
