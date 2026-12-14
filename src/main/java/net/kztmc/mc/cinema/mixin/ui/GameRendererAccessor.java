package net.kztmc.mc.cinema.mixin.ui;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** カメラのプレビューを1フレームぶん描くために使う(通常は GameRenderer#render の中だけで扱うもの)。 */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Accessor("globalSettingsUniform")
    GlobalSettingsUniform cinema$globalSettings();

    @Accessor("fogRenderer")
    FogRenderer cinema$fogRenderer();
}
