#version 150

in vec3 Position;
in vec2 TexCoord;
in vec4 Color;

uniform mat4 Transform;

out vec2 uv;
out vec4 tint;

void main() {
    gl_Position = Transform * vec4(Position, 1.0);
    uv = TexCoord;
    tint = Color;
}
