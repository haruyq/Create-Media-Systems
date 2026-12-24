#version 150

// Passes block-face coordinates, material properties, and the quad's baked tile index inside Sampler2
// (DisplayShadows' 4x4 sub-block 8-zone visibility atlas + 2x2 bounce GI atlas).
// Zero vertex-stage texture fetches: dark/back-facing pixels early-out cleanly in the fragment shader.
// No ternaries inside expressions: Veil compatibility.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 ToScreen;
uniform int VisibilityOffset;

out vec2 texCoord0;
out vec4 material;
out vec3 localPos;
out vec3 localNormal;
out vec2 quadLocalUV;
flat out ivec2 quadTile;

void main() {
    int q = (gl_VertexID + VisibilityOffset) / 4;
    int corner = gl_VertexID % 4;
    float cx = 0.0;
    float cy = 0.0;
    if (corner == 1 || corner == 2) cx = 1.0;
    if (corner == 2 || corner == 3) cy = 1.0;

    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    texCoord0 = UV0;
    material = Color;
    localPos = (ToScreen * vec4(Position, 1.0)).xyz;
    localNormal = Normal;
    quadLocalUV = vec2(cx, cy);
    quadTile = ivec2(q % 256, q / 256);
}
