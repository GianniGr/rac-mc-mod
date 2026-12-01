#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 RoomFogDistance;
uniform vec2 RoomFogIntensity;

out vec2 texCoord0;
out vec4 vertexColor;
noperspective out float roomVisibility;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    texCoord0 = UV0;
    vertexColor = Color;

    // The room submits camera-relative block coordinates. Forward view depth is -Z in Minecraft;
    // the render type supplies the source near/far distances converted to that same block scale.
    float depthFraction = clamp((-view.z - RoomFogDistance.x) /
            (RoomFogDistance.y - RoomFogDistance.x), 0.0, 1.0);
    roomVisibility = floor(mix(RoomFogIntensity.x, RoomFogIntensity.y, depthFraction)) / 255.0;
}
