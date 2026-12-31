#version 330
#extension GL_ARB_separate_shader_objects : require

// Depth of field. Blurs more the further something is from the focus distance.

uniform sampler2D SourceSampler;   // Before blurring
uniform sampler2D DepthSampler;    // 1 = near, 0 = far

uniform sampler2D MaskSampler;     // cut: only the NPC, with alpha

layout(std140) uniform DofInfo {
    vec4 Focus;   // x: focus distance in blocks / y: depth of the sharp area on both sides / z: largest blur radius in pixels / w: far
    vec4 Screen;  // xy: size of one pixel of the camera image / z: near / w: 0 = normal, 1 = only colors inside the mask, 2 = the mask itself
    vec4 Quality; // x: number of samples / y: 1 = remove one pixel at the edge of the mask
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

// Blur radius in pixels at this distance
float blurSize(float t, float focus) {
    float e = max(abs(t - focus) - Focus.y, 0.0);
    return clamp(e / t * 1.5, 0.0, 1.0) * Focus.z;
}

// The value to blur. With cut it is 0 outside of the mask, without the outermost pixel, which is mixed with the background.
// Translucent pixels use the color of the mask (multiplied with alpha), which has no background in it.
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
        // Keep colors from the back from bleeding over sharp things in front
        if (t > centerDist) size = clamp(size, 0.0, centerSize * 2.0);
        float m = smoothstep(r - 0.5, r + 0.5, size);
        sum += mix(sum / total, c, m);
        total += 1.0;
    }
    fragColor = vec4(sum / total, src.a);
}
