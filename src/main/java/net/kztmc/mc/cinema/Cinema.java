package net.kztmc.mc.cinema;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import net.kztmc.mc.cinema.npc.BlockLights;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaHud;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.PauseMenuButton;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.UiSettings;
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
        //config
        UiSettings.load();
        Stats.load();
        ClientTickEvents.END_CLIENT_TICK.register(Stats::tick);
        //npc
        NpcManager.init();
        ClientTickEvents.END_CLIENT_TICK.register(BlockLights::tick);
        //command
        CinemaCommands.register();
        //world
        WorldSettings.load();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(WorldSettings::applyOnJoin));
        // ワールドを出たら、空の画像と、頂点のバッファを手放す(GPUのものなので、描画のスレッドで)
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(net.kztmc.mc.cinema.ui.panel.world.CustomSky::reset));
        //hud
        ClientTickEvents.END_CLIENT_TICK.register(CinemaScreen::tickOpen);
        ClientTickEvents.END_CLIENT_TICK.register(net.kztmc.mc.cinema.ui.panel.MissingModsScreen::tick);
        ClientTickEvents.END_CLIENT_TICK.register(CameraPreview::tick);
        ClientTickEvents.END_CLIENT_TICK.register(net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch::tick);
        CinemaKeys.init();
        CinemaHud.init();
        CameraPreview.init();
        net.kztmc.mc.cinema.ui.panel.world.FaceOverlay.init();
        net.kztmc.mc.cinema.ui.panel.world.ColorGrade.init();
        net.kztmc.mc.cinema.ui.panel.SideBlur.init();
        net.kztmc.mc.cinema.entity.RimGlow.init();
        net.kztmc.mc.cinema.ui.panel.DofPass.init();
        net.kztmc.mc.cinema.ui.panel.TerrainMask.init();
        net.kztmc.mc.cinema.ui.panel.world.SkyKey.init();
        net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch.init();
        net.kztmc.mc.cinema.ui.panel.SkinHud.init();
        PauseMenuButton.init();
        //item
        CinemaWand.init();
        CinemaTools.init();
        //専用のクリエイティブタブ(位置は、Fabric が空きページへ割り当てる)
        ResourceKey<CreativeModeTab> tabKey = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.fromNamespaceAndPath(MOD_ID, "cinema"));
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, tabKey,
                new CreativeModeTab.Builder(null, -1)
                        .title(Component.translatable("cinema.itemGroup.cinema"))
                        .icon(CinemaWand::create)
                        .displayItems((params, output) -> {
                            if (CinemaWand.available()) {   // サーバーでは、出さない
                                output.accept(CinemaWand.create());
                                CinemaTools.displayItems(output::accept);
                            }
                        })
                        .build());
        //AI連携(設定でオンにしたときだけ、待ち受ける)
        net.kztmc.mc.cinema.mcp.Mcp.load();
        //log
        LOGGER.info("Cinema initialized");
    }
}
