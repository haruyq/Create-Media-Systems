#version 150

// View-dependent Fresnel specular reflections on glossy blocks & water (PassMode == 0), and real-time clustered
// DYNAMIC light diffuse shading (PassMode == 1), using SceneVoxels 2-level HDDA for leak-free occlusion.
// No ternaries inside expressions: Veil compatibility.

uniform sampler2D Sampler0;
uniform sampler2D Lights;
uniform int LightCount;
uniform int PassMode;
uniform vec3 CameraPos;
uniform float GameTime;
uniform float Exposure;
uniform usampler3D Voxels;
uniform usampler2D Shapes;
uniform usampler3D CoarseVoxels;
uniform vec3 VoxelMin;

in vec2 texCoord0;
in vec4 material;
in vec3 localPos;
in vec3 localNormal;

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

bool blocked(vec3 from, vec3 to) {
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
    for (int guard = 0; guard < 128; guard++) {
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
            if (tJump >= 1.0) return false;
            t = max(t + 1e-5, tJump);
            vec3 p = from + d * (t + 1e-4);
            cell = ivec3(floor(p));
            next = vec3(boundary(from.x, d.x, cell.x), boundary(from.y, d.y, cell.y), boundary(from.z, d.z, cell.z));
            continue;
        }
        float leave = min(min(next.x, min(next.y, next.z)), 1.0);
        int k = 0;
        if (inBounds) k = int(texelFetch(Voxels, local, 0).r);
        if (k == 255) return true;
        if (k != 0) {
            if (crosses(texelFetch(Shapes, ivec2(k, 0), 0).rg, (from + d * t - vec3(cell)) * 4.0, d, stepDir, delta, leave - t) >= 0.0) {
                return true;
            }
        }
        if (leave >= 1.0) return false;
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
    return false;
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

void main() {
    vec3 N = normalize(localNormal);
    vec3 V = normalize(CameraPos - localPos);
    float facingV = dot(N, V);

    if (PassMode == 1) {
        // Real-time clustered DYNAMIC lights (diffuse + 1-ray HDDA occlusion)
        vec4 texel = texture(Sampler0, texCoord0);
        if (texel.a < 0.1) discard;
        vec3 albedo = texel.rgb * material.rgb;
        vec3 start = localPos + N * 0.04;
        vec3 total = vec3(0.0);
        for (int i = 0; i < 16; i++) {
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

            vec3 target = lOrigin;
            float contrib = 0.0;
            if (lKind == 0) {
                target = lOrigin + lRight * (paramA * 0.5) + lUp * (paramB * 0.5) + lDir * 0.06;
                vec3 toL = target - localPos;
                float dist = length(toL);
                if (dist < range && dot(localPos - lOrigin, lDir) > 0.0) {
                    float f = max(0.0, dot(N, toL / max(dist, 1e-4)));
                    float reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
                    contrib = 0.25 * paramA * paramB * f * reach / (dist * dist + 0.6);
                }
            } else if (lKind == 1) {
                target = lOrigin + lDir * 0.18;
                vec3 off = localPos - lOrigin;
                float dist = length(off);
                float expo = spotExposure(off, lDir, paramA, paramB, range);
                float f = max(0.0, dot(N, -off / max(dist, 1e-4)));
                contrib = 0.28 * expo * f;
            } else if (lKind == 2) {
                vec3 toL = lOrigin - localPos;
                float dist = length(toL);
                if (dist < range) {
                    float f = max(0.0, dot(N, toL / max(dist, 1e-4)));
                    float reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
                    contrib = 0.42 * f * reach / (dist * dist * 0.22 + 0.85);
                }
            } else {
                float proj = clamp(dot(localPos - lOrigin, lRight), 0.0, paramB);
                target = lOrigin + lRight * proj + lDir * 0.08;
                vec3 toL = target - localPos;
                float dist = length(toL);
                if (dist < range) {
                    float f = max(0.0, dot(N, toL / max(dist, 1e-4)));
                    float reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
                    contrib = 0.35 * paramA * paramB * f * reach / (dist * dist + 0.65);
                }
            }
            if (contrib > 1e-4 && !blocked(start, target)) {
                total += colStr * contrib;
            }
        }
        if (dot(total, vec3(1.0)) <= 1e-4) discard;
        fragColor = vec4(vec3(1.0) - exp(-Exposure * albedo * total), 1.0);
        return;
    }

    // PassMode == 0: glossy block & water reflections
    bool water = material.b < 0.5;
    vec3 albedo = vec3(0.0);
    if (water) {
        float t = GameTime * 1200.0;
        vec2 w = localPos.xz;
        N = normalize(vec3(0.03 * (sin(w.x * 1.7 + t * 1.3) + 0.6 * sin(w.y * 2.3 - t * 1.1 + w.x * 0.7)), 1.0,
                0.03 * (cos(w.y * 1.9 + t * 1.5) + 0.6 * cos(w.x * 2.1 + w.y * 0.9 + t * 0.9))));
        facingV = dot(N, V);
    } else {
        vec4 texel = texture(Sampler0, texCoord0);
        if (texel.a < 0.1) discard;
        albedo = texel.rgb;
    }
    if (facingV <= 0.0) discard;

    float roughness = material.r;
    float f0 = material.g;
    vec3 F0 = vec3(f0);
    if (f0 > 0.5) {
        F0 = albedo;
    }
    vec3 fresnel = F0 + (max(vec3(1.0 - roughness), F0) - F0) * pow(1.0 - facingV, 5.0);
    vec3 R = reflect(-V, N);
    vec3 start = localPos + N * 0.04;
    vec3 specSum = vec3(0.0);
    float coneSlope = max(roughness * roughness * 1.5, 0.008);

    for (int i = 0; i < 8; i++) {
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

        float cov = 0.0;
        vec3 visTarget = lOrigin;
        float reach = 1.0;

        if (lKind == 0) {
            // Exact ray-plane reflection intersection against rectangular area light
            float denom = dot(R, lDir);
            vec3 rel = localPos - lOrigin;
            float pz = dot(rel, lDir);
            if (pz > 0.0 && denom < -1e-4) {
                float tHit = -pz / denom;
                if (tHit > 0.0 && tHit < range * 1.4) {
                    vec3 hitW = localPos + R * tHit;
                    vec3 hitRel = hitW - lOrigin;
                    vec2 hitXY = vec2(dot(hitRel, lRight), dot(hitRel, lUp));
                    float s = tHit * coneSlope + 0.02;
                    vec2 lo = max(hitXY - s, vec2(0.0));
                    vec2 hi = min(hitXY + s, vec2(paramA, paramB));
                    vec2 cover = clamp(hi - lo, 0.0, 2.0 * s) / (2.0 * s);
                    cov = cover.x * cover.y * 0.70;
                    vec2 midXY = (lo + hi) * 0.5;
                    visTarget = lOrigin + lRight * midXY.x + lUp * midXY.y + lDir * 0.06;
                    float dist = length(visTarget - localPos);
                    reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
                }
            }
        } else if (lKind == 1) {
            // Spotlight fixture reflection (disc of radius 0.35 at apex, attenuated by cone exposure)
            vec3 src = lOrigin + lDir * 0.16;
            vec3 toSrc = src - localPos;
            float dist = length(toSrc);
            if (dist > 0.1 && dist < range) {
                float expo = spotExposure(localPos - lOrigin, lDir, paramA, paramB, range);
                if (expo > 0.01) {
                    float alongR = dot(toSrc, R);
                    if (alongR > 0.0) {
                        vec3 perp = toSrc - R * alongR;
                        float s = alongR * coneSlope + 0.30;
                        float d2p = dot(perp, perp) / (s * s);
                        if (d2p < 1.0) {
                            float fall = 1.0 - d2p;
                            cov = fall * fall * expo * 0.45;
                            visTarget = src;
                        }
                    }
                }
            }
        } else if (lKind == 2) {
            // Point bulb reflection (Karis sphere lobe)
            vec3 toSrc = lOrigin - localPos;
            float dist = length(toSrc);
            if (dist > 0.1 && dist < range) {
                float alongR = dot(toSrc, R);
                if (alongR > 0.0) {
                    vec3 perp = toSrc - R * alongR;
                    float s = alongR * coneSlope + max(paramA, 0.20);
                    float d2p = dot(perp, perp) / (s * s);
                    if (d2p < 1.0) {
                        float fall = 1.0 - d2p;
                        reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
                        cov = fall * fall * 0.55 / (dist * 0.18 + 0.7);
                        visTarget = lOrigin;
                    }
                }
            }
        } else {
            // Linear LED strip reflection (closest point on segment to reflection ray R)
            vec3 p0 = lOrigin + lDir * 0.08;
            vec3 segDir = lRight;
            float len = paramB;
            vec3 w0 = p0 - localPos;
            float b = dot(R, segDir);
            float denom = max(1.0 - b * b, 1e-4);
            float tSeg = clamp((dot(w0, R) * b - dot(w0, segDir)) / denom, 0.0, len);
            vec3 closest = p0 + segDir * tSeg;
            vec3 toSrc = closest - localPos;
            float dist = length(toSrc);
            if (dist > 0.1 && dist < range) {
                float alongR = dot(toSrc, R);
                if (alongR > 0.0) {
                    vec3 perp = toSrc - R * alongR;
                    float s = alongR * coneSlope + max(paramA * 0.7, 0.18);
                    float d2p = dot(perp, perp) / (s * s);
                    if (d2p < 1.0) {
                        float fall = 1.0 - d2p;
                        reach = 1.0 - smoothstep(0.6, 1.0, dist / range);
                        cov = fall * fall * 0.50 / (dist * 0.15 + 0.7);
                        visTarget = closest;
                    }
                }
            }
        }

        if (cov * reach > 1e-3 && !blocked(start, visTarget)) {
            specSum += colStr * fresnel * (cov * reach);
        }
    }

    if (dot(specSum, vec3(1.0)) <= 1e-4) {
        discard;
    }
    fragColor = vec4(vec3(1.0) - exp(-Exposure * specSum), 1.0);
}
