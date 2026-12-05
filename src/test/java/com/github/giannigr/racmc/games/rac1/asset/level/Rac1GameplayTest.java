package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.junit.jupiter.api.Test;

class Rac1GameplayTest {
    @Test
    void preservesRawSpawnOperandsWithoutChangingMobyAccessors() throws Exception {
        var fixture = fixture().putInt(0xb4, 15).putInt(0xb8, 0x13).putInt(0xc0, -123).putInt(0xc4, 456)
                .putInt(0x100, 54);
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        fixture.putInt(0xb4, 4);
        assertEquals(new Rac1Gameplay.SpawnOperands(15, 0x13, 42, -123, 456), gameplay.spawnOperands(0));
        assertEquals(0x13, gameplay.mobys().getFirst().visitFlags());
        assertEquals(42, gameplay.mobys().getFirst().identityWord());
        assertEquals(54, gameplay.rootedOperand(0));
        assertThrows(IndexOutOfBoundsException.class, () -> gameplay.spawnOperands(1));
    }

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

    @Test
    void mobyGroupUsesUnalignedNativeBaseAndKeepsRawRowOrderIncludingFinalMember() throws Exception {
        var gameplay = Rac1Gameplay.decode(groupFixture(), 3);
        assertEquals(-1, gameplay.mobys().get(2).groupIndex());
        var rows = gameplay.mobyGroup(0).value().orElseThrow();
        assertEquals(List.of(2, 0), rows);
        assertThrows(UnsupportedOperationException.class, () -> rows.add(1));
        assertEquals(List.of(1, 1), gameplay.mobyGroup(1).value().orElseThrow());
    }

    @Test
    void mobyGroupDistinguishesAbsenceFromAnInvalidIndexOrTable() throws Exception {
        var fixture = groupFixture();
        var gameplay = Rac1Gameplay.decode(fixture, 3);
        assertEquals(Rac1Gameplay.LinkState.AUTHORED_NONE, gameplay.mobyGroup(-1).state());
        assertEquals(Rac1Gameplay.LinkState.AUTHORED_NONE, gameplay.mobyGroup(2).state());
        assertThrows(AssetFormatException.class, () -> gameplay.mobyGroup(-2));
        assertThrows(AssetFormatException.class, () -> gameplay.mobyGroup(3));
        fixture.putInt(0x48, 0);
        assertEquals(Rac1Gameplay.LinkState.MISSING, Rac1Gameplay.decode(fixture, 3).mobyGroup(0).state());
        fixture.putInt(0x48, 0x230).putInt(0x230, Integer.MAX_VALUE);
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 3).mobyGroup(0));
        fixture.putInt(0x230, 3).putInt(0x234, 14); // Extends into the next gameplay block.
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 3).mobyGroup(2));
        fixture.putInt(0x234, 7); // A member pool cannot end in half a u16.
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 3).mobyGroup(0));
    }

    @Test
    void malformedMobyGroupDoesNotHideItsValidNeighbour() throws Exception {
        var fixture = groupFixture();
        fixture.putShort(0x24e, (short) 0); // No final member before the next group's start.
        var unterminated = Rac1Gameplay.decode(fixture, 3);
        assertThrows(AssetFormatException.class, () -> unterminated.mobyGroup(0));
        assertEquals(List.of(1, 1), unterminated.mobyGroup(1).value().orElseThrow());
        fixture.putShort(0x24e, (short) 0x8003); // Even a final entry must name a real row.
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 3).mobyGroup(0));
        fixture.putInt(0x240, 1);
        var oddOffset = Rac1Gameplay.decode(fixture, 3);
        assertThrows(AssetFormatException.class, () -> oddOffset.mobyGroup(0));
        assertEquals(List.of(1, 1), oddOffset.mobyGroup(1).value().orElseThrow());
        fixture.putInt(0x240, 8); // The next two bytes are in section padding, outside the member extent.
        assertThrows(AssetFormatException.class, () -> Rac1Gameplay.decode(fixture, 3).mobyGroup(0));
    }

    @Test
    void cylinderReadsOnlyItsBoundedTableAndKeepsBothTransforms() throws Exception {
        var fixture = fixture().limit(0x400).putInt(0x68, 0x280).putInt(0x74, 0x390);
        fixture.putInt(0x280, 2).putFloat(0x290, 2).putFloat(0x2a4, 3).putFloat(0x2b8, 8)
                .putFloat(0x2c8, 42).putFloat(0x2d0, 0.5f).putFloat(0x2fc, Float.NaN).putFloat(0x308, 1)
                .putFloat(0x338, 4);
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        var first = gameplay.cylinder(0).value().orElseThrow();
        assertEquals(2, first.axes().x().x());
        assertEquals(3, first.axes().y().y());
        assertEquals(8, first.axes().z().z());
        assertEquals(42, first.centre().z());
        assertEquals(0.5f, first.inverseAxes().x().x());
        assertEquals(1, first.rotation().z());
        assertEquals(4, gameplay.cylinder(1).value().orElseThrow().axes().z().z());
        assertNotEquals(first.sha256(), gameplay.cylinder(1).value().orElseThrow().sha256());
        assertEquals(Rac1Gameplay.LinkState.AUTHORED_NONE, gameplay.cylinder(-1).state());
        assertThrows(AssetFormatException.class, () -> gameplay.cylinder(-2));
        assertThrows(AssetFormatException.class, () -> gameplay.cylinder(2));

        assertThrows(AssetFormatException.class,
                () -> Rac1Gameplay.decode(fixture.putInt(0x74, 0x38f), 1).cylinder(0));
        assertThrows(AssetFormatException.class,
                () -> Rac1Gameplay.decode(fixture.putInt(0x74, 0x390).putInt(0x280, Integer.MAX_VALUE), 1).cylinder(0));
        assertEquals(Rac1Gameplay.LinkState.MISSING,
                Rac1Gameplay.decode(fixture.putInt(0x68, 0), 1).cylinder(0).state());
    }

    @Test
    void nonfiniteCylinderDoesNotHideItsValidNeighbour() throws Exception {
        var fixture = fixture().limit(0x400).putInt(0x68, 0x280).putInt(0x280, 2);
        fixture.putFloat(0x2e4, Float.NaN).putFloat(0x388, 7);
        var gameplay = Rac1Gameplay.decode(fixture, 1);
        assertThrows(AssetFormatException.class, () -> gameplay.cylinder(0));
        assertEquals(7, gameplay.cylinder(1).value().orElseThrow().rotation().z());
    }

    private static ByteBuffer groupFixture() {
        var bytes = ByteBuffer.allocate(0x280).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, 0xa0).putInt(0x48, 0x230).putInt(0x4c, 0x258);
        bytes.putInt(0xa0, 3).putInt(0xb0, 0x78).putInt(0x128, 0x78).putInt(0x1a0, 0x78);
        bytes.putInt(0x1e8, -1); // Row 2's own group word does not control the structural list.
        bytes.putInt(0x230, 3).putInt(0x234, 8)
                .putInt(0x240, 0).putInt(0x244, 4).putInt(0x248, -1)
                .putShort(0x24c, (short) 2).putShort(0x24e, (short) 0x8000)
                .putShort(0x250, (short) 1).putShort(0x252, (short) 0x8001);
        return bytes;
    }

    private static ByteBuffer fixture() {
        var bytes = ByteBuffer.allocate(0x400).order(ByteOrder.LITTLE_ENDIAN).limit(0x260);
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
