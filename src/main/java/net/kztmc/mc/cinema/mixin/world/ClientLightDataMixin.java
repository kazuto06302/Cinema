package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.BlockLights;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** サーバーの明るさのデータで上書きされたら、NPCの光源を計算し直す。 */
@Mixin(ClientPacketListener.class)
public abstract class ClientLightDataMixin {
    @Inject(method = "applyLightData", at = @At("TAIL"))
    private void cinema$relight(int chunkX, int chunkZ, ClientboundLightUpdatePacketData data, boolean update,
                                CallbackInfo ci) {
        BlockLights.onLightData(chunkX, chunkZ);
    }
}
