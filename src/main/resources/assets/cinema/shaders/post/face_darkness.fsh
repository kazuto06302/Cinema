#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DepthSampler;
uniform sampler2D NormalDepthSampler;   // Depth drawn with the normals
uniform sampler2D ColorSampler;   // The drawn normals (NormalBuffer)

layout(std140) uniform FaceInfo {
    mat4 InvProj;       // Inverse projection
    mat4 ToWorld;       // View direction to world direction
    vec4 Params;        // x: 1 = depth is remapped from -1..1 / y: depth of the sky / z: direction from 0 = depth, 2 = normals, 3 = normals with a shader pack / w: number of rules
    vec4 Rules[32];      // xyz: direction in the world, length 1 / w: strength of the black
    vec4 Cursor;        // xy: cursor (0 to 1, 0 = bottom) / z: cos of the tolerance / w: cos of the outer edge of the soft border
    vec4 Highlight;     // rgb: highlight color / a: strength, 0 = off
    vec4 Gain[32];       // x: gain of each rule, 0 to 1
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

vec3 viewPos(vec2 uv, float depth) {
    float z = Params.x > 0.5 ? depth * 2.0 - 1.0 : depth;
    vec4 h = InvProj * vec4(uv * 2.0 - 1.0, z, 1.0);
    return h.xyz / h.w;
}

// Direction of the face (world) from the difference to pixels that are step pixels away. w: 1 = valid, 0 = sky or unknown
vec4 normalAt(vec2 uv, float step) {
    float d0 = texture(DepthSampler, uv).r;
    if (abs(d0 - Params.y) < 0.000001) return vec4(0.0);   // Sky

    vec2 texel = step / vec2(textureSize(DepthSampler, 0));
    vec3 p0 = viewPos(uv, d0);
    vec3 pl = viewPos(uv - vec2(texel.x, 0.0), texture(DepthSampler, uv - vec2(texel.x, 0.0)).r);
    vec3 pr = viewPos(uv + vec2(texel.x, 0.0), texture(DepthSampler, uv + vec2(texel.x, 0.0)).r);
    vec3 pd = viewPos(uv - vec2(0.0, texel.y), texture(DepthSampler, uv - vec2(0.0, texel.y)).r);
    vec3 pu = viewPos(uv + vec2(0.0, texel.y), texture(DepthSampler, uv + vec2(0.0, texel.y)).r);

    // Use the neighbor with the smaller difference in depth, to avoid crossing an edge
    vec3 dx = abs(pr.z - p0.z) < abs(p0.z - pl.z) ? pr - p0 : p0 - pl;
    vec3 dy = abs(pu.z - p0.z) < abs(p0.z - pd.z) ? pu - p0 : p0 - pd;
    vec3 n = cross(dx, dy);
    if (dot(n, n) < 1e-12) return vec4(0.0);
    n = normalize(n);
    if (dot(n, p0) > 0.0) n = -n;   // Toward the camera

    return vec4(normalize((ToWorld * vec4(n, 0.0)).xyz), 1.0);
}

// w: 1 = reliable / 0.5 = unreliable, near edges and on thin parts / 0 = sky or unknown
// It is unreliable if the directions at 1 and 3 pixels differ
vec4 worldNormal(vec2 uv) {
    vec4 n1 = normalAt(uv, 1.0);
    if (n1.w < 0.5) return vec4(0.0);
    vec4 n2 = normalAt(uv, 3.0);   // Faces thinner than 6 pixels fail this check and are not highlighted
    bool steady = n2.w > 0.5 && dot(n1.xyz, n2.xyz) > 0.9;
    return vec4(n1.xyz, steady ? 1.0 : 0.5);
}

// Direction (world) from the drawn normals. Nothing was drawn where alpha is 0
vec4 exactNormal(vec2 uv) {
    vec4 t = texture(ColorSampler, uv);
    if (t.a < 0.5) return vec4(0.0);
    // If something without normals is in front, such as the hand, ignore the face behind it
    vec3 pn = viewPos(uv, texture(NormalDepthSampler, uv).r);
    vec3 pm = viewPos(uv, texture(DepthSampler, uv).r);
    if (Params.z < 2.5 && length(pn) - length(pm) > 0.05 + 0.002 * length(pm)) return vec4(0.0);   // With a shader pack (3) the screen depth cannot be used, so skip this check
    vec3 v = t.rgb * 2.0 - 1.0;
    if (dot(v, v) < 0.25) return vec4(0.0);
    return vec4(normalize(v), 1.0);
}

void main() {
    int mode = int(Params.z + 0.5);
    vec4 nd = mode >= 2 ? exactNormal(texCoord) : worldNormal(texCoord);

#ifdef BRIGHT
    // Brightening: combine the gains of all matching rules. Blending multiplies the color with 1 + gain
    float gain = 0.0;
    int n = int(Params.w + 0.5);
    if (n > 0 && nd.w > 0.25) {
        float rest = 1.0;
        for (int i = 0; i < 32; i++) {
            if (i >= n) break;
            float k = smoothstep(Cursor.w, Cursor.z, dot(nd.xyz, Rules[i].xyz)) * Gain[i].x;
            rest *= 1.0 - k;
        }
        gain = 1.0 - rest;
    }
    fragColor = vec4(vec3(gain), 1.0);
    return;
#endif

    // Darkening: combine all matching rules, fading out beyond the tolerance
    float dark = 0.0;
    int count = int(Params.w + 0.5);
    if (count > 0 && nd.w > 0.25) {
        float keep = 1.0;
        for (int i = 0; i < 32; i++) {
            if (i >= count) break;
            float k = smoothstep(Cursor.w, Cursor.z, dot(nd.xyz, Rules[i].xyz)) * Rules[i].w;
            keep *= 1.0 - k;
        }
        dark = 1.0 - keep;
    }

    // Selection: highlight everything with the same direction as the face below the cursor
    float glow = 0.0;
    if (Highlight.a > 0.0) {
        vec4 hf = nd;
        if (hf.w > 0.75) {   // Unreliable pixels would show up as dots
            vec4 nc = mode >= 2 ? exactNormal(Cursor.xy) : worldNormal(Cursor.xy);
            if (nc.w > 0.75) {
                vec3 c = nc.xyz;
                vec3 ac = abs(c);
                float m = max(ac.x, max(ac.y, ac.z));
                if (m > cos(radians(8.0))) {   // Snap to an axis that is close
                    c = ac.x == m ? vec3(sign(c.x), 0.0, 0.0) : ac.y == m ? vec3(0.0, sign(c.y), 0.0) : vec3(0.0, 0.0, sign(c.z));
                }
                glow = smoothstep(Cursor.w, Cursor.z, dot(hf.xyz, c)) * Highlight.a;
            }
        }
    }

    // Put the highlight on top of the black
    float a = glow + dark * (1.0 - glow);
    vec3 rgb = a > 0.0 ? Highlight.rgb * glow / a : vec3(0.0);
    fragColor = vec4(rgb, a);
}
