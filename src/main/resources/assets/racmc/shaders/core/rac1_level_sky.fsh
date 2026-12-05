#version 150

uniform sampler2D Sampler0;
uniform int SkyPass;

noperspective in vec2 skyUv;
noperspective in vec4 skyGsColor;
out vec4 fragColor;

void main() {
    // GS blend alpha is 0x80 at full source weight. RGB is a display byte, not a GS alpha value.
    vec4 gs = floor(skyGsColor + 0.0001);
    if (SkyPass != 0) {
        vec4 texel = texture(Sampler0, skyUv);
        float texelAlpha = floor(texel.a * 255.0 + 0.5);
        float weight = floor(texelAlpha * gs.a / 128.0) / 128.0;
        if (SkyPass == 2) {
            // ALPHA_1 0x48: premultiplied GS MODULATE, added to the existing colour (ONE, ONE).
            vec3 rgb = min(floor(floor(texel.rgb * 255.0 + 0.5) * gs.rgb / 128.0), vec3(255.0));
            fragColor = vec4(rgb * (weight / 255.0), 0.0);
        } else {
            // Shell vertex RGB is 0x80. Alpha-test failure is FB_ONLY, so low-alpha texels still contribute.
            fragColor = vec4(texel.rgb, weight);
        }
    } else {
        fragColor = vec4(gs.rgb / 255.0, gs.a / 128.0);
    }
}
