package net.kztmc.mc.cinema.ui.panel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import net.kztmc.mc.cinema.Cinema;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;

/**
 * OSの「保存」「開く」の画面(json用)。
 * まず LWJGL の tinyfd を使う(リフレクション: 無い環境でもビルド・起動できる)。だめなら、Windows は PowerShell の画面を使う。
 * 画面を開いている間は、ゲームが止まる。キャンセルなら null。
 */
public final class FileDialogs {
    private FileDialogs() {}

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static Boolean tinyfdPresent;

    private static boolean tinyfd() {
        if (tinyfdPresent == null) {
            try {
                Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
                tinyfdPresent = true;
            } catch (ClassNotFoundException | LinkageError ex) {
                tinyfdPresent = false;
            }
        }
        return tinyfdPresent;
    }

    /** 画面を出せる環境か */
    public static boolean supported() {
        return tinyfd() || windows();
    }

    /** 「名前を付けて保存」。defaultFile は、最初に出す場所とファイル名 */
    public static Path save(String title, Path defaultFile) {
        String result;
        try {
            result = tinyfd(true, title, defaultFile.toAbsolutePath().toString());
        } catch (Throwable ex) {
            result = powershell(true, title, defaultFile);
        }
        return finish(result, true);
    }

    /** 「開く」。dir は、最初に出すフォルダ */
    public static Path open(String title, Path dir) {
        String result;
        try {
            result = tinyfd(false, title, dir.toAbsolutePath() + java.io.File.separator);
        } catch (Throwable ex) {
            result = powershell(false, title, dir);
        }
        return finish(result, false);
    }

    private static Path finish(String result, boolean save) {
        if (result == null || result.isBlank()) return null;
        String p = result.strip();
        if (save && !p.toLowerCase(Locale.ROOT).endsWith(".json")) p += ".json";
        return Path.of(p);
    }

    private static String tinyfd(boolean save, String title, String def) throws Throwable {
        Class<?> c = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(1);
            filters.put(stack.UTF8("*.json"));
            filters.flip();
            try {
                if (save) {
                    return (String) c.getMethod("tinyfd_saveFileDialog",
                            CharSequence.class, CharSequence.class, PointerBuffer.class, CharSequence.class)
                            .invoke(null, title, def, filters, "JSON");
                }
                return (String) c.getMethod("tinyfd_openFileDialog",
                        CharSequence.class, CharSequence.class, PointerBuffer.class, CharSequence.class, boolean.class)
                        .invoke(null, title, def, filters, "JSON", false);
            } catch (java.lang.reflect.InvocationTargetException ex) {
                throw ex.getCause() == null ? ex : ex.getCause();
            }
        }
    }

    private static String q(String s) {
        return s.replace("'", "''");
    }

    private static String powershell(boolean save, String title, Path path) {
        if (!windows()) return null;
        Path abs = path.toAbsolutePath();
        String dir = save ? String.valueOf(abs.getParent()) : abs.toString();
        String name = save ? String.valueOf(abs.getFileName()) : "";
        String script = "Add-Type -AssemblyName System.Windows.Forms; "
                + "$d = New-Object System.Windows.Forms." + (save ? "SaveFileDialog" : "OpenFileDialog") + "; "
                + "$d.Title = '" + q(title) + "'; $d.Filter = 'JSON (*.json)|*.json'; "
                + "$d.InitialDirectory = '" + q(dir) + "'; "
                + (save ? "$d.FileName = '" + q(name) + "'; $d.OverwritePrompt = $true; " : "")
                + "if ($d.ShowDialog() -eq 'OK') { [Console]::OutputEncoding = [Text.Encoding]::UTF8; Write-Output $d.FileName }";
        try {
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA", "-Command", script)
                    .redirectErrorStream(false).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor();
            return out.strip();
        } catch (IOException | InterruptedException ex) {
            Cinema.LOGGER.warn("[Cinema] could not open the file dialog", ex);
            return null;
        }
    }
}
