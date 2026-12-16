#version 150

// A display's area light, soft shadows, 1-bounce colored GI, PBR glossy/water reflections, and entity model shadows.
// Uses DisplayShadows' baked 4x4 sub-block 8-zone visibility atlas + 2x2 GI atlas (ZERO per-pixel voxel DDA!),
// Hill/Heitz fast polynomial formFactor (zero acos/sin), and stratified 8-ray capped-box entity shadows.
// No ternaries inside expressions: Veil compatibility.

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

uniform vec2 PictureSize;
uniform mat4 ToScreen;
uniform vec3 CameraPos;
uniform int BandHeight;
uniform float Range;
uniform float Strength;
uniform float Specular;
uniform float GameTime;
uniform vec3 Bodies[16];
uniform int BodyCount;
uniform vec4 Parts[192];
uniform int PartEnds[8];
uniform vec2 Sources[8];

in vec2 texCoord0;
in vec4 material;
in vec3 localPos;
in vec3 localNormal;
in vec2 quadLocalUV;
flat in ivec2 quadTile;

out vec4 fragColor;

const float PI = 3.14159265;
const float EXPOSURE = 12.0;
const float BOUNCE = 1.5;
const float BODY_SOURCE = 1.0;

float level(float footprint) {
    vec2 size = vec2(textureSize(Sampler1, 0));
    float texelsPerBlock = max(size.x / PictureSize.x, size.y / PictureSize.y);
    return clamp(log2(max(footprint * texelsPerBlock, 1.0)), 0.0, floor(log2(max(size.x, size.y))));
}

