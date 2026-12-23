#version 330
#extension GL_ARB_separate_shader_objects : require

// アイテム(core/item)の頂点の向き(Normal)も、エンティティと同じく、カメラの回転がかかる前の、ワールドと同じ軸のもの。
// 入力の場所は、バニラの item.vsh と同じ(Normal が 6)。フラグメントシェーダーは、エンティティのものと共用する。

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
#ifdef GLINT_SPECIAL
layout(location = 5) in vec2 UV3;
#endif
layout(location = 6) in vec3 Normal;

layout(location = 0) out vec3 vertexNormal;
layout(location = 1) out vec2 texCoord0;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexNormal = Normal;
    texCoord0 = UV0;
}
