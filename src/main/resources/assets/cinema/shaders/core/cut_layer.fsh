#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

// Paints one NPC with color and alpha for cut. The vertex shader is the vanilla one for outlines.
// A vertex alpha of 254 (CutCollector.CUTOUT) ignores the alpha of the texture and makes every visible pixel opaque.

uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a < 0.1) {   // Same limit as in vanilla
        discard;
    }
    bool solid = abs(vertexColor.a * 255.0 - 254.0) < 0.5;
    fragColor = vec4(color.rgb * vertexColor.rgb, solid ? 1.0 : color.a * vertexColor.a);
}
