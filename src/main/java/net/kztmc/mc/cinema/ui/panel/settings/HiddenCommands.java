package net.kztmc.mc.cinema.ui.panel.settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityExport;
import net.kztmc.mc.cinema.entity.EntityTable;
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
            "eff84ced553d55d25cb00acc5a215f63c7e38095f3d9ce5207d0dcc443c9858a", EntityExport::run,
            "d618d97520aff7e5e1569d17f55a36003371e608c033949a8f5d4cb33b5c6821", HiddenCommands::reloadTable);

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
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] entities.csv を読み込み直しました"));
    }
}
