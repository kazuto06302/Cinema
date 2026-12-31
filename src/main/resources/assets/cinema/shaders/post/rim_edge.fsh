#version 330
#extension GL_ARB_separate_shader_objects : require

// Rim light: brightens only the edges of the NPC, including its equipment.
// The input is the shape of the NPC with its settings as color. A is 1 inside and 0 outside.
// With more taper, edges facing away from the light get thinner. rim_blur softens the inner side afterwards.
// Settings in the 24 bits of RGB, from the lowest: strength 5, angle 7, range 4, blur 4, taper 4. Same layout as NpcManager#rimTint.

uniform sampler2D InSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const int STEPS = 16;
const float PI = 3.14159265;

vec2 L;          // Direction of the light in texture coordinates, y points down
float width;     // Largest width of the edge in pixels
float taper;     // 0 to 2. Above 1 it fades out along the edge

float inside(vec2 uv) {
    return texture(InSampler, uv).a > 0.25 ? 1.0 : 0.0;
}

// Finds the border of the shape near p in the direction n. Returns false if there is none
bool border(vec2 p, vec2 n, out vec2 hit) {
    float lo = -6.0;
    float hi = 6.0;
    if (inside(p + n * lo / InSize) < 0.5 || inside(p + n * hi / InSize) > 0.5) return false;
    for (int j = 0; j < 5; j++) {
        float mid = (lo + hi) * 0.5;
        if (inside(p + n * mid / InSize) > 0.5) lo = mid;
        else hi = mid;
    }
    hit = p + n * lo / InSize;
    return true;
}

// Whether the same edge continues d pixels from p in the direction dir
bool along(vec2 p, vec2 dir, vec2 n, float d) {
    float tol = max(3.0, d * 0.14);
    vec2 q = p + dir * d / InSize;
    return inside(q - n * tol / InSize) > 0.5 && inside(q + n * tol / InSize) < 0.5;
}

// Length along the edge up to its corner. Grows the steps and refines at the end, to save texture reads
float run(vec2 p, vec2 dir, vec2 n) {
    float good = 0.0;
    float d = 6.0;
    for (int i = 0; i < 30; i++) {
        if (!along(p, dir, n, d)) {
            float lo = good;
            float hi = d;
            for (int j = 0; j < 5; j++) {
                float mid = (lo + hi) * 0.5;
                if (along(p, dir, n, mid)) lo = mid;
                else hi = mid;
            }
            return lo;
        }
        good = d;
        d = min(d * 1.6, d + 24.0);
    }
    return good;
}

// Relative width (0 to 1) at the edge point p. Thick at the corner facing the light and thinner away from it.
// If the light hits the edge head-on, both ends get thinner.
float tip(vec2 p) {
    vec2 n = vec2(0.0);
    for (int k = 0; k < 8; k++) {
        float a = float(k) * PI * 0.25;
        vec2 d = vec2(cos(a), sin(a));
        n += d * (2.0 - inside(p + d * 3.0 / InSize) - inside(p + d * 7.0 / InSize));
    }
    if (length(n) < 0.01) return 1.0;
    n = normalize(n);
    vec2 t = vec2(-n.y, n.x);
    // Take two more points on the edge for an exact direction, or slanted edges would look rough
    vec2 near = p;
    vec2 far = p;
    vec2 found;
    if (border(p + t * 24.0 / InSize, n, found)) far = found;
    if (border(p - t * 24.0 / InSize, n, found)) near = found;
    vec2 edge = (far - near) * InSize;
    if (length(edge) > 16.0) {
        t = normalize(edge);
        vec2 m = vec2(t.y, -t.x);
        n = dot(m, n) < 0.0 ? -m : m;
    }
    if (dot(t, L) > 0.0) t = -t;   // Away from the light
    float b = run(p, t, n);
    float a = run(p, -t, n);
    float total = a + b + 8.0;
    float one = pow((b + 4.0) / total, 0.8);
    float two = min(1.0, 2.0 * (min(a, b) + 4.0) / total);
    return mix(two, one, clamp((abs(dot(t, L)) - 0.05) / 0.25, 0.0, 1.0));
}

// Brightness of the edge at this position, 0 to 1
float rimAt(vec2 uv) {
    if (inside(uv) < 0.5) return 0.0;

    // Outward direction: the sum of the directions that are outside
    float r = width * 0.6 + 2.0;
    vec2 outward = vec2(0.0);
    for (int k = 0; k < 8; k++) {
        float a = float(k) * PI * 0.25;
        vec2 d = vec2(cos(a), sin(a));
        outward += d * (1.0 - inside(uv + d * r / InSize));
    }
    float len = length(outward);
    if (len < 0.01) return 0.0;
    float facing = dot(outward / len, L);
    float w = width * mix(1.0, smoothstep(0.15, 0.85, facing), min(taper, 1.0));   // Thinner the more it faces away from the light
    if (w < 0.5) return 0.0;

    // Walk toward the light until leaving the shape. Closer to the edge is brighter
    for (int i = 1; i <= STEPS; i++) {
        float t = w * float(i) / float(STEPS);
        if (inside(uv + L * t / InSize) < 0.5) {
            // Refine the exit point between the last two steps, to avoid banding
            float lo = w * float(i - 1) / float(STEPS);
            float hi = t;
            for (int j = 0; j < 4; j++) {
                float mid = (lo + hi) * 0.5;
                if (inside(uv + L * mid / InSize) < 0.5) hi = mid;
                else lo = mid;
            }
            if (taper > 0.0) w *= mix(1.0, tip(uv + L * lo / InSize), taper);
            if (w < 0.5 || lo >= w) return 0.0;
            float v = clamp(1.0 - lo / w, 0.0, 1.0);
            return v * v * (3.0 - 2.0 * v);
        }
    }
    return 0.0;
}

void main() {
    vec4 c = texture(InSampler, texCoord);
    if (c.a < 0.25) {
        fragColor = vec4(0.0);
        return;
    }
    int bits = (int(c.r * 255.0 + 0.5) << 16) | (int(c.g * 255.0 + 0.5) << 8) | int(c.b * 255.0 + 0.5);
    float strength = float(bits & 31) / 31.0;
    float angle = float((bits >> 5) & 127) / 127.0 * 2.0 * PI;   // On the screen: right = 0, up = 90 degrees
    L = vec2(cos(angle), -sin(angle));
    float scale = InSize.y / 1080.0;
    width = mix(1.0, 16.0, float((bits >> 12) & 15) / 15.0) * scale;
    taper = float((bits >> 20) & 15) / 15.0 * 2.0;

    float rim = rimAt(texCoord);   // rim_blur blurs it afterwards
    fragColor = vec4(1.0, 1.0, 1.0, rim * strength);
}
