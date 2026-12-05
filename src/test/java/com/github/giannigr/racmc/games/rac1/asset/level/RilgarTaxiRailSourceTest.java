package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

final class RilgarTaxiRailSourceTest {
    @Test
    void missingOrOverflowedPlacementRecordsCannotBecomeARoute() {
        assertThrows(AssetFormatException.class, () -> RilgarTaxiRailSource.decode(ByteBuffer.allocate(0x70)));
        var header = ByteBuffer.allocate(0x100).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x44, Integer.MAX_VALUE);
        assertThrows(AssetFormatException.class, () -> RilgarTaxiRailSource.decode(header));
        header.putInt(0x44, 0x80).putInt(0x80, 1346).putInt(0x60, 0x84).putInt(0x84, 33);
        assertThrows(AssetFormatException.class, () -> RilgarTaxiRailSource.decode(header));
    }
}
