#version 330
#extension GL_ARB_separate_shader_objects : require

// For the terrain image of cut: multiplies the graded color with alpha, like the NPC masks.

uniform sampler2D SourceSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 c = texture(SourceSampler, texCoord);
    fragColor = vec4(c.rgb * c.a, c.a);
}
