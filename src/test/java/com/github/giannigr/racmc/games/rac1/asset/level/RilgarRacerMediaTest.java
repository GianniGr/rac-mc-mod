package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RilgarRacerMediaTest {
    @Test
    void readsPathRelativeToDataAndPreservesMarkersAndCoordinateAxes() throws Exception {
        var section = section();
        var path = RilgarRacerMedia.decodePoints(RilgarRacerMedia.pathBytes(section, 1, 3), 3, 2);

        assertEquals(new Vec3(.5, 65, .5), path.points().getFirst().position());
        assertEquals(new Vec3(2, 68, 2.75), path.points().get(1).position());
        assertEquals(-1, path.points().getFirst().marker());
        assertEquals(1, path.points().get(1).marker());
        assertEquals(2, path.points().getLast().marker());
    }

    @Test
    void rejectsUnboundedPathsAndIncorrectPointCounts() {
        var section = section();
        section.putInt(48, 4);
        assertThrows(AssetFormatException.class, () -> RilgarRacerMedia.pathBytes(section, 1, 3));
        section.putInt(48, 3);
        section.limit(section.limit() - 1);
        assertThrows(AssetFormatException.class, () -> RilgarRacerMedia.pathBytes(section, 1, 3));
        section.putInt(20, Integer.MAX_VALUE);
        assertThrows(AssetFormatException.class, () -> RilgarRacerMedia.pathBytes(section, 1, 3));
    }

    @Test
    void rejectsNonfinitePositionsAndInvalidMarkers() throws Exception {
        var data = RilgarRacerMedia.pathBytes(section(), 1, 3);
        data.putFloat(28, 1.5f);
        assertThrows(AssetFormatException.class, () -> RilgarRacerMedia.decodePoints(data, 3, 2));
        data.putFloat(28, 4);
        assertThrows(AssetFormatException.class, () -> RilgarRacerMedia.decodePoints(data, 3, 2));
        data.putFloat(28, -1).putFloat(16, Float.NaN);
        assertThrows(AssetFormatException.class, () -> RilgarRacerMedia.decodePoints(data, 3, 2));
    }

    private static ByteBuffer section() {
        var section = ByteBuffer.allocate(112).order(ByteOrder.LITTLE_ENDIAN);
        section.putInt(0, 2).putInt(4, 32).putInt(8, 80).putInt(20, 16);
        section.putInt(48, 3);
        section.position(64);
        section.putFloat(247).putFloat(287).putFloat(76).putFloat(-1);
        section.putFloat(249).putFloat(284).putFloat(80).putFloat(1);
        section.putFloat(250).putFloat(283).putFloat(76).putFloat(2);
        return section;
    }
}
