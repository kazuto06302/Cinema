package net.kztmc.mc.cinema;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.kztmc.mc.cinema.entity.EntityExport;
import net.kztmc.mc.cinema.entity.EntityTable;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;


/**
 *   /cinema gui                編集画面を開く
 *   /cinema wand               ワンドをもらう
 *   /cinema entities [reload]  entities.csv の書き出し・読み込み直し
 */
public final class CinemaCommands {
    private CinemaCommands() {}

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
                dispatcher.register(ClientCommands.literal("cinema")
                        .then(ClientCommands.literal("gui")
                                .executes(ctx -> {
                                    openGui();
                                    return 1;
                                }))
                        .then(ClientCommands.literal("entities")
                                .executes(ctx -> {
                                    EntityExport.run();
                                    return 1;
                                })
                                .then(ClientCommands.literal("reload").executes(ctx -> {
                                    EntityTable.reload();
                                    Minecraft mc = Minecraft.getInstance();
                                    if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] entities.csv を読み込み直しました"));
                                    return 1;
                                })))
                        .then(ClientCommands.literal("wand").executes(ctx -> {
                            CinemaWand.give();
                            return 1;
                        }))
                ));

    }

    private static void openGui() {
        CinemaScreen.requestOpen();
    }
}
