package net.kztmc.mc.cinema.ui;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.CinemaTools;
import net.kztmc.mc.cinema.CinemaWand;
import net.kztmc.mc.cinema.ui.panel.inventory.CinemaCreativeScreen;
import net.kztmc.mc.cinema.ui.panel.inventory.CinemaInventoryScreen;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentMenuScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/** HUDの調整。Cinemaの画面を開いている間は、クロスヘアを描かない。Cinemaのワンド・道具を持っている間は、使い方を、画面の中央に出す。 */
public final class CinemaHud {
    private CinemaHud() {}

    /** ワンド・道具の使い方の文字の大きさ(1 が標準) */
    private static final float USAGE_SCALE = 0.80f;

    public static void init() {
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, original ->
                (HudElement) Proxy.newProxyInstance(HudElement.class.getClassLoader(), new Class<?>[] {HudElement.class},
                        (proxy, method, args) -> {
                            // 戻り値のないメソッドは、描画の呼び出し。Cinemaの画面を開いている間は、描かない
                            if (method.getReturnType() == void.class && cinemaScreenOpen()) return null;
                            try {
                                return method.invoke(original, args);
                            } catch (InvocationTargetException ex) {
                                throw ex.getCause();
                            }
                        }));
        // ワンド・道具の使い方(アイテムの説明と同じ)。クロスヘアのあと(攻撃ゲージの下)に描く
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "tool_usage"),
                (HudElement) Proxy.newProxyInstance(HudElement.class.getClassLoader(), new Class<?>[] {HudElement.class},
                        (proxy, method, args) -> {
                            if (method.getReturnType() == void.class && args != null && args.length > 0
                                    && args[0] instanceof GuiGraphicsExtractor graphics) {
                                drawUsage(graphics);
                                return null;
                            }
                            return switch (method.getName()) {
                                case "hashCode" -> System.identityHashCode(proxy);
                                case "equals" -> proxy == args[0];
                                case "toString" -> "CinemaToolUsage";
                                default -> null;
                            };
                        }));
    }

    /** 持っているワンド・道具の説明(ロア)を、画面の中央の、攻撃ゲージの下に出す */
    private static void drawUsage(GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() != null || !CinemaWand.available()) return;
        ItemStack stack = mc.player.getMainHandItem();
        if (!CinemaWand.isWand(stack) && !CinemaTools.isTool(stack)) return;
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return;
        var pose = graphics.pose();
        int y = graphics.guiHeight() / 2 + 24;   // クロスヘアの攻撃ゲージ(中央の下、約17px)より、下
        for (Component line : lore.lines()) {
            int lineW = Math.round(mc.font.width(line) * USAGE_SCALE);
            pose.pushMatrix();
            pose.translate((graphics.guiWidth() - lineW) / 2f, (float) y);
            pose.scale(USAGE_SCALE, USAGE_SCALE);
            graphics.text(mc.font, line, 0, 0, 0xFFFFFFFF, true);
            pose.popMatrix();
            y += Math.round((mc.font.lineHeight + 2) * USAGE_SCALE);
        }
    }

    private static boolean cinemaScreenOpen() {
        Screen screen = Minecraft.getInstance().gui.screen();
        return screen instanceof CinemaScreen
                || screen instanceof CinemaInventoryScreen
                || screen instanceof CinemaCreativeScreen
                || screen instanceof EquipmentMenuScreen;
    }
}