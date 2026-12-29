#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライト: NPCの形(装備も含む)の、縁だけを白く光らせる。
// 入力は、NPCの形を、設定の色で塗ったもの。A は、形の中なら 1、外は 0。
// 先細りの量が大きいほど、光の向きから外れた縁が細くなる。ぼかしは、次の rim_blur で、縁の内側をやわらかくする。
// (設定は、RGB の24ビットに詰めてある。下のビットから: 白さ 5、向き 7、範囲 4、ぼかし 4、先細り 4。NpcManager#rimTint と同じ並び)

uniform sampler2D InSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const int STEPS = 16;
const float PI = 3.14159265;

vec2 L;          // 光の向き(テクスチャの座標。y は下向き)
float width;     // 縁のいちばん太いところ(ピクセル)
float taper;     // 先細りの量(0〜2。1 を超えると、辺の途中で消える)

float inside(vec2 uv) {
    return texture(InSampler, uv).a > 0.25 ? 1.0 : 0.0;
}

// p の近くの、n の向きにある形の境目を返す。見つからなければ false
bool border(vec2 p, vec2 n, out vec2 hit) {
    float lo = -6.0;
    float hi = 6.0;
    if (inside(p + n * lo / InSize) < 0.5 || inside(p + n * hi / InSize) > 0.5) return false;
    for (int j = 0; j < 5; j++) {
        float mid = (lo + hi) * 0.5;
        if (inside(p + n * mid / InSize) > 0.5) lo = mid;
        else hi = mid;
    }
    hit = p + n * lo / InSize;
    return true;
}

// p から dir の向きに d ピクセル進んだ所にも、同じ辺が続いているか
bool along(vec2 p, vec2 dir, vec2 n, float d) {
    float tol = max(3.0, d * 0.14);
    vec2 q = p + dir * d / InSize;
    return inside(q - n * tol / InSize) > 0.5 && inside(q + n * tol / InSize) < 0.5;
}

// 辺に沿って、角(辺の終わり)までの長さを返す。歩幅を広げながら探して、最後に詰める(読む回数を少なくするため)
float run(vec2 p, vec2 dir, vec2 n) {
    float good = 0.0;
    float d = 6.0;
    for (int i = 0; i < 30; i++) {
        if (!along(p, dir, n, d)) {
            float lo = good;
            float hi = d;
            for (int j = 0; j < 5; j++) {
                float mid = (lo + hi) * 0.5;
                if (along(p, dir, n, mid)) lo = mid;
                else hi = mid;
            }
            return lo;
        }
        good = d;
        d = min(d * 1.6, d + 24.0);
    }
    return good;
}

// 縁の点 p の太さの割合(0〜1)。光の当たる角で太く、離れる先へ向かって細くなる。
// 光が辺に正面から当たるときは、両端が細くなる。
float tip(vec2 p) {
    vec2 n = vec2(0.0);
    for (int k = 0; k < 8; k++) {
        float a = float(k) * PI * 0.25;
        vec2 d = vec2(cos(a), sin(a));
        n += d * (2.0 - inside(p + d * 3.0 / InSize) - inside(p + d * 7.0 / InSize));
    }
    if (length(n) < 0.01) return 1.0;
    n = normalize(n);
    vec2 t = vec2(-n.y, n.x);
    // 辺の上の2点を取り直して、向きを正確にする(斜めの辺は、ずれると線が乱れる)
    vec2 near = p;
    vec2 far = p;
    vec2 found;
    if (border(p + t * 24.0 / InSize, n, found)) far = found;
    if (border(p - t * 24.0 / InSize, n, found)) near = found;
    vec2 edge = (far - near) * InSize;
    if (length(edge) > 16.0) {
        t = normalize(edge);
        vec2 m = vec2(t.y, -t.x);
        n = dot(m, n) < 0.0 ? -m : m;
    }
    if (dot(t, L) > 0.0) t = -t;   // t は、光から離れる向き
    float b = run(p, t, n);
    float a = run(p, -t, n);
    float total = a + b + 8.0;
    float one = pow((b + 4.0) / total, 0.8);
    float two = min(1.0, 2.0 * (min(a, b) + 4.0) / total);
    return mix(two, one, clamp((abs(dot(t, L)) - 0.05) / 0.25, 0.0, 1.0));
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
    float w = width * mix(1.0, smoothstep(0.15, 0.85, facing), min(taper, 1.0));   // 先細り: 光の向きから外れるほど、細くなる
    if (w < 0.5) return 0.0;

    // 光の向きへ進んで、形の外に出るまでの近さ。近いほど白い
    for (int i = 1; i <= STEPS; i++) {
        float t = w * float(i) / float(STEPS);
        if (inside(uv + L * t / InSize) < 0.5) {
            // 外に出た位置を、前の点との間で詰める(段にならないように)
            float lo = w * float(i - 1) / float(STEPS);
            float hi = t;
            for (int j = 0; j < 4; j++) {
                float mid = (lo + hi) * 0.5;
                if (inside(uv + L * mid / InSize) < 0.5) hi = mid;
                else lo = mid;
            }
            if (taper > 0.0) w *= mix(1.0, tip(uv + L * lo / InSize), taper);
            if (w < 0.5 || lo >= w) return 0.0;
            float v = clamp(1.0 - lo / w, 0.0, 1.0);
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
    float strength = float(bits & 31) / 31.0;
    float angle = float((bits >> 5) & 127) / 127.0 * 2.0 * PI;   // 画面で、右 = 0、上 = 90°
    L = vec2(cos(angle), -sin(angle));
    float scale = InSize.y / 1080.0;
    width = mix(1.0, 16.0, float((bits >> 12) & 15) / 15.0) * scale;
    taper = float((bits >> 20) & 15) / 15.0 * 2.0;

    float rim = rimAt(texCoord);   // ぼかしは、このあとの rim_blur で、かける
    fragColor = vec4(1.0, 1.0, 1.0, rim * strength);
}
