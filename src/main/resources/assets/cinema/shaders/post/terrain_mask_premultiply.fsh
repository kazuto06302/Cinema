#version 330
#extension GL_ARB_separate_shader_objects : require

// cut の地形だけの撮影: 色調整をかけ終えた型の色に、アルファを掛ける(NPCの型と、同じ形にする)。

uniform sampler2D SourceSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 c = texture(SourceSampler, texCoord);
    fragColor = vec4(c.rgb * c.a, c.a);
}
