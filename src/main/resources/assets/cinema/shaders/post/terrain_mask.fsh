#version 330
#extension GL_ARB_separate_shader_objects : require

// cut の地形だけの撮影: 地形のある画素を白、空(何も描かれていない所)を透明にした型を作る。

uniform sampler2D DepthSampler;   // レベルを描き終えた所の深度(手前が 1、何もない所が 0)

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = texture(DepthSampler, texCoord).r > 0.0 ? vec4(1.0) : vec4(0.0);
}
