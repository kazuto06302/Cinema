#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DepthSampler;
uniform sampler2D NormalDepthSampler;   // Depth drawn with the normals
uniform sampler2D ColorSampler;   // The drawn normals (NormalBuffer)

layout(std140) uniform LineInfo {
    mat4 InvProj;       // Inverse projection
    mat4 ToWorld;       // View direction to world direction
    mat4 Proj;          // Projection
    mat4 FromWorld;     // World direction to view direction
    vec4 Params;        // x: 1 = depth is remapped from -1..1 / y: depth of the sky / z: direction from 0 = depth, 2 = normals, 3 = normals with a shader pack / w: number of lines
    vec4 Cursor;        // xy: pixel to read (0 to 1, 0 = bottom), for PICK / z: number of lines with markers, including the unfinished one / w: 1 = choosing the second point, highlights the face of the last line
    vec4 LineN[16];     // xyz: direction of the face (world) / w: distance to the edge at -u
    vec4 LineU[16];     // xyz: horizontal axis u of the face, v = cross(n, u) / w: distance to the edge at +u
    vec4 LineO[16];     // xyz: origin of the face, relative to the camera / w: distance to the edge at -v
    vec4 LineF[16];     // x: distance to the edge at +v / y: blur / z: strength of the shadow / w: gain of the light
    vec4 LineA[16];     // xyz: first point, on an edge, relative to the camera
    vec4 LineB[16];     // xyz: second point, on the face, relative to the camera
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

vec3 viewPos(vec2 uv, float depth) {
    float z = Params.x > 0.5 ? depth * 2.0 - 1.0 : depth;
    vec4 h = InvProj * vec4(uv * 2.0 - 1.0, z, 1.0);
    return h.xyz / h.w;
}

// Direction from the depth, if the normals are not available
vec4 normalAt(vec2 uv, float step) {
    float d0 = textureLod(DepthSampler, uv, 0.0).r;
    if (abs(d0 - Params.y) < 0.000001) return vec4(0.0);
    vec2 texel = step / vec2(textureSize(DepthSampler, 0));
    vec3 p0 = viewPos(uv, d0);
    vec3 pl = viewPos(uv - vec2(texel.x, 0.0), textureLod(DepthSampler, uv - vec2(texel.x, 0.0), 0.0).r);
    vec3 pr = viewPos(uv + vec2(texel.x, 0.0), textureLod(DepthSampler, uv + vec2(texel.x, 0.0), 0.0).r);
    vec3 pd = viewPos(uv - vec2(0.0, texel.y), textureLod(DepthSampler, uv - vec2(0.0, texel.y), 0.0).r);
    vec3 pu = viewPos(uv + vec2(0.0, texel.y), textureLod(DepthSampler, uv + vec2(0.0, texel.y), 0.0).r);
    vec3 dx = abs(pr.z - p0.z) < abs(p0.z - pl.z) ? pr - p0 : p0 - pl;
    vec3 dy = abs(pu.z - p0.z) < abs(p0.z - pd.z) ? pu - p0 : p0 - pd;
    vec3 n = cross(dx, dy);
    if (dot(n, n) < 1e-12) return vec4(0.0);
    n = normalize(n);
    if (dot(n, p0) > 0.0) n = -n;
    return vec4(normalize((ToWorld * vec4(n, 0.0)).xyz), 1.0);
}

vec4 worldNormal(vec2 uv) {
    vec4 n1 = normalAt(uv, 1.0);
    if (n1.w < 0.5) return vec4(0.0);
    vec4 n2 = normalAt(uv, 3.0);
    bool steady = n2.w > 0.5 && dot(n1.xyz, n2.xyz) > 0.9;
    return vec4(n1.xyz, steady ? 1.0 : 0.5);
}

// Direction (world) from the drawn normals
vec4 exactNormal(vec2 uv) {
    vec4 t = textureLod(ColorSampler, uv, 0.0);
    if (t.a < 0.5) return vec4(0.0);
    vec3 pn = viewPos(uv, textureLod(NormalDepthSampler, uv, 0.0).r);
    vec3 pm = viewPos(uv, textureLod(DepthSampler, uv, 0.0).r);
    if (Params.z < 2.5 && length(pn) - length(pm) > 0.05 + 0.002 * length(pm)) return vec4(0.0);
    vec3 v = t.rgb * 2.0 - 1.0;
    if (dot(v, v) < 0.25) return vec4(0.0);
    return vec4(normalize(v), 1.0);
}

// Position of the pixel relative to the camera, with the world axes. Uses the depth drawn with the normals if there is one
vec3 worldPos(vec2 uv) {
    float d = Params.z > 1.5 ? textureLod(NormalDepthSampler, uv, 0.0).r : textureLod(DepthSampler, uv, 0.0).r;
    return (ToWorld * vec4(viewPos(uv, d), 0.0)).xyz;
}

vec4 pixelNormal(vec2 uv) {
    return int(Params.z + 0.5) >= 2 ? exactNormal(uv) : worldNormal(uv);
}

#ifdef PICK
// Splits a float into 4 bytes to output it as a color
vec4 packFloat(float v) {
    uint u = floatBitsToUint(v);
    return vec4(float(u & 255u), float((u >> 8) & 255u), float((u >> 16) & 255u), float(u >> 24)) / 255.0;
}

// Horizontal axis of the face. The Java side reads u back, so it does not have to compute the same one
vec3 frameU(vec3 n) {
    vec3 a = abs(n.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    return normalize(cross(a, n));
}

// Whether the point q (relative to the camera) is visible on the same face
bool onFaceAt(vec3 q, vec3 n, vec3 p0, float tol) {
    vec3 vq = (FromWorld * vec4(q, 0.0)).xyz;
    vec4 c = Proj * vec4(vq, 1.0);
    if (c.w <= 0.0) return false;
    vec2 uv = c.xy / c.w * 0.5 + 0.5;
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) return false;
    vec4 nd = pixelNormal(uv);
    if (nd.w < 0.75 || dot(nd.xyz, n) < 0.9) return false;
    return abs(dot(worldPos(uv) - p0, n)) < tol;
}

// Distance from p0 to the edge of the face in the direction d. The screen border and things in front count as edges
float edgeDistanceStep(vec3 p0, vec3 n, vec3 d, float tol, float stepLen, int steps) {
    float last = 0.0;
    for (int i = 1; i <= steps; i++) {
        float s = float(i) * stepLen;
        if (!onFaceAt(p0 + d * s, n, p0, tol)) {
            float lo = last, hi = s;
            for (int k = 0; k < 5; k++) {
                float m = 0.5 * (lo + hi);
                if (onFaceAt(p0 + d * m, n, p0, tol)) lo = m; else hi = m;
            }
            return lo;
        }
        last = s;
    }
    return float(steps) * stepLen;
}

float edgeDistance(vec3 p0, vec3 n, vec3 d, float tol) {
    return edgeDistanceStep(p0, n, d, tol, 0.025, 240);
}

// Aligns u with the edges of the face: the direction with the closest edge is perpendicular to that edge.
// Also works for rotated faces. Faces are treated as rectangles.
vec3 alignedU(vec3 p, vec3 n, float tol) {
    vec3 a = frameU(n);
    vec3 b = cross(n, a);
    float bestR = 1e9;
    float bestAng = 0.0;
    for (int k = 0; k < 48; k++) {
        float ang = float(k) * (6.2831853 / 48.0);
        float r = edgeDistanceStep(p, n, a * cos(ang) + b * sin(ang), tol, 0.05, 120);
        if (r < bestR) {
            bestR = r;
            bestAng = ang;
        }
    }
    // Search again in finer steps (+-7.5 degrees)
    float fineAng = bestAng;
    float fineR = 1e9;
    for (int k = -6; k <= 6; k++) {
        float ang = bestAng + float(k) * 0.02182;
        float r = edgeDistance(p, n, a * cos(ang) + b * sin(ang), tol);
        if (r < fineR - 1e-4) {
            fineR = r;
            fineAng = ang;
        }
    }
    return normalize(a * cos(fineAng) + b * sin(fineAng));
}

void main() {
    // Use the closest pixel around the cursor with a reliable direction
    vec2 texel = 1.0 / vec2(textureSize(DepthSampler, 0));
    vec4 best = vec4(0.0);
    vec2 bestUv = Cursor.xy;
    float bestD = 1e9;
    for (int k = 0; k < 25; k++) {
        vec2 off = vec2(float(k % 5 - 2), float(k / 5 - 2));
        vec2 uv = Cursor.xy + off * texel;
        vec4 n = pixelNormal(uv);
        float d = dot(off, off);
        if (n.w > 0.75 && d < bestD) {
            bestD = d;
            best = n;
            bestUv = uv;
        }
    }
    // 0-2: direction / 3-5: position / 6-8: u axis / 9-12: distance to the edges at -u, +u, -v, +v
    int i = int(gl_FragCoord.x);
    float v = 0.0;
    if (best.w > 0.75) {
        vec3 n = best.xyz;
        vec3 p = worldPos(bestUv);
        float tol = 0.05 + 0.002 * length(p);
        if (i < 3) {
            v = n[i];
        } else if (i < 6) {
            v = p[i - 3];
        } else if (i < 9) {
            v = alignedU(p, n, tol)[i - 6];
        } else {
            vec3 u = alignedU(p, n, tol);
            vec3 w = cross(n, u);
            vec3 d = i == 9 ? -u : (i == 10 ? u : (i == 11 ? -w : w));
            v = edgeDistance(p, n, d, tol);
        }
    }
    fragColor = packFloat(v);
}
#else
void main() {
#ifdef MARKER
    // Markers while drawing lines (first point orange, second light blue). Only the distance to the point matters, not the face
    int mc = int(Cursor.z + 0.5);
    if (mc <= 0 || abs(textureLod(DepthSampler, texCoord, 0.0).r - Params.y) < 0.000001) {
        fragColor = vec4(0.0);
        return;
    }
    vec3 pm = worldPos(texCoord);
    float rad = max(0.03, 0.012 * length(pm));   // About the same size on the screen at any distance
    vec4 outc = vec4(0.0);
    // While choosing the second point, highlight only the face it can be placed on
    if (Cursor.w > 0.5) {
        int o = mc - 1;
        vec3 n = LineN[o].xyz;
        vec3 u = LineU[o].xyz;
        vec3 r = pm - LineO[o].xyz;
        float s = dot(r, u), t = dot(r, cross(n, u));
        vec4 nd = pixelNormal(texCoord);
        if (nd.w > 0.75 && dot(nd.xyz, n) > 0.97 && abs(dot(r, n)) < 0.03 + 0.0015 * length(pm)
                && s >= -LineN[o].w && s <= LineU[o].w && t >= -LineO[o].w && t <= LineF[o].x) {
            outc = vec4(0.15, 0.85, 1.0, 0.45);
        }
    }
    // Line between the two points
    for (int i = 0; i < 16; i++) {
        if (i >= mc) break;
        if (LineB[i].w < 0.5) continue;
        vec3 sa = LineA[i].xyz;
        vec3 sab = LineB[i].xyz - sa;
        float st = clamp(dot(pm - sa, sab) / max(dot(sab, sab), 1e-8), 0.0, 1.0);
        if (length(pm - (sa + sab * st)) < rad * 0.28) outc = vec4(1.0, 1.0, 1.0, 0.9);
    }
    // Circles, on top of the line
    for (int i = 0; i < 16; i++) {
        if (i >= mc) break;
        for (int e = 0; e < 2; e++) {
            vec4 pt = e == 0 ? LineA[i] : LineB[i];
            if (e == 1 && pt.w < 0.5) continue;   // No second point yet
            float d = length(pm - pt.xyz);
            if (d < rad) outc = d < rad * 0.6 ? vec4(e == 0 ? vec3(1.0, 0.55, 0.1) : vec3(0.2, 0.8, 1.0), 1.0) : vec4(1.0);
        }
    }
    fragColor = outc;
    return;
#endif
    vec4 nd = pixelNormal(texCoord);
    int count = int(Params.w + 0.5);
    if (nd.w < 0.75 || count <= 0) {
#ifdef BRIGHT
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
#else
        fragColor = vec4(0.0);
#endif
        return;
    }
    vec3 p = worldPos(texCoord);
    float tol = 0.03 + 0.0015 * length(p);   // Thickness that counts as on the face. Depth is less precise far away
    float keep = 1.0;   // Shadow: how much of the color remains
    float rest = 1.0;   // Light: how much of the gain remains
    for (int i = 0; i < 16; i++) {
        if (i >= count) break;
        vec3 n = LineN[i].xyz;
        // Same direction
        float facing = smoothstep(0.95, 0.985, dot(nd.xyz, n));
        if (facing <= 0.0) continue;
        // On the face, and not on a parallel one
        float plane = abs(dot(p - LineO[i].xyz, n));
        float onPlane = 1.0 - smoothstep(tol, tol * 2.0, plane);
        if (onPlane <= 0.0) continue;
        // Within the edges, with s and t on the face
        vec3 u = LineU[i].xyz;
        vec3 v = cross(n, u);
        vec3 r = p - LineO[i].xyz;
        float s = dot(r, u), t = dot(r, v);
        float m = 0.02;
        if (s < -LineN[i].w - m || s > LineU[i].w + m || t < -LineO[i].w - m || t > LineF[i].x + m) continue;
        // Progress from the first point (0) to the second (1). Only the band between them is covered
        vec3 a = LineA[i].xyz;
        vec3 ba = LineB[i].xyz - a;
        float w = dot(p - a, ba) / max(dot(ba, ba), 1e-8);
        if (w > 1.0) continue;   // Ends at the second point. On the other side it reaches the edge of the face
        // Strongest at the first point, fading toward the second. The blur sets where the fading starts, with 1 = right at the first point
        float blur = max(LineF[i].y, 0.02);
        // The curve, from 0 at the first point to 1 at the length of the line. Used on both sides
        float f = smoothstep(1.0 - blur, 1.0, abs(w));
        float dk = LineF[i].z;
        float gn = LineF[i].w;
        float k = facing * onPlane;
        if (w < 0.0) {
            // Behind the first point: rises from its strength to 100 % over the length of the line, and stays there up to the edge
            if (dk > 0.0) dk += (1.0 - dk) * f;
            if (gn > 0.0) gn += (1.0 - gn) * f;
        } else {
            k *= 1.0 - f;   // In front of it: fades to 0 at the second point
        }
        keep *= 1.0 - clamp(k * dk, 0.0, 1.0);
        rest *= 1.0 - clamp(k * gn, 0.0, 1.0);
    }
    // A little noise hides the banding of 8-bit colors
    float dither = (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
#ifdef BRIGHT
    fragColor = vec4(vec3(clamp(1.0 - rest + dither, 0.0, 1.0)), 1.0);
#else
    fragColor = vec4(0.0, 0.0, 0.0, clamp(1.0 - keep + dither, 0.0, 1.0));
#endif
}
#endif
