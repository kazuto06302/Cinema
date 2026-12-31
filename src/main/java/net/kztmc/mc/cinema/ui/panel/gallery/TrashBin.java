package net.kztmc.mc.cinema.ui.panel.gallery;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * Moves files to the trash with a command of the OS, since AWT cannot be used in Minecraft: PowerShell, osascript or gio.
 * Files that cannot be moved stay where they are and are never deleted for good.
 */
public final class TrashBin {
    private TrashBin() {}

    // CINEMA_COPY is a temporary file with one path per line. No double quotes, since they break as an argument
    private static final String SCRIPT = "$ErrorActionPreference='Stop';"
            + "Add-Type -AssemblyName Microsoft.VisualBasic;"
            + "foreach($l in [IO.File]::ReadAllLines($env:CINEMA_COPY)){if($l -and [IO.File]::Exists($l)){"
            + "[Microsoft.VisualBasic.FileIO.FileSystem]::DeleteFile($l,"
            + "[Microsoft.VisualBasic.FileIO.UIOption]::OnlyErrorDialogs,"
            + "[Microsoft.VisualBasic.FileIO.RecycleOption]::SendToRecycleBin)}}";

    private static final String MAC_SCRIPT = "ObjC.import('Foundation');"
            + "var p=$.NSProcessInfo.processInfo.environment.objectForKey('CINEMA_COPY');"
            + "var text=$.NSString.stringWithContentsOfFileEncodingError(p,$.NSUTF8StringEncoding,null);"
            + "var files=$.NSFileManager.defaultManager;"
            + "text.js.split(String.fromCharCode(10)).forEach(function(s){"
            + "if(s)files.trashItemAtURLResultingItemURLError($.NSURL.fileURLWithPath(s),null,null);});";

    /** Works in the background and calls done on the game thread with the files that are still there */
    public static void move(List<Path> files, Consumer<List<Path>> done) {
        Minecraft mc = Minecraft.getInstance();
        Util.nonCriticalIoPool().execute(() -> {
            Path list = null;
            try {
                list = Files.createTempFile("cinema-trash", ".txt");
                Files.writeString(list, files.stream().map(f -> f.toAbsolutePath() + "\n").collect(Collectors.joining()),
                        StandardCharsets.UTF_8);
                String at = list.toString();
                switch (Util.getPlatform()) {
                    case WINDOWS -> ImageClipboard.run(at, "powershell.exe", "-NoProfile", "-NonInteractive", "-STA", "-Command", SCRIPT);
                    case OSX -> ImageClipboard.run(at, "osascript", "-l", "JavaScript", "-e", MAC_SCRIPT);
                    default -> {
                        for (Path f : files) ImageClipboard.run(at, "gio", "trash", "--", f.toAbsolutePath().toString());
                    }
                }
            } catch (IOException | RuntimeException e) {
                Cinema.LOGGER.warn("[Cinema] could not move {} files to the trash", files.size(), e);
            } finally {
                if (list != null) list.toFile().delete();
            }
            // Check the files themselves instead of trusting the exit code
            List<Path> left = files.stream().filter(Files::exists).toList();
            mc.execute(() -> done.accept(left));
        });
    }
}
