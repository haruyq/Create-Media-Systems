#version 150

// Bakes per-sub-block 8-zone screen visibility (Pass 0 & Pass 1 at 4x4/quad) and 1-bounce colored GI (Pass 2 at 2x2/quad)
// using a 2-level Hierarchical DDA (CoarseVoxels 4x4x4 empty-brick skip + fine Voxels + 4x4x4 sub-block Shapes).
// No ternaries inside expressions: Veil compatibility.

uniform usampler3D Voxels;
uniform usampler2D Shapes;
uniform usampler3D CoarseVoxels;
uniform vec3 VoxelMin;
uniform vec3 ScreenOrigin;
uniform vec3 ScreenRight;
uniform vec3 ScreenOut;
uniform vec2 PictureSize;
uniform int Pass;

const float PI = 3.14159265;
const int SPOTS = 32;
const float BOUNCE_REACH = 32.0;

in vec3 point;
in vec3 normal;

out vec4 fragColor;

float boundary(float from, float d, int cell) {
    if (d > 0.0) return (float(cell + 1) - from) / d;
    if (d < 0.0) return (float(cell) - from) / d;
    return 1e20;
}

int kind(ivec3 cell) {
    ivec3 at = cell - ivec3(VoxelMin);
    if (any(lessThan(at, ivec3(0))) || any(greaterThanEqual(at, textureSize(Voxels, 0)))) return 0;
    return int(texelFetch(Voxels, at, 0).r);
}

bool brickEmpty(ivec3 cell) {
    ivec3 at = cell - ivec3(VoxelMin);
    if (any(lessThan(at, ivec3(0))) || any(greaterThanEqual(at, textureSize(Voxels, 0)))) return false;
    ivec3 brick = at >> 2;
    return texelFetch(CoarseVoxels, brick, 0).r == 0u;
}

bool filled(uvec2 shape, ivec3 sub) {
    int bit = sub.x + 4 * sub.y + 16 * sub.z;
    if (bit < 32) return (shape.x & (1u << uint(bit))) != 0u;
    return (shape.y & (1u << uint(bit - 32))) != 0u;
}

bool solid(vec3 p) {
    ivec3 cell = ivec3(floor(p));
    int k = kind(cell);
    if (k == 0) return false;
    if (k == 255) return true;
    return filled(texelFetch(Shapes, ivec2(k, 0), 0).rg, ivec3((p - vec3(cell)) * 4.0));
}

float crosses(uvec2 shape, vec3 p, vec3 d, ivec3 stepDir, vec3 delta, float time, inout vec3 face) {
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
            face = vec3(-stepDir.x, 0.0, 0.0);
        } else if (next.y < next.z) {
            sub.y += stepDir.y;
            next.y += delta.y * 0.25;
            face = vec3(0.0, -stepDir.y, 0.0);
        } else {
            sub.z += stepDir.z;
            next.z += delta.z * 0.25;
            face = vec3(0.0, 0.0, -stepDir.z);
        }
        if (any(lessThan(sub, ivec3(0))) || any(greaterThan(sub, ivec3(3)))) return -1.0;
    }
    return -1.0;
}

float meets(vec3 from, vec3 to, out ivec3 cell, out vec3 face) {
    vec3 d = to - from;
    cell = ivec3(floor(from));
    face = vec3(0.0);
    ivec3 stepDir = ivec3(sign(d));
    vec3 next = vec3(boundary(from.x, d.x, cell.x), boundary(from.y, d.y, cell.y), boundary(from.z, d.z, cell.z));
    vec3 delta = vec3(1e20);
    if (d.x != 0.0) delta.x = abs(1.0 / d.x);
    if (d.y != 0.0) delta.y = abs(1.0 / d.y);
    if (d.z != 0.0) delta.z = abs(1.0 / d.z);
    float t = 0.0;
    ivec3 vMin = ivec3(VoxelMin);
    ivec3 vSize = textureSize(Voxels, 0);
    for (int guard = 0; guard < 512; guard++) {
        ivec3 local = cell - vMin;
        bool inBounds = all(greaterThanEqual(local, ivec3(0))) && all(lessThan(local, vSize));
        if (inBounds && texelFetch(CoarseVoxels, local >> 2, 0).r == 0u) {
            // Skip entire empty 4x4x4 brick in one iteration.
            ivec3 bBase = ((local >> 2) << 2) + vMin;
            vec3 bEdge = vec3(bBase) + step(0.0, d) * 4.0;
            vec3 tExit = vec3(1e20);
            if (d.x != 0.0) tExit.x = (bEdge.x - from.x) / d.x;
            if (d.y != 0.0) tExit.y = (bEdge.y - from.y) / d.y;
            if (d.z != 0.0) tExit.z = (bEdge.z - from.z) / d.z;
            float tJump = min(tExit.x, min(tExit.y, tExit.z));
            if (tJump >= 1.0) return 2.0;
            t = max(t + 1e-5, tJump);
            if (tExit.x <= tExit.y && tExit.x <= tExit.z) {
                face = vec3(-stepDir.x, 0.0, 0.0);
            } else if (tExit.y <= tExit.z) {
                face = vec3(0.0, -stepDir.y, 0.0);
            } else {
                face = vec3(0.0, 0.0, -stepDir.z);
            }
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
                    delta, leave - t, face);
            if (within >= 0.0) return t + within;
        }
        if (leave >= 1.0) return 2.0;
        t = leave;
        if (next.x < next.y && next.x < next.z) {
            cell.x += stepDir.x;
            next.x += delta.x;
            face = vec3(-stepDir.x, 0.0, 0.0);
        } else if (next.y < next.z) {
            cell.y += stepDir.y;
            next.y += delta.y;
            face = vec3(0.0, -stepDir.y, 0.0);
        } else {
            cell.z += stepDir.z;
            next.z += delta.z;
            face = vec3(0.0, 0.0, -stepDir.z);
        }
    }
    return 2.0;
}

