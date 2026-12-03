package com.github.giannigr.racmc.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.junit.jupiter.api.Test;

class RilgarFloorButtonMediaTest {
    private static final int PVAR_TABLE = 0x80;
    private static final int PVAR_DATA = 0xc0;

    @Test
    void selectsTheTwoEnrolledPairsInAuthoredMirrorOrder() throws Exception {
        var fixture = new Fixture();
        var pairs = RilgarFloorButtonMedia.decode(fixture.gameplay, fixture.rows);
        assertEquals(List.of(1071, 1072), pairs.stream().map(pair -> pair.button().row()).toList());
        assertEquals(List.of(1333, 1335), pairs.stream().map(pair -> pair.mirroredLeaf().row()).toList());
        assertEquals(List.of(1334, 1336), pairs.stream().map(pair -> pair.plainLeaf().row()).toList());
    }

    @Test
    void refusesCrossLinksToAnotherKnownButtonOrToTheSewer() {
        var fixture = new Fixture();
        fixture.gameplay.putInt(PVAR_DATA + 2 * 80 + 8, 1072);
        assertThrows(AssetFormatException.class, () -> RilgarFloorButtonMedia.decode(fixture.gameplay, fixture.rows));
        fixture.gameplay.putInt(PVAR_DATA + 2 * 80 + 8, 1091);
        assertThrows(AssetFormatException.class, () -> RilgarFloorButtonMedia.decode(fixture.gameplay, fixture.rows));
    }

    @Test
    void refusesAnUnknownConditionOrInvalidParameterBounds() {
        var gated = new Fixture();
        gated.gameplay.putInt(PVAR_DATA + 8, 1);
        assertThrows(AssetFormatException.class, () -> RilgarFloorButtonMedia.decode(gated.gameplay, gated.rows));
        var truncated = new Fixture();
        truncated.gameplay.limit(PVAR_DATA + 5 * 80 + 79);
        assertThrows(AssetFormatException.class, () -> RilgarFloorButtonMedia.decode(truncated.gameplay, truncated.rows));
    }

    private static final class Fixture {
        private final ByteBuffer gameplay = ByteBuffer.allocate(PVAR_DATA + 6 * 80).order(ByteOrder.LITTLE_ENDIAN);
        private final ByteBuffer rows = ByteBuffer.allocate(1337 * Rac1LevelMobys.STRIDE).order(ByteOrder.LITTLE_ENDIAN);

        private Fixture() {
            gameplay.putInt(0x54, PVAR_TABLE);
            gameplay.putInt(0x58, PVAR_DATA);
            place(1071, 25, 830, 0, 16);
            place(1072, 26, 830, 1, 16);
            gameplay.putInt(PVAR_DATA, -1);
            gameplay.putInt(PVAR_DATA + 80, -1);
            leaf(1333, 249, 2, 1071, 1);
            leaf(1334, 250, 3, 1071, 0);
            leaf(1335, 252, 4, 1072, 1);
            leaf(1336, 253, 5, 1072, 0);
        }

        private void leaf(int row, int uid, int index, int link, int side) {
            place(row, uid, 895, index, 80);
            gameplay.putInt(PVAR_DATA + 80 * index, side);
            gameplay.putInt(PVAR_DATA + 80 * index + 8, link);
        }

        private void place(int row, int uid, int clazz, int index, int bytes) {
            int offset = row * Rac1LevelMobys.STRIDE;
            rows.putInt(offset, Rac1LevelMobys.STRIDE);
            rows.putInt(offset + 0x0c, uid);
            rows.putInt(offset + 0x18, clazz);
            rows.putFloat(offset + 0x1c, 1);
            rows.putInt(offset + 0x58, index);
            gameplay.putInt(PVAR_TABLE + 8 * index, 80 * index);
            gameplay.putInt(PVAR_TABLE + 8 * index + 4, bytes);
        }
    }
}
