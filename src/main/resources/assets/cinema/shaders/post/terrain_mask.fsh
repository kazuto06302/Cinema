#version 330
#extension GL_ARB_separate_shader_objects : require

// The mask for the terrain image of cut: opaque where there is terrain, transparent where nothing was drawn.
// For glass and so on in front of the sky, outputs only the color of the glass (not multiplied with alpha) and its alpha.

uniform sampler2D DepthSampler;        // Depth right after the level (1 = near, 0 = nothing)
uniform sampler2D GlassSampler;        // Only translucent things, as color multiplied with alpha (GlassLayer)
uniform sampler2D GlassDepthSampler;   // Depth of opaque things. Sky where it still has the clear value, which is 0, or 1 with a shader pack because Iris reverses the depth
uniform sampler2D GlassCoverSampler;   // Depth of translucent faces

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

bool cleared(float d) {
    return d <= 0.0 || d >= 1.0;
}

// Something translucent in front of the sky, including the clear part of glass
bool glassOverSky(vec2 uv) {
    return cleared(texture(GlassDepthSampler, uv).r) && !cleared(texture(GlassCoverSampler, uv).r);
}

void main() {
    vec4 glass = texture(GlassSampler, texCoord);
    if (glassOverSky(texCoord) && glass.a <= 0.995) {   // Opaque pixels are treated like any opaque thing
        fragColor = glass.a > 0.0 ? vec4(min(glass.rgb / glass.a, 1.0), glass.a) : vec4(0.0);
        return;
    }
    fragColor = texture(DepthSampler, texCoord).r > 0.0 ? vec4(1.0) : vec4(0.0);
}
