package net.kztmc.mc.cinema.npc;

import com.mojang.authlib.GameProfile;

import java.util.Objects;
import java.util.function.Supplier;

import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.ClientAsset.Texture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

public class NpcPlayer extends RemotePlayer {
    private final Supplier<PlayerSkin> skin;
    private boolean showName;

    /** null = from the skin, "slim" or "wide" */
    private String modelName;

    // getSkin is called every frame, so the result is reused
    private PlayerSkin lastBase;
    private PlayerModelType lastType;
    private Texture lastCape;
    private PlayerSkin lastResult;

    private boolean nameTagVisible;
    private String nameTagText = "";
    private String belowName = "";
    private boolean capeVisible = true;
    private String capeOwner = "";
    private Supplier<PlayerSkin> capeSource;   // Null = the cape of its own skin
    private String capeFile = "";
    private Object capeFileAsset;

    public NpcPlayer(ClientLevel level, GameProfile profile, Supplier<PlayerSkin> skin) {
        super(level, profile);
        this.skin = skin;
    }

    /** Returns a default skin until the real one has loaded */
    @Override
    public PlayerSkin getSkin() {
        PlayerSkin base = skin.get();
        PlayerSkin owner = capeSource == null ? null : capeSource.get();

        // Cape: 1. an image file, 2. the cape of the owner once it has loaded, 3. the cape of the skin
        Texture cape;
        if (!capeFile.isEmpty() && capeFileAsset == null) capeFileAsset = CapeLibrary.assetOf(capeFile);
        if (capeFileAsset instanceof Texture file) cape = file;
        else if (owner != null && owner.cape() != null) cape = owner.cape();
        else cape = base.cape();

        // Follow the skin unless a model is set
        PlayerModelType type = modelName == null ? base.model()
                : "slim".equals(modelName) ? PlayerModelType.SLIM : PlayerModelType.WIDE;

        if (type == base.model() && Objects.equals(cape, base.cape())) return base;

        if (base == lastBase && type == lastType && Objects.equals(cape, lastCape)) return lastResult;

        lastBase = base;
        lastType = type;
        lastCape = cape;
        lastResult = new PlayerSkin(base.body(), cape, base.elytra(), type, base.secure());
        return lastResult;
    }

    public void setShowName(boolean showName) {
        this.showName = showName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    public void setNameTagVisible(boolean visible) {
        this.nameTagVisible = visible;
    }

    public void setNameTagText(String text) {
        this.nameTagText = text == null ? "" : text;
    }

    public void setBelowName(String text) {
        this.belowName = text == null ? "" : text;
    }

    public String belowName() {
        return belowName;
    }

    public void setCapeVisible(boolean visible) {
        this.capeVisible = visible;
    }

    /** Blank uses the cape of its own skin */
    public void setCapeOwner(String name) {
        String owner = name == null ? "" : name;
        if (owner.equals(capeOwner)) return;
        capeOwner = owner;
        capeSource = owner.isEmpty() ? null : SkinResolver.forName(owner);
    }

    @Override
    public boolean shouldShowName() {
        return nameTagVisible;
    }

    /** The custom text if set, otherwise the name */
    @Override
    public Component getDisplayName() {
        return nameTagText.isEmpty() ? super.getDisplayName() : Component.literal(nameTagText);
    }

    /** Only the cape can be hidden */
    @Override
    public boolean isModelPartShown(PlayerModelPart part) {
        return part != PlayerModelPart.CAPE || capeVisible;
    }

    /**
     * Capes swing with the difference between the current and the recorded position. NPCs are not ticked, so the recorded one
     * stays at the origin and the cape freezes at an odd angle.
     * Set it to the current position to let the cape hang straight.
     */
    public void settleCape() {
        for (String prefix : new String[] {"xCloak", "yCloak", "zCloak"}) {
            double value = prefix.startsWith("x") ? getX() : prefix.startsWith("y") ? getY() : getZ();
            EntityReflect.setDouble(this, prefix, value);
            EntityReflect.setDouble(this, prefix + "O", value);
        }
    }

    public void setCapeFile(String name) {
        capeFile = name == null ? "" : name;
        capeFileAsset = CapeLibrary.assetOf(capeFile);   // Null until it has loaded
    }
}