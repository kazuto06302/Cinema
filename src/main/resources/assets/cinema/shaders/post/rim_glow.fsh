#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライトの「光の広がり」: 光の向きの縁から内側へ、幅の広い淡い光を、元の色に足す。
// ShapeSampler: NPCの形(A)。色に、設定を詰めてある(R = 強さ、G = 幅、B = 向き)。
// LOW: プレビュー用。半分の大きさの描画先に、光だけを書く(A は、NPCの中なら 1)。ADD: それを広げて、画面に足す。
// SourceSampler: 足す前の画面(ADD では、LOW の結果)。深度2枚は、手前の物に隠れている所に、重ねないため。

uniform sampler2D ShapeSampler;
#ifndef LOW
uniform sampler2D SourceSampler;
#endif
uniform sampler2D NpcDepthSampler;
uniform sampler2D MainDepthSampler;
#ifdef COLOR
uniform sampler2D ColorSampler;   // NPCの形を、リムライトの色で塗ったもの
#endif

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;
const int STEPS = 32;
const int SPREAD = 5;   // 向きを、左右にこの数ずつずらして平均する(縁の写しが線にならないように)

// 形の外に出たか。細いすき間(パーツの継ぎ目など)は、外に数えない。数えると、そこから光が火花のように散る
bool outside(vec2 uv, vec2 step, float gap) {
    return texture(ShapeSampler, uv).a < 0.25 && texture(ShapeSampler, uv + step * gap).a < 0.25;
}

bool visible(vec2 uv) {
    vec4 s = texture(ShapeSampler, uv);
    if (s.a < 0.25 || s.r <= 0.0) return false;
    float nd = texture(NpcDepthSampler, uv).r;
    float md = texture(MainDepthSampler, uv).r;
#ifdef REVERSE
    return !(nd > 0.0 && md > nd + max(nd * 0.004, 0.000001));
#else
    return !(nd < 1.0 && md < nd - 0.0001);
#endif
}

void main() {
    // 画面の1ピクセルの中の4点のうち、形の中で、隠れていない点の割合ぶんだけ足す(縁をなめらかに)
    vec2 q = 0.25 / vec2(textureSize(MainDepthSampler, 0));
#ifdef LOW
    q *= 2.0;   // 描画先が、縦横半分
#endif
    vec2 at = vec2(0.0);
    float covered = 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 uv = texCoord + q * vec2((i & 1) == 0 ? -1.0 : 1.0, i < 2 ? -1.0 : 1.0);
        if (visible(uv)) {
            at = uv;
            covered += 0.25;
        }
    }
    if (covered <= 0.0) discard;
#ifdef ADD
    // 半分の大きさの光を広げる。NPCの外(A = 0)は平均に入れないので、縁のきわが暗くならない
    vec4 light = texture(SourceSampler, texCoord);
    if (light.a <= 0.0) discard;
    fragColor = vec4(light.rgb / light.a * covered, 1.0);
#else
    vec4 shape = texture(ShapeSampler, at);

    vec2 size = vec2(textureSize(ShapeSampler, 0));
    float width = mix(8.0, 140.0, shape.g) * size.y / 1080.0;   // 広がる幅(ピクセル)
    float angle = shape.b * 2.0 * PI;
    float gap = 10.0 * size.y / 1080.0;   // これより細いすき間は、飛び越える

    float sum = 0.0;
    float total = 0.0;
    for (int k = -SPREAD; k <= SPREAD; k++) {
        float a = angle + float(k) * 0.12;
        vec2 dir = vec2(cos(a), -sin(a));
        float weight = 1.0 - abs(float(k)) / float(SPREAD + 1);
        float near = 0.0;   // 縁に近いほど 1
        float previous = 0.0;
        for (int i = 1; i <= STEPS; i++) {
            float t = width * float(i) / float(STEPS);
            if (outside(at + dir * t / size, dir / size, gap)) {
                // 外に出た位置を、前の点との間で詰める(段にならないように)
                float lo = previous;
                float hi = t;
                for (int j = 0; j < 4; j++) {
                    float mid = (lo + hi) * 0.5;
                    if (outside(at + dir * mid / size, dir / size, gap)) hi = mid;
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
#ifdef LOW
    if (f <= 0.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
#else
    if (f <= 0.0) discard;
#endif

    vec3 base = vec3(1.0);
#ifdef COLOR
    vec4 c = texture(ColorSampler, at);
    if (c.a > 0.5) base = c.rgb;
#endif
    // 裾は濃い色、中ほどは設定の色、縁のきわは白寄り
    vec3 glow = mix(base * base, base, smoothstep(0.0, 0.55, f));
    glow = mix(glow, vec3(1.0), smoothstep(0.65, 1.0, f) * 0.6);

    vec3 add = glow * pow(f, 1.3) * shape.r * 1.2;
#ifdef LOW
    fragColor = vec4(min(add, vec3(1.0)), 1.0);
#else
    vec4 src = texture(SourceSampler, texCoord);
    fragColor = vec4(min(src.rgb + add * covered, vec3(1.0)), src.a);
#endif
#endif
}
