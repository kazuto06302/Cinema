package net.kztmc.mc.cinema.ui.panel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** UI sounds, defined here by name. Different pitches carry different meanings. */
public final class UiSounds {
    private UiSounds() {}

    /** Saved in UiSettings */
    public static boolean enabled = true;

    private static final float VANILLA_UI_VOLUME = 0.25f;
    private static final float MASTER_VOLUME = 1.0f;

    private static long lastDragSoundTime;

    // ---- Playing. Works with both SoundEvent and Holder ----

    public static void play(SoundEvent sound, float pitch, float volume) {
        if (!enabled) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume * MASTER_VOLUME * VANILLA_UI_VOLUME));
    }

    public static void play(Holder<SoundEvent> sound, float pitch, float volume) {
        if (!enabled) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound.value(), pitch, volume * MASTER_VOLUME * VANILLA_UI_VOLUME));
    }

    public static void click() {
        play(SoundEvents.UI_BUTTON_CLICK, 1.0f, 1.0f);
    }

    public static void drag() {
        long now = System.currentTimeMillis();
        if (now - lastDragSoundTime < 60) return;
        lastDragSoundTime = now;
        play(SoundEvents.UI_BUTTON_CLICK, 2f, 0.4f);
    }

    public static void undo() {
        play(SoundEvents.UI_BUTTON_CLICK, 0.7f, 1.0f);
    }

    public static void redo() {
        play(SoundEvents.UI_BUTTON_CLICK, 1.4f, 1.0f);
    }

    public static void tab() {
        play(SoundEvents.UI_BUTTON_CLICK, 2.0f, 1.0f);
    }

    public static void inventory() {
        play(SoundEvents.CHEST_OPEN, 1.0f, 0.5f);
    }

    public static void open() {
        play(SoundEvents.UI_TOAST_IN, 1.2f, 0.7f);
    }

    public static void success() {
        play(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2f, 0.5f);
    }

    public static void deny() {
        play(SoundEvents.NOTE_BLOCK_BASS, 1.0f, 0.5f);
    }

    public static void clear() {
        play(SoundEvents.ANVIL_LAND, 2.0f, 0.4f);
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 1f);
    }

    public static void star(){ play (SoundEvents.EXPERIENCE_ORB_PICKUP, 2f, 0.4f);}

    public static void unequip() {play(SoundEvents.ITEM_PICKUP, 1.0f, 0.8f);}

    public static void pickItem() {play(SoundEvents.BUNDLE_REMOVE_ONE, 1.2f, 0.8f);}

    public static void discardItem() {play(SoundEvents.LAVA_EXTINGUISH, 1.8f, 0.3f);}

    public static void inventoryClose() {play(SoundEvents.CHEST_CLOSE, 1.0f, 0.5f);}

    public static void equip() {play(SoundEvents.ARMOR_EQUIP_DIAMOND, 1.0f, 0.6f);}

    public static void slideOpen() {play(SoundEvents.UI_TOAST_IN, 1.2f, 1f);}

    public static void slideClose() {play(SoundEvents.UI_TOAST_OUT, 1.2f, 1f);}
}