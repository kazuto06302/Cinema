package net.kztmc.mc.cinema.ui.panel;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kztmc.mc.cinema.Cinema;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;

/**
 * File dialogs of the OS.
 * Tries LWJGL tinyfd first, by reflection because 26.3 does not include it, and then a command of the OS: PowerShell, osascript,
 * zenity or kdialog.
 * The game waits while a dialog is open. Returns null if canceled.
 */
public final class FileDialogs {
    private FileDialogs() {}

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean mac() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("mac") || os.contains("darwin");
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

    public static boolean supported() {
        return tinyfd() || windows() || mac() || onPath("zenity") || onPath("kdialog");
    }

    /** defaultFile: the suggested folder and name */
    public static Path save(String title, Path defaultFile) {
        String result;
        try {
            result = tinyfd(true, title, defaultFile.toAbsolutePath().toString(), JSON_FILTER);
        } catch (Throwable ex) {
            result = system(true, title, defaultFile, JSON_FILTER);
        }
        return finish(result, true);
    }

    /** dir: the folder to start in */
    public static Path open(String title, Path dir) {
        return open(title, dir, JSON_FILTER);
    }

    /** For png and jpg. dir: the folder to start in */
    public static Path openImage(String title, Path dir) {
        return open(title, dir, IMAGE_FILTER);
    }

    private record Filter(String[] patterns, String label) {}

    private static final Filter JSON_FILTER = new Filter(new String[] {"*.json"}, "JSON");
    private static final Filter IMAGE_FILTER = new Filter(new String[] {"*.png", "*.jpg", "*.jpeg"}, "Images");

    private static Path open(String title, Path dir, Filter filter) {
        String result;
        try {
            result = tinyfd(false, title, dir.toAbsolutePath() + File.separator, filter);
        } catch (Throwable ex) {
            result = system(false, title, dir, filter);
        }
        return finish(result, false);
    }

    private static Path finish(String result, boolean save) {
        if (result == null || result.isBlank()) return null;
        String p = result.strip();
        if (save && !p.toLowerCase(Locale.ROOT).endsWith(".json")) p += ".json";
        return Path.of(p);
    }

    private static String tinyfd(boolean save, String title, String def, Filter filter) throws Throwable {
        Class<?> c = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(filter.patterns().length);
            for (String pattern : filter.patterns()) filters.put(stack.UTF8(pattern));
            filters.flip();
            try {
                if (save) {
                    return (String) c.getMethod("tinyfd_saveFileDialog",
                            CharSequence.class, CharSequence.class, PointerBuffer.class, CharSequence.class)
                            .invoke(null, title, def, filters, filter.label());
                }
                return (String) c.getMethod("tinyfd_openFileDialog",
                        CharSequence.class, CharSequence.class, PointerBuffer.class, CharSequence.class, boolean.class)
                        .invoke(null, title, def, filters, filter.label(), false);
            } catch (InvocationTargetException ex) {
                throw ex.getCause() == null ? ex : ex.getCause();
            }
        }
    }

    /** path: the suggested file when saving, or the folder when opening */
    private static String system(boolean save, String title, Path path, Filter filter) {
        if (windows()) return powershell(save, title, path, filter);
        Path abs = path.toAbsolutePath();
        Path dir = save ? abs.getParent() : abs;
        String name = save ? String.valueOf(abs.getFileName()) : "";
        try {
            if (dir != null) Files.createDirectories(dir);   // A missing folder would cause an error
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not create {}", dir, ex);
        }
        return mac() ? osascript(save, title, String.valueOf(dir), name, filter) : linux(save, title, abs, filter);
    }

    private static String osascript(boolean save, String title, String dir, String name, Filter filter) {
        String types = filter == JSON_FILTER ? "{\"json\", \"public.json\"}"
                : "{\"png\", \"jpg\", \"jpeg\", \"public.png\", \"public.jpeg\"}";
        String choose = save
                ? "choose file name with prompt (item 1 of argv) default location (POSIX file (item 2 of argv)) default name (item 3 of argv)"
                : "choose file with prompt (item 1 of argv) default location (POSIX file (item 2 of argv)) of type " + types;
        String script = String.join("\n",
                "on run argv",
                "activate",   // Not behind the game
                "try",
                "set f to " + choose,
                "on error number -128",   // Canceled
                "return \"\"",
                "end try",
                "return POSIX path of f",
                "end run");
        return read("osascript", "-e", script, title, dir, name);
    }

    private static String linux(boolean save, String title, Path path, Filter filter) {
        String patterns = String.join(" ", filter.patterns());
        String desktop = String.valueOf(System.getenv("XDG_CURRENT_DESKTOP"));
        boolean kdialog = onPath("kdialog") && (desktop.contains("KDE") || !onPath("zenity"));
        if (kdialog) {
            return read("kdialog", "--title", title, save ? "--getsavefilename" : "--getopenfilename",
                    path.toString(), patterns + "|" + filter.label());
        }
        List<String> command = new ArrayList<>(List.of("zenity", "--file-selection",
                "--title=" + title,
                "--filename=" + path + (save ? "" : File.separator),
                "--file-filter=" + filter.label() + " | " + patterns));
        if (save) {
            command.add("--save");
            command.add("--confirm-overwrite");
        }
        return read(command.toArray(String[]::new));
    }

    /** Returns the output, which is the chosen file, or null if canceled or failed */
    private static String read(String... command) {
        try {
            Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return p.waitFor() == 0 ? out.strip() : null;
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not open the file dialog ({})", command[0], ex);
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static boolean onPath(String name) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String dir : path.split(File.pathSeparator)) {
            if (!dir.isEmpty() && new File(dir, name).canExecute()) return true;
        }
        return false;
    }

    private static String q(String s) {
        return s.replace("'", "''");
    }

    private static String powershell(boolean save, String title, Path path, Filter filter) {
        Path abs = path.toAbsolutePath();
        String dir = save ? String.valueOf(abs.getParent()) : abs.toString();
        String name = save ? String.valueOf(abs.getFileName()) : "";
        String script = "Add-Type -AssemblyName System.Windows.Forms; "
                + "$d = New-Object System.Windows.Forms." + (save ? "SaveFileDialog" : "OpenFileDialog") + "; "
                + "$d.Title = '" + q(title) + "'; $d.Filter = '" + q(filter.label()) + "|" + String.join(";", filter.patterns()) + "'; "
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
