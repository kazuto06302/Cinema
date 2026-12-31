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

/** Shows the number of NPCs next to the names in the world and server lists. Cameras do not count, and 0 is not shown */
public final class WorldNpcCount {
    private WorldNpcCount() {}

    private static final long CHECK_MS = 2000;   // How often to check whether the file changed

    /** modified: file time when it was counted, -1 without a file */
    private record Entry(int count, long modified, long checkedAt) {}

    private static final Map<Path, Entry> CACHE = new HashMap<>();

    /** x: left edge of the name, right: limit of the text, y: top of the name */
    public static void draw(GuiGraphicsExtractor g, String key, String name, int x, int right, int y) {
        int count = count(NpcStorage.fileOf(key));
        if (count <= 0) return;
        Font font = Minecraft.getInstance().font;
        String text = Tr.get(count == 1 ? "cinema.ui.world.npcs.one" : "cinema.ui.world.npcs", count);
        int w = font.width(text);
        int nameRight = x + font.width(name);
        int tx = Math.min(nameRight + 4, right - w);
        if (tx < nameRight + 4) g.fill(tx - 3, y - 1, tx + w + 2, y + 9, 0xE0000000);   // Add a background if it would overlap a long name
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
            count = 0;   // Unreadable: show nothing. The error is logged when the world is entered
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
