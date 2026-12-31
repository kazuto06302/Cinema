package net.kztmc.mc.cinema.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcStorage;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** ワールド選択・サーバー一覧の、それぞれの名前の右に、置いてあるNPCの数を出す(カメラは数えない。0なら出さない) */
public final class WorldNpcCount {
    private WorldNpcCount() {}

    private static final long CHECK_MS = 2000;   // 保存ファイルが変わっていないかを確かめる間隔

    /** modified: 数えたときの、ファイルの更新日時(ファイルがなければ -1) */
    private record Entry(int count, long modified, long checkedAt) {}

    private static final Map<Path, Entry> CACHE = new HashMap<>();

    /** x: 名前の左端 / right: ここより右には出さない / y: 名前の行の上端 */
    public static void draw(GuiGraphicsExtractor g, String key, String name, int x, int right, int y) {
        int count = count(NpcStorage.fileOf(key));
        if (count <= 0) return;
        Font font = Minecraft.getInstance().font;
        String text = Tr.get(count == 1 ? "cinema.ui.world.npcs.one" : "cinema.ui.world.npcs", count);
        int w = font.width(text);
        int nameRight = x + font.width(name);
        int tx = Math.min(nameRight + 4, right - w);
        if (tx < nameRight + 4) g.fill(tx - 3, y - 1, tx + w + 2, y + 9, 0xE0000000);   // 長い名前に重なるときは、下地を敷く
        g.text(font, text, tx, y, Theme.ACCENT);
    }

    private static int count(Path file) {
        long now = System.currentTimeMillis();
        Entry old = CACHE.get(file);
        if (old != null && now - old.checkedAt() < CHECK_MS) return old.count();
        long modified = -1;
        int count = 0;
        try {
            if (Files.exists(file)) {
                modified = Files.getLastModifiedTime(file).toMillis();
                count = old != null && old.modified() == modified ? old.count() : read(file);
            }
        } catch (IOException | RuntimeException e) {
            count = 0;   // 読めないときは、出さない(読めないことの記録は、ワールドに入ったときに残る)
        }
        CACHE.put(file, new Entry(count, modified, now));
        return count;
    }

    private static int read(Path file) throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        int count = 0;
        for (JsonElement e : root.getAsJsonArray("npcs")) {
            JsonElement kind = e.getAsJsonObject().get("kind");
            if (kind == null || !NpcData.CAMERA.equals(kind.getAsString())) count++;
        }
        return count;
    }
}
