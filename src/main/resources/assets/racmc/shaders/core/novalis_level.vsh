#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 SceneOffset;
uniform mat4 SceneTransform;
uniform float SourceUnitsPerBlock;
uniform vec2 LevelFogDistance;
uniform vec2 LevelFogIntensity;
uniform int Chrome;

out vec2 texCoord;
out vec3 scenePosition;
noperspective out vec4 vertexColor;
noperspective out float fogVisibility;

void main() {
    scenePosition = (SceneTransform * vec4(Position, 1.0)).xyz;
    vec3 relative = scenePosition + SceneOffset;
    vec4 view = ModelViewMat * vec4(relative, 1.0);
    float depth = -view.z * SourceUnitsPerBlock;
    float fogProgress = clamp((depth - LevelFogDistance.x) /
            (LevelFogDistance.y - LevelFogDistance.x), 0.0, 1.0);
    fogVisibility = mix(LevelFogIntensity.x, LevelFogIntensity.y, fogProgress);
    vertexColor = Color;
    texCoord = UV0;
    if (Chrome != 0) {
        // The original normal-map coordinates use screen-down and forward-positive camera axes.
        vec3 viewNormal = mat3(ModelViewMat) * mat3(SceneTransform) * Normal * vec3(1.0, -1.0, -1.0);
        vec3 axis = view.xyz * vec3(1.0, -1.0, -1.0) / max(length(view.xyz), 0.0001);
        float down = axis.z * viewNormal.y - axis.y * viewNormal.z;
        float intermediate = axis.y * viewNormal.y + axis.z * viewNormal.z;
        float right = axis.z * viewNormal.x - axis.x * intermediate;
        texCoord = vec2(right, down) * 0.5 + 0.5;
        vertexColor.a *= clamp((24.0 - depth) / 16.0, 0.0, 1.0);
        view.xyz *= 0.9999;
    }
    gl_Position = ProjMat * view;
}
