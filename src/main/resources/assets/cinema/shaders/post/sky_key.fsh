#version 330
#extension GL_ARB_separate_shader_objects : require

// 単色の空・自分の画像の空。シェーダーパックが描き終えた映像の、何も描かれていない所に、画像(単色は 1x1)を描き直す。

uniform sampler2D DepthSampler;   // レベルを描き終えた所の深度(手前が 1、何もない所が 0)
uniform sampler2D ImageSampler;   // 空の画像
uniform sampler2D GlassSampler;        // 半透明の物(ガラス・薄くした NPC など)だけの色(アルファを掛けた値)と、透け具合(Light.y が 1 のときだけ使う)
uniform sampler2D GlassDepthSampler;   // 不透明な物だけの深度。消したときの値のままなら、後ろは空(ふつうは 0。シェーダーパック使用中は、Iris が深度の向きを逆にするので 1)
uniform sampler2D GlassCoverSampler;   // 半透明の物の面の深度

layout(std140) uniform SkyKeyInfo {
    vec4 Rect;    // 画像の板。xy = 中心、zw = 半分の大きさ(画面を -1..1 とした座標)
    vec4 Light;   // x: 明るさの倍率 / y: 1 = ガラスの後ろの空にも出す
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

bool cleared(float d) {
    return d <= 0.0 || d >= 1.0;
}

// 後ろが空の、半透明の物か(色のないガラスの内側も)
bool glassOverSky(vec2 uv) {
    return cleared(texture(GlassDepthSampler, uv).r) && !cleared(texture(GlassCoverSampler, uv).r);
}

void main() {
    vec4 glass = vec4(0.0);
    bool through = Light.y > 0.5 && glassOverSky(texCoord);
    if (through) glass = texture(GlassSampler, texCoord);
    if (glass.a > 0.995) discard;   // 透けていない(ふつうのスキンなど)。パックが描いた色を残す
    if (!through && texture(DepthSampler, texCoord).r > 0.0) discard;
    vec2 p = (texCoord * 2.0 - 1.0 - Rect.xy) / Rect.zw;
    if (abs(p.x) > 1.0 || abs(p.y) > 1.0) discard;   // 板の外は、パックの空のまま
    vec4 c = texture(ImageSampler, vec2(p.x * 0.5 + 0.5, 0.5 - p.y * 0.5));
    fragColor = vec4(glass.rgb + c.rgb * Light.x * (1.0 - glass.a), c.a);   // ガラスがなければ、空だけ
}
