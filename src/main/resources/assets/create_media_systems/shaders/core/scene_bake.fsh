#version 150

// GPU Surface Cache baker for SceneLights: evaluates all STATIC & STATIONARY architectural lights
// (AREA_RECT, SPOT, POINT, STRIP) affecting a chunk section into its 4x4 RGBA16F lightmap tiles with
// 2-level Hierarchical DDA sub-block soft shadows and 1-bounce colored GI.
// No ternaries inside expressions: Veil compatibility.

uniform sampler2D Lights;
uniform int LightCount;
uniform usampler3D Voxels;
uniform usampler2D Shapes;
uniform usampler3D CoarseVoxels;
uniform vec3 VoxelMin;

const float PI = 3.14159265;
const float BOUNCE_REACH = 20.0;

in vec3 point;
in vec3 normal;

out vec4 fragColor;

float boundary(float from, float d, int cell) {
    if (d > 0.0) return (float(cell + 1) - from) / d;
    if (d < 0.0) return (float(cell) - from) / d;
    return 1e20;
}

int kindAt(ivec3 cell) {
    ivec3 at = cell - ivec3(VoxelMin);
    if (any(lessThan(at, ivec3(0))) || any(greaterThanEqual(at, textureSize(Voxels, 0)))) return 0;
    return int(texelFetch(Voxels, at, 0).r);
}

bool filled(uvec2 shape, ivec3 sub) {
    int bit = sub.x + 4 * sub.y + 16 * sub.z;
    if (bit < 32) return (shape.x & (1u << uint(bit))) != 0u;
    return (shape.y & (1u << uint(bit - 32))) != 0u;
}

bool solid(vec3 p) {
    ivec3 cell = ivec3(floor(p));
    int k = kindAt(cell);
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
    vec3 from = p + n * 0.025;
    if (!solid(from)) return vec4(from, 1.0);
    from += n * 0.25;
    if (!solid(from)) return vec4(from, 1.0);
    return vec4(from, 0.0);
}

vec3 colourAt(ivec3 cell) {
    ivec3 at = cell - ivec3(VoxelMin);
    if (any(lessThan(at, ivec3(0))) || any(greaterThanEqual(at, textureSize(Voxels, 0)))) return vec3(0.5);
    uint id = texelFetch(Voxels, at, 0).g;
    uint rgb = texelFetch(Shapes, ivec2(int(id), 1), 0).r;
    return vec3((rgb >> 16u) & 255u, (rgb >> 8u) & 255u, rgb & 255u) / 255.0;
}

void basisFromNormal(vec3 n, out vec3 t1, out vec3 t2) {
    vec3 up = vec3(0.0, 1.0, 0.0);
    if (abs(n.y) > 0.99) {
        up = vec3(1.0, 0.0, 0.0);
    }
    t1 = normalize(cross(n, up));
    t2 = cross(n, t1);
}

