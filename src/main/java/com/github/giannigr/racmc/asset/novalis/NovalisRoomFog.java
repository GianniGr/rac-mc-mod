package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.require;

import com.github.giannigr.racmc.asset.AssetFormatException;
import java.nio.ByteBuffer;

/** Level-init fog for the isolated visit; the surveyed room route does not enter a fog zone. */
public record NovalisRoomFog(int rgb, float near, float far, float nearIntensity, float farIntensity) {
    static NovalisRoomFog read(ByteBuffer gameplay) throws AssetFormatException {
        // PAL OpenRAC 84bd565 level_gameplay_loading.c:648–667 and NTSC ReRAC ae1e343
        // game_camera_fog.md §5: distances are in 1/1024 source units; F=255 means clear.
        require(fits(gameplay, 0, 4), "Missing gameplay header for fog");
        int settings = gameplay.getInt(0);
        require(settings > 0 && fits(gameplay, settings, 0x28), "Missing level fog settings");
        int r = gameplay.getInt(settings + 0x0c);
        int g = gameplay.getInt(settings + 0x10);
        int b = gameplay.getInt(settings + 0x14);
        float near = gameplay.getFloat(settings + 0x18) / 1024;
        float far = gameplay.getFloat(settings + 0x1c) / 1024;
        float nearF = gameplay.getFloat(settings + 0x20);
        float farF = gameplay.getFloat(settings + 0x24);
        require(((r | g | b) & ~255) == 0 && near >= 0 && far > near && Float.isFinite(far)
                && nearF <= 255 && nearF > farF && farF >= 0, "Invalid level fog settings");
        return new NovalisRoomFog(r << 16 | g << 8 | b, near, far, nearF, farF);
    }
}
