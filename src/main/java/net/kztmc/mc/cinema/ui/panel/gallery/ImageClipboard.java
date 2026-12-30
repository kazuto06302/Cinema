package net.kztmc.mc.cinema.ui.panel.gallery;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * 画像をクリップボードへコピーする。マイクラは AWT を使えないので、OSのコマンドに任せる。
 * Windows: PowerShell。ファイル・PNG(透明を保つ)・画像(ペイントなど)の3つの形で入れる。
 * macOS: osascript(JavaScript)。PNG とファイルの形で入れる。
 * Linux: wl-copy(Wayland)か xclip(X11)。PNG を入れる。どちらもなければ、ファイルの場所を文字でコピーする。
 * そのほかのOSも、ファイルの場所をコピーする。
 * 2枚以上は、画像ではなくファイルの一覧として入れる(クリップボードの画像は1枚だけのため)。
 */
final class ImageClipboard {
    private ImageClipboard() {}

    enum Result { IMAGE, FILES, PATH, FAILED }

    // 二重引用符は使わない(コマンドの引数で崩れる)。ファイルの場所は、環境変数で渡す
    private static final String SCRIPT = "$ErrorActionPreference='Stop';"
            + "Add-Type -AssemblyName System.Windows.Forms,System.Drawing;"
            + "$p=$env:CINEMA_COPY;$b=[IO.File]::ReadAllBytes($p);"
            + "$d=New-Object Windows.Forms.DataObject;"
            + "$f=New-Object Collections.Specialized.StringCollection;[void]$f.Add($p);$d.SetFileDropList($f);"
            + "$d.SetData('PNG',$false,(New-Object IO.MemoryStream(,$b)));"
            + "$d.SetImage([Drawing.Image]::FromStream((New-Object IO.MemoryStream(,$b))));"
            + "[Windows.Forms.Clipboard]::SetDataObject($d,$true)";

    // macOS: 非 ASCII の記号を使わずに済むよう、AppleScript ではなく JavaScript で書く
    private static final String MAC_SCRIPT = "ObjC.import('AppKit');"
            + "var p=$.NSProcessInfo.processInfo.environment.objectForKey('CINEMA_COPY');"
            + "var data=$.NSData.dataWithContentsOfFile(p);"
            + "if(data.isNil())throw new Error('read failed');"
            + "var item=$.NSPasteboardItem.alloc.init;"
            + "item.setDataForType(data,'public.png');"
            + "item.setStringForType($.NSURL.fileURLWithPath(p).absoluteString,'public.file-url');"
            + "var board=$.NSPasteboard.generalPasteboard;"
            + "board.clearContents;"
            + "if(!board.writeObjects($.NSArray.arrayWithObject(item)))throw new Error('write failed');";

    // 2枚以上用。CINEMA_COPY は、ファイルの場所を1行ずつ書いた一時ファイル
    private static final String LIST_SCRIPT = "$ErrorActionPreference='Stop';"
            + "Add-Type -AssemblyName System.Windows.Forms;"
            + "$f=New-Object Collections.Specialized.StringCollection;"
            + "foreach($l in [IO.File]::ReadAllLines($env:CINEMA_COPY)){if($l){[void]$f.Add($l)}};"
            + "[Windows.Forms.Clipboard]::SetFileDropList($f)";

    private static final String MAC_LIST_SCRIPT = "ObjC.import('AppKit');"
            + "var p=$.NSProcessInfo.processInfo.environment.objectForKey('CINEMA_COPY');"
            + "var text=$.NSString.stringWithContentsOfFileEncodingError(p,$.NSUTF8StringEncoding,null);"
            + "var urls=$.NSMutableArray.alloc.init;"
            + "text.js.split(String.fromCharCode(10)).forEach(function(s){if(s)urls.addObject($.NSURL.fileURLWithPath(s));});"
            + "var board=$.NSPasteboard.generalPasteboard;"
            + "board.clearContents;"
            + "if(!board.writeObjects(urls))throw new Error('write failed');";

    /** done は、ゲームのスレッドで呼ぶ */
    static void copy(List<Path> files, Consumer<Result> done) {
        if (files.size() == 1) copy(files.get(0), done);
        else copyMany(files, done);
    }