vec3 video(vec2 at, float lod) {
    at = clamp(at, vec2(0.0), PictureSize);
    return textureLod(Sampler1, vec2(at.x / PictureSize.x, 1.0 - at.y / PictureSize.y), lod).rgb;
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
    if (config == 0) {
        return;
    }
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

// Fast rational fit for cross(a, b) * (theta / (2*PI * sin(theta))) after Heitz/Hill LTC (6-digit accuracy, 0 acos/sin).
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

float formFactor(vec3 P, vec3 N) {
    vec3 up = vec3(0.0, 1.0, 0.0);
    if (abs(N.y) > 0.99) {
        up = vec3(1.0, 0.0, 0.0);
    }
    vec3 t1 = normalize(cross(N, up));
    vec3 t2 = cross(N, t1);
    mat3 toFrame = transpose(mat3(t1, t2, N));
    vec3 L[5];
    L[0] = toFrame * (vec3(0.0, 0.0, 0.0) - P);
    L[1] = toFrame * (vec3(PictureSize.x, 0.0, 0.0) - P);
    L[2] = toFrame * (vec3(PictureSize, 0.0) - P);
    L[3] = toFrame * (vec3(0.0, PictureSize.y, 0.0) - P);
    L[4] = L[3];
    int n;
    clipToHorizon(L, n);
    if (n == 0) {
        return 0.0;
    }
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

vec3 specular(vec3 P, vec3 N, float roughness, float f0, vec3 albedo) {
    vec3 V = normalize(CameraPos - P);
    float facing = dot(N, V);
    if (facing <= 0.0) {
        return vec3(0.0);
    }
    vec3 R = reflect(-V, N);
    if (R.z > -1e-4) {
        return vec3(0.0);
    }
    float t = -P.z / R.z;
    vec2 hit = (P + R * t).xy;
    float s = t * max(roughness * roughness * 1.5, 0.004) + 0.01;
    vec2 lo = max(hit - s, vec2(0.0));
    vec2 hi = min(hit + s, PictureSize);
    vec2 cover = clamp(hi - lo, 0.0, 2.0 * s) / (2.0 * s);
    float coverage = cover.x * cover.y;
    if (coverage <= 0.0) {
        return vec3(0.0);
    }
    vec3 light = video((lo + hi) * 0.5, level(2.0 * s));
    vec3 F0 = vec3(f0);
    if (f0 > 0.5) {
        F0 = albedo;
    }
    vec3 fresnel = F0 + (max(vec3(1.0 - roughness), F0) - F0) * pow(1.0 - facing, 5.0);
    return fresnel * light * coverage;
}

float narrowed() {
    return min(1.0, BODY_SOURCE / max(PictureSize.x, PictureSize.y));
}

vec2 least[8];
vec2 most[8];
vec2 middles[8];
int begins[8];
int ends[8];
int bodies;

void shadows(vec3 P) {
    bodies = 0;
    if (BodyCount <= 0) return;
    vec2 reach = PictureSize * 0.5 * narrowed();
    int next = 0;
    for (int b = 0; b < 8; b++) {
        if (b >= BodyCount) break;
        int begin = next;
        next = PartEnds[b];
        vec3 lo = Bodies[2 * b];
        vec3 hi = Bodies[2 * b + 1];
        hi.z = min(hi.z, P.z - 0.01);
        if (hi.z <= lo.z) continue;
        vec2 from = vec2(1e9);
        vec2 to = vec2(-1e9);
        for (int c = 0; c < 8; c++) {
            vec3 corner = mix(lo, hi, vec3(c & 1, (c >> 1) & 1, c >> 2));
            vec2 on = P.xy + (corner.xy - P.xy) * (P.z / (P.z - corner.z));
            from = min(from, on);
            to = max(to, on);
        }
        vec2 middle = clamp(Sources[b], reach, PictureSize - reach);
        if (any(greaterThan(from, middle + reach)) || any(lessThan(to, middle - reach))) continue;
        middles[bodies] = middle;
        least[bodies] = from;
        most[bodies] = to;
        begins[bodies] = begin;
        ends[bodies] = next;
        bodies += 1;
    }
}

bool hides(int b, vec3 P, vec3 d) {
    for (int p = begins[b]; p < ends[b]; p++) {
        vec3 o = vec3(dot(Parts[3 * p], vec4(P, 1.0)), dot(Parts[3 * p + 1], vec4(P, 1.0)),
                dot(Parts[3 * p + 2], vec4(P, 1.0)));
        vec3 along = vec3(dot(Parts[3 * p].xyz, d), dot(Parts[3 * p + 1].xyz, d), dot(Parts[3 * p + 2].xyz, d));
        along += vec3(lessThan(abs(along), vec3(1e-6))) * 1e-6;
        vec3 one = -o / along;
        vec3 two = (1.0 - o) / along;
        vec3 enters = min(one, two);
        vec3 leaves = max(one, two);
        float enter = max(max(enters.x, enters.y), enters.z);
        float leave = min(min(leaves.x, leaves.y), leaves.z);
        if (enter < leave && leave > 0.0 && enter < 1.0) return true;
    }
    return false;
}

// Evaluates 8 screen zones (4 columns x 2 rows) using pre-baked 4x4 bilinear visibility tiles + optional 8-ray entity shadows.
vec4 evaluateLight(vec3 P, vec3 N, vec3 average, vec4 visLow, vec4 visHigh) {
    float zoneShare = PictureSize.x * PictureSize.y / 8.0;
    float lod = level(1.5 * sqrt(zoneShare));
    float whole = 0.0;
    vec4 lit = vec4(0.0);
    float narrow = narrowed();
    vec3 sent = vec3(0.0);
    vec3 stopped = vec3(0.0);

    for (int halfIdx = 0; halfIdx < 2; halfIdx++) {
        vec4 vRow = visLow;
        if (halfIdx == 1) vRow = visHigh;
        float sy = ((float(halfIdx) + 0.5) / 2.0) * PictureSize.y;
        for (int col = 0; col < 4; col++) {
            float sx = ((float(col) + 0.5) / 4.0) * PictureSize.x;
            vec3 zonePos = vec3(sx, sy, 0.05);
            float through = vRow[col];
            vec3 picture = vec3(0.0);
            if (bodies > 0 || through > 0.0) {
                picture = video(zonePos.xy, lod);
            }
            if (bodies > 0) {
                sent += picture;
                // 8 stratified samples across the narrowed body shadow source (1 per zone).
                for (int b = 0; b < bodies; b++) {
                    vec2 on = middles[b] + (zonePos.xy - PictureSize * 0.5) * narrow;
                    if (any(lessThan(on, least[b])) || any(greaterThan(on, most[b]))) continue;
                    if (hides(b, P, vec3(on, 0.05) - P)) {
                        stopped += picture;
                        break;
                    }
                }
            }
            vec3 d = zonePos - P;
            float facing = dot(N, d);
            if (facing <= 0.0) continue;
            float r2 = dot(d, d) + zoneShare;
            float w = facing / (r2 * r2);
            whole += w;
            if (through > 0.0) {
                lit += w * through * vec4(picture, 1.0);
            }
        }
    }
    if (whole > 0.0) {
        lit /= whole;
    } else {
        lit = vec4(average, 1.0);
    }
    if (bodies > 0) {
        vec3 kept = vec3(1.0) - stopped / max(sent, vec3(1e-20));
        lit *= vec4(kept, dot(kept, vec3(1.0 / 3.0)));
    }
    return lit;
}

void main() {
    vec3 P = localPos;
    if (P.z <= 0.0) {
        discard;
    }
    float distanceToScreen = distance(P, vec3(clamp(P.xy, vec2(0.0), PictureSize), 0.0));
    if (distanceToScreen >= Range) {
        discard;
    }
    bool water = material.a < 0.5;
    vec3 N = normalize(localNormal);
    vec3 albedo = vec3(0.0);
    if (water) {
        float t = GameTime * 1200.0;
        vec2 w = P.xz;
        N = normalize(vec3(0.03 * (sin(w.x * 1.7 + t * 1.3) + 0.6 * sin(w.y * 2.3 - t * 1.1 + w.x * 0.7)), 1.0,
                0.03 * (cos(w.y * 1.9 + t * 1.5) + 0.6 * cos(w.x * 2.1 + w.y * 0.9 + t * 0.9))));
    } else {
        vec4 texel = texture(Sampler0, texCoord0);
        if (texel.a < 0.1) {
            discard;
        }
        albedo = texel.rgb;
    }

    vec2 texSize = vec2(textureSize(Sampler2, 0));
    vec2 sub4 = clamp(quadLocalUV * 4.0, vec2(0.5), vec2(3.5));
    vec2 base4 = vec2(quadTile * 4);
    vec4 visLow = texture(Sampler2, (base4 + sub4) / texSize);
    vec4 visHigh = texture(Sampler2, (base4 + vec2(0.0, float(BandHeight)) + sub4) / texSize);

    vec2 sub2 = clamp(quadLocalUV * 2.0, vec2(0.5), vec2(1.5));
    vec2 base2 = vec2(float(quadTile.x * 2), float(BandHeight * 2 + quadTile.y * 2));
    vec3 bounceRoot = texture(Sampler2, (base2 + sub2) / texSize).rgb;

    float visSum = dot(visLow + visHigh, vec4(1.0));
    float bounceSum = dot(bounceRoot, vec3(1.0));
    if (visSum <= 1e-4 && bounceSum <= 1e-4) {
        discard;
    }

    vec2 size = vec2(textureSize(Sampler1, 0));
    vec3 average = textureLod(Sampler1, vec2(0.5), floor(log2(max(size.x, size.y)))).rgb;
    vec3 light = vec3(0.0);
    if (visSum <= 1e-4) {
        if (water) {
            discard;
        }
        vec3 bounced = bounceRoot * bounceRoot;
        light = albedo * (BOUNCE * average * bounced);
    } else {
        shadows(P);
        vec4 lit = evaluateLight(P, normalize(localNormal), average, visLow, visHigh);
        if (!water) {
            vec3 bounced = bounceRoot * bounceRoot;
            light = albedo * (formFactor(P, N) * lit.rgb + BOUNCE * average * bounced);
        }
        float roughness = material.r;
        if (Specular > 0.5 && roughness < 0.75 && lit.a > 0.0) {
            light += specular(P, N, roughness, material.g, albedo) * lit.a;
        }
    }
    float reach = 1.0 - smoothstep(0.6, 1.0, distanceToScreen / Range);
    fragColor = vec4((vec3(1.0) - exp(-EXPOSURE * Strength * light)) * reach, 1.0);
}