void clipToHorizon(inout vec3 L[5], out int n) {
    int config = 0;
    if (L[0].z > 0.0) config += 1;
    if (L[1].z > 0.0) config += 2;
    if (L[2].z > 0.0) config += 4;
    if (L[3].z > 0.0) config += 8;
    n = 0;
    if (config == 15) {
        n = 4;
        L[4] = L[0];
        return;
    }
    if (config == 0) return;
    if (config == 1) {
        n = 3;
        L[1] = -L[1].z * L[0] + L[0].z * L[1];
        L[2] = -L[3].z * L[0] + L[0].z * L[3];
    } else if (config == 2) {
        n = 3;
        L[0] = -L[0].z * L[1] + L[1].z * L[0];
        L[2] = -L[2].z * L[1] + L[1].z * L[2];
    } else if (config == 3) {
        n = 4;
        L[2] = -L[2].z * L[1] + L[1].z * L[2];
        L[3] = -L[3].z * L[0] + L[0].z * L[3];
    } else if (config == 4) {
        n = 3;
        L[0] = -L[3].z * L[2] + L[2].z * L[3];
        L[1] = -L[1].z * L[2] + L[2].z * L[1];
    } else if (config == 6) {
        n = 4;
        L[0] = -L[0].z * L[1] + L[1].z * L[0];
        L[3] = -L[3].z * L[2] + L[2].z * L[3];
    } else if (config == 7) {
        n = 5;
        L[4] = -L[3].z * L[0] + L[0].z * L[3];
        L[3] = -L[3].z * L[2] + L[2].z * L[3];
    } else if (config == 8) {
        n = 3;
        L[0] = -L[0].z * L[3] + L[3].z * L[0];
        L[1] = -L[2].z * L[3] + L[3].z * L[2];
        L[2] = L[3];
    } else if (config == 9) {
        n = 4;
        L[1] = -L[1].z * L[0] + L[0].z * L[1];
        L[2] = -L[2].z * L[3] + L[3].z * L[2];
    } else if (config == 11) {
        n = 5;
        L[4] = L[3];
        L[3] = -L[2].z * L[3] + L[3].z * L[2];
        L[2] = -L[2].z * L[1] + L[1].z * L[2];
    } else if (config == 12) {
        n = 4;
        L[1] = -L[1].z * L[2] + L[2].z * L[1];
        L[0] = -L[0].z * L[3] + L[3].z * L[0];
    } else if (config == 13) {
        n = 5;
        L[4] = L[3];
        L[3] = L[2];
        L[2] = -L[1].z * L[2] + L[2].z * L[1];
        L[1] = -L[1].z * L[0] + L[0].z * L[1];
    } else if (config == 14) {
        n = 5;
        L[4] = -L[0].z * L[3] + L[3].z * L[0];
        L[0] = -L[0].z * L[1] + L[1].z * L[0];
    }
    if (n == 3) L[3] = L[0];
    if (n == 4) L[4] = L[0];
}

vec3 edge(vec3 a, vec3 b) {
    float x = clamp(dot(a, b), -0.9999, 0.9999);
    float y = abs(x);
    float num = 0.8543985 + (0.4965155 + 0.0145206 * y) * y;
    float den = 3.4175940 + (4.1616724 + y) * y;
    float v = num / den;
    float thetaSin = v;
    if (x <= 0.0) {
        thetaSin = 0.5 * inversesqrt(max(1.0 - x * x, 1e-7)) - v;
    }
    return cross(a, b) * thetaSin;
}

float formFactorRect(vec3 P, vec3 N, vec3 origin, vec3 right, vec3 up, float w, float h) {
    vec3 t1;
    vec3 t2;
    basisFromNormal(N, t1, t2);
    mat3 toFrame = transpose(mat3(t1, t2, N));
    vec3 L[5];
    L[0] = toFrame * (origin - P);
    L[1] = toFrame * (origin + right * w - P);
    L[2] = toFrame * (origin + right * w + up * h - P);
    L[3] = toFrame * (origin + up * h - P);
    L[4] = L[3];
    int n;
    clipToHorizon(L, n);
    if (n == 0) return 0.0;
    L[0] = normalize(L[0]);
    L[1] = normalize(L[1]);
    L[2] = normalize(L[2]);
    L[3] = normalize(L[3]);
    vec3 sum = edge(L[0], L[1]) + edge(L[1], L[2]) + edge(L[2], L[3]);
    if (n >= 4) {
        L[4] = normalize(L[4]);
        sum += edge(L[3], L[4]);
    }
    if (n == 5) sum += edge(L[4], L[0]);
    return abs(sum.z);
}

float spotExposure(vec3 offset, vec3 dir, float tanHalf, float softness, float range) {
    float along = dot(offset, dir);
    if (along <= 0.0 || along >= range) return 0.0;
    float radius = max(0.08, along * tanHalf);
    float radial = sqrt(max(0.0, dot(offset, offset) - along * along)) / radius;
    float e = clamp((1.0 - radial) / softness, 0.0, 1.0);
    float reach = clamp((range - along) / max(1.0, range * 0.2), 0.0, 1.0);
    return e * e * (3.0 - 2.0 * e) * reach;
}

