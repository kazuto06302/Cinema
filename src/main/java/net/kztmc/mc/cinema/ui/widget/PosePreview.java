package net.kztmc.mc.cinema.ui.widget;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.HashMap;
import java.util.Map;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.PosePresets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** ポーズの見本のテクスチャ。表示する大きさ(実ピクセル)で、初めて使うときに作って、覚えておく */
final class PosePreview {
    private PosePreview() {}

    private static final Map<String, Identifier> CACHE = new HashMap<>();

    static Identifier of(PosePresets.Preset preset, int width, int height) {
        return CACHE.computeIfAbsent(preset.id() + "_" + width + "x" + height, key -> {
            int[] pixels = PoseRaster.render(preset.angles(), preset.offsets(), width, height);
            NativeImage image = new NativeImage(width, height, true);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) image.setPixel(x, y, pixels[y * width + x]);
            }
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "pose_preview/" + key);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "cinema_" + key, image));
            return id;
        });
    }
}
