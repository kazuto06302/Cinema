#version 330
#extension GL_ARB_separate_shader_objects : require

// 背景ぼかし(被写界深度)。ピントの距離から離れた所ほど、大きくぼかす。

uniform sampler2D SourceSampler;   // ぼかす前の色
uniform sampler2D DepthSampler;    // 深度

layout(std140) uniform DofInfo {
    vec4 Focus;   // x: ピントの距離(ブロック) / y: くっきり見える幅(前後) / z: ぼけの最大半径(px) / w: far
    vec4 Screen;  // xy: カメラの映像の1画素の大きさ / z: near / w: 深度の向き(1 = 手前が 1、0 = 手前が 0)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const int SAMPLES = 96;
const float GOLDEN = 2.39996323;

float dist(vec2 uv) {
    float d = texture(DepthSampler, uv).r;
    if (Screen.w < 0.5) d = 1.0 - d;   // 手前が 1 の向きにそろえる
    float n = Screen.z;
    float f = Focus.w;
    return n * f / (d * (f - n) + n);
}

// その距離の点の、ぼけの半径(px)
float blurSize(float t, float focus) {
    float e = max(abs(t - focus) - Focus.y, 0.0);
    return clamp(e / t * 1.5, 0.0, 1.0) * Focus.z;
}

void main() {
    float focus = Focus.x;
    vec4 src = texture(SourceSampler, texCoord);
    float centerDist = dist(texCoord);
    float centerSize = blurSize(centerDist, focus);
    vec3 sum = src.rgb;
    float total = 1.0;
    for (int i = 1; i < SAMPLES; i++) {
        float r = sqrt(float(i) / float(SAMPLES)) * Focus.z;
        float a = float(i) * GOLDEN;
        vec2 uv = texCoord + vec2(cos(a), sin(a)) * r * Screen.xy;
        vec3 c = texture(SourceSampler, uv).rgb;
        float t = dist(uv);
        float size = blurSize(t, focus);
        // 奥の色は、手前のくっきりした物へ、にじませない
        if (t > centerDist) size = clamp(size, 0.0, centerSize * 2.0);
        float m = smoothstep(r - 0.5, r + 0.5, size);
        sum += mix(sum / total, c, m);
        total += 1.0;
    }
    fragColor = vec4(sum / total, src.a);
}
