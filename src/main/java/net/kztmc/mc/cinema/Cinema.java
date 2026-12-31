package net.kztmc.mc.cinema;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import net.kztmc.mc.cinema.entity.RimGlow;
import net.kztmc.mc.cinema.mcp.Mcp;
import net.kztmc.mc.cinema.npc.BlockLights;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaHud;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.PauseMenuButton;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.DofPass;
import net.kztmc.mc.cinema.ui.panel.MissingModsScreen;
import net.kztmc.mc.cinema.ui.panel.SideBlur;
import net.kztmc.mc.cinema.ui.panel.SkinHud;
import net.kztmc.mc.cinema.ui.panel.TerrainMask;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
import net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch;
import net.kztmc.mc.cinema.ui.panel.world.ColorGrade;
import net.kztmc.mc.cinema.ui.panel.world.CustomSky;
import net.kztmc.mc.cinema.ui.panel.world.FaceOverlay;
import net.kztmc.mc.cinema.ui.panel.world.SkyKey;
import net.kztmc.mc.cinema.ui.panel.world.WorldSettings;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Cinema implements ClientModInitializer {
    public static final String MOD_ID = "cinema";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static ClientLevel level;

    @Override
    public void onInitializeClient() {
        UiSettings.load();
        Stats.load();
        ClientTickEvents.END_CLIENT_TICK.register(Stats::tick);
        NpcManager.init();
        ClientTickEvents.END_CLIENT_TICK.register(BlockLights::tick);
        CinemaCommands.register();
        WorldSettings.load();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(WorldSettings::applyOnJoin));
        // GPU resources, so they must be released on the render thread
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(CustomSky::reset));
        ClientTickEvents.END_CLIENT_TICK.register(CinemaScreen::tickOpen);
        ClientTickEvents.END_CLIENT_TICK.register(MissingModsScreen::tick);
        ClientTickEvents.END_CLIENT_TICK.register(CameraPreview::tick);
        ClientTickEvents.END_CLIENT_TICK.register(ScreenshotBatch::tick);
        CinemaKeys.init();
        CinemaHud.init();
        CameraPreview.init();
        FaceOverlay.init();
        ColorGrade.init();
        SideBlur.init();
        RimGlow.init();
        DofPass.init();
        TerrainMask.init();
        SkyKey.init();
        ScreenshotBatch.init();
        SkinHud.init();
        PauseMenuButton.init();
        CinemaWand.init();
        CinemaTools.init();
        // Fabric assigns the tab to a free page
        ResourceKey<CreativeModeTab> tabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.fromNamespaceAndPath(MOD_ID, "cinema"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, tabKey,
                new CreativeModeTab.Builder(null, -1)
                        .title(Component.translatable("cinema.itemGroup.cinema"))
                        .icon(CinemaWand::create)
                        .displayItems((params, output) -> {
                            if (CinemaWand.available()) {
                                output.accept(CinemaWand.create());
                                CinemaTools.displayItems(output::accept);
                            }
                        })
                        .build());
        Mcp.load();
        LOGGER.info("Cinema initialized");
    }
}
