#version 150

uniform sampler2D Sampler0;
uniform int Textured;

noperspective in vec2 skyUv;
noperspective in vec4 skyGsColor;
out vec4 fragColor;

void main() {
    // GS blend alpha is 0x80 at full source weight. RGB is a display byte, not a GS alpha value.
    vec4 gs = floor(skyGsColor + 0.0001);
    if (Textured != 0) {
        vec4 texel = texture(Sampler0, skyUv);
        float texelAlpha = floor(texel.a * 255.0 + 0.5);
        // Textured vertex RGB is 0x80; MODULATE leaves sampled RGB unchanged.
        // Alpha-test failure is FB_ONLY, so low-alpha texels still contribute.
        fragColor = vec4(texel.rgb, floor(texelAlpha * gs.a / 128.0) / 128.0);
    } else {
        fragColor = vec4(gs.rgb / 255.0, gs.a / 128.0);
    }
}
