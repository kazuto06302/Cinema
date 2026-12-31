package net.kztmc.mc.cinema.ui.core;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.Font;

/** Breaks text into lines. English breaks at spaces, and punctuation and brackets stay on the correct side of a break */
public final class TextWrap {
    private TextWrap() {}

    public static List<String> wrap(Font font, String text, int width) {
        List<String> out = new ArrayList<>();
        String rest = text;
        while (!rest.isEmpty()) {
            int end = 0;
            while (end < rest.length() && Theme.textWidth(font, rest.substring(0, end + 1)) <= width) end++;
            if (end == 0) end = 1;
            if (end < rest.length()) {
                int space = rest.lastIndexOf(' ', end);
                if (space > 0 && rest.charAt(end) < 128 && rest.charAt(end - 1) < 128) end = space;
                else if (end > 1 && "、。・」』)）".indexOf(rest.charAt(end)) >= 0) end--;
                if (end > 1 && "「『(（".indexOf(rest.charAt(end - 1)) >= 0) end--;
            }
            out.add(rest.substring(0, end).stripTrailing());
            rest = rest.substring(end).stripLeading();
        }
        return out;
    }
}
