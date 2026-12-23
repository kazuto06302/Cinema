#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 0) in vec3 vertexNormal;
layout(location = 1) in vec2 texCoord0;

layout(location = 0) out vec4 fragColor;

void main() {
    if (texture(Sampler0, texCoord0).a < 0.1) {
        discard;
    }
    if (dot(vertexNormal, vertexNormal) < 1e-8) {
        discard;
    }
    fragColor = vec4(normalize(vertexNormal) * 0.5 + 0.5, 1.0);
}
