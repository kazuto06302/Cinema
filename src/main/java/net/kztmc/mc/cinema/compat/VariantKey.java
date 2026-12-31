package net.kztmc.mc.cinema.compat;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * もとのパイプラインを写して作ったものの、控えの鍵。頂点の並びも含める。
 * Iris は、シェーダーパックを使っているかどうかで、同じパイプラインでも頂点の並びを変える(getVertexFormatBindings の答えが変わる)。
 * 前の並びで作ったものを使い回すと、頂点の読む位置がずれて、形が崩れる(画面に筋が出る)。
 */
public record VariantKey(RenderPipeline pipeline, List<VertexFormat> formats) {
    private static final AtomicInteger COUNTER = new AtomicInteger();

    /** いまの、頂点の並びで */
    public static VariantKey of(RenderPipeline p) {
        return new VariantKey(p, new java.util.ArrayList<>(p.getVertexFormatBindings()));
    }

    /** 写したパイプラインの名前の末尾。同じもとから、並びの違うものを作っても、重ならないようにする */
    public static String suffix() {
        return "_" + COUNTER.getAndIncrement();
    }
}
