#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライト: NPCの形(装備も含む)の、縁だけを白く光らせる。
// 入力は、NPCの形を、設定の色で塗ったもの。A は、形の中なら 1、外は 0。
// 先細りの量が大きいほど、光の向きから外れた縁が細くなる。ぼかしは、縁の内側をやわらかく消す。
// (設定は、RGB の24ビットに詰めてある。下のビットから: 白さ 6、向き 7、範囲 4、ぼかし 4、先細り 3。NpcManager#rimTint と同じ並び)

uniform sampler2D InSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const int STEPS = 8;
const float PI = 3.14159265;

vec2 L;          // 光の向き(テクスチャの座標。y は下向き)
float width;     // 縁のいちばん太いところ(ピクセル)
float taper;     // 先細りの量(0〜1)

float inside(vec2 uv) {
    return texture(InSampler, uv).a > 0.25 ? 1.0 : 0.0;
}

// この位置の、縁の明るさ(0〜1)
float rimAt(vec2 uv) {
    if (inside(uv) < 0.5) return 0.0;

    // 縁の外向きの向き: まわりの、外にあたる方向を足す
    float r = width * 0.6 + 2.0;
    vec2 outward = vec2(0.0);
    for (int k = 0; k < 8; k++) {
        float a = float(k) * PI * 0.25;
        vec2 d = vec2(cos(a), sin(a));
        outward += d * (1.0 - inside(uv + d * r / InSize));
    }
    float len = length(outward);
    if (len < 0.01) return 0.0;
    float facing = dot(outward / len, L);
    float w = width * mix(1.0, smoothstep(0.15, 0.85, facing), taper);   // 先細り: 光の向きから外れるほど、細くなる
    if (w < 0.5) return 0.0;

    // 光の向きへ進んで、形の外に出るまでの近さ。近いほど白い
    for (int i = 1; i <= STEPS; i++) {
        float t = w * float(i) / float(STEPS);
        if (inside(uv + L * t / InSize) < 0.5) {
            float v = 1.0 - float(i - 1) / float(STEPS);
            return v * v * (3.0 - 2.0 * v);
        }
    }
    return 0.0;
}

void main() {
    vec4 c = texture(InSampler, texCoord);
    if (c.a < 0.25) {
        fragColor = vec4(0.0);
        return;
    }
    int bits = (int(c.r * 255.0 + 0.5) << 16) | (int(c.g * 255.0 + 0.5) << 8) | int(c.b * 255.0 + 0.5);
    float strength = float(bits & 63) / 63.0;
    float angle = float((bits >> 6) & 127) / 127.0 * 2.0 * PI;   // 画面で、右 = 0、上 = 90°
    L = vec2(cos(angle), -sin(angle));
    float scale = InSize.y / 1080.0;
    width = mix(1.0, 16.0, float((bits >> 13) & 15) / 15.0) * scale;
    float blur = float((bits >> 17) & 15) / 15.0;
    taper = float((bits >> 21) & 7) / 7.0;

    float rim = rimAt(texCoord);
    float radius = blur * 14.0 * scale;   // ぼかす半径(ピクセル)
    if (radius > 0.5) {
        float sum = rim;
        for (int k = 0; k < 8; k++) {
            float a = float(k) * PI * 0.25;
            vec2 d = vec2(cos(a), sin(a));
            sum += rimAt(texCoord + d * radius / InSize);
            sum += rimAt(texCoord + d * radius * 0.5 / InSize);
        }
        rim = sum / 17.0;
    }
    fragColor = vec4(1.0, 1.0, 1.0, rim * strength);
}
