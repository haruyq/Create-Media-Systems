#version 150

// Composites the single-pass spot_light accumulation buffer (RGB = additive light, A = product of (1 - 0.6 * opacity))
// onto the main render target with blendFuncSeparate(ONE, SRC_ALPHA, ZERO, ONE).
uniform sampler2D Sampler0;

in vec2 texCoord0;

out vec4 fragColor;

void main() {
    fragColor = texture(Sampler0, texCoord0);
}
