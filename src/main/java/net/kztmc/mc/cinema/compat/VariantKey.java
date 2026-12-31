package net.kztmc.mc.cinema.compat;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Cache key for pipelines copied from another one, including the vertex formats.
 * Iris changes the vertex formats of the same pipeline when a pack is turned on or off, and a stale copy would garble the
 * geometry.
 */
public record VariantKey(RenderPipeline pipeline, List<VertexFormat> formats) {
    private static final AtomicInteger COUNTER = new AtomicInteger();

    public static VariantKey of(RenderPipeline p) {
        return new VariantKey(p, new ArrayList<>(p.getVertexFormatBindings()));
    }

    /** Keeps the names unique when the same pipeline is copied with different formats */
    public static String suffix() {
        return "_" + COUNTER.getAndIncrement();
    }
}
