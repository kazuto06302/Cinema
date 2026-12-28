#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

// cut の撮影で、NPCだけの色と透け具合を塗る(頂点シェーダーは、バニラの輪郭用のもの)。
// 頂点の色のアルファが 254 のとき(CutCollector.CUTOUT)は、画像の透け具合を使わず、見える画素をぜんぶ不透明にする。

uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 texCoord0;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a < 0.1) {   // バニラの描画と同じ境目
        discard;
    }
    bool solid = abs(vertexColor.a * 255.0 - 254.0) < 0.5;
    fragColor = vec4(color.rgb * vertexColor.rgb, solid ? 1.0 : color.a * vertexColor.a);
}
