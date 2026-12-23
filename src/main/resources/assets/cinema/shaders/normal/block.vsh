#version 330
#extension GL_ARB_separate_shader_objects : require

// ブロックの描画(落下ブロックなど、core/block)は、頂点に向き(Normal)がない。
// 位置は、カメラの回転がかかる前の、ワールドと同じ軸なので、フラグメントで位置の微分の外積から、面の本当の向きを出す。

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 2) in vec2 UV0;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec3 worldPos;

void main() {
    vec3 pos = Position + ModelOffset;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    worldPos = pos;
    texCoord0 = UV0;
}