bool blocked(vec3 from, vec3 to) {
    ivec3 cell;
    vec3 face;
    return meets(from, to, cell, face) < 1.5;
}

vec4 off(vec3 p, vec3 n) {
    vec3 from = p + n * 0.02;
    if (!solid(from)) return vec4(from, 1.0);
    from += n * 0.25;
    if (!solid(from)) return vec4(from, 1.0);
    return vec4(from, 0.0);
}

vec3 spot(int i, out int row) {
    row = ((i & 1) << 4) | ((i & 2) << 2) | (i & 4) | ((i & 8) >> 2) | ((i & 16) >> 4);
    vec2 at = (vec2(i, row) + 0.5) / float(SPOTS) * PictureSize;
    return ScreenOrigin + ScreenRight * at.x + vec3(0.0, at.y, 0.0) + ScreenOut * 0.05;
}

vec3 colour(ivec3 cell) {
    uint id = texelFetch(Voxels, cell - ivec3(VoxelMin), 0).g;
    uint rgb = texelFetch(Shapes, ivec2(int(id), 1), 0).r;
    return vec3((rgb >> 16u) & 255u, (rgb >> 8u) & 255u, rgb & 255u) / 255.0;
}

vec3 bounced(vec3 from) {
    vec3 n = normalize(normal);
    vec3 up = vec3(0.0, 1.0, 0.0);
    if (abs(n.y) > 0.99) {
        up = vec3(1.0, 0.0, 0.0);
    }
    vec3 t1 = normalize(cross(n, up));
    vec3 t2 = cross(n, t1);
    float area = PictureSize.x * PictureSize.y;
    vec3 sum = vec3(0.0);
    for (int i = 0; i < SPOTS; i++) {
        int row;
        vec3 to = spot(i, row);
        float u = (float(i) + 0.5) / float(SPOTS);
        float around = 2.0 * PI * (float(row) + 0.5) / float(SPOTS);
        vec3 way = (t1 * cos(around) + t2 * sin(around)) * sqrt(u) + n * sqrt(1.0 - u);
        ivec3 cell;
        vec3 face;
        float t = meets(from, from + way * BOUNCE_REACH, cell, face);
        if (t > 1.5) continue;
        vec3 at = from + way * BOUNCE_REACH * t;
        vec3 light = to - at;
        float r2 = dot(light, light);
        float cosAt = dot(face, light);
        float cosScreen = -dot(ScreenOut, light);
        if (cosAt <= 0.0 || cosScreen <= 0.0) continue;
        vec4 lit = off(at, face);
        if (lit.w < 0.5 || blocked(lit.xyz, to)) continue;
        sum += colour(cell) * min(area * cosAt * cosScreen / (PI * r2 * r2), 1.0);
    }
    return sum / float(SPOTS);
}

void main() {
    vec3 n = normalize(normal);
    vec4 near = off(point, n);
    if (Pass == 2) {
        vec3 light = vec3(0.0);
        if (near.w > 0.5) {
            light = bounced(near.xyz);
        }
        fragColor = vec4(sqrt(max(light, vec3(0.0))), 1.0);
        return;
    }
    // Pass 0: lower y half of screen (row < 16); Pass 1: upper y half of screen (row >= 16).
    // Each pass traces ONLY the 16 spots in its half and packs the 4 horizontal columns into RGBA.
    vec4 cols = vec4(0.0);
    if (near.w > 0.5) {
        for (int i = 0; i < SPOTS; i++) {
            int row;
            vec3 to = spot(i, row);
            bool inHalf = (Pass == 0 && row < 16) || (Pass == 1 && row >= 16);
            if (!inHalf) continue;
            if (dot(n, to - point) > 0.0 && !blocked(near.xyz, to)) {
                int col = i / 8;
                if (col == 0) cols.r += 0.25;
                else if (col == 1) cols.g += 0.25;
                else if (col == 2) cols.b += 0.25;
                else cols.a += 0.25;
            }
        }
    }
    fragColor = cols;
}
