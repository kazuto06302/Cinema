#version 330
#extension GL_ARB_separate_shader_objects : require

// バニラの地形(core/terrain)の頂点シェーダーと同じ位置の出し方で、面の向きを出すために、位置も渡す。
// 位置は、カメラからの相対(軸はワールドと同じ)。

#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif

layout(location = 0) in vec3 Position;
layout(location = 2) in vec2 UV0;
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
#endif

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec3 worldPos;

void main() {
    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    worldPos = pos;
    texCoord0 = UV0;
}
