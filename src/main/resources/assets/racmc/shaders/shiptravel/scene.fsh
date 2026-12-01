#version 150

uniform sampler2D Picture;
uniform int Textured;
uniform float AlphaTest;
uniform float RgbScale;

in vec2 uv;
in vec4 tint;

out vec4 fragColor;

void main() {
    fragColor = tint * (Textured != 0 ? texture(Picture, uv) : vec4(1.0));
    fragColor.rgb *= RgbScale;
    if (fragColor.a < AlphaTest) {
        discard;
    }
}
