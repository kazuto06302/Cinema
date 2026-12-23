#version 330
#extension GL_ARB_separate_shader_objects : require

// 面の向き(ワールド)を「向き * 0.5 + 0.5」の色で出す。向きは、位置の微分の外積(面の本当の向き)。
// 何も描かれなかった所は、アルファが 0 のまま。

layout(location = 0) in vec2 v_TexCoord;
layout(location = 1) in vec3 v_Position;

uniform sampler2D u_BlockTex;

layout(location = 0) out vec4 fragColor;

void main() {
#ifdef ALPHA_CUTOUT
    if (texture(u_BlockTex, v_TexCoord).a < ALPHA_CUTOUT) {
        discard;
    }
#endif

    vec3 n = cross(dFdx(v_Position), dFdy(v_Position));
    if (dot(n, n) < 1e-14) {
        discard;
    }
    n = normalize(n);
    if (dot(n, v_Position) > 0.0) {
        n = -n;   // カメラの側を向ける
    }
    fragColor = vec4(n * 0.5 + 0.5, 1.0);
}
