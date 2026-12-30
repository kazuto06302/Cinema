package net.kztmc.mc.cinema.ui.panel.right;

import java.util.UUID;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.entity.PartAxes;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.kztmc.mc.cinema.entity.PartGlow;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.kztmc.mc.cinema.ui.panel.PartSelection;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Mth;

/**
 * 右パネルのギズモ: 画面に出る軸の矢印を、ドラッグして操作する。
 *   基本タブ    : NPC全体の位置・回転
 *   パーツのタブ: 選んだパーツの位置・回転・大きさ(アイテムも含む)
 * 値を書き換える処理は、数値の入力欄と共通なので、右パネル(Host)に任せる。
 */
public final class RightGizmo {
    /** 右パネルが、ギズモに任せる操作と、状態の問い合わせ */
    interface Host {
        /** 選択中のNPC。なければ null */
        UUID npcId();

        /** 基本タブか(全体を操作する) */
        boolean isBodyTab();

        /** パーツのタブか */
        boolean isPartsTab();

        void setChannel(String path, PartEdits.Channel channel, double value);

        void changeScale(String path, int axis, double value, boolean linked);

        void changePosition(int axis, double blocks);

        void changeRotation(int axis, double degrees);

        void refresh();

        Font font();
    }

    private final Host owner;

    RightGizmo(Host owner) {
        this.owner = owner;
    }

    // ---- 値を読み書きする相手 ----

    // パーツ: 選んでいるパーツの、位置・回転・大きさ
    private final PartGizmo.Target partTarget = new PartGizmo.Target() {
        @Override
        public double get(PartEdits.Channel channel) {
            return NpcManager.get(owner.npcId())
                    .map(d -> PartEdits.get(d, PartSelection.selected(), channel)).orElse(channel.def);
        }

        @Override
        public void set(PartEdits.Channel channel, double value) {
            owner.setChannel(PartSelection.selected(), channel, value);
        }

        @Override
        public void setScale(int axis, double value, boolean linked) {
            owner.changeScale(PartSelection.selected(), axis, value, linked);
        }
    };

    // 全体: NPC本体の、位置(ブロック)と回転(度)
    private final PartGizmo.BodyTarget bodyTarget = new PartGizmo.BodyTarget() {
        @Override
        public double position(int axis) {
            return NpcManager.get(owner.npcId()).map(d -> axis == 0 ? d.x() : axis == 1 ? d.y() : d.z()).orElse(0.0);
        }

        @Override
        public void setPosition(int axis, double blocks) {
            owner.changePosition(axis, blocks);
        }

        @Override
        public double rotation(int axis) {
            return NpcManager.get(owner.npcId()).map(d -> {
                if (axis == 0) return NpcData.CAMERA.equals(d.kind()) ? (double) d.xRot() : d.option(EntityRotation.X, 0) / 100.0;
                if (axis == 1) return (double) Mth.wrapDegrees(d.bodyYRot());
                return d.option(EntityRotation.Z, 0) / 100.0;
            }).orElse(0.0);
        }

        @Override
        public void setRotation(int axis, double degrees) {
            owner.changeRotation(axis, degrees);
        }
    };

    // ---- 状態 ----

    /** 軸を出す対象のパス(基本タブは全体、パーツのタブは選んだパーツ) */
    private String path() {
        return owner.isBodyTab() ? PartGlow.BODY : PartSelection.selected();
    }

    /** ギズモを使える状態か(基本タブか、パーツのタブで、表示中のパーツを選んでいる) */
    public boolean ready() {
        if (NpcManager.isLocked(owner.npcId())) return false;
        if (owner.isBodyTab()) return true;
        String path = PartSelection.selected();
        if (!owner.isPartsTab() || path == null) return false;
        return NpcManager.get(owner.npcId())
                .map(d -> PartEdits.get(d, path, PartEdits.Channel.VISIBLE) >= 0.5)
                .orElse(false);
    }

    /** モード切り替えに、拡大を出すか(全体には、軸ごとの拡大がない) */
    public boolean hasScale() {
        return owner.isPartsTab();
    }

    // ---- 入力と描画(画面から呼ぶ) ----

    /** カーソルが世界の上にあるとき、毎フレーム呼ぶ(矢印を光らせる) */
    public void hover(double mx, double my, boolean overWorld) {
        if (!CinemaState.outlines || !ready() || moveLocked()) {
            PartAxes.hovered = -1;
            return;
        }
        PartGizmo.hover(path(), mx, my, overWorld);
    }

    /** 押した: 軸を掴めたら true */
    public boolean press(double mx, double my) {
        return CinemaState.outlines && ready() && !moveLocked() && PartGizmo.press(path(), mx, my);
    }

    public boolean dragging() {
        return PartGizmo.dragging();
    }

    public void drag(double dx, double dy) {
        if (owner.isBodyTab()) PartGizmo.dragBody(dx, dy, bodyTarget);
        else PartGizmo.drag(dx, dy, partTarget);
    }

    /** 離した: 数値の入力欄の表示も、新しい値にするために、画面を作り直す */
    public void release() {
        PartGizmo.release();
        owner.refresh();
    }

    /** 全体の移動のモードで、位置がグループに決められているNPCか */
    private boolean moveLocked() {
        return owner.isBodyTab() && PartGizmo.mode == PartGizmo.Mode.MOVE
                && NpcManager.isPositionLocked(owner.npcId());
    }

    /** ドラッグ中、カーソルの近くに、いまの値を出す */
    public void overlay(GuiGraphicsExtractor g, int mx, int my) {
        PartGizmo.drawOverlay(g, owner.font(), mx, my);
    }

    /** Draw the world-space axes in the Cinema GUI layer, clipped to the scene area. */
    public void drawAxes(GuiGraphicsExtractor g, int clipRight, int screenHeight) {
        if (CinemaState.outlines && ready()) PartGizmo.drawAxes(g, path(), clipRight, screenHeight);
    }
}