package net.kztmc.mc.cinema.ui.panel.confirm;

import java.util.ArrayList;
import java.util.List;

import net.kztmc.mc.cinema.ui.core.Layout;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * Confirmation dialog in the center, above everything else. While it is open the screen behind gets no input.
 * Enter confirms and Esc cancels. CinemaScreen passes drawing and input.
 */
public final class ConfirmDialog {
    private static final int DIM = 0x66000000;

    private boolean open;
    private Font font;
    private int x, y, w, h, pad, lineH;
    private List<String> lines = new ArrayList<>();
    private ModernButton confirmButton;
    private ModernButton cancelButton;
    private Runnable onConfirm = () -> {};
    private String message = "";
    private String confirmLabel = "";
    private boolean danger = true;

    public boolean isOpen() {
        return open;
    }

    public void close() {
        open = false;
    }

    public void open(Font font, Layout lay, int screenW, int screenH, String message, String confirmLabel,
                     Runnable onConfirm) {
        open(font, lay, screenW, screenH, message, confirmLabel, true, onConfirm);
    }

    /** danger = false gives the button the theme color instead of red */
    public void open(Font font, Layout lay, int screenW, int screenH, String message, String confirmLabel,
                     boolean danger, Runnable onConfirm) {
        this.font = font;
        this.onConfirm = onConfirm;
        this.message = message;
        this.confirmLabel = confirmLabel;
        this.danger = danger;
        place(lay, screenW, screenH);
        open = true;
        UiSounds.open();
    }

    public void reposition(Font font, Layout lay, int screenW, int screenH) {
        if (!open) return;
        this.font = font;
        place(lay, screenW, screenH);
    }

    private void place(Layout lay, int screenW, int screenH) {
        this.pad = lay.pad() + Theme.u(4);
        this.lineH = lay.th() + Theme.u(3);

        w = Theme.u(230);
        lines = wrap(font, message, w - pad * 2);
        h = pad * 2 + lines.size() * lineH + Theme.u(8) + lay.btnH();
        x = (screenW - w) / 2;
        y = (screenH - h) / 2;

        int bw = (w - pad * 2 - lay.gap()) / 2;
        int by = y + h - pad - lay.btnH();
        confirmButton = new ModernButton(x + pad, by, bw, lay.btnH(), confirmLabel,
                danger ? ModernButton.Style.DANGER : ModernButton.Style.PRIMARY, this::confirm);
        cancelButton = new ModernButton(x + pad + bw + lay.gap(), by, bw, lay.btnH(), Tr.get("cinema.ui.cancel"),
                ModernButton.Style.DEFAULT, this::close);
    }

    private void confirm() {
        UiSounds.clear();
        close();
        onConfirm.run();
    }

    public void extract(GuiGraphicsExtractor g, int screenW, int screenH, int mouseX, int mouseY, float delta) {
        if (!open) return;
        Theme.fill(g, 0, 0, screenW, screenH, DIM);
        Theme.roundRect(g, x, y, w, h, Theme.PANEL);
        Theme.outline(g, x, y, w, h, Theme.ACCENT);

        int ty = y + pad;
        for (String line : lines) {
            Theme.text(g, font, line, x + pad, ty, Theme.TEXT);
            ty += lineH;
        }
        confirmButton.extractRenderState(g, mouseX, mouseY, delta);
        cancelButton.extractRenderState(g, mouseX, mouseY, delta);
    }

    public boolean mouseClicked(MouseButtonEvent event) {
        if (!open) return false;
        if (!confirmButton.mouseClicked(event, false)) cancelButton.mouseClicked(event, false);
        return true;
    }

    /** Takes every key while open. SDL key codes: 13 = Enter, 1073741912 = keypad Enter, 27 = Esc */
    public boolean keyPressed(KeyEvent event) {
        if (!open) return false;
        int key = event.shortcutKey();
        if (key == 13 || key == 1073741912) confirm();
        else if (key == 27) close();
        return true;
    }

    private static final String OPENERS = "(（「『【";
    private static final String CLOSERS = ")）」』】、。，．！？!?,.:：";

    /**
     * Breaks text into lines.
     * \n starts a new line, and formatting codes carry over to the next line without being split.
     * Text in brackets moves to the next line as a whole if possible, and closing punctuation never starts a line.
     */
    public static List<String> wrap(Font font, String text, int maxWidth) {
        List<String> out = new ArrayList<>();
        String style = "";   // The active formatting codes
        for (String para : text.replace("\\n", "\n").split("\n", -1)) {
            if (para.isEmpty()) {
                out.add("");
                continue;
            }
            StringBuilder line = new StringBuilder(style);
            int prefix = style.length();   // Length of the codes carried over
            int visible = 0, depth = 0, open = -1;
            String openStyle = style;
            int i = 0;
            while (i < para.length()) {
                char c = para.charAt(i);
                if (c == '\u00a7' && i + 1 < para.length()) {
                    char code = para.charAt(i + 1);
                    line.append(c).append(code);
                    style = nextStyle(style, Character.toLowerCase(code));
                    i += 2;
                    continue;
                }
                i++;
                String before = style;
                line.append(c);
                visible++;
                if (OPENERS.indexOf(c) >= 0) {
                    if (depth == 0) {
                        open = line.length() - 1;
                        openStyle = before;
                    }
                    depth++;
                } else if (CLOSERS.indexOf(c) >= 0 && depth > 0 && ")）」』】".indexOf(c) >= 0) {
                    depth--;
                    if (depth == 0) open = -1;
                }
                if (visible < 2 || Theme.textWidth(font, line.toString()) <= maxWidth) continue;

                int cut;
                String cutStyle;
                if (depth > 0 && open > prefix) {
                    cut = open;
                    cutStyle = openStyle;
                } else {
                    cut = line.length() - 1;
                    cutStyle = before;
                    // If closing punctuation would start the line, move one more character along
                    if (CLOSERS.indexOf(c) >= 0 && visible >= 3 && cut - 1 >= prefix
                            && !(cut >= 2 && line.charAt(cut - 2) == '\u00a7')) {
                        cut--;
                    }
                }
                String rest = line.substring(cut);
                out.add(line.substring(0, cut));
                line = new StringBuilder(cutStyle).append(rest);
                prefix = cutStyle.length();
                visible = 0;
                depth = 0;
                open = -1;
                openStyle = cutStyle;
                for (int k = prefix; k < line.length(); k++) {
                    char d = line.charAt(k);
                    if (d == '\u00a7' && k + 1 < line.length()) {
                        k++;
                        continue;
                    }
                    visible++;
                    if (OPENERS.indexOf(d) >= 0) {
                        if (depth == 0) open = k;
                        depth++;
                    } else if (")）」』】".indexOf(d) >= 0 && depth > 0) {
                        depth--;
                        if (depth == 0) open = -1;
                    }
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    private static String nextStyle(String style, char code) {
        if (code == 'r') return "";
        if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')) return "\u00a7" + code;   // A color replaces the previous one
        if (code >= 'k' && code <= 'o') return style + "\u00a7" + code;                               // Bold, italic and so on add up
        return style;
    }
}
