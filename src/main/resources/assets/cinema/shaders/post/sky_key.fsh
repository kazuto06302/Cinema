#version 330
#extension GL_ARB_separate_shader_objects : require

// 単色の空・自分の画像の空。シェーダーパックが描き終えた映像の、何も描かれていない所に、画像(単色は 1x1)を描き直す。

uniform sampler2D DepthSampler;   // レベルを描き終えた所の深度(手前が 1、何もない所が 0)
uniform sampler2D ImageSampler;   // 空の画像

layout(std140) uniform SkyKeyInfo {
    vec4 Rect;    // 画像の板。xy = 中心、zw = 半分の大きさ(画面を -1..1 とした座標)
    vec4 Light;   // x: 明るさの倍率
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    if (texture(DepthSampler, texCoord).r > 0.0) discard;
    vec2 p = (texCoord * 2.0 - 1.0 - Rect.xy) / Rect.zw;
    if (abs(p.x) > 1.0 || abs(p.y) > 1.0) discard;   // 板の外は、パックの空のまま
    vec4 c = texture(ImageSampler, vec2(p.x * 0.5 + 0.5, 0.5 - p.y * 0.5));
    fragColor = vec4(c.rgb * Light.x, c.a);
}
