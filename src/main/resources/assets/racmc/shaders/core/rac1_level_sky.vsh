#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 SkyViewProjection;
uniform int SkyPass;

noperspective out vec2 skyUv;
noperspective out vec4 skyGsColor;

void main() {
    vec4 clip = SkyViewProjection * vec4(Position, 1.0);
    // Keep XY/W from the frame projection. There is no world near/far clipping of sky directions.
    gl_Position = SkyPass == 2 ? vec4(Position.xy, 1.0, 1.0) : vec4(clip.xy, clip.w, clip.w);
    skyUv = UV0;
    skyGsColor = Color * 255.0;
}
