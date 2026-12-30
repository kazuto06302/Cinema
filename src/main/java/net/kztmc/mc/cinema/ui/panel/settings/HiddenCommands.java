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
 * 設定画面の入力欄から実行する、開発用の機能。
 * 入力する文字列はコードに書かず、SHA-256 の値だけを持つ(ソースや jar を検索しても分からないように)。
 * コメントにも、文字列そのものは書かないこと。
 *
 * 追加するとき: hash() と同じ値(SALT + 整えた文字列の SHA-256)を計算して、COMMANDS に足す。
 * 整え方: 前後の空白と先頭の「/」を除き、小文字にして、続く空白は1つにする。
 */
final class HiddenCommands {
    private HiddenCommands() {}

    private static final String SALT = "cinema:";

    private static final Map<String, Runnable> COMMANDS = Map.of(
            "eff84ced553d55d25cb00acc5a215f63c7e38095f3d9ce5207d0dcc443c9858a", EntityExport::run,
            "d618d97520aff7e5e1569d17f55a36003371e608c033949a8f5d4cb33b5c6821", HiddenCommands::reloadTable);

    /** 当てはまる機能があれば実行して true。なければ何もせず false */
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
            throw new IllegalStateException(e);   // SHA-256 は、どの Java にもある
        }
    }

    private static void reloadTable() {
        EntityTable.reload();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("[Cinema] entities.csv を読み込み直しました"));
    }
}