    private static void copyMany(List<Path> files, Consumer<Result> done) {
        Minecraft mc = Minecraft.getInstance();
        String paths = files.stream().map(f -> f.toAbsolutePath().toString()).collect(Collectors.joining("\n"));
        Util.OS os = Util.getPlatform();
        if (os != Util.OS.WINDOWS && os != Util.OS.OSX && os != Util.OS.LINUX) {
            mc.keyboardHandler.setClipboard(paths);
            done.accept(Result.PATH);
            return;
        }
        Util.nonCriticalIoPool().execute(() -> {
            boolean ok = false;
            Path list = null;
            try {
                list = Files.createTempFile("cinema-copy", ".txt");
                // Linux は、ファイルの一覧の形式(file:// の URI を CRLF 区切り)で渡す
                Files.writeString(list, os == Util.OS.LINUX
                        ? files.stream().map(f -> f.toAbsolutePath().toUri() + "\r\n").collect(Collectors.joining())
                        : paths + "\n", StandardCharsets.UTF_8);
                String at = list.toString();
                ok = switch (os) {
                    case WINDOWS -> run(at, "powershell.exe", "-NoProfile", "-NonInteractive", "-STA", "-Command", LIST_SCRIPT);
                    case OSX -> run(at, "osascript", "-l", "JavaScript", "-e", MAC_LIST_SCRIPT);
                    default -> linuxList(at);
                };
            } catch (IOException e) {
                Cinema.LOGGER.warn("[Cinema] could not copy {} files", files.size(), e);
            } finally {
                // xclip / wl-copy は、起動時に中身を読み終えているので、消してよい
                if (list != null) list.toFile().delete();
            }
            boolean success = ok;
            mc.execute(() -> {
                if (success) {
                    done.accept(Result.FILES);
                } else if (os == Util.OS.LINUX) {
                    mc.keyboardHandler.setClipboard(paths);
                    done.accept(Result.PATH);
                } else {
                    done.accept(Result.FAILED);
                }
            });
        });
    }

    private static boolean linuxList(String list) {
        String[] wayland = {"wl-copy", "--type", "text/uri-list"};
        String[] x11 = {"xclip", "-selection", "clipboard", "-t", "text/uri-list", "-i"};
        if (System.getenv("WAYLAND_DISPLAY") != null && run(list, wayland)) return true;
        return run(list, x11);
    }

    private static void copy(Path file, Consumer<Result> done) {
        Minecraft mc = Minecraft.getInstance();
        String path = file.toAbsolutePath().toString();
        Util.OS os = Util.getPlatform();
        if (os != Util.OS.WINDOWS && os != Util.OS.OSX && os != Util.OS.LINUX) {
            mc.keyboardHandler.setClipboard(path);
            done.accept(Result.PATH);
            return;
        }
        Util.nonCriticalIoPool().execute(() -> {
            boolean ok = switch (os) {
                case WINDOWS -> run(path, "powershell.exe", "-NoProfile", "-NonInteractive", "-STA", "-Command", SCRIPT);
                case OSX -> run(path, "osascript", "-l", "JavaScript", "-e", MAC_SCRIPT);
                default -> linux(path);
            };
            mc.execute(() -> {
                if (ok) {
                    done.accept(Result.IMAGE);
                } else if (os == Util.OS.LINUX) {   // コマンドが入っていないことがあるので、場所のコピーに切り替える
                    mc.keyboardHandler.setClipboard(path);
                    done.accept(Result.PATH);
                } else {
                    done.accept(Result.FAILED);
                }
            });
        });
    }

    private static boolean linux(String path) {
        String[] wayland = {"wl-copy", "--type", "image/png"};   // 中身は、標準入力から渡す
        String[] x11 = {"xclip", "-selection", "clipboard", "-t", "image/png", "-i"};
        if (System.getenv("WAYLAND_DISPLAY") != null && run(path, wayland)) return true;
        return run(path, x11);
    }

    /** コマンドを実行する。画像の中身は標準入力にも渡す。成功したら true */
    static boolean run(String path, String... command) {
        try {
            ProcessBuilder builder = new ProcessBuilder(command)
                    .redirectInput(new java.io.File(path))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().put("CINEMA_COPY", path);
            Process process = builder.start();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroy();
                Cinema.LOGGER.warn("[Cinema] {} timed out for {}", command[0], path);
                return false;
            }
            if (process.exitValue() == 0) return true;
            Cinema.LOGGER.warn("[Cinema] {} failed for {} (exit {})", command[0], path, process.exitValue());
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not run {} for {}", command[0], path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }
}
