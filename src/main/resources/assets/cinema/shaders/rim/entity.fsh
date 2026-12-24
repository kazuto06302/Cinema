#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 0) in vec3 viewNormal;
layout(location = 1) in vec2 texCoord0;
layout(location = 2) in vec4 params;
layout(location = 3) in vec3 viewPos;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 tex = texture(Sampler0, texCoord0);
    if (tex.a < 0.1) discard;

    float strength = params.r;               // 白さ
    float range = params.g;                  // 範囲(輪郭から、どこまで入るか)
    float angle = params.b * 6.2831853;      // 向き(画面で、右 = 0、上 = 90°)

    vec3 n = normalize(viewNormal);
    vec3 v = normalize(-viewPos);
    float edge = 1.0 - clamp(dot(n, v), 0.0, 1.0);   // 正面 = 0、輪郭 = 1
    float w = mix(0.1, 1.0, range);
    float rim = smoothstep(1.0 - w, 1.0 - w * 0.6, edge);

    vec2 side = n.xy;
    float len = length(side);
    float facing = len > 1e-4 ? dot(side / len, vec2(cos(angle), sin(angle))) : 0.0;
    float mask = smoothstep(0.2, 0.8, facing);

    fragColor = vec4(vec3(strength * rim * mask), 1.0);
}
