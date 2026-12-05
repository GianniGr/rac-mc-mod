#version 150

uniform sampler2D Sampler0;
uniform vec3 LevelFogColor;
uniform int AlphaMode;
uniform float MipBias;
uniform float WaterOpacity;
uniform vec3 DepartureSurface;
uniform int DepartureTiles;

in vec2 texCoord;
in vec3 scenePosition;
noperspective in vec4 vertexColor;
noperspective in float fogVisibility;

out vec4 fragColor;

void main() {
    if (DepartureTiles != 0 && abs(scenePosition.y - DepartureSurface.y) < (1.0 / 512.0)) {
        // The native tiles were already drawn. Keep only the original pavement around them.
        ivec2 cell = ivec2(floor(scenePosition.xz - DepartureSurface.xz));
        if (all(greaterThanEqual(cell, ivec2(0))) && all(lessThan(cell, ivec2(2)))
                && (DepartureTiles & (1 << (cell.x + 2 * cell.y))) != 0) {
            discard;
        }
    }
    vec4 texel = texture(Sampler0, texCoord, MipBias) * vertexColor;
    if (WaterOpacity < 0.0 && ((AlphaMode == 1 && texel.a < 0.5)
            || (AlphaMode == 2 && texel.a < (1.0 / 255.0)) || (AlphaMode == 3 && texel.a < 0.1))) {
        discard;
    }
    // GS MODULATE uses 128 = unity; fog affects the clamped RGB and leaves coverage alone.
    vec3 surface = clamp(texel.rgb * (255.0 / 128.0), 0.0, 1.0);
    float opacity = WaterOpacity >= 0.0 ? WaterOpacity : (AlphaMode == 2 ? texel.a : 1.0);
    fragColor = vec4(mix(LevelFogColor, surface, fogVisibility), opacity);
}
