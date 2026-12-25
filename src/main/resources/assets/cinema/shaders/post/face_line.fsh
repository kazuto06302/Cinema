#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DepthSampler;
uniform sampler2D NormalDepthSampler;   // 法線を描いたときの深度
uniform sampler2D ColorSampler;   // 法線を描いた色(NormalBuffer)

layout(std140) uniform LineInfo {
    mat4 InvProj;       // 投影行列の逆行列
    mat4 ToWorld;       // 画面(カメラ)の向き → ワールドの向き
    vec4 Params;        // x: 深度を -1..1 に直すなら 1 / y: 空の深度 / z: 向きの判定(0 深度 / 2 法線を描いた色 / 3 法線を描いた色(シェーダーパック)) / w: 線の数
    vec4 Cursor;        // xy: 読み取る画素の位置(0..1、下が 0)(PICK のとき)
    vec4 LineN[16];     // xyz: 面の向き(ワールド)
    vec4 LineP[16];     // xyz: 始点(カメラからの相対、ワールドの向き) / w: 太さ
    vec4 LineQ[16];     // xyz: 終点(同上) / w: ぼかし
    vec4 LineL[16];     // x: 影の濃さ / y: 光の上げ幅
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
    float d0 = texture(DepthSampler, uv).r;
    if (abs(d0 - Params.y) < 0.000001) return vec4(0.0);
    vec2 texel = step / vec2(textureSize(DepthSampler, 0));
    vec3 p0 = viewPos(uv, d0);
    vec3 pl = viewPos(uv - vec2(texel.x, 0.0), texture(DepthSampler, uv - vec2(texel.x, 0.0)).r);
    vec3 pr = viewPos(uv + vec2(texel.x, 0.0), texture(DepthSampler, uv + vec2(texel.x, 0.0)).r);
    vec3 pd = viewPos(uv - vec2(0.0, texel.y), texture(DepthSampler, uv - vec2(0.0, texel.y)).r);
    vec3 pu = viewPos(uv + vec2(0.0, texel.y), texture(DepthSampler, uv + vec2(0.0, texel.y)).r);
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
    vec4 t = texture(ColorSampler, uv);
    if (t.a < 0.5) return vec4(0.0);
    vec3 pn = viewPos(uv, texture(NormalDepthSampler, uv).r);
    vec3 pm = viewPos(uv, texture(DepthSampler, uv).r);
    if (Params.z < 2.5 && length(pn) - length(pm) > 0.05 + 0.002 * length(pm)) return vec4(0.0);
    vec3 v = t.rgb * 2.0 - 1.0;
    if (dot(v, v) < 0.25) return vec4(0.0);
    return vec4(normalize(v), 1.0);
}

// 画素の位置(カメラからの相対、ワールドの向き)。法線を描いたときの深度が使えるなら、それを使う
vec3 worldPos(vec2 uv) {
    float d = Params.z > 1.5 ? texture(NormalDepthSampler, uv).r : texture(DepthSampler, uv).r;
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
    int i = int(gl_FragCoord.x);
    float v = 0.0;
    if (best.w > 0.75) {
        vec3 p = worldPos(bestUv);
        float comps[6] = float[6](best.x, best.y, best.z, p.x, p.y, p.z);
        v = comps[clamp(i, 0, 5)];
    }
    fragColor = packFloat(v);
}
#else
void main() {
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
    float tol = 0.05 + 0.002 * length(p);   // 面の上とみなす厚み(遠いほど、深度の誤差が大きい)
    float keep = 1.0;   // 影: 残る割合
    float rest = 1.0;   // 光: 上げ幅の、残る割合
    for (int i = 0; i < 16; i++) {
        if (i >= count) break;
        // 向きが同じ面か
        float facing = smoothstep(0.90, 0.97, dot(nd.xyz, LineN[i].xyz));
        if (facing <= 0.0) continue;
        // 線のある面の上か(面から離れた別の面は、除く)
        float plane = abs(dot(p - LineP[i].xyz, LineN[i].xyz));
        float onPlane = 1.0 - smoothstep(tol, tol * 2.0, plane);
        if (onPlane <= 0.0) continue;
        // 線(始点から終点まで)からの距離
        vec3 a = LineP[i].xyz;
        vec3 ba = LineQ[i].xyz - a;
        float t = clamp(dot(p - a, ba) / max(dot(ba, ba), 1e-8), 0.0, 1.0);
        float dist = length(p - (a + ba * t));
        float halfW = max(LineP[i].w * 0.5, 0.001);
        float blur = LineQ[i].w;
        float k = (1.0 - smoothstep(halfW * (1.0 - blur), halfW * (1.0 + blur) + 0.0001, dist)) * facing * onPlane;
        keep *= 1.0 - k * LineL[i].x;
        rest *= 1.0 - k * LineL[i].y;
    }
#ifdef BRIGHT
    fragColor = vec4(vec3(1.0 - rest), 1.0);
#else
    fragColor = vec4(0.0, 0.0, 0.0, 1.0 - keep);
#endif
}
#endif
