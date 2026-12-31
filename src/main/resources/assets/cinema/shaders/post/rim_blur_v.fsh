#version 330
#extension GL_ARB_separate_shader_objects : require
#define VERTICAL

// Blurs the rim light in two passes, horizontal (rim_blur_h) and vertical (rim_blur_v), one pixel at a time.
// Skipping pixels would show the edge as several lines.
// Pixels outside of the NPC are left out of the average, so its border does not get darker.
// InSampler: the edge (A) for the horizontal pass, its result for the vertical pass (R = average brightness, G = share inside the shape).
// ShapeSampler: shape of the NPC (A) and the packed settings.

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
    float radius = blur * 14.0 * InSize.y / 1080.0;   // In pixels

#ifdef VERTICAL
    if (shape.a < 0.25) {
        fragColor = vec4(0.0);
        return;
    }
    vec2 delta = vec2(0.0, 1.0 / InSize.y);
#else
    if (shape.a < 0.25) {   // 0 outside of the shape, which the vertical pass then ignores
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
