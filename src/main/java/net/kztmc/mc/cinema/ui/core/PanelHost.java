package net.kztmc.mc.cinema.ui.core;

import net.kztmc.mc.cinema.ui.panel.left.ContextMenu;
import net.kztmc.mc.cinema.ui.widget.ModernDropdown;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;
import java.util.UUID;

/** 各パネル(左・右・下)が、画面(CinemaScreen)に頼む機能。 */
public interface PanelHost {
    /** ウィジェットを、画面に追加する */
    <T extends AbstractWidget> T add(T widget);

    /** ウィジェットのクリック処理中に作り直すと危ないので、次の描画の頭で、画面を作り直す */
    void refresh();

    /** refresh と同じだが、押している・入力している・選択肢を開いている間は待つ(その操作を、途中で切らない) */
    void refreshWhenIdle();

    void closeRightPanel();
    void closeWorldPanel();
    void closeGroupPanel();

    void confirmDelete(UUID id);
    void confirmDeleteGroup(UUID id);

    /** 確認ダイアログ(削除ではない確認用: 実行ボタンは、テーマ色) */
    void confirm(String message, String confirmLabel, Runnable action);

    Font font();
    Screen screen();

    void onDropdownOpen(ModernDropdown dropdown);
    void openContextMenu(int x, int y, List<ContextMenu.Entry> entries);

    void focus(GuiEventListener widget);

    // 描画は、呼び出し側がする部品を追加する(入力だけ、画面が受け持つ)
    <T extends AbstractWidget> T addChild(T widget);
}
