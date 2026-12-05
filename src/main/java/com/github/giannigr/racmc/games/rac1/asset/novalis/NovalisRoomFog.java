package com.github.giannigr.racmc.games.rac1.asset.novalis;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import java.nio.ByteBuffer;

/** Level-init fog for the isolated visit; the surveyed room route does not enter a fog zone. */
public record NovalisRoomFog(int rgb, float near, float far, float nearIntensity, float farIntensity) {
    static NovalisRoomFog read(ByteBuffer gameplay) throws AssetFormatException {
        var fog = Rac1LevelFog.read(gameplay);
        return new NovalisRoomFog(fog.rgb(), fog.near(), fog.far(), fog.nearIntensity(), fog.farIntensity());
    }
}
