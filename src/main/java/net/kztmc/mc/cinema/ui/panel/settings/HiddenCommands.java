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
            "6af186c702fa74acb1afdbbe157de0d848f77a8b7241b2a245e3c09eba63dd68", EntityExport::run,
            "cbaf867050b795c2eb2293014b4e90cc67e9a2269e0e819935508e733660ea35", HiddenCommands::reloadTable);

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
