package net.kztmc.mc.cinema.mixin.ui.title;

import net.kztmc.mc.cinema.CinemaLinks;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    /** Lines to keep free above the vanilla version line. Raise it if another line, such as Fabric's, overlaps */
    private static final int LINES_BELOW = 1;

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void cinema$installed(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        float alpha = fadeAlpha();
        int a = Mth.ceil(alpha * 255.0F);
        if (a < 4) return;   // Vanilla skips nearly transparent text too

        int color = (Theme.ACCENT & 0xFFFFFF) | (a << 24);
        int y = g.guiHeight() - 10 * (LINES_BELOW + 1);
        g.text(Minecraft.getInstance().font, "Cinema " + CinemaLinks.VERSION, 2, y, color);
    }

    /** The fade-in of vanilla text (0 to 1): waits one second and then takes one second */
    private float fadeAlpha() {
        Object fading = EntityReflect.getObjectQuiet(this, "fading");
        Object start = EntityReflect.getObjectQuiet(this, "fadeInStart");
        if (!(fading instanceof Boolean f) || !(start instanceof Long s)) return 1.0F;   // No fade if it cannot be read
        if (!f) return 1.0F;
        float seconds = (Util.getMillis() - s) / 1000.0F;
        return Mth.clamp(seconds - 1.0F, 0.0F, 1.0F);
    }
}