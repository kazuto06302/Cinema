#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D SourceSampler;     // ぼかす元(1回目: 画面のコピー / 2回目: 横にぼかしたもの)
uniform sampler2D OriginalSampler;   // ぼかす前の画面

layout(std140) uniform BlurInfo {
    vec4 Area;   // x: 左端 / y: なじませる幅 / z: 効き具合 / w: 暗くする割合
    vec4 Step;   // xy: 1回ずらす量 / z: 2回目(仕上げ)なら 1
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    if (texCoord.x < Area.x) discard;   // 帯の外は、触らない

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
