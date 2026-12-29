package net.kztmc.mc.cinema;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.kztmc.mc.cinema.ui.CinemaScreen;


/**
 *   /cinema gui                編集画面を開く
 *   /cinema wand               ワンドをもらう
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
