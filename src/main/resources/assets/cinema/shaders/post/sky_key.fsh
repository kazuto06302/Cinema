#version 330
#extension GL_ARB_separate_shader_objects : require

// 単色の空(グリーンバック用)。シェーダーパックが描き終えた映像の、何も描かれていない所を、指定の色で塗る。

uniform sampler2D DepthSampler;   // レベルを描き終えた所の深度(手前が 1、何もない所が 0)

layout(std140) uniform SkyKeyInfo {
    vec4 Color;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    if (texture(DepthSampler, texCoord).r > 0.0) discard;
    fragColor = Color;
}
