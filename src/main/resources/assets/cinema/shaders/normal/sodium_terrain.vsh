#version 330
#extension GL_ARB_separate_shader_objects : require

// Sodium の地形(block_layer_opaque)の頂点シェーダーと同じ位置の出し方で、面の向きを出すために、位置も渡す。
// 位置は、カメラからの相対(軸はワールドと同じ)。

#include <sodium:globals.glsl>
#include <sodium:chunk_vertex.glsl>

layout(location = 0) out vec2 v_TexCoord;
layout(location = 1) out vec3 v_Position;

#ifdef VULKAN
layout(push_constant) uniform PC {
    vec3 u_RegionOffset;
    int u_CurrentTime;
    uint u_RegionID;
};
#else
uniform vec3 u_RegionOffset;
uniform int u_CurrentTime;
uniform uint u_RegionID;
#endif

uvec3 _get_relative_chunk_coord(uint pos) {
    // Packing scheme is defined by LocalSectionIndex
    return uvec3(pos) >> uvec3(5u, 0u, 2u) & uvec3(7u, 3u, 7u);
}

vec3 _get_draw_translation(uint pos) {
    return _get_relative_chunk_coord(pos) * vec3(16.0);
}

void main() {
    _vert_init();

    vec3 translation = u_RegionOffset + _get_draw_translation(_draw_id);
    vec3 position = _vert_position + translation;

    // 使わない値も、(プッシュ定数の並びを変えないよう)ここで触っておく
    float keep = float(u_CurrentTime + int(u_RegionID)) * 0.0;
    v_Position = position + vec3(keep);

    gl_Position = u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0);
    v_TexCoord = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord;
}
