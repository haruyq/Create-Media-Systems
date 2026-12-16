#version 150

// Passes block-face coordinates, material properties, and the quad's baked tile index inside Sampler2
// (DisplayShadows' 4x4 sub-block 8-zone visibility atlas + 2x2 bounce GI atlas). Zero 32-spot vertex loops.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 ToScreen;
uniform sampler2D Sampler2;
uniform int VisibilityOffset;
uniform int BandHeight;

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

    ivec2 tile = ivec2(q % 256, q / 256);
    vec2 texSize = vec2(textureSize(Sampler2, 0));

    // Cull completely dark faces (zero visibility in all 16 sub-texels of both halves AND zero bounce GI).
    vec2 base4 = vec2(tile * 4);
    vec2 baseB = vec2(float(tile.x * 2), float(BandHeight * 2 + tile.y * 2));
    vec4 avgVis = texture(Sampler2, (base4 + vec2(1.0, 1.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(3.0, 1.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(1.0, 3.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(3.0, 3.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(1.0, float(BandHeight) + 1.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(3.0, float(BandHeight) + 1.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(1.0, float(BandHeight) + 3.0)) / texSize)
            + texture(Sampler2, (base4 + vec2(3.0, float(BandHeight) + 3.0)) / texSize);
    vec3 avgBounce = texture(Sampler2, (baseB + vec2(1.0, 1.0)) / texSize).rgb;
    if (dot(avgVis, vec4(1.0)) <= 1e-4 && dot(avgBounce, vec3(1.0)) <= 1e-4) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        texCoord0 = UV0;
        material = Color;
        localPos = vec3(0.0);
        localNormal = Normal;
        quadLocalUV = vec2(0.0);
        quadTile = tile;
        return;
    }

    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    texCoord0 = UV0;
    material = Color;
    localPos = (ToScreen * vec4(Position, 1.0)).xyz;
    localNormal = Normal;
    quadLocalUV = vec2(cx, cy);
    quadTile = tile;
}
