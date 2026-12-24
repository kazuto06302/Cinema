#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SourceSampler;   // 調整する前の画面の色(コピー)

layout(std140) uniform GradeInfo {
    vec4 Grade;   // x: 明るさ(色にかける倍率) / y: 彩度(色味にかける倍率) / z: 輝度(明暗の成分に足す量) / w: 色相(ラジアン)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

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

    fragColor = vec4(clamp(rgb, 0.0, 1.0), src.a);
}
