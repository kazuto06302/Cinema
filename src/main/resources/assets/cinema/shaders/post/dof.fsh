#version 330
#extension GL_ARB_separate_shader_objects : require

// 背景ぼかし(被写界深度)。ピントの距離から離れた所ほど、大きくぼかす。

uniform sampler2D SourceSampler;   // ぼかす前の色
uniform sampler2D DepthSampler;    // 深度(手前が 1、遠くが 0)

uniform sampler2D MaskSampler;     // cut: NPCだけの色と、アルファ

layout(std140) uniform DofInfo {
    vec4 Focus;   // x: ピントの距離(ブロック) / y: くっきり見える幅(前後) / z: ぼけの最大半径(px) / w: far
    vec4 Screen;  // xy: カメラの映像の1画素の大きさ / z: near / w: 0 = ふつう、1 = 型の中の色だけ、2 = 型そのもの
    vec4 Quality; // x: 色を拾う数 / y: 1 = 型の縁の1画素を削る
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const float GOLDEN = 2.39996323;

float dist(vec2 uv) {
    float d = texture(DepthSampler, uv).r;
    float n = Screen.z;
    float f = Focus.w;
    return n * f / (d * (f - n) + n);
}

// その距離の点の、ぼけの半径(px)
float blurSize(float t, float focus) {
    float e = max(abs(t - focus) - Focus.y, 0.0);
    return clamp(e / t * 1.5, 0.0, 1.0) * Focus.z;
}

// ぼかす元の値。cut では、型の外を 0 にする(型の縁の1画素は、背景と混ざっているので削る)。
// 型は、NPCだけの色(アルファを掛けた値)と、アルファ。透けている画素の色は、背景が混ざっていない、型の色を使う
vec3 value(vec2 uv) {
    if (Screen.w < 0.5) return texture(SourceSampler, uv).rgb;
    vec2 p = 1.0 / vec2(textureSize(MaskSampler, 0));
    vec4 m = texture(MaskSampler, uv);
    float around = min(min(texture(MaskSampler, uv + vec2(p.x, 0.0)).a, texture(MaskSampler, uv - vec2(p.x, 0.0)).a),
                       min(texture(MaskSampler, uv + vec2(0.0, p.y)).a, texture(MaskSampler, uv - vec2(0.0, p.y)).a));
    if (m.a <= 0.0 || around <= 0.0 && Quality.y > 0.5) return vec3(0.0);
    if (Screen.w > 1.5) return vec3(m.a);
    return m.a < 0.999 ? m.rgb : texture(SourceSampler, uv).rgb;
}

void main() {
    float focus = Focus.x;
    vec4 src = texture(SourceSampler, texCoord);
    float centerDist = dist(texCoord);
    float centerSize = blurSize(centerDist, focus);
    vec3 sum = value(texCoord);
    float total = 1.0;
    int samples = int(Quality.x + 0.5);
    for (int i = 1; i < samples; i++) {
        float r = sqrt(float(i) / Quality.x) * Focus.z;
        float a = float(i) * GOLDEN;
        vec2 uv = texCoord + vec2(cos(a), sin(a)) * r * Screen.xy;
        vec3 c = value(uv);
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
