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
 * ファイルを、OSのごみ箱へ移す。マイクラは AWT を使えないので、OSのコマンドに任せる。
 * Windows: PowerShell / macOS: osascript(JavaScript)/ Linux など: gio。
 * 移せなかったファイルは、そのまま残す(完全に消すことはしない)。
 */
public final class TrashBin {
    private TrashBin() {}

    // CINEMA_COPY は、ファイルの場所を1行ずつ書いた一時ファイル。二重引用符は使わない(コマンドの引数で崩れる)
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

    /** 裏で移して、終わったら done を呼ぶ(ゲームのスレッドで)。渡すのは、移せずに残ったファイル */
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
            // 結果は、コマンドの返事ではなく、ファイルが残っているかで決める
            List<Path> left = files.stream().filter(Files::exists).toList();
            mc.execute(() -> done.accept(left));
        });
    }
}
