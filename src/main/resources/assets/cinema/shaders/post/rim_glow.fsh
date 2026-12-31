#version 330
#extension GL_ARB_separate_shader_objects : require

// The glow of the rim light: adds a wide, soft light from the edges facing the light inward.
// ShapeSampler: shape of the NPC (A) with its settings as color (R = strength, G = width, B = angle).
// LOW: for the preview, writes only the light at half size (A = 1 inside the NPC). ADD: enlarges it and adds it to the screen.
// SourceSampler: the screen before adding, or the result of LOW for ADD. The two depths tell where something hides the NPC.

uniform sampler2D ShapeSampler;
#ifndef LOW
uniform sampler2D SourceSampler;
#endif
uniform sampler2D NpcDepthSampler;
uniform sampler2D MainDepthSampler;
#ifdef COLOR
uniform sampler2D ColorSampler;   // Shape of the NPCs in the color of their rim
#endif

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;
const int STEPS = 32;
const int SPREAD = 5;   // Average this many directions on both sides, so the edge does not repeat as lines

// Whether it left the shape. Thin gaps, such as between parts, do not count, or light would spray out of them
bool outside(vec2 uv, vec2 step, float gap) {
    return texture(ShapeSampler, uv).a < 0.25 && texture(ShapeSampler, uv + step * gap).a < 0.25;
}

bool visible(vec2 uv) {
    vec4 s = texture(ShapeSampler, uv);
    if (s.a < 0.25 || s.r <= 0.0) return false;
    float nd = texture(NpcDepthSampler, uv).r;
    float md = texture(MainDepthSampler, uv).r;
#ifdef REVERSE
    return !(nd > 0.0 && md > nd + max(nd * 0.004, 0.000001));
#else
    return !(nd < 1.0 && md < nd - 0.0001);
#endif
}

void main() {
    // Smooth edges: weight by how many of 4 samples in the pixel are inside and not hidden
    vec2 q = 0.25 / vec2(textureSize(MainDepthSampler, 0));
#ifdef LOW
    q *= 2.0;   // The target has half the size
#endif
    vec2 at = vec2(0.0);
    float covered = 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 uv = texCoord + q * vec2((i & 1) == 0 ? -1.0 : 1.0, i < 2 ? -1.0 : 1.0);
        if (visible(uv)) {
            at = uv;
            covered += 0.25;
        }
    }
    if (covered <= 0.0) discard;
#ifdef ADD
    // Enlarge the light. Pixels outside of the NPC (A = 0) are left out of the average, so its border does not get darker
    vec4 light = texture(SourceSampler, texCoord);
    if (light.a <= 0.0) discard;
    fragColor = vec4(light.rgb / light.a * covered, 1.0);
#else
    vec4 shape = texture(ShapeSampler, at);

    vec2 size = vec2(textureSize(ShapeSampler, 0));
    float width = mix(8.0, 140.0, shape.g) * size.y / 1080.0;   // In pixels
    float angle = shape.b * 2.0 * PI;
    float gap = 10.0 * size.y / 1080.0;   // Thinner gaps are skipped

    float sum = 0.0;
    float total = 0.0;
    for (int k = -SPREAD; k <= SPREAD; k++) {
        float a = angle + float(k) * 0.12;
        vec2 dir = vec2(cos(a), -sin(a));
        float weight = 1.0 - abs(float(k)) / float(SPREAD + 1);
        float near = 0.0;   // 1 at the edge
        float previous = 0.0;
        for (int i = 1; i <= STEPS; i++) {
            float t = width * float(i) / float(STEPS);
            if (outside(at + dir * t / size, dir / size, gap)) {
                // Refine the exit point between the last two steps, to avoid banding
                float lo = previous;
                float hi = t;
                for (int j = 0; j < 4; j++) {
                    float mid = (lo + hi) * 0.5;
                    if (outside(at + dir * mid / size, dir / size, gap)) hi = mid;
                    else lo = mid;
                }
                near = 1.0 - hi / width;
                break;
            }
            previous = t;
        }
        sum += near * weight;
        total += weight;
    }
    float f = sum / total;
#ifdef LOW
    if (f <= 0.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }
#else
    if (f <= 0.0) discard;
#endif

    vec3 base = vec3(1.0);
#ifdef COLOR
    vec4 c = texture(ColorSampler, at);
    if (c.a > 0.5) base = c.rgb;
#endif
    // Darker at the far end, the chosen color in the middle, and close to white at the edge
    vec3 glow = mix(base * base, base, smoothstep(0.0, 0.55, f));
    glow = mix(glow, vec3(1.0), smoothstep(0.65, 1.0, f) * 0.6);

    vec3 add = glow * pow(f, 1.3) * shape.r * 1.2;
#ifdef LOW
    fragColor = vec4(min(add, vec3(1.0)), 1.0);
#else
    vec4 src = texture(SourceSampler, texCoord);
    fragColor = vec4(min(src.rgb + add * covered, vec3(1.0)), src.a);
#endif
#endif
}
