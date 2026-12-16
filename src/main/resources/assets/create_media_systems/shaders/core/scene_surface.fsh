#version 150

// Runtime single-pass chunk-section fragment shader for SceneLights GPU Surface Cache:
// ONE bilinear lookup in the RGBA16F Lightmap Atlas covers ALL STATIC & STATIONARY lights (10, 48, or 100+).
// No ternaries inside expressions: Veil compatibility.

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform float AtlasSize;
uniform float Exposure;

in vec2 texCoord0;
in vec3 tint;
in vec2 quadLocalUV;
flat in ivec2 quadTile;

out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, texCoord0);
    if (texel.a < 0.1) {
        discard;
    }
    vec2 sub4 = vec2(0.5) + clamp(quadLocalUV, 0.0, 1.0) * 3.0;
    vec2 uv = (vec2(quadTile * 4) + sub4) / AtlasSize;
    vec3 irradiance = texture(Sampler1, uv).rgb;
    if (dot(irradiance, vec3(1.0)) <= 1e-4) {
        discard;
    }
    vec3 albedo = mix(texel.rgb * tint, vec3(1.0), 0.06);
    vec3 lit = vec3(1.0) - exp(-Exposure * albedo * irradiance);
    fragColor = vec4(lit, 1.0);
}
