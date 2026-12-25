#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライト: NPCの形(装備も含む)の、縁だけを白く光らせる。
// 入力は、NPCの形を、設定の色で塗ったもの。R = 白さ、G = 範囲、B = 向き。A = 形の中なら 1。

uniform sampler2D InSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const int STEPS = 8;

void main() {
    vec4 c = texture(InSampler, texCoord);
    if (c.a < 0.5) {
        fragColor = vec4(0.0);
        return;
    }
    float strength = c.r;
    float angle = c.b * 6.2831853;                     // 画面で、右 = 0、上 = 90°
    vec2 dir = vec2(cos(angle), -sin(angle));          // テクスチャの y は下向き
    float width = mix(1.0, 16.0, c.g) * (InSize.y / 1080.0);   // 縁の幅(ピクセル。画面の高さに比例)

    // 光の向きへ進んで、形の外に出るまでの近さ。近いほど白い
    float rim = 0.0;
    for (int i = 1; i <= STEPS; i++) {
        float t = width * float(i) / float(STEPS);
        vec4 s = texture(InSampler, texCoord + dir * t / InSize);
        if (s.a < 0.5) {
            rim = 1.0 - float(i - 1) / float(STEPS);
            break;
        }
    }
    fragColor = vec4(1.0, 1.0, 1.0, rim * strength);
}
