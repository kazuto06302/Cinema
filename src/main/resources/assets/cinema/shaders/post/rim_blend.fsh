#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライトを、メインの画面へ重ねる。NPCより手前に、地形や別の物があって、NPCが隠れている所は、重ねない。
// RimSampler: 縁を出したリムライトの色(A が強さ)。NpcDepthSampler: NPCだけを塗ったときの深度。MainDepthSampler: メインの画面の深度。

uniform sampler2D RimSampler;
uniform sampler2D NpcDepthSampler;
uniform sampler2D MainDepthSampler;
#ifdef COLOR
uniform sampler2D ColorSampler;   // NPCの形を、リムライトの色で塗ったもの
#endif

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 c = texture(RimSampler, texCoord);
    if (c.a <= 0.0) {
        fragColor = vec4(0.0);
        return;
    }
    float nd = texture(NpcDepthSampler, texCoord).r;
    float md = texture(MainDepthSampler, texCoord).r;
#ifdef REVERSE
    // 手前ほど大きい深度。NPCの深度が塗れていない(0)ときは、隠れているかどうか分からないので、重ねる
    bool hidden = nd > 0.0 && md > nd + max(nd * 0.004, 0.000001);
#else
    bool hidden = nd < 1.0 && md < nd - 0.0001;
#endif
    vec3 rgb = c.rgb;
#ifdef COLOR
    vec4 k = texture(ColorSampler, texCoord);
    if (k.a > 0.5) rgb = k.rgb;
#endif
    fragColor = hidden ? vec4(0.0) : vec4(rgb, c.a);
}
