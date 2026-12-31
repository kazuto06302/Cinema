#version 330
#extension GL_ARB_separate_shader_objects : require

// Normals of items (core/item) use the world axes, before the camera rotation, like those of entities.
// Same inputs as the vanilla item.vsh (Normal is 6). Shares the fragment shader with entities.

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
