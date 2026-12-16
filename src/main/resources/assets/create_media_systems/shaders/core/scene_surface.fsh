#version 150

// Runtime single-pass chunk-section fragment shader for SceneLights:
// 1) Baked GPU Surface Cache (Sampler1: all AREA_RECT + POINT + STRIP + 1-bounce colored GI across all lights).
// 2) Per-pixel razor-sharp analytic SPOT cones with bilinear 4-tap PCF quarter-block shadows (SpotShadowAtlas).
// No ternaries inside expressions: Veil compatibility.

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Lights;
uniform sampler2D SpotShadowAtlas;
uniform float AtlasSize;
uniform float Exposure;
uniform int HasBaked;
uniform int SpotCount;

in vec2 texCoord0;
in vec3 tint;
in vec3 localPos;
in vec3 localNormal;
in vec2 quadLocalUV;
flat in ivec2 quadTile;

out vec4 fragColor;

// Smooth bilinear 4-tap PCF over the spotlight's cached 256x256 R32F shadow atlas tile (0 DDA steps per pixel).
float sampleSpotShadow(vec3 off, vec3 dir, vec3 right, vec3 up, float frustumTan, float u0, float v0) {
    float d = length(off);
    float alongP = dot(off, dir);
    if (alongP <= 0.05) {
        return 1.0;
    }
    vec2 uv = vec2(dot(off, right), dot(off, up)) / (alongP * frustumTan) * 0.5 + 0.5;
    if (any(lessThan(uv, vec2(0.0))) || any(greaterThan(uv, vec2(1.0)))) {
        return 0.0;
    }
    vec2 fCoord = uv * 256.0 - 0.5;
    ivec2 i0 = clamp(ivec2(floor(fCoord)), ivec2(0), ivec2(254));
    vec2 frac = clamp(fCoord - vec2(i0), vec2(0.0), vec2(1.0));
    ivec2 tileBase = ivec2(int(u0 * 2048.0 + 0.5), int(v0 * 2048.0 + 0.5));
    float bias = 0.14 + d * 0.004;
    float s00 = 0.0;
    float s10 = 0.0;
    float s01 = 0.0;
    float s11 = 0.0;
    if (d <= texelFetch(SpotShadowAtlas, tileBase + i0, 0).r + bias) s00 = 1.0;
    if (d <= texelFetch(SpotShadowAtlas, tileBase + i0 + ivec2(1, 0), 0).r + bias) s10 = 1.0;
    if (d <= texelFetch(SpotShadowAtlas, tileBase + i0 + ivec2(0, 1), 0).r + bias) s01 = 1.0;
    if (d <= texelFetch(SpotShadowAtlas, tileBase + i0 + ivec2(1, 1), 0).r + bias) s11 = 1.0;
    return mix(mix(s00, s10, frac.x), mix(s01, s11, frac.x), frac.y);
}

void main() {
    vec4 texel = texture(Sampler0, texCoord0);
    if (texel.a < 0.1) {
        discard;
    }

    vec3 bakedIrradiance = vec3(0.0);
    if (HasBaked != 0) {
        vec2 sub4 = vec2(0.5) + clamp(quadLocalUV, 0.0, 1.0) * 3.0;
        vec2 uv = (vec2(quadTile * 4) + sub4) / AtlasSize;
        bakedIrradiance = texture(Sampler1, uv).rgb;
    }

    vec3 spotIrradiance = vec3(0.0);
    if (SpotCount > 0) {
        vec3 N = normalize(localNormal);
        for (int i = 0; i < 16; i++) {
            if (i >= SpotCount) break;
            vec4 d0 = texelFetch(Lights, ivec2(0, i), 0);
            vec4 d1 = texelFetch(Lights, ivec2(1, i), 0);
            vec3 offset = localPos - d0.xyz;
            float along = dot(offset, d1.xyz);
            if (along <= 0.0 || along >= d1.w) continue;
            vec4 d2 = texelFetch(Lights, ivec2(2, i), 0);
            float radius = max(0.08, along * d2.w);
            float perp2 = max(0.0, dot(offset, offset) - along * along);
            if (perp2 >= radius * radius) continue;
            float dist = sqrt(perp2 + along * along);
            float facing = dot(N, -offset / max(dist, 1e-4));
            if (facing <= 0.0) continue;
            vec4 d3 = texelFetch(Lights, ivec2(3, i), 0);
            float radial = sqrt(perp2) / radius;
            float e = clamp((1.0 - radial) / d3.w, 0.0, 1.0);
            float reach = clamp((d1.w - along) / max(1.0, d1.w * 0.2), 0.0, 1.0);
            float expo = e * e * (3.0 - 2.0 * e) * reach;
            if (expo <= 1e-4) continue;
            vec4 d4 = texelFetch(Lights, ivec2(4, i), 0);
            float vis = 1.0;
            if (d0.w >= 0.0) {
                vec4 d5 = texelFetch(Lights, ivec2(5, i), 0);
                vis = sampleSpotShadow(localPos + N * 0.07 - d0.xyz, d1.xyz, d2.xyz, d3.xyz, d4.w, d0.w, d5.x);
            }
            if (vis <= 1e-4) continue;
            spotIrradiance += d4.rgb * (0.34 * expo * facing * vis);
        }
    }

    if (dot(bakedIrradiance + spotIrradiance, vec3(1.0)) <= 1e-4) {
        discard;
    }
    vec3 baseAlbedo = texel.rgb * tint;
    vec3 diffuseAlbedo = mix(baseAlbedo, vec3(1.0), 0.06);
    vec3 spotAlbedo = mix(baseAlbedo, vec3(1.0), 0.22);
    vec3 combined = diffuseAlbedo * bakedIrradiance + spotAlbedo * spotIrradiance;
    vec3 lit = vec3(1.0) - exp(-Exposure * combined);
    fragColor = vec4(lit, 1.0);
}
