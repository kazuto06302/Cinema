#version 330
#extension GL_ARB_separate_shader_objects : require
#define VERTICAL

// リムライトのぼかし。横(rim_blur_h)→縦(rim_blur_v)の2回に分けて、1ピクセル刻みで、なめらかにぼかす。
// まばらな点だけを重ねると、縁の写しが何本もの線に見えるので、間を飛ばさない。
// NPCの形の外は、平均に入れない(輪郭のきわが、暗くならないように)。
// InSampler: 横は、ぼかす前の縁(A)。縦は、横の結果(R = 明るさの平均、G = 形の中の割合)。
// ShapeSampler: NPCの形(A)と、設定を詰めた色。

uniform sampler2D InSampler;
uniform sampler2D ShapeSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 shape = texture(ShapeSampler, texCoord);
    int bits = (int(shape.r * 255.0 + 0.5) << 16) | (int(shape.g * 255.0 + 0.5) << 8) | int(shape.b * 255.0 + 0.5);
    float blur = float((bits >> 16) & 15) / 15.0;
    float radius = blur * 14.0 * InSize.y / 1080.0;   // ぼかす半径(ピクセル)

#ifdef VERTICAL
    if (shape.a < 0.25) {
        fragColor = vec4(0.0);
        return;
    }
    vec2 delta = vec2(0.0, 1.0 / InSize.y);
#else
    if (shape.a < 0.25) {   // 形の外は、0(縦では、割合 0 なので、数えられない)
        fragColor = vec4(0.0);
        return;
    }
    vec2 delta = vec2(1.0 / InSize.x, 0.0);
#endif

    int count = int(ceil(radius));
    float sigma = max(radius * 0.5, 0.5);
    float sum = 0.0;
    float weights = 0.0;
    float total = 0.0;
    for (int i = -count; i <= count; i++) {
        float w = exp(-float(i * i) / (2.0 * sigma * sigma));
        vec2 uv = texCoord + delta * float(i);
        total += w;
#ifdef VERTICAL
        vec4 v = texture(InSampler, uv);
        sum += v.r * v.g * w;
        weights += v.g * w;
#else
        if (texture(ShapeSampler, uv).a > 0.25) {
            sum += texture(InSampler, uv).a * w;
            weights += w;
        }
#endif
    }
    float mean = weights > 0.0 ? sum / weights : 0.0;
#ifdef VERTICAL
    fragColor = vec4(1.0, 1.0, 1.0, mean);
#else
    fragColor = vec4(mean, weights / total, 0.0, 1.0);
#endif
}
