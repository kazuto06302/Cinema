#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DepthSampler;
uniform sampler2D NormalDepthSampler;   // 法線を描いたときの深度
uniform sampler2D ColorSampler;   // 法線を描いた色(NormalBuffer)

layout(std140) uniform LineInfo {
    mat4 InvProj;       // 投影行列の逆行列
    mat4 ToWorld;       // 画面(カメラ)の向き → ワールドの向き
    mat4 Proj;          // 投影行列
    mat4 FromWorld;     // ワールドの向き → 画面(カメラ)の向き
    vec4 Params;        // x: 深度を -1..1 に直すなら 1 / y: 空の深度 / z: 向きの判定(0 深度 / 2 法線を描いた色 / 3 法線を描いた色(シェーダーパック)) / w: 線の数
    vec4 Cursor;        // xy: 読み取る画素の位置(0..1、下が 0)(PICK のとき) / z: 目印を描く点の数(線 + 引きかけの線) / w: 1 = 2点目を選んでいる(いちばん後ろの線の面を光らせる)
    vec4 LineN[16];     // xyz: 面の向き(ワールド) / w: 面の縁までの距離(-u 側)
    vec4 LineU[16];     // xyz: 面の上の横方向 u(v = cross(n, u)) / w: 縁までの距離(+u 側)
    vec4 LineO[16];     // xyz: 面の基準点(カメラからの相対) / w: 縁までの距離(-v 側)
    vec4 LineF[16];     // x: 縁までの距離(+v 側) / y: ぼかし / z: 影の濃さ / w: 光の上げ幅
    vec4 LineA[16];     // xyz: 1点目(縁の上、カメラからの相対)
    vec4 LineB[16];     // xyz: 2点目(面の上、同上)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

vec3 viewPos(vec2 uv, float depth) {
    float z = Params.x > 0.5 ? depth * 2.0 - 1.0 : depth;
    vec4 h = InvProj * vec4(uv * 2.0 - 1.0, z, 1.0);
    return h.xyz / h.w;
}

// 深度から出す向き(シェーダーパックなしで、正確な向きが使えないとき)
vec4 normalAt(vec2 uv, float step) {
    float d0 = textureLod(DepthSampler, uv, 0.0).r;
    if (abs(d0 - Params.y) < 0.000001) return vec4(0.0);
    vec2 texel = step / vec2(textureSize(DepthSampler, 0));
    vec3 p0 = viewPos(uv, d0);
    vec3 pl = viewPos(uv - vec2(texel.x, 0.0), textureLod(DepthSampler, uv - vec2(texel.x, 0.0), 0.0).r);
    vec3 pr = viewPos(uv + vec2(texel.x, 0.0), textureLod(DepthSampler, uv + vec2(texel.x, 0.0), 0.0).r);
    vec3 pd = viewPos(uv - vec2(0.0, texel.y), textureLod(DepthSampler, uv - vec2(0.0, texel.y), 0.0).r);
    vec3 pu = viewPos(uv + vec2(0.0, texel.y), textureLod(DepthSampler, uv + vec2(0.0, texel.y), 0.0).r);
    vec3 dx = abs(pr.z - p0.z) < abs(p0.z - pl.z) ? pr - p0 : p0 - pl;
    vec3 dy = abs(pu.z - p0.z) < abs(p0.z - pd.z) ? pu - p0 : p0 - pd;
    vec3 n = cross(dx, dy);
    if (dot(n, n) < 1e-12) return vec4(0.0);
    n = normalize(n);
    if (dot(n, p0) > 0.0) n = -n;
    return vec4(normalize((ToWorld * vec4(n, 0.0)).xyz), 1.0);
}

vec4 worldNormal(vec2 uv) {
    vec4 n1 = normalAt(uv, 1.0);
    if (n1.w < 0.5) return vec4(0.0);
    vec4 n2 = normalAt(uv, 3.0);
    bool steady = n2.w > 0.5 && dot(n1.xyz, n2.xyz) > 0.9;
    return vec4(n1.xyz, steady ? 1.0 : 0.5);
}

// 法線を描いた色から、面の向き(ワールド)を戻す
vec4 exactNormal(vec2 uv) {
    vec4 t = textureLod(ColorSampler, uv, 0.0);
    if (t.a < 0.5) return vec4(0.0);
    vec3 pn = viewPos(uv, textureLod(NormalDepthSampler, uv, 0.0).r);
    vec3 pm = viewPos(uv, textureLod(DepthSampler, uv, 0.0).r);
    if (Params.z < 2.5 && length(pn) - length(pm) > 0.05 + 0.002 * length(pm)) return vec4(0.0);
    vec3 v = t.rgb * 2.0 - 1.0;
    if (dot(v, v) < 0.25) return vec4(0.0);
    return vec4(normalize(v), 1.0);
}

// 画素の位置(カメラからの相対、ワールドの向き)。法線を描いたときの深度が使えるなら、それを使う
vec3 worldPos(vec2 uv) {
    float d = Params.z > 1.5 ? textureLod(NormalDepthSampler, uv, 0.0).r : textureLod(DepthSampler, uv, 0.0).r;
    return (ToWorld * vec4(viewPos(uv, d), 0.0)).xyz;
}

vec4 pixelNormal(vec2 uv) {
    return int(Params.z + 0.5) >= 2 ? exactNormal(uv) : worldNormal(uv);
}

#ifdef PICK
// 1 つの float を、4 つの 8 ビットに分けて、色として出す(読み出した側で、戻す)
vec4 packFloat(float v) {
    uint u = floatBitsToUint(v);
    return vec4(float(u & 255u), float((u >> 8) & 255u), float((u >> 16) & 255u), float(u >> 24)) / 255.0;
}

// 面の上の横方向(Java 側と同じ決め方でなくてよい。u は、そのまま読み出す)
vec3 frameU(vec3 n) {
    vec3 a = abs(n.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    return normalize(cross(a, n));
}

// 面の上の点 q(カメラからの相対)が、同じ面の上に見えているか
bool onFaceAt(vec3 q, vec3 n, vec3 p0, float tol) {
    vec3 vq = (FromWorld * vec4(q, 0.0)).xyz;
    vec4 c = Proj * vec4(vq, 1.0);
    if (c.w <= 0.0) return false;
    vec2 uv = c.xy / c.w * 0.5 + 0.5;
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) return false;
    vec4 nd = pixelNormal(uv);
    if (nd.w < 0.75 || dot(nd.xyz, n) < 0.9) return false;
    return abs(dot(worldPos(uv) - p0, n)) < tol;
}

// p0 から方向 d(面の上)へ、面の縁までの距離。画面の外・手前の物で隠れた所は、縁として扱う
float edgeDistanceStep(vec3 p0, vec3 n, vec3 d, float tol, float stepLen, int steps) {
    float last = 0.0;
    for (int i = 1; i <= steps; i++) {
        float s = float(i) * stepLen;
        if (!onFaceAt(p0 + d * s, n, p0, tol)) {
            float lo = last, hi = s;
            for (int k = 0; k < 5; k++) {
                float m = 0.5 * (lo + hi);
                if (onFaceAt(p0 + d * m, n, p0, tol)) lo = m; else hi = m;
            }
            return lo;
        }
        last = s;
    }
    return float(steps) * stepLen;
}

float edgeDistance(vec3 p0, vec3 n, vec3 d, float tol) {
    return edgeDistanceStep(p0, n, d, tol, 0.025, 240);
}

// 面の縁に合わせた、面の上の方向 u を出す: 縁までがいちばん近い向き = いちばん近い縁に、直角な向き。
// (面が、面の中で回っていても、縁の向きに合わせられる。縁は、直角に交わる長方形として扱う)
vec3 alignedU(vec3 p, vec3 n, float tol) {
    vec3 a = frameU(n);
    vec3 b = cross(n, a);
    float bestR = 1e9;
    float bestAng = 0.0;
    for (int k = 0; k < 48; k++) {
        float ang = float(k) * (6.2831853 / 48.0);
        float r = edgeDistanceStep(p, n, a * cos(ang) + b * sin(ang), tol, 0.05, 120);
        if (r < bestR) {
            bestR = r;
            bestAng = ang;
        }
    }
    // 細かく探し直す(±7.5度)
    float fineAng = bestAng;
    float fineR = 1e9;
    for (int k = -6; k <= 6; k++) {
        float ang = bestAng + float(k) * 0.02182;
        float r = edgeDistance(p, n, a * cos(ang) + b * sin(ang), tol);
        if (r < fineR - 1e-4) {
            fineR = r;
            fineAng = ang;
        }
    }
    return normalize(a * cos(fineAng) + b * sin(fineAng));
}

void main() {
    // カーソルの周りを探して、いちばん近い、向きが信頼できる画素を使う
    vec2 texel = 1.0 / vec2(textureSize(DepthSampler, 0));
    vec4 best = vec4(0.0);
    vec2 bestUv = Cursor.xy;
    float bestD = 1e9;
    for (int k = 0; k < 25; k++) {
        vec2 off = vec2(float(k % 5 - 2), float(k / 5 - 2));
        vec2 uv = Cursor.xy + off * texel;
        vec4 n = pixelNormal(uv);
        float d = dot(off, off);
        if (n.w > 0.75 && d < bestD) {
            bestD = d;
            best = n;
            bestUv = uv;
        }
    }
    // 0-2: 向き / 3-5: 位置 / 6-8: 横方向 u / 9-12: 縁までの距離(-u, +u, -v, +v)
    int i = int(gl_FragCoord.x);
    float v = 0.0;
    if (best.w > 0.75) {
        vec3 n = best.xyz;
        vec3 p = worldPos(bestUv);
        float tol = 0.05 + 0.002 * length(p);
        if (i < 3) {
            v = n[i];
        } else if (i < 6) {
            v = p[i - 3];
        } else if (i < 9) {
            v = alignedU(p, n, tol)[i - 6];
        } else {
            vec3 u = alignedU(p, n, tol);
            vec3 w = cross(n, u);
            vec3 d = i == 9 ? -u : (i == 10 ? u : (i == 11 ? -w : w));
            v = edgeDistance(p, n, d, tol);
        }
    }
    fragColor = packFloat(v);
}
#else
void main() {
#ifdef MARKER
    // 線を引くモード中の、点の目印(1点目 = オレンジ、2点目 = 水色)。面の向きは見ず、点からの距離だけで丸を描く
    int mc = int(Cursor.z + 0.5);
    if (mc <= 0 || abs(textureLod(DepthSampler, texCoord, 0.0).r - Params.y) < 0.000001) {
        fragColor = vec4(0.0);
        return;
    }
    vec3 pm = worldPos(texCoord);
    float rad = max(0.03, 0.012 * length(pm));   // 遠くても、画面で同じくらいの大きさ
    vec4 outc = vec4(0.0);
    // 2点目を選んでいるとき: 置ける面(1点目と同じ面の、縁の内側)だけを光らせる
    if (Cursor.w > 0.5) {
        int o = mc - 1;
        vec3 n = LineN[o].xyz;
        vec3 u = LineU[o].xyz;
        vec3 r = pm - LineO[o].xyz;
        float s = dot(r, u), t = dot(r, cross(n, u));
        vec4 nd = pixelNormal(texCoord);
        if (nd.w > 0.75 && dot(nd.xyz, n) > 0.97 && abs(dot(r, n)) < 0.03 + 0.0015 * length(pm)
                && s >= -LineN[o].w && s <= LineU[o].w && t >= -LineO[o].w && t <= LineF[o].x) {
            outc = vec4(0.15, 0.85, 1.0, 0.45);
        }
    }
    // 1点目と2点目を結ぶ線
    for (int i = 0; i < 16; i++) {
        if (i >= mc) break;
        if (LineB[i].w < 0.5) continue;
        vec3 sa = LineA[i].xyz;
        vec3 sab = LineB[i].xyz - sa;
        float st = clamp(dot(pm - sa, sab) / max(dot(sab, sab), 1e-8), 0.0, 1.0);
        if (length(pm - (sa + sab * st)) < rad * 0.28) outc = vec4(1.0, 1.0, 1.0, 0.9);
    }
    // 点の丸(線の上に重ねる)
    for (int i = 0; i < 16; i++) {
        if (i >= mc) break;
        for (int e = 0; e < 2; e++) {
            vec4 pt = e == 0 ? LineA[i] : LineB[i];
            if (e == 1 && pt.w < 0.5) continue;   // 2点目が、まだない
            float d = length(pm - pt.xyz);
            if (d < rad) outc = d < rad * 0.6 ? vec4(e == 0 ? vec3(1.0, 0.55, 0.1) : vec3(0.2, 0.8, 1.0), 1.0) : vec4(1.0);
        }
    }
    fragColor = outc;
    return;
#endif
    vec4 nd = pixelNormal(texCoord);
    int count = int(Params.w + 0.5);
    if (nd.w < 0.75 || count <= 0) {
#ifdef BRIGHT
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
#else
        fragColor = vec4(0.0);
#endif
        return;
    }
    vec3 p = worldPos(texCoord);
    float tol = 0.03 + 0.0015 * length(p);   // 面の上とみなす厚み(遠いほど、深度の誤差が大きい)
    float keep = 1.0;   // 影: 残る割合
    float rest = 1.0;   // 光: 上げ幅の、残る割合
    for (int i = 0; i < 16; i++) {
        if (i >= count) break;
        vec3 n = LineN[i].xyz;
        // 向きが同じ面か
        float facing = smoothstep(0.95, 0.985, dot(nd.xyz, n));
        if (facing <= 0.0) continue;
        // 線のある面の上か(面から離れた別の面は、除く)
        float plane = abs(dot(p - LineO[i].xyz, n));
        float onPlane = 1.0 - smoothstep(tol, tol * 2.0, plane);
        if (onPlane <= 0.0) continue;
        // 面の縁の内側か(面の上の座標 s, t)
        vec3 u = LineU[i].xyz;
        vec3 v = cross(n, u);
        vec3 r = p - LineO[i].xyz;
        float s = dot(r, u), t = dot(r, v);
        float m = 0.02;
        if (s < -LineN[i].w - m || s > LineU[i].w + m || t < -LineO[i].w - m || t > LineF[i].x + m) continue;
        // 1点目から2点目の向きに、どこまで進んだか(1点目 = 0、2点目 = 1)。その間の帯だけが範囲
        vec3 a = LineA[i].xyz;
        vec3 ba = LineB[i].xyz - a;
        float w = dot(p - a, ba) / max(dot(ba, ba), 1e-8);
        if (w > 1.0) continue;   // 2点目を通る直角の線より先は、範囲の外(後ろ側は、面の縁まで)
        // 1点目で最も強く、2点目に向かって薄れる(ぼかし = 薄れ始める位置。1 で、1点目からずっと薄れる)
        float blur = max(LineF[i].y, 0.02);
        // 変化の曲線(1点目 = 0 → 線分の長さ分離れる = 1)。前側(2点目に向かって)も、後ろ側も、同じ曲線を使う
        float f = smoothstep(1.0 - blur, 1.0, abs(w));
        float dk = LineF[i].z;   // 影の濃さ
        float gn = LineF[i].w;   // 光の上げ幅
        float k = facing * onPlane;
        if (w < 0.0) {
            // 後ろ側(2点目と反対側): 1点目の濃さから、同じ曲線で、100% まで上がる(線分の長さ分離れた所で 100%、あとは面の縁まで 100%)
            if (dk > 0.0) dk += (1.0 - dk) * f;
            if (gn > 0.0) gn += (1.0 - gn) * f;
        } else {
            k *= 1.0 - f;   // 前側: 1点目の濃さから、2点目に向かって 0 まで薄れる
        }
        keep *= 1.0 - clamp(k * dk, 0.0, 1.0);
        rest *= 1.0 - clamp(k * gn, 0.0, 1.0);
    }
    // 8 ビットの段差(縞)が目立たないように、ごくわずかなノイズを足す
    float dither = (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
#ifdef BRIGHT
    fragColor = vec4(vec3(clamp(1.0 - rest + dither, 0.0, 1.0)), 1.0);
#else
    fragColor = vec4(0.0, 0.0, 0.0, clamp(1.0 - keep + dither, 0.0, 1.0));
#endif
}
#endif
