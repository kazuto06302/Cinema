package net.kztmc.mc.cinema.entity;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/**
 * NPCのリムライト(輪郭に近い面を、白く足す)の、描画の種類。
 * 元の体と同じ形を、もう1度、足し算(加算)で重ねる。白さ・範囲・向きは、頂点の色で渡す(NpcManager#rimTint)。
 * シェーダーパックが入っていても、このパイプラインは Iris の対応表にないので、パックに差し替えられずに、そのまま動く。
 */
public final class RimLight {
    private RimLight() {}

    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("cinema", "rim/entity");
    private static final Map<Identifier, RenderType> TYPES = new HashMap<>();
    private static RenderPipeline pipeline;

    /** この絵(テクスチャ)の形で、リムライトを描く種類 */
    public static RenderType type(Identifier texture) {
        return TYPES.computeIfAbsent(texture, t -> RenderType.create("cinema_rim_light",
                RenderSetup.builder(pipeline())
                        .withTexture("Sampler0", t)
                        .useLightmap()
                        .useOverlay()
                        .withForcedSolidModelPhase()   // 足し算でも、半透明の段ではなく、体と同じ段で描く
                        .createRenderSetup()));
    }

    private static RenderPipeline pipeline() {
        if (pipeline == null) pipeline = build(RenderPipelines.ENTITY_CUTOUT_CULL);
        return pipeline;
    }

    // 元のエンティティのパイプラインの形(頂点・バインド・定義)はそのまま、シェーダーと、色・深度の書き方だけ替える
    private static RenderPipeline build(RenderPipeline p) {
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/rim_light"))
                .withVertexShader(SHADER)
                .withFragmentShader(SHADER)
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize());
        // 体と同じ形を重ねる。深度は、同じか手前だけ通して、書かない(わずかに手前へ寄せて、ちらつきを防ぐ)
        DepthStencilState bias = RenderPipelines.ENTITY_SOLID_Z_OFFSET_FORWARD.getDepthStencilState();
        float scale = bias == null ? -1f : bias.depthBiasScaleFactor();
        float constant = bias == null ? -1f : bias.depthBiasConstant();
        b.withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false, scale, constant));
        for (BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));

        ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (Map.Entry<String, String> e : defines.values().entrySet()) {
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                try {
                    b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
                } catch (NumberFormatException notFloat) {
                    // 数でない定義は、要らないので飛ばす
                }
            }
        }
        ColorTargetState base = p.getColorTargetStates().get(0);
        b.withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), base.format(), ColorTargetState.WRITE_COLOR));
        return b.build();
    }
}
