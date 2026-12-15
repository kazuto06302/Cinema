package net.kztmc.mc.cinema;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;

import net.kztmc.mc.cinema.npc.BlockLights;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaHud;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.PauseMenuButton;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
import net.kztmc.mc.cinema.ui.panel.world.WorldSettings;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.item.CreativeModeTabs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Cinema implements ClientModInitializer {
    public static final String MOD_ID = "cinema";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static ClientLevel level;

    @Override
    public void onInitializeClient() {
        //config
        UiSettings.load();
        //npc
        NpcManager.init();
        ClientTickEvents.END_CLIENT_TICK.register(BlockLights::tick);
        //command
        CinemaCommands.register();
        //world
        WorldSettings.load();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(WorldSettings::applyOnJoin));
        //hud
        ClientTickEvents.END_CLIENT_TICK.register(CinemaScreen::tickOpen);
        ClientTickEvents.END_CLIENT_TICK.register(CameraPreview::tick);
        CinemaHud.init();
        CameraPreview.init();
        PauseMenuButton.init();
        //item
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> entries.accept(CinemaWand.create()));
        CinemaWand.init();
        //log
        LOGGER.info("Cinema initialized");
    }
}
