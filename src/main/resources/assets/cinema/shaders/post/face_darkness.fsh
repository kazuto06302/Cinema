#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DepthSampler;
uniform sampler2D NormalDepthSampler;   // 法線を描いたときの深度
uniform sampler2D ColorSampler;   // 法線を描いた色(NormalBuffer)

layout(std140) uniform FaceInfo {
    mat4 InvProj;       // 投影行列の逆行列
    mat4 ToWorld;       // 画面(カメラ)の向き → ワールドの向き
    vec4 Params;        // x: 深度を -1..1 に直すなら 1 / y: 空の深度 / z: 向きの判定(0 深度 / 2 法線を描いた色 / 3 法線を描いた色(シェーダーパック)) / w: ルールの数
    vec4 Rules[32];      // 黒のルール。xyz: 向き(ワールド、長さ1) / w: 黒の濃さ
    vec4 Cursor;        // xy: カーソルの位置(0..1、下が 0) / z: 同じ向きと見なす角の cos / w: ぼかした外側の角の cos
    vec4 Highlight;     // rgb: 光らせる色 / a: 濃さ(0 なら光らせない)
    vec4 Gain[32];       // ルールごとの明るさの上げ幅(x。0..1)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

vec3 viewPos(vec2 uv, float depth) {
    float z = Params.x > 0.5 ? depth * 2.0 - 1.0 : depth;
    vec4 h = InvProj * vec4(uv * 2.0 - 1.0, z, 1.0);
    return h.xyz / h.w;
}

// その画素の面の向き(ワールド)を、隣の画素(step 個はなれた所)との差から出す。xyz: 向き / w: 1 なら有効、0 なら空か、向きが出せない
vec4 normalAt(vec2 uv, float step) {
    float d0 = texture(DepthSampler, uv).r;
    if (abs(d0 - Params.y) < 0.000001) return vec4(0.0);   // 空

    vec2 texel = step / vec2(textureSize(DepthSampler, 0));
    vec3 p0 = viewPos(uv, d0);
    vec3 pl = viewPos(uv - vec2(texel.x, 0.0), texture(DepthSampler, uv - vec2(texel.x, 0.0)).r);
    vec3 pr = viewPos(uv + vec2(texel.x, 0.0), texture(DepthSampler, uv + vec2(texel.x, 0.0)).r);
    vec3 pd = viewPos(uv - vec2(0.0, texel.y), texture(DepthSampler, uv - vec2(0.0, texel.y)).r);
    vec3 pu = viewPos(uv + vec2(0.0, texel.y), texture(DepthSampler, uv + vec2(0.0, texel.y)).r);

    // 段差をまたがないように、奥行きの差が小さい側の隣を使う
    vec3 dx = abs(pr.z - p0.z) < abs(p0.z - pl.z) ? pr - p0 : p0 - pl;
    vec3 dy = abs(pu.z - p0.z) < abs(p0.z - pd.z) ? pu - p0 : p0 - pd;
    vec3 n = cross(dx, dy);
    if (dot(n, n) < 1e-12) return vec4(0.0);
    n = normalize(n);
    if (dot(n, p0) > 0.0) n = -n;   // カメラの側を向ける

    return vec4(normalize((ToWorld * vec4(n, 0.0)).xyz), 1.0);
}

// 画素の面の向き。w: 1 = 信頼できる / 0.5 = 向きは出たが、縁や細い部品で乱れている / 0 = 空か、出せない
// 1画素はなれた所と、3画素はなれた所で、向きが食い違うとき(段差・細い部品・深度の粒)は、乱れていると見なす
vec4 worldNormal(vec2 uv) {
    vec4 n1 = normalAt(uv, 1.0);
    if (n1.w < 0.5) return vec4(0.0);
    vec4 n2 = normalAt(uv, 3.0);   // 幅が 6 画素より細い面は、向きが食い違うので、光らせない
    bool steady = n2.w > 0.5 && dot(n1.xyz, n2.xyz) > 0.9;
    return vec4(n1.xyz, steady ? 1.0 : 0.5);
}

// 法線を描いた色(NormalBuffer)から、面の向き(ワールド)を戻す。アルファが 0 の所は、何も描かれていない(空・描かれなかった物)
vec4 exactNormal(vec2 uv) {
    vec4 t = texture(ColorSampler, uv);
    if (t.a < 0.5) return vec4(0.0);
    // 法線に入っていない物(手、エンティティの一部、半透明など)が手前にあるなら、その後ろの向きは使わない
    vec3 pn = viewPos(uv, texture(NormalDepthSampler, uv).r);
    vec3 pm = viewPos(uv, texture(DepthSampler, uv).r);
    if (Params.z < 2.5 && length(pn) - length(pm) > 0.05 + 0.002 * length(pm)) return vec4(0.0);   // シェーダーパック(3)では、画面の深度が使えないので、判定しない
    vec3 v = t.rgb * 2.0 - 1.0;
    if (dot(v, v) < 0.25) return vec4(0.0);
    return vec4(normalize(v), 1.0);
}

void main() {
    int mode = int(Params.z + 0.5);
    vec4 nd = mode >= 2 ? exactNormal(texCoord) : worldNormal(texCoord);   // 画素の面の向き

#ifdef BRIGHT
    // 明るくする描画: 向きが近いルールごとの上げ幅を重ねて、出す(ブレンドで、元の色に (1 + 上げ幅) をかける)
    float gain = 0.0;
    int n = int(Params.w + 0.5);
    if (n > 0 && nd.w > 0.25) {
        float rest = 1.0;
        for (int i = 0; i < 32; i++) {
            if (i >= n) break;
            float k = smoothstep(Cursor.w, Cursor.z, dot(nd.xyz, Rules[i].xyz)) * Gain[i].x;
            rest *= 1.0 - k;
        }
        gain = 1.0 - rest;
    }
    fragColor = vec4(vec3(gain), 1.0);
    return;
#endif

    // 黒のルール: 向きが近いルールごとに、濃さを重ねる(境目は、許容角度の外側へ、薄くなる)
    float dark = 0.0;
    int count = int(Params.w + 0.5);
    if (count > 0 && nd.w > 0.25) {
        float keep = 1.0;
        for (int i = 0; i < 32; i++) {
            if (i >= count) break;
            float k = smoothstep(Cursor.w, Cursor.z, dot(nd.xyz, Rules[i].xyz)) * Rules[i].w;
            keep *= 1.0 - k;
        }
        dark = 1.0 - keep;
    }

    // 面の選択: カーソルの下の面と、同じ向きの画素を光らせる(向きは、深度から出すか、法線を描いた色から戻す)
    float glow = 0.0;
    if (Highlight.a > 0.0) {
        vec4 hf = nd;
        if (hf.w > 0.75) {   // 乱れている画素は、光らせない(点々の元)
            vec4 nc = mode >= 2 ? exactNormal(Cursor.xy) : worldNormal(Cursor.xy);
            if (nc.w > 0.75) {
                vec3 c = nc.xyz;
                vec3 ac = abs(c);
                float m = max(ac.x, max(ac.y, ac.z));
                if (m > cos(radians(8.0))) {   // 軸に近いときは、軸にぴったり揃える
                    c = ac.x == m ? vec3(sign(c.x), 0.0, 0.0) : ac.y == m ? vec3(0.0, sign(c.y), 0.0) : vec3(0.0, 0.0, sign(c.z));
                }
                glow = smoothstep(Cursor.w, Cursor.z, dot(hf.xyz, c)) * Highlight.a;
            }
        }
    }

    // 黒(dark)の上に、光らせる色(glow)を重ねる
    float a = glow + dark * (1.0 - glow);
    vec3 rgb = a > 0.0 ? Highlight.rgb * glow / a : vec3(0.0);
    fragColor = vec4(rgb, a);
}