vec3 hemisphereDir(int idx, int total, vec3 n, vec3 t1, vec3 t2) {
    float u = (float(idx) + 0.5) / float(total);
    float phi = 2.39996323 * float(idx) + 0.7;
    float r = sqrt(u);
    return (t1 * cos(phi) + t2 * sin(phi)) * r + n * sqrt(max(0.0, 1.0 - u));
}

void main() {
    // Evaluate derivatives in uniform control flow to align the 4x4 tile's texel centers (0.5..3.5) with the quad's
    // edges (u,v in [0.009..0.991]) so adjacent block faces share identical edge irradiance with zero grid seams.
    vec3 dpdx = dFdx(point);
    vec3 dpdy = dFdy(point);
    vec2 localPx = mod(gl_FragCoord.xy, 4.0);
    vec2 extra = (localPx - vec2(2.0)) * 0.31;
    vec3 P = point + dpdx * extra.x + dpdy * extra.y;

    vec3 n = normalize(normal);
    vec4 near = off(P, n);
    if (near.w < 0.5) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    vec3 t1;
    vec3 t2;
    basisFromNormal(n, t1, t2);
    vec3 totalIrradiance = vec3(0.0);

    // Pre-trace 6 shared cosine-weighted 1-bounce GI probe hits once per sub-texel, then reuse across ALL GI lights!
    // This makes 1-bounce colored GI O(1) in ray count even with 100+ architectural lights!
    const int GI_RAYS = 6;
    vec3 giPos[GI_RAYS];
    vec3 giNorm[GI_RAYS];
    vec3 giColor[GI_RAYS];
    int giHitCount = 0;
    bool anyGi = false;
    for (int i = 0; i < 64; i++) {
        if (i >= LightCount) break;
        if (texelFetch(Lights, ivec2(4, i), 0).w >= 0.5) {
            anyGi = true;
            break;
        }
    }
    if (anyGi) {
        for (int r = 0; r < GI_RAYS; r++) {
            vec3 way = hemisphereDir(r, GI_RAYS, n, t1, t2);
            ivec3 cell;
            vec3 face;
            float t = meets(near.xyz, near.xyz + way * BOUNCE_REACH, cell, face);
            if (t > 1.5) continue;
            vec3 hit = near.xyz + way * (BOUNCE_REACH * t);
            vec4 lifted = off(hit, face);
            if (lifted.w < 0.5) continue;
            giPos[giHitCount] = lifted.xyz;
            giNorm[giHitCount] = face;
            giColor[giHitCount] = colourAt(cell);
            giHitCount += 1;
        }
    }

    for (int i = 0; i < 64; i++) {
        if (i >= LightCount) break;
        vec4 d0 = texelFetch(Lights, ivec2(0, i), 0);
        vec4 d1 = texelFetch(Lights, ivec2(1, i), 0);
        vec4 d2 = texelFetch(Lights, ivec2(2, i), 0);
        vec4 d3 = texelFetch(Lights, ivec2(3, i), 0);
        vec4 d4 = texelFetch(Lights, ivec2(4, i), 0);

        vec3 lOrigin = d0.xyz;
        int lKind = int(d0.w + 0.5);
        vec3 lDir = d1.xyz;
        float range = d1.w;
        vec3 lRight = d2.xyz;
        float paramA = d2.w;
        vec3 lUp = d3.xyz;
        float paramB = d3.w;
        vec3 colStr = d4.rgb;
        bool hasGi = d4.w >= 0.5;

        if (lKind == 0) {
            // AREA_RECT
            vec3 rel = P - lOrigin;
            float pz = dot(rel, lDir);
            float px = dot(rel, lRight);
            float py = dot(rel, lUp);
            vec2 clampedXY = clamp(vec2(px, py), vec2(0.0), vec2(paramA, paramB));
            float dist = length(vec3(px - clampedXY.x, py - clampedXY.y, pz));
            if (dist >= range) continue;
            float reach = 1.0 - smoothstep(0.6, 1.0, dist / range);

            float direct = 0.0;
            if (pz > 0.0) {
                float ff = formFactorRect(P, n, lOrigin, lRight, lUp, paramA, paramB);
                if (ff > 1e-4) {
                    float vis = 0.0;
                    for (int sy = 0; sy < 2; sy++) {
                        float v = (float(sy) + 0.5) * 0.5 * paramB;
                        for (int sx = 0; sx < 4; sx++) {
                            float u = (float(sx) + 0.5) * 0.25 * paramA;
                            vec3 sPos = lOrigin + lRight * u + lUp * v + lDir * 0.06;
                            if (dot(n, sPos - P) > 0.0 && !blocked(near.xyz, sPos)) {
                                vis += 0.125;
                            }
                        }
                    }
                    direct = ff * vis;
                }
            }

            vec3 gi = vec3(0.0);
            if (hasGi && giHitCount > 0) {
                float area = paramA * paramB;
                vec3 rectCenter = lOrigin + lRight * (paramA * 0.5) + lUp * (paramB * 0.5) + lDir * 0.06;
                for (int h = 0; h < GI_RAYS; h++) {
                    if (h >= giHitCount) break;
                    vec3 toLight = rectCenter - giPos[h];
                    float r2 = dot(toLight, toLight);
                    if (r2 > range * range) continue;
                    float cosAt = dot(giNorm[h], toLight);
                    float cosScr = -dot(lDir, toLight);
                    if (cosAt <= 0.0 || cosScr <= 0.0) continue;
                    if (!blocked(giPos[h], rectCenter)) {
                        gi += giColor[h] * min(area * cosAt * cosScr / (PI * r2 * r2 + 0.05), 1.0);
                    }
                }
                gi *= 1.4 / float(GI_RAYS);
            }
            totalIrradiance += colStr * (0.70 * (direct + gi)) * reach;
        } else if (lKind == 1) {
            // SPOT
            vec3 offset = P - lOrigin;
            float dist = length(offset);
            if (dist >= range * 1.15) continue;
            float expo = spotExposure(offset, lDir, paramA, paramB, range);
            float facing = 0.0;
            if (dist > 1e-4) {
                facing = max(0.0, dot(n, -offset / dist));
            }
            float direct = 0.0;
            if (expo * facing > 1e-4) {
                vec3 lt1;
                vec3 lt2;
                basisFromNormal(lDir, lt1, lt2);
                vec3 baseSrc = lOrigin + lDir * 0.18;
                float vis = 0.0;
                for (int s = 0; s < 4; s++) {
                    float ang = float(s) * 1.5707963 + 0.7853981;
                    vec3 src = baseSrc + (lt1 * cos(ang) + lt2 * sin(ang)) * 0.12;
                    if (!blocked(near.xyz, src)) {
                        vis += 0.25;
                    }
                }
                direct = 0.28 * expo * facing * vis;
            }
            vec3 gi = vec3(0.0);
            if (hasGi && giHitCount > 0) {
                vec3 baseSrc = lOrigin + lDir * 0.18;
                for (int h = 0; h < GI_RAYS; h++) {
                    if (h >= giHitCount) break;
                    vec3 hitOff = giPos[h] - lOrigin;
                    float hitExpo = spotExposure(hitOff, lDir, paramA, paramB, range);
                    if (hitExpo <= 0.02) continue;
                    float cosAt = max(0.0, dot(giNorm[h], normalize(-hitOff)));
                    if (cosAt <= 0.01) continue;
                    if (!blocked(giPos[h], baseSrc)) {
                        gi += giColor[h] * (hitExpo * cosAt);
                    }
                }
                gi *= 0.22 / float(GI_RAYS);
            }
            totalIrradiance += colStr * (direct + gi);
        } else if (lKind == 2) {
            // POINT
            vec3 toLight = lOrigin - P;
            float dist = length(toLight);
            if (dist >= range) continue;
            float reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
            float facing = 0.0;
            if (dist > 1e-4) {
                facing = max(0.0, dot(n, toLight / dist));
            }
            float direct = 0.0;
            if (facing > 1e-4) {
                float rad = min(paramA, 0.14);
                float vis = 0.0;
                vec3 j0 = lOrigin + vec3( rad,  rad,  rad) * 0.58;
                vec3 j1 = lOrigin + vec3(-rad,  rad, -rad) * 0.58;
                vec3 j2 = lOrigin + vec3( rad, -rad, -rad) * 0.58;
                vec3 j3 = lOrigin + vec3(-rad, -rad,  rad) * 0.58;
                if (!blocked(near.xyz, j0)) vis += 0.25;
                if (!blocked(near.xyz, j1)) vis += 0.25;
                if (!blocked(near.xyz, j2)) vis += 0.25;
                if (!blocked(near.xyz, j3)) vis += 0.25;
                float atten = 1.0 / (dist * dist * 0.22 + 0.85);
                direct = 0.42 * atten * facing * vis * reach;
            }
            vec3 gi = vec3(0.0);
            if (hasGi && giHitCount > 0) {
                for (int h = 0; h < GI_RAYS; h++) {
                    if (h >= giHitCount) break;
                    vec3 hl = lOrigin - giPos[h];
                    float hd = length(hl);
                    if (hd >= range || hd < 1e-4) continue;
                    float cosAt = dot(giNorm[h], hl / hd);
                    if (cosAt <= 0.01) continue;
                    if (!blocked(giPos[h], lOrigin)) {
                        float hReach = 1.0 - smoothstep(0.6, 1.0, hd / range);
                        gi += giColor[h] * (cosAt * hReach / (hd * hd * 0.22 + 0.85));
                    }
                }
                gi *= 0.28 / float(GI_RAYS);
            }
            totalIrradiance += colStr * (direct + gi);
        } else {
            // STRIP (linear segment from lOrigin to lOrigin + lRight * paramB)
            float len = paramB;
            float proj = clamp(dot(P - lOrigin, lRight), 0.0, len);
            vec3 closest = lOrigin + lRight * proj;
            float dist = length(P - closest);
            if (dist >= range) continue;
            float reach = 1.0 - smoothstep(0.6, 1.0, dist / range);

            float direct = 0.0;
            float segScale = paramA * (len * 0.25) * 0.45;
            for (int k = 0; k < 4; k++) {
                float s = (float(k) + 0.5) * 0.25 * len;
                vec3 emitPos = lOrigin + lRight * s + lDir * 0.08;
                vec3 toEmit = emitPos - P;
                float r2 = dot(toEmit, toEmit);
                float r = sqrt(max(r2, 1e-5));
                vec3 dirToEmit = toEmit / r;
                float facing = max(0.0, dot(n, dirToEmit));
                float hemi = smoothstep(-0.25, 0.35, dot(-dirToEmit, lDir));
                if (facing * hemi > 1e-4 && !blocked(near.xyz, emitPos)) {
                    direct += segScale * facing * hemi / (r2 + 0.6);
                }
            }
            vec3 gi = vec3(0.0);
            if (hasGi && giHitCount > 0) {
                vec3 midEmit = lOrigin + lRight * (len * 0.5) + lDir * 0.08;
                for (int h = 0; h < GI_RAYS; h++) {
                    if (h >= giHitCount) break;
                    vec3 toMid = midEmit - giPos[h];
                    float hr2 = dot(toMid, toMid);
                    float hr = sqrt(max(hr2, 1e-5));
                    if (hr >= range) continue;
                    float cosAt = dot(giNorm[h], toMid / hr);
                    float hemi = smoothstep(-0.25, 0.35, dot(-toMid / hr, lDir));
                    if (cosAt * hemi <= 0.01) continue;
                    if (!blocked(giPos[h], midEmit)) {
                        gi += giColor[h] * (paramA * len * 0.35 * cosAt * hemi / (hr2 + 0.8));
                    }
                }
                gi *= 0.45 / float(GI_RAYS);
            }
            totalIrradiance += colStr * (direct + gi) * reach;
        }
    }

    fragColor = vec4(max(totalIrradiance, vec3(0.0)), 1.0);
}
