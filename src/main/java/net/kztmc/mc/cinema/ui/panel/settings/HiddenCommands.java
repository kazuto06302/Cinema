package net.kztmc.mc.cinema.ui.panel.settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.entity.EntityExport;
import net.kztmc.mc.cinema.entity.EntityTable;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Development features that run from the input in the settings.
 * Only the SHA-256 of each input is stored, so it cannot be found in the source or the jar. Do not write the input in comments
 * either.
 * To add one, put its hash() (SHA-256 of SALT + normalized input) into COMMANDS. Normalizing removes outer spaces and a leading
 * "/", converts to lowercase and merges spaces.
 */
final class HiddenCommands {
    private HiddenCommands() {}

    private static final String SALT = "cinema:";

    private static final Map<String, Runnable> COMMANDS = Map.of(
            "3e17c4f9ec98193e06da90eb3a9554b2bd1a5b8779c30f89460ec0f2c349e0d6", EntityExport::run,
            "4aa4c05289b10c951d846fba4dd7701d9eb3098e560f63e4cd3418972fdcd22b", HiddenCommands::reloadTable,
            "d502413dcce4e87a9e4e2d63553efb092f025c17da467338f48ac02f6f3cb2ce", HiddenCommands::toggleDev);

    /** Runs the matching feature. Returns false if there is none */
    static boolean run(String input) {
        Runnable command = COMMANDS.get(hash(input));
        if (command == null) return false;
        command.run();
        return true;
    }

    private static String hash(String input) {
        String s = input.strip();
        if (s.startsWith("/")) s = s.substring(1);
        s = s.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((SALT + s).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // Every Java has SHA-256
        }
    }

    private static void reloadTable() {
        EntityTable.reload();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get("cinema.message.entities.reloaded")));
    }

    private static void toggleDev() {
        Dev.toggle();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get(Dev.on() ? "cinema.message.dev.on" : "cinema.message.dev.off")));
        }
    }
}
