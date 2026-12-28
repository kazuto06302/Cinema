package net.kztmc.mc.cinema.npc;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kztmc.mc.cinema.Cinema;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/**
 * 描画の受け取り口に、不透明度を掛ける入れ物。チェストやアイテムなど、こちらから色を渡せないバニラの描画用。
 * 描画の種類を半透明のものに替えて、モデルの色のアルファを下げる。扱えない描画は、そのまま通す(不透明のまま出る)。
 */
final class FadedCollector {
    private FadedCollector() {}

    private static final Map<RenderType, Optional<Identifier>> TEXTURES = new IdentityHashMap<>();
    private static boolean warned;

    static SubmitNodeCollector of(SubmitNodeCollector base, float opacity) {
        return (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
                new Class<?>[] {SubmitNodeCollector.class}, (proxy, m, args) -> {
                    try {
                        if (args != null && m.getName().startsWith("submitModel")) {
                            Object[] faded = fade(m, args, opacity);
                            if (faded != null && submitPlain(base, m, faded, opacity)) return null;
                            if (faded != null) args = faded;
                        }
                        Object r = m.invoke(base, args);
                        if (m.getName().equals("order") && r instanceof SubmitNodeCollector c) return of(c, opacity);
                        return r;
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
    }

    /** 描画の種類を半透明にして、色(明るさ・重ね・色・輪郭の順の int の、3つ目)のアルファを下げた引数。テクスチャが分からなければ null */
    private static Object[] fade(Method m, Object[] args, float opacity) {
        int type = -1;
        Identifier texture = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof RenderType) type = i;
            else if (texture == null) texture = atlasOf(args[i]);
        }
        if (type < 0) return null;
        if (texture == null) texture = textureOf((RenderType) args[type]);
        if (texture == null) return null;
        Object[] out = args.clone();
        out[type] = RenderTypes.entityTranslucent(texture);
        List<Integer> ints = ints(m);
        if (ints.size() >= 4) {
            int color = (Integer) args[ints.get(2)];
            out[ints.get(2)] = Math.round((color >>> 24) * opacity) << 24 | color & 0xFFFFFF;
        }
        return out;
    }

    private static List<Integer> ints(Method m) {
        List<Integer> out = new ArrayList<>();
        Class<?>[] t = m.getParameterTypes();
        for (int i = 0; i < t.length; i++) if (t[i] == int.class) out.add(i);
        return out;
    }

    /** 色を受け取らない形の submitModel(モデル・状態・行列・種類・明るさ・重ね・輪郭)は、色つきの形で出し直す */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean submitPlain(SubmitNodeCollector base, Method m, Object[] a, float opacity) {
        if (!m.getName().equals("submitModel") || a.length != 7 || ints(m).size() != 3) return false;
        base.submitModel((Model) a[0], a[1], (PoseStack) a[2], (RenderType) a[3], (Integer) a[4], (Integer) a[5],
                Math.round(255f * opacity) << 24 | 0xFFFFFF, null, (Integer) a[6]);
        return true;
    }

    /** スプライト(チェストなどの画像の一部)なら、それを含むアトラスの画像 */
    private static Identifier atlasOf(Object arg) {
        if (arg == null || !arg.getClass().getName().startsWith("net.minecraft.client.")) return null;
        try {
            return arg.getClass().getMethod("atlasLocation").invoke(arg) instanceof Identifier id ? id : null;
        } catch (ReflectiveOperationException ignored) {
            return null;   // スプライトではない
        }
    }

    /** 描画の種類が使っている、本体の画像(Sampler0)。分からなければ null */
    private static Identifier textureOf(RenderType type) {
        return TEXTURES.computeIfAbsent(type, t -> {
            try {
                for (Object setup : values(t)) {
                    if (setup == null || !setup.getClass().getName().startsWith("net.minecraft.client.renderer.rendertype.")) continue;
                    for (Object v : values(setup)) {
                        if (!(v instanceof Map<?, ?> map) || map.get("Sampler0") == null) continue;
                        for (Object part : values(map.get("Sampler0"))) {
                            if (part instanceof Identifier id) return Optional.of(id);
                        }
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                if (!warned) {
                    warned = true;
                    Cinema.LOGGER.warn("[Cinema] could not read the texture of a render type", ex);
                }
            }
            return Optional.empty();
        }).orElse(null);
    }

    private static List<Object> values(Object o) throws ReflectiveOperationException {
        List<Object> out = new ArrayList<>();
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                out.add(f.get(o));
            }
        }
        return out;
    }
}
