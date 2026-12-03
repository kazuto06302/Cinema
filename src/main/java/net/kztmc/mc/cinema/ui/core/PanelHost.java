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

    void closeRightPanel();

    void closeWorldPanel();

    Font font();

    /** ドロップダウンが開いた(ほかのものは閉じて、描画とクリックを先に受けられるようにする) */
    void onDropdownOpen(ModernDropdown dropdown);

    /** キー入力を、このウィジェットへ向ける */
    void focus(GuiEventListener widget);

    /** 親の画面(装飾の画面から戻るため) */
    Screen screen();

    /** NPCを削除する(確認のダイアログを、画面の中央に出して、「削除」を押したときだけ削除する) */
    void confirmDelete(UUID id);

    /** グループを削除する(確認のダイアログを出して、「削除」を押したときだけ削除する。中のNPCは残る) */
    void confirmDeleteGroup(UUID id);

    /** 右クリックのメニューを、その位置に開く */
    void openContextMenu(int x, int y, List<ContextMenu.Entry> entries);

    // 描画は、呼び出し側がする部品を追加する(入力だけ、画面が受け持つ)
    <T extends AbstractWidget> T addChild(T widget);
}
