#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DepthSampler;

layout(std140) uniform FaceInfo {
    mat4 InvProj;       // 投影行列の逆行列
    mat4 ToWorld;       // 画面(カメラ)の向き → ワールドの向き
    vec4 Params;        // x: 深度を -1..1 に直すなら 1 / y: 空の深度
    vec4 Alpha[7];      // 26方向ぶんの黒の濃さ。番号 c = (x+1)*9 + (y+1)*3 + (z+1)(x: 東が +、y: 上が +、z: 南が +)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

vec3 viewPos(vec2 uv, float depth) {
    float z = Params.x > 0.5 ? depth * 2.0 - 1.0 : depth;
    vec4 h = InvProj * vec4(uv * 2.0 - 1.0, z, 1.0);
    return h.xyz / h.w;
}

void main() {
    float d0 = texture(DepthSampler, texCoord).r;
    if (abs(d0 - Params.y) < 0.000001) {   // 空は、重ねない
        fragColor = vec4(0.0);
        return;
    }

    vec2 texel = 1.0 / vec2(textureSize(DepthSampler, 0));
    vec3 p0 = viewPos(texCoord, d0);
    vec3 pl = viewPos(texCoord - vec2(texel.x, 0.0), texture(DepthSampler, texCoord - vec2(texel.x, 0.0)).r);
    vec3 pr = viewPos(texCoord + vec2(texel.x, 0.0), texture(DepthSampler, texCoord + vec2(texel.x, 0.0)).r);
    vec3 pd = viewPos(texCoord - vec2(0.0, texel.y), texture(DepthSampler, texCoord - vec2(0.0, texel.y)).r);
    vec3 pu = viewPos(texCoord + vec2(0.0, texel.y), texture(DepthSampler, texCoord + vec2(0.0, texel.y)).r);

    // 段差をまたがないように、奥行きの差が小さい側の隣を使う
    vec3 dx = abs(pr.z - p0.z) < abs(p0.z - pl.z) ? pr - p0 : p0 - pl;
    vec3 dy = abs(pu.z - p0.z) < abs(p0.z - pd.z) ? pu - p0 : p0 - pd;
    vec3 n = cross(dx, dy);
    if (dot(n, n) < 1e-12) {
        fragColor = vec4(0.0);
        return;
    }
    n = normalize(n);
    if (dot(n, p0) > 0.0) n = -n;   // カメラの側を向ける

    vec3 w = normalize((ToWorld * vec4(n, 0.0)).xyz);

    // NMS が描く6つの向き(東西・上下・南北)のうち、近い向きの濃さを混ぜる(軸にぴったりなら、その面だけ)
    // 番号 c = (x+1)*9 + (y+1)*3 + (z+1): 東 22、西 4、上 16、下 10、南 14、北 12
    vec3 weight = pow(abs(w), vec3(6.0));
    weight /= (weight.x + weight.y + weight.z);
    float ax = w.x > 0.0 ? Alpha[5][2] : Alpha[1][0];
    float ay = w.y > 0.0 ? Alpha[4][0] : Alpha[2][2];
    float az = w.z > 0.0 ? Alpha[3][2] : Alpha[3][0];
    float alpha = weight.x * ax + weight.y * ay + weight.z * az;

    fragColor = vec4(0.0, 0.0, 0.0, alpha);
}
