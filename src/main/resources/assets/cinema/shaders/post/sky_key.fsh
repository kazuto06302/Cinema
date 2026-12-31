#version 330
#extension GL_ARB_separate_shader_objects : require

// A solid or custom sky. Draws the image (1x1 for a solid color) where the finished frame of a shader pack is empty.

uniform sampler2D DepthSampler;   // Depth right after the level (1 = near, 0 = nothing)
uniform sampler2D ImageSampler;   // Sky image
uniform sampler2D GlassSampler;        // Only translucent things such as glass and faded NPCs, as color multiplied with alpha. Only used if Light.y is 1
uniform sampler2D GlassDepthSampler;   // Depth of opaque things. Sky where it still has the clear value, which is 0, or 1 with a shader pack because Iris reverses the depth
uniform sampler2D GlassCoverSampler;   // Depth of translucent faces

layout(std140) uniform SkyKeyInfo {
    vec4 Rect;    // Place of the image: xy = center, zw = half size, on a screen from -1 to 1
    vec4 Light;   // x: brightness / y: 1 = also behind glass
};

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
    vec4 glass = vec4(0.0);
    bool through = Light.y > 0.5 && glassOverSky(texCoord);
    if (through) glass = texture(GlassSampler, texCoord);
    if (glass.a > 0.995) discard;   // Opaque, such as normal skins, so keep the color of the pack
    if (!through && texture(DepthSampler, texCoord).r > 0.0) discard;
    vec2 p = (texCoord * 2.0 - 1.0 - Rect.xy) / Rect.zw;
    if (abs(p.x) > 1.0 || abs(p.y) > 1.0) discard;   // Keep the sky of the pack outside of the image
    vec4 c = texture(ImageSampler, vec2(p.x * 0.5 + 0.5, 0.5 - p.y * 0.5));
    fragColor = vec4(glass.rgb + c.rgb * Light.x * (1.0 - glass.a), c.a);   // Only the sky if there is no glass
}
