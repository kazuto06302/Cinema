package net.kztmc.mc.cinema.mixin.entity;

import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.SceneFreeze;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NPCs exist only on the client, so attacks on them are not sent to the server.
 * Also avoids a crash when hitting an entity without an id, and logs its class.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void cinema$guardAttack(Player player, Entity target, CallbackInfo ci) {
        try {
            target.getId();   // Throws if there is no id
        } catch (IllegalStateException ex) {
            Cinema.LOGGER.warn("[Cinema] attack on an entity without ID: {}", target.getClass().getName());
            ci.cancel();
            return;
        }
        if (SceneFreeze.isFrozenNpc(target)) {
            ci.cancel();
        }
    }
}