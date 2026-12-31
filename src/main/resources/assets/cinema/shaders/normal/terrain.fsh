#version 330
#extension GL_ARB_separate_shader_objects : require

// Outputs the direction of the face (world) as direction * 0.5 + 0.5, from the derivatives of the position.

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec3 worldPos;

layout(location = 0) out vec4 fragColor;

void main() {
#ifdef ALPHA_CUTOUT
    if (texture(Sampler0, texCoord0).a < ALPHA_CUTOUT) {
        discard;
    }
#endif
    vec3 n = cross(dFdx(worldPos), dFdy(worldPos));
    if (dot(n, n) < 1e-14) {
        discard;
    }
    n = normalize(n);
    if (dot(n, worldPos) > 0.0) {
        n = -n;   // Toward the camera
    }
    fragColor = vec4(n * 0.5 + 0.5, 1.0);
}
