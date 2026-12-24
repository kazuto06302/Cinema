#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SourceSampler;   // 調整する前の画面の色(コピー)

layout(std140) uniform GradeInfo {
    vec4 Grade;   // x: 明るさ(色にかける倍率) / y: 彩度(色味にかける倍率) / z: 輝度(明暗の成分に足す量) / w: 色相(ラジアン)
    vec4 Counts;  // トーンカーブの点の数: x = RGB(全体) / y = R / z = G / w = B
    vec4 Pts[64]; // トーンカーブの点(チャンネルごとに 16 個。xy = 入力, 出力。入力の小さい順)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// チャンネル c(0 = RGB, 1 = R, 2 = G, 3 = B)のトーンカーブ(折れ線)を、x に当てた値
float curve(int c, float x) {
    int n = int(Counts[c] + 0.5);
    if (n < 2) return x;
    vec2 p0 = Pts[c * 16].xy;
    if (x <= p0.x) return p0.y;
    for (int i = 1; i < 16; i++) {
        if (i >= n) break;
        vec2 p1 = Pts[c * 16 + i].xy;
        if (x <= p1.x) return mix(p0.y, p1.y, (x - p0.x) / max(p1.x - p0.x, 0.00001));
        p0 = p1;
    }
    return p0.y;
}

void main() {
    vec4 src = texture(SourceSampler, texCoord);
    vec3 c = src.rgb;

    // 明暗の成分(Y)と、色味の成分(I, Q)に分ける(YIQ)
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float i = dot(c, vec3(0.596, -0.274, -0.322));
    float q = dot(c, vec3(0.211, -0.523, 0.312));

    // 色相: 色味を回す / 彩度: 色味の大きさを変える
    float cs = cos(Grade.w);
    float sn = sin(Grade.w);
    float i2 = (i * cs - q * sn) * Grade.y;
    float q2 = (i * sn + q * cs) * Grade.y;

    // 輝度: 明暗の成分だけに足す(色味は、そのまま)
    float y2 = y + Grade.z;

    vec3 rgb = vec3(
        y2 + 0.956 * i2 + 0.621 * q2,
        y2 - 0.272 * i2 - 0.647 * q2,
        y2 - 1.106 * i2 + 1.703 * q2);

    // 明るさ: 色全体の倍率
    rgb *= Grade.x;

    rgb = clamp(rgb, 0.0, 1.0);

    // トーンカーブ: 先に R・G・B それぞれ、そのあと RGB(全体)
    rgb = vec3(curve(0, curve(1, rgb.r)), curve(0, curve(2, rgb.g)), curve(0, curve(3, rgb.b)));

    fragColor = vec4(clamp(rgb, 0.0, 1.0), src.a);
}
