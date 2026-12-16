#version 150

// Raymarches a 256x256 Euclidean hit-distance shadow tile for a SceneLights SPOT light directly from SceneVoxels'
// 128^3 4x4x4 quarter-block grid + 32^3 coarse empty-brick HDDA texture. Baked ONCE until geometry or light moves.
// No ternaries inside expressions: Veil compatibility.

uniform vec3 OriginLocal;
uniform vec3 Direction;
uniform vec3 ShadowRight;
uniform vec3 ShadowUp;
uniform float FrustumTan;
uniform float Range;
uniform usampler3D Voxels;
uniform usampler2D Shapes;
uniform usampler3D CoarseVoxels;
uniform vec3 VoxelMin;

in vec2 tileUv;

out vec4 fragColor;

float boundary(float from, float d, int cell) {
    if (d > 0.0) return (float(cell + 1) - from) / d;
    if (d < 0.0) return (float(cell) - from) / d;
    return 1e20;
}

bool filled(uvec2 shape, ivec3 sub) {
    int bit = sub.x + 4 * sub.y + 16 * sub.z;
    if (bit < 32) return (shape.x & (1u << uint(bit))) != 0u;
    return (shape.y & (1u << uint(bit - 32))) != 0u;
}

float crosses(uvec2 shape, vec3 p, vec3 d, ivec3 stepDir, vec3 delta, float time) {
    p = clamp(p, 0.0, 3.999);
    ivec3 sub = ivec3(p);
    vec3 next = vec3(boundary(p.x, d.x, sub.x), boundary(p.y, d.y, sub.y), boundary(p.z, d.z, sub.z)) * 0.25;
    float t = 0.0;
    for (int i = 0; i < 10; i++) {
        if (filled(shape, sub)) return t;
        t = min(next.x, min(next.y, next.z));
        if (t >= time) return -1.0;
        if (next.x < next.y && next.x < next.z) {
            sub.x += stepDir.x;
            next.x += delta.x * 0.25;
        } else if (next.y < next.z) {
            sub.y += stepDir.y;
            next.y += delta.y * 0.25;
        } else {
            sub.z += stepDir.z;
            next.z += delta.z * 0.25;
        }
        if (any(lessThan(sub, ivec3(0))) || any(greaterThan(sub, ivec3(3)))) return -1.0;
    }
    return -1.0;
}

float meets(vec3 from, vec3 to) {
    vec3 d = to - from;
    ivec3 cell = ivec3(floor(from));
    ivec3 stepDir = ivec3(sign(d));
    vec3 next = vec3(boundary(from.x, d.x, cell.x), boundary(from.y, d.y, cell.y), boundary(from.z, d.z, cell.z));
    vec3 delta = vec3(1e20);
    if (d.x != 0.0) delta.x = abs(1.0 / d.x);
    if (d.y != 0.0) delta.y = abs(1.0 / d.y);
    if (d.z != 0.0) delta.z = abs(1.0 / d.z);
    float t = 0.0;
    ivec3 vMin = ivec3(VoxelMin);
    ivec3 vSize = textureSize(Voxels, 0);
    for (int guard = 0; guard < 256; guard++) {
        ivec3 local = cell - vMin;
        bool inBounds = all(greaterThanEqual(local, ivec3(0))) && all(lessThan(local, vSize));
        if (inBounds && texelFetch(CoarseVoxels, local >> 2, 0).r == 0u) {
            ivec3 bBase = ((local >> 2) << 2) + vMin;
            vec3 bEdge = vec3(bBase) + step(0.0, d) * 4.0;
            vec3 tExit = vec3(1e20);
            if (d.x != 0.0) tExit.x = (bEdge.x - from.x) / d.x;
            if (d.y != 0.0) tExit.y = (bEdge.y - from.y) / d.y;
            if (d.z != 0.0) tExit.z = (bEdge.z - from.z) / d.z;
            float tJump = min(tExit.x, min(tExit.y, tExit.z));
            if (tJump >= 1.0) return 2.0;
            t = max(t + 1e-5, tJump);
            vec3 p = from + d * (t + 1e-4);
            cell = ivec3(floor(p));
            next = vec3(boundary(from.x, d.x, cell.x), boundary(from.y, d.y, cell.y), boundary(from.z, d.z, cell.z));
            continue;
        }
        float leave = min(min(next.x, min(next.y, next.z)), 1.0);
        int k = 0;
        if (inBounds) k = int(texelFetch(Voxels, local, 0).r);
        if (k == 255) return t;
        if (k != 0) {
            float within = crosses(texelFetch(Shapes, ivec2(k, 0), 0).rg, (from + d * t - vec3(cell)) * 4.0, d, stepDir,
                    delta, leave - t);
            if (within >= 0.0) return t + within;
        }
        if (leave >= 1.0) return 2.0;
        t = leave;
        if (next.x < next.y && next.x < next.z) {
            cell.x += stepDir.x;
            next.x += delta.x;
        } else if (next.y < next.z) {
            cell.y += stepDir.y;
            next.y += delta.y;
        } else {
            cell.z += stepDir.z;
            next.z += delta.z;
        }
    }
    return 2.0;
}

void main() {
    vec2 ndc = tileUv * 2.0 - 1.0;
    vec3 dir = normalize(Direction + (ShadowRight * ndc.x + ShadowUp * ndc.y) * FrustumTan);
    float tStart = 0.20;
    float span = max(0.05, Range - tStart);
    vec3 from = OriginLocal + dir * tStart;
    vec3 to = OriginLocal + dir * Range;
    float hit = meets(from, to);
    if (hit < 1.5) {
        fragColor = vec4(tStart + hit * span, 0.0, 0.0, 1.0);
    } else {
        fragColor = vec4(Range + 16.0, 0.0, 0.0, 1.0);
    }
}
