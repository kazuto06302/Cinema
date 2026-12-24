#version 330
#extension GL_ARB_separate_shader_objects : require

// リムライト: 輪郭に近い面だけを、白く足す。設定は、頂点の色(R=強さ、G=範囲、B=向き)で渡る。
// エンティティの頂点の向き(Normal)は、カメラの回転がかかる前の、ワールドと同じ軸のもの。

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out vec3 viewNormal;
layout(location = 1) out vec2 texCoord0;
layout(location = 2) out vec4 params;
layout(location = 3) out vec3 viewPos;

void main() {
    vec4 vp = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * vp;
    viewPos = vp.xyz;
    viewNormal = mat3(ModelViewMat) * Normal;
    params = Color;

    texCoord0 = UV0;
#ifdef APPLY_TEXTURE_MATRIX
    texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
#endif
}
