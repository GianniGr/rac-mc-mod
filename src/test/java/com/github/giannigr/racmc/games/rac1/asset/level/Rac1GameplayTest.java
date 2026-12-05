package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

class Rac1GameplayTest {
    @Test
    void decodesBoundedRecordsWithoutInferringActivation() throws Exception {
        var fixture = fixture();
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        fixture.putInt(0x140, 50); // A change in the art decoder's buffer cannot change the snapshot.
        var moby = gameplay.mobys().getFirst();
        assertEquals(998, moby.classId());
        assertEquals(42, moby.identityWord());
        assertEquals(-1, moby.groupIndex());
        assertEquals(12, moby.pivot().x());
        var parameters = gameplay.parameters(moby.parameterIndex()).value().orElseThrow();
        assertEquals(8, parameters.size());
        assertEquals(-1, parameters.word(0));
        assertEquals(5, parameters.word(4));
        assertThrows(AssetFormatException.class, () -> parameters.word(5));
        assertEquals(23, gameplay.cuboid(0).value().orElseThrow().centre().x());
        var path = gameplay.path(0).value().orElseThrow();
        assertEquals(34, path.points().getFirst().source().x());
        assertEquals(123, path.points().getFirst().auxiliaryWord());
        assertThrows(UnsupportedOperationException.class, () -> path.points().clear());
    }

    @Test
    void distinguishesMissingBlocksAuthoredNoneAndMalformedLinks() throws Exception {
        var fixture = fixture();
        fixture.putInt(0x70, 0).putInt(0x74, 0x210);
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        assertEquals(Rac1Gameplay.LinkState.MISSING, gameplay.path(0).state());
        assertEquals(Rac1Gameplay.LinkState.AUTHORED_NONE, gameplay.path(-1).state());
        assertThrows(AssetFormatException.class, () -> gameplay.path(-2));
        assertThrows(AssetFormatException.class, () -> gameplay.cuboid(1));
        assertThrows(AssetFormatException.class, () -> gameplay.parameters(1));
    }

    @Test
    void rejectsOverflowAndRecordsThatCrossTheirOwnBlock() throws Exception {
        var fixture = fixture();
        fixture.putInt(0x44, -4);
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 1));
        fixture.putInt(0x44, 0xa0).putInt(0xa0, Integer.MAX_VALUE);
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 1));
        fixture.putInt(0xa0, 1).putInt(0x134, 0x40); // PVAR reaches the next block.
        fixture.putInt(0x230, Integer.MAX_VALUE);
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        assertThrows(AssetFormatException.class, () -> gameplay.parameters(0));
        assertThrows(AssetFormatException.class, () -> gameplay.path(0));
        fixture.putFloat(0xe0, Float.NaN);
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 1));
    }

    @Test
    void pathCannotConsumeTheNextPathHeaderAsPoints() throws Exception {
        var fixture = fixture();
        fixture.putInt(0x210, 2).putInt(0x224, 0x10);
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        assertThrows(AssetFormatException.class, () -> gameplay.path(0));
    }

    private static ByteBuffer fixture() {
        var bytes = ByteBuffer.allocate(0x260).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, 0xa0).putInt(0x54, 0x130).putInt(0x58, 0x140)
                .putInt(0x60, 0x160).putInt(0x70, 0x210);
        bytes.putInt(0xa0, 1).putInt(0xb0, 0x78).putInt(0xbc, 42).putInt(0xc8, 998)
                .putFloat(0xcc, 1).putFloat(0xe0, 12).putInt(0xf8, -1);
        bytes.putInt(0x134, 8).putInt(0x140, -1).putInt(0x144, 5);
        bytes.putInt(0x160, 1).putFloat(0x1a0, 23);
        bytes.putInt(0x210, 1).putInt(0x214, 0x20).putInt(0x218, 0x20)
                .putInt(0x230, 1).putFloat(0x240, 34).putInt(0x24c, 123);
        return bytes;
    }
}
