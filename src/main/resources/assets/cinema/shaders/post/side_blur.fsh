#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SourceSampler;     // First pass: a copy of the screen, second pass: the horizontal result
uniform sampler2D OriginalSampler;   // The screen before blurring

layout(std140) uniform BlurInfo {
    vec4 Area;   // x: left edge / y: width of the soft edge / z: strength / w: how much to darken
    vec4 Step;   // xy: offset per sample / z: 1 = second pass
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    if (texCoord.x < Area.x) discard;   // Leave the rest of the screen alone

    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int i = -12; i <= 12; i++) {
        float weight = exp(-float(i * i) / 72.0);
        sum += texture(SourceSampler, texCoord + Step.xy * float(i)).rgb * weight;
        total += weight;
    }
    vec3 blurred = sum / total;

    if (Step.z < 0.5) {
        fragColor = vec4(blurred, 1.0);
        return;
    }
    float mask = smoothstep(Area.x, Area.x + Area.y, texCoord.x) * Area.z;
    vec4 src = texture(OriginalSampler, texCoord);
    fragColor = vec4(mix(src.rgb, blurred * (1.0 - Area.w), mask), src.a);
}
