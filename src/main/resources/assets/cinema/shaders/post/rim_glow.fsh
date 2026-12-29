#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライトの「光の広がり」: 光の向きの縁から内側へ、幅の広い淡い光を、元の色に足す。
// ShapeSampler: NPCの形(A)。色に、設定を詰めてある(R = 強さ、G = 幅、B = 向き)。
// SourceSampler: 足す前の画面。深度2枚は、手前の物に隠れている所に、重ねないため。

uniform sampler2D ShapeSampler;
uniform sampler2D SourceSampler;
uniform sampler2D NpcDepthSampler;
uniform sampler2D MainDepthSampler;
#ifdef COLOR
uniform sampler2D ColorSampler;   // NPCの形を、リムライトの色で塗ったもの
#endif

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;
const int STEPS = 32;
const int SPREAD = 3;   // 向きを、左右にこの数ずつずらして平均する(縁の写しが線にならないように)

void main() {
    vec4 shape = texture(ShapeSampler, texCoord);
    if (shape.a < 0.25 || shape.r <= 0.0) discard;

    float nd = texture(NpcDepthSampler, texCoord).r;
    float md = texture(MainDepthSampler, texCoord).r;
#ifdef REVERSE
    if (nd > 0.0 && md > nd + max(nd * 0.004, 0.000001)) discard;
#else
    if (nd < 1.0 && md < nd - 0.0001) discard;
#endif

    vec2 size = vec2(textureSize(ShapeSampler, 0));
    float width = mix(8.0, 140.0, shape.g) * size.y / 1080.0;   // 広がる幅(ピクセル)
    float angle = shape.b * 2.0 * PI;

    float sum = 0.0;
    float total = 0.0;
    for (int k = -SPREAD; k <= SPREAD; k++) {
        float a = angle + float(k) * 0.2;
        vec2 dir = vec2(cos(a), -sin(a));
        float weight = 1.0 - abs(float(k)) / float(SPREAD + 1);
        float near = 0.0;   // 縁に近いほど 1
        float previous = 0.0;
        for (int i = 1; i <= STEPS; i++) {
            float t = width * float(i) / float(STEPS);
            if (texture(ShapeSampler, texCoord + dir * t / size).a < 0.25) {
                // 外に出た位置を、前の点との間で詰める(段にならないように)
                float lo = previous;
                float hi = t;
                for (int j = 0; j < 4; j++) {
                    float mid = (lo + hi) * 0.5;
                    if (texture(ShapeSampler, texCoord + dir * mid / size).a < 0.25) hi = mid;
                    else lo = mid;
                }
                near = 1.0 - hi / width;
                break;
            }
            previous = t;
        }
        sum += near * weight;
        total += weight;
    }
    float f = sum / total;
    if (f <= 0.0) discard;

    vec3 base = vec3(1.0);
#ifdef COLOR
    vec4 c = texture(ColorSampler, texCoord);
    if (c.a > 0.5) base = c.rgb;
#endif
    // 裾は濃い色、中ほどは設定の色、縁のきわは白寄り
    vec3 glow = mix(base * base, base, smoothstep(0.0, 0.55, f));
    glow = mix(glow, vec3(1.0), smoothstep(0.65, 1.0, f) * 0.6);

    vec4 src = texture(SourceSampler, texCoord);
    fragColor = vec4(min(src.rgb + glow * pow(f, 1.3) * shape.r * 1.2, vec3(1.0)), src.a);
}
