#version 330
#extension GL_ARB_separate_shader_objects : require

// Blocks such as falling ones (core/block) have no normals.
// Positions use the world axes, before the camera rotation, so the fragment shader derives the direction from them.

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
