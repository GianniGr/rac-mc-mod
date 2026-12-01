#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform vec3 RoomFogColor;

in vec2 texCoord0;
in vec4 vertexColor;
noperspective in float roomVisibility;

out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, texCoord0) * vertexColor;
    if (texel.a < 0.1) {
        discard;
    }

    // Keep GS modulation (128 = unity). Fog operates on its clamped RGB result and leaves alpha alone.
    vec3 surface = clamp(texel.rgb * ColorModulator.rgb, 0.0, 1.0);
    fragColor = vec4(mix(RoomFogColor, surface, roomVisibility), texel.a * ColorModulator.a);
}
