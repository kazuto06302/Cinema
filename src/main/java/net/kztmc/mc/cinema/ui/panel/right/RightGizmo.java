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
 * The gizmo of the right panel: the whole NPC in the main tab, the selected part or item in the parts tab.
 * Host changes the values, since that code is shared with the number fields.
 */
public final class RightGizmo {
    /** What the right panel provides */
    interface Host {
        /** Null if nothing is selected */
        UUID npcId();

        /** The gizmo moves the whole NPC there */
        boolean isBodyTab();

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

    /** The whole body in the main tab, the selected part in the parts tab */
    private String path() {
        return owner.isBodyTab() ? PartGlow.BODY : PartSelection.selected();
    }

    /** Main tab, or parts tab with a visible part selected */
    public boolean ready() {
        if (NpcManager.isLocked(owner.npcId())) return false;
        if (owner.isBodyTab()) return true;
        String path = PartSelection.selected();
        if (!owner.isPartsTab() || path == null) return false;
        return NpcManager.get(owner.npcId())
                .map(d -> PartEdits.get(d, path, PartEdits.Channel.VISIBLE) >= 0.5)
                .orElse(false);
    }

    /** The whole body cannot be scaled per axis */
    public boolean hasScale() {
        return owner.isPartsTab();
    }

    public void hover(double mx, double my, boolean overWorld) {
        if (!CinemaState.outlines || !ready() || moveLocked()) {
            PartAxes.hovered = -1;
            return;
        }
        PartGizmo.hover(path(), mx, my, overWorld);
    }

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

    /** Rebuild the screen so the number fields show the new values */
    public void release() {
        PartGizmo.release();
        owner.refresh();
    }

    /** A group sets the position, so it cannot be moved */
    private boolean moveLocked() {
        return owner.isBodyTab() && PartGizmo.mode == PartGizmo.Mode.MOVE
                && NpcManager.isPositionLocked(owner.npcId());
    }

    public void overlay(GuiGraphicsExtractor g, int mx, int my) {
        PartGizmo.drawOverlay(g, owner.font(), mx, my);
    }

    /** clipRight: do not draw over the right panel */
    public void drawAxes(GuiGraphicsExtractor g, int clipRight, int screenHeight) {
        if (CinemaState.outlines && ready()) PartGizmo.drawAxes(g, path(), clipRight, screenHeight);
    }
}