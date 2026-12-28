package net.kztmc.mc.cinema.npc;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * バニラの描画の受け取り口(SubmitNodeCollector)に、手を加える入れ物。
 * 引数の省略された形(default メソッド)は、入れ物の中で完全な形に直してから渡すので、handler は完全な形だけを見ればよい。
 */
public final class SubmitWrapper {
    private SubmitWrapper() {}

    @FunctionalInterface
    public interface Handler {
        /** args は書き換えてよい。自分で出し終えた(または、出さない)なら true */
        boolean handle(OrderedSubmitNodeCollector base, String name, Object[] args);
    }

    public static SubmitNodeCollector wrap(SubmitNodeCollector base, Handler handler) {
        return (SubmitNodeCollector) proxy(base, SubmitNodeCollector.class, handler);
    }

    private static Object proxy(OrderedSubmitNodeCollector base, Class<?> type, Handler handler) {
        return Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(), new Class<?>[] {type}, (proxy, m, args) -> {
            if (m.isDefault() && m.getDeclaringClass() == OrderedSubmitNodeCollector.class) {
                return InvocationHandler.invokeDefault(proxy, m, args);   // 完全な形になって、もう一度ここへ来る
            }
            if (args != null && m.getName().startsWith("submit") && handler.handle(base, m.getName(), args)) return null;
            try {
                Object result = m.invoke(base, args);
                // 重ねる順番を分けた受け取り口(防具などが使う)も、同じように包む
                return m.getName().equals("order") ? proxy((OrderedSubmitNodeCollector) result, OrderedSubmitNodeCollector.class, handler) : result;
            } catch (InvocationTargetException ex) {
                throw ex.getCause();
            }
        });
    }

    /** 輪郭の色を、color に差し替える(ブロックの専用の描画は、輪郭の色を持たないので) */
    static SubmitNodeCollector outlined(SubmitNodeCollector base, int color) {
        return wrap(base, (to, name, args) -> {
            int i = outlineIndex(name, args);
            if (i >= 0) args[i] = color;
            return false;
        });
    }

    /** 輪郭の色の引数の位置。なければ -1 */
    static int outlineIndex(String name, Object[] args) {
        return switch (name) {
            case "submitModel", "submitBlockModel", "submitMovingBlock" -> args.length - 1;
            case "submitItem" -> 4;
            default -> -1;
        };
    }
}
