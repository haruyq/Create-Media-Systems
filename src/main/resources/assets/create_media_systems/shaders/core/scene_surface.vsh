#version 150

// Runtime single-pass chunk-section vertex shader for SceneLights GPU Surface Cache.
// Culls unlit/occluded block faces directly in the vertex shader so dark faces emit zero fragments.
// No ternaries inside expressions: Veil compatibility.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D Sampler1;
uniform int TileStart;
uniform float AtlasSize;

out vec2 texCoord0;
out vec3 tint;
out vec2 quadLocalUV;
flat out ivec2 quadTile;

void main() {
    int q = gl_VertexID / 4 + TileStart;
    int corner = gl_VertexID % 4;
    float cx = 0.0;
    float cy = 0.0;
    if (corner == 1 || corner == 2) cx = 1.0;
    if (corner == 2 || corner == 3) cy = 1.0;

    ivec2 tile = ivec2(q % 512, q / 512);
    vec2 base = vec2(tile * 4);
    float inv = 1.0 / AtlasSize;
    vec3 avg = texture(Sampler1, (base + vec2(1.0, 1.0)) * inv).rgb
            + texture(Sampler1, (base + vec2(3.0, 1.0)) * inv).rgb
            + texture(Sampler1, (base + vec2(1.0, 3.0)) * inv).rgb
            + texture(Sampler1, (base + vec2(3.0, 3.0)) * inv).rgb;
    if (dot(avg, vec3(1.0)) <= 1e-4) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        texCoord0 = UV0;
        tint = Color.rgb;
        quadLocalUV = vec2(0.0);
        quadTile = tile;
        return;
    }

    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    texCoord0 = UV0;
    tint = Color.rgb;
    quadLocalUV = vec2(cx, cy);
    quadTile = tile;
}
