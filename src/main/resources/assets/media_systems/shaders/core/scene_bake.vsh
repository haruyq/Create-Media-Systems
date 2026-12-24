#version 150

// Rasterizes each exposed block quad of a chunk section into its 4x4 texel tile inside SceneLightmapAtlas (2048x2048).
// No ternaries inside expressions: Veil compatibility.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform int TileStart;
uniform float AtlasSize;

out vec3 point;
out vec3 normal;

void main() {
    int q = gl_VertexID / 4 + TileStart;
    int corner = gl_VertexID % 4;
    float cx = 0.0;
    float cy = 0.0;
    if (corner == 1 || corner == 2) cx = 1.0;
    if (corner == 2 || corner == 3) cy = 1.0;

    int tx = q % 512;
    int ty = q / 512;
    vec2 px = vec2(float(tx * 4) + cx * 4.0, float(ty * 4) + cy * 4.0);
    gl_Position = vec4(px / AtlasSize * 2.0 - 1.0, 0.0, 1.0);
    point = Position;
    normal = Normal;
}
