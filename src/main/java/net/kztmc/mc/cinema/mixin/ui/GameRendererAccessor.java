package net.kztmc.mc.cinema.mixin.ui;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** カメラのプレビューを1フレームぶん描くために使う(通常は GameRenderer#render の中だけで扱うもの)。 */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Accessor("globalSettingsUniform")
    GlobalSettingsUniform cinema$globalSettings();

    @Accessor("fogRenderer")
    FogRenderer cinema$fogRenderer();

    @Mutable
    @Accessor("fogRenderer")
    void cinema$setFogRenderer(FogRenderer fog);

    @Invoker("extractWindow")
    void cinema$extractWindow();

    @Mutable
    @Accessor("mainRenderTarget")
    void cinema$setMainTarget(RenderTarget target);
}
