package net.kztmc.mc.cinema.ui.panel;

import java.util.List;
import java.util.stream.Collectors;
import net.kztmc.mc.cinema.compat.LinkedMods;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.confirm.ConfirmDialog;
import net.kztmc.mc.cinema.ui.panel.output.ScreenshotBatch;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Sodium・Iris が入っていないときの警告。NPCのいるワールド・サーバーに入ったときか、1体目のNPCを出したときに出す。
 * 1回入るごとに1回まで。「今後表示しない」を押したら、足りないMod の組み合わせが変わるまで出さない。
 */
public class MissingModsScreen extends Screen {
    private static final int DELAY = 20;   // 頼まれてから出すまでの tick 数(入った直後・置いた直後の操作を、さえぎらない)

    /** 「今後表示しない」を押したときの、足りなかったMod(UiSettings に保存される) */
    public static String hiddenFor = "";

    private static int wait;          // 出すまでの残り(0 = 頼まれていない)
    private static boolean shown;     // このワールドで、もう出した

    private final Screen parent;
    private final List<LinkedMods.Recommended> missing = LinkedMods.missing();
    private int panelX, panelY, panelW, panelH, pad, lineH;
    private List<String> lines = List.of();

    /** ワールド・サーバーに入ったとき */
    public static void joined(boolean hasNpc) {
        shown = false;
        wait = 0;
        if (hasNpc) request();
    }

    /** 出すように頼む(足りないMod がなければ、何もしない) */
    public static void request() {
        if (!shown && wait == 0 && !key().isEmpty() && !key().equals(hiddenFor)) wait = DELAY;
    }

    private static String key() {
        return LinkedMods.missing().stream().map(m -> m.id).collect(Collectors.joining(","));
    }

    /** 毎tick呼ぶ。ほかの画面や撮影の邪魔をしない所で出す */
    public static void tick(Minecraft mc) {
        if (wait == 0 || mc.level == null || mc.player == null || mc.gui.overlay() != null || ScreenshotBatch.running()) return;
        Screen now = mc.gui.screen();
        if (now != null && !(now instanceof CinemaScreen)) return;
        if (--wait > 0) return;
        shown = true;
        mc.gui.setScreen(new MissingModsScreen(now));
    }

    private MissingModsScreen(Screen parent) {
        super(Component.literal(Tr.get("cinema.ui.missing.title", names())));
        this.parent = parent;
    }

    private static String names() {
        return LinkedMods.missing().stream().map(m -> m.label).collect(Collectors.joining(" / "));
    }

    @Override
    protected void init() {
        pad = Math.max(4, Theme.u(12));
        int gap = Math.max(2, Theme.u(5));
        int btnH = Math.max(Theme.u(22), 22);
        lineH = Theme.textH() + Math.max(2, Theme.u(4));
        panelW = Math.min(width - Theme.u(20), Theme.u(360));
        int w = panelW - pad * 2;
        StringBuilder body = new StringBuilder(Tr.get("cinema.ui.missing.body")).append('\n');
        for (LinkedMods.Recommended m : missing) body.append('\n').append(Tr.get("cinema.ui.missing." + m.id));
        lines = ConfirmDialog.wrap(font, body.toString(), w);
        panelH = pad * 2 + lineH * (lines.size() + 1) + Theme.u(6) + Theme.u(8) + btnH * 2 + gap;
        panelX = (width - panelW) / 2;
        panelY = Math.max(2, (height - panelH) / 2);

        int x = panelX + pad;
        int y = panelY + panelH - pad - btnH * 2 - gap;
        int count = Math.max(1, missing.size());
        int each = (w - gap * (count - 1)) / count;
        for (int i = 0; i < missing.size(); i++) {
            LinkedMods.Recommended m = missing.get(i);
            int bx = x + (each + gap) * i;
            addRenderableWidget(new ModernButton(bx, y, i == count - 1 ? x + w - bx : each, btnH, Tr.get("cinema.ui.missing.open", m.label),
                    ModernButton.Style.DEFAULT, () -> IdleBrand.open("https://modrinth.com/mod/" + m.id)).setSilent(true));   // 音は open が鳴らす
        }
        y += btnH + gap;
        int half = (w - gap) / 2;
        addRenderableWidget(new ModernButton(x, y, half, btnH, Tr.get("cinema.ui.missing.never"), ModernButton.Style.GHOST, () -> {
            hiddenFor = key();
            UiSettings.save();
            onClose();
        }));
        addRenderableWidget(new ModernButton(x + half + gap, y, w - half - gap, btnH, Tr.get("cinema.ui.missing.close"),
                ModernButton.Style.PRIMARY, this::onClose));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        Theme.panel(g, panelX, panelY, panelW, panelH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int y = panelY + pad;
        Theme.text(g, font, Theme.fit(font, getTitle().getString(), panelW - pad * 2), panelX + pad, y, Theme.CHANGED);
        y += lineH + Theme.u(6);
        for (String line : lines) {
            Theme.text(g, font, line, panelX + pad, y, Theme.TEXT);
            y += lineH;
        }
    }
}
