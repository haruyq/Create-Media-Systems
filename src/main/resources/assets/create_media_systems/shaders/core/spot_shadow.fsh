#version 150

// Raymarches one spotlight shadow map tile directly from the 3D half-block Occupancy + 4x4x4 CoarseOccupancy grids.
// Outputs Euclidean hit distance from Origin (in blocks) into an R32F shadow atlas tile.
uniform vec3 Origin;
uniform vec3 Direction;
uniform vec3 ShadowRight;
uniform vec3 ShadowUp;
uniform float FrustumTan;
uniform float Range;
uniform usampler3D Occupancy;
uniform usampler3D CoarseOccupancy;
uniform vec3 GridOrigin;
uniform int GridSize;

in vec2 tileUv;

out vec4 fragColor;

bool filled(ivec3 cell) {
    if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, ivec3(GridSize * 2)))) {
        return false;
    }
    uint bits = texelFetch(Occupancy, cell >> 1, 0).r;
    int bit = (cell.x & 1) + (cell.y & 1) * 2 + (cell.z & 1) * 4;
    return ((bits >> uint(bit)) & 1u) != 0u;
}

bool brickEmpty(ivec3 cell) {
    ivec3 brick = cell >> 3;
    if (any(lessThan(brick, ivec3(0))) || any(greaterThanEqual(brick, ivec3(GridSize >> 2)))) {
        return true;
    }
    return texelFetch(CoarseOccupancy, brick, 0).r == 0u;
}

void main() {
    vec2 ndc = tileUv * 2.0 - 1.0;
    vec3 dir = normalize(Direction + (ShadowRight * ndc.x + ShadowUp * ndc.y) * FrustumTan);
    // Start 0.85 blocks along the ray to clear the fixture's own block cleanly.
    float tStart = 0.85;
    float maxHalf = max(0.0, (Range - tStart) * 2.0);
    vec3 start = (Origin + dir * tStart - GridOrigin) * 2.0;
    ivec3 cell = ivec3(floor(start));
    ivec3 stepTo = ivec3(sign(dir));
    vec3 safeDir = dir;
    if (abs(safeDir.x) < 1e-6) safeDir.x = 1e-6;
    if (abs(safeDir.y) < 1e-6) safeDir.y = 1e-6;
    if (abs(safeDir.z) < 1e-6) safeDir.z = 1e-6;
    vec3 across = abs(1.0 / safeDir);
    vec3 next = ((vec3(cell) + step(0.0, dir) - start) / safeDir);
    if (abs(dir.x) < 1e-6) next.x = 1e20;
    if (abs(dir.y) < 1e-6) next.y = 1e20;
    if (abs(dir.z) < 1e-6) next.z = 1e20;

    float t = 0.0;
    int gridMax = GridSize * 2;
    for (int i = 0; i < 384; i++) {
        if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, ivec3(gridMax)))) {
            if (t >= maxHalf) break;
        } else if (brickEmpty(cell)) {
            // Skip entire 4x4x4 block (8x8x8 half-block) empty brick in one step.
            ivec3 brickBase = (cell >> 3) << 3;
            vec3 brickEdge = vec3(brickBase) + step(0.0, dir) * 8.0;
            vec3 tExit = (brickEdge - start) / safeDir;
            if (abs(dir.x) < 1e-6) tExit.x = 1e20;
            if (abs(dir.y) < 1e-6) tExit.y = 1e20;
            if (abs(dir.z) < 1e-6) tExit.z = 1e20;
            float tJump = max(t + 1e-3, min(tExit.x, min(tExit.y, tExit.z)) + 1e-3);
            if (tJump >= maxHalf) break;
            t = tJump;
            vec3 p = start + dir * t;
            cell = ivec3(floor(p));
            next = (vec3(cell) + step(0.0, dir) - start) / safeDir;
            if (abs(dir.x) < 1e-6) next.x = 1e20;
            if (abs(dir.y) < 1e-6) next.y = 1e20;
            if (abs(dir.z) < 1e-6) next.z = 1e20;
            continue;
        } else if (filled(cell)) {
            fragColor = vec4(tStart + t * 0.5, 0.0, 0.0, 1.0);
            return;
        }

        float tNext = min(next.x, min(next.y, next.z));
        if (tNext >= maxHalf) break;
        t = tNext;
        if (next.x <= next.y && next.x <= next.z) {
            next.x += across.x;
            cell.x += stepTo.x;
        } else if (next.y <= next.z) {
            next.y += across.y;
            cell.y += stepTo.y;
        } else {
            next.z += across.z;
            cell.z += stepTo.z;
        }
    }
    fragColor = vec4(Range + 16.0, 0.0, 0.0, 1.0);
}
