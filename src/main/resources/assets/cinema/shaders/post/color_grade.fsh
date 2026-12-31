#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SourceSampler;   // The image before grading (a copy)

layout(std140) uniform GradeInfo {
    vec4 Grade;   // x: factor for the color / y: factor for the chroma / z: added to the luma / w: hue in radians
    vec4 Counts;  // Number of points of the tone curves: x = RGB / y = R / z = G / w = B
    vec4 Pts[64]; // Points of the tone curves, 16 per channel. xy = input, output, sorted by input
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// Applies the tone curve of channel c (0 = RGB, 1 = R, 2 = G, 3 = B) to x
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

    // Split into luma (Y) and chroma (I, Q)
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    float i = dot(c, vec3(0.596, -0.274, -0.322));
    float q = dot(c, vec3(0.211, -0.523, 0.312));

    // Hue rotates the chroma, saturation scales it
    float cs = cos(Grade.w);
    float sn = sin(Grade.w);
    float i2 = (i * cs - q * sn) * Grade.y;
    float q2 = (i * sn + q * cs) * Grade.y;

    // Luminance is only added to the luma
    float y2 = y + Grade.z;

    vec3 rgb = vec3(
        y2 + 0.956 * i2 + 0.621 * q2,
        y2 - 0.272 * i2 - 0.647 * q2,
        y2 - 1.106 * i2 + 1.703 * q2);

    rgb *= Grade.x;

    rgb = clamp(rgb, 0.0, 1.0);

    // Tone curves: R, G and B first, then RGB
    rgb = vec3(curve(0, curve(1, rgb.r)), curve(0, curve(2, rgb.g)), curve(0, curve(3, rgb.b)));

    fragColor = vec4(clamp(rgb, 0.0, 1.0), src.a);
}
