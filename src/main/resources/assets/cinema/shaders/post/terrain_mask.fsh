#version 330
#extension GL_ARB_separate_shader_objects : require

// cut の地形だけの撮影: 地形のある画素を不透明、空(何も描かれていない所)を透明にした型を作る。
// 後ろが空のガラスなどは、ガラスだけの色(アルファを掛けていない値)と、透け具合を出す。

uniform sampler2D DepthSampler;        // レベルを描き終えた所の深度(手前が 1、何もない所が 0)
uniform sampler2D GlassSampler;        // 半透明のブロックだけの色(アルファを掛けた値)と、透け具合(GlassLayer)
uniform sampler2D GlassDepthSampler;   // 不透明な物だけの深度。消したときの値のままなら、後ろは空(ふつうは 0。シェーダーパック使用中は、Iris が深度の向きを逆にするので 1)
uniform sampler2D GlassCoverSampler;   // 半透明のブロックの面の深度

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

bool cleared(float d) {
    return d <= 0.0 || d >= 1.0;
}

// 後ろが空の、半透明のブロックか(色のないガラスの内側も)
bool glassOverSky(vec2 uv) {
    return cleared(texture(GlassDepthSampler, uv).r) && !cleared(texture(GlassCoverSampler, uv).r);
}

void main() {
    vec4 glass = texture(GlassSampler, texCoord);
    if (glassOverSky(texCoord) && glass.a <= 0.995) {   // 透けていない画素は、不透明な物と同じ
        fragColor = glass.a > 0.0 ? vec4(min(glass.rgb / glass.a, 1.0), glass.a) : vec4(0.0);
        return;
    }
    fragColor = texture(DepthSampler, texCoord).r > 0.0 ? vec4(1.0) : vec4(0.0);
}
