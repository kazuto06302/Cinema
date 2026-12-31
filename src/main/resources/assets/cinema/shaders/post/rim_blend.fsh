#version 330
#extension GL_ARB_separate_shader_objects : require

// Draws the rim light onto the main screen, except where something in front hides the NPC.
// RimSampler: the rim (A = strength). NpcDepthSampler: depth of only the NPCs. MainDepthSampler: depth of the main screen.

uniform sampler2D RimSampler;
uniform sampler2D NpcDepthSampler;
uniform sampler2D MainDepthSampler;
#ifdef COLOR
uniform sampler2D ColorSampler;   // Shape of the NPCs in the color of their rim
#endif

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// One sample within a screen pixel, since RimSampler can be twice as large as the screen
vec4 rimAt(vec2 uv) {
    vec4 c = texture(RimSampler, uv);
    if (c.a <= 0.0) return vec4(0.0);
    float nd = texture(NpcDepthSampler, uv).r;
    float md = texture(MainDepthSampler, texCoord).r;
#ifdef REVERSE
    // Closer means a larger depth. Without a depth for the NPC (0), it is unknown whether it is hidden, so draw it
    bool hidden = nd > 0.0 && md > nd + max(nd * 0.004, 0.000001);
#else
    bool hidden = nd < 1.0 && md < nd - 0.0001;
#endif
    vec3 rgb = c.rgb;
#ifdef COLOR
    vec4 k = texture(ColorSampler, uv);
    if (k.a > 0.5) rgb = k.rgb;
#endif
    return hidden ? vec4(0.0) : vec4(rgb, c.a);
}

void main() {
    // Average 4 samples for smooth edges, with colors weighted by their alpha
    vec2 q = 0.25 / vec2(textureSize(MainDepthSampler, 0));
    vec3 rgb = vec3(0.0);
    float alpha = 0.0;
    for (int i = 0; i < 4; i++) {
        vec4 s = rimAt(texCoord + q * vec2((i & 1) == 0 ? -1.0 : 1.0, i < 2 ? -1.0 : 1.0));
        rgb += s.rgb * s.a;
        alpha += s.a;
    }
    fragColor = alpha > 0.0 ? vec4(rgb / alpha, alpha * 0.25) : vec4(0.0);
}
