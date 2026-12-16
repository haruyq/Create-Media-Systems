#version 150

// Rasterizes each lit block quad into its sub-block tile inside DisplayShadows' visibility/GI atlas:
// - Pass 0: 4x4 tile (top half of screen, 4 columns) in y in [0, BandHeight)
// - Pass 1: 4x4 tile (bottom half of screen, 4 columns) in y in [BandHeight, 2 * BandHeight)
// - Pass 2: 2x2 tile (1-bounce colored GI) in y in [2 * BandHeight, 2 * BandHeight + BandHeight/2)
// Rasterizing the quad as 2 triangles automatically evaluates exact sub-voxel centers (0.125, 0.375, 0.625, 0.875).

in vec3 Position;
in vec4 Color;
in vec3 Normal;

uniform vec2 Size;
uniform int QuadOffset;
uniform int BandHeight;
uniform int Pass;
uniform vec3 ScreenRight;
uniform vec3 ScreenOut;

out vec3 point;
out vec3 normal;

void main() {
    int q = gl_VertexID / 4 + QuadOffset;
    int corner = gl_VertexID % 4;
    float cx = 0.0;
    float cy = 0.0;
    if (corner == 1 || corner == 2) cx = 1.0;
    if (corner == 2 || corner == 3) cy = 1.0;

    int tx = q % 256;
    int ty = q / 256;
    vec2 px;
    if (Pass == 2) {
        px = vec2(float(tx * 2) + cx * 2.0, float(BandHeight * 2 + ty * 2) + cy * 2.0);
    } else {
        float yBase = 0.0;
        if (Pass == 1) yBase = float(BandHeight);
        px = vec2(float(tx * 4) + cx * 4.0, yBase + float(ty * 4) + cy * 4.0);
    }
    gl_Position = vec4(px / Size * 2.0 - 1.0, 0.0, 1.0);
    point = Position;
    normal = ScreenRight * Normal.x + vec3(0.0, Normal.y, 0.0) + ScreenOut * Normal.z;
}
