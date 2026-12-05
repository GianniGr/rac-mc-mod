package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RilgarSewerMediaTest {
    private static final int PARAM_TABLE = 0x100;
    private static final int PARAM_DATA = 0x3000;
    private static final int PARAM_SIZE = 64;
    private static final int MOBY_COUNT = 1431;
    private static final int MOBY_TABLE = 0x4000;

    @Test
    void oneVerifiedCatalogSuppliesTheExactAuthoredAnchors() throws Exception {
        var fixture = level();
        var result = RilgarSewerMedia.targets(Rac1Gameplay.decode(fixture.gameplay, MOBY_COUNT));
        var catalog = result.value();
        assertEquals(List.of(Support.PLAYABLE, Support.PLAYABLE, Support.PLAYABLE),
                result.coverage().stream().map(report -> report.support()).toList());
        assertSame(catalog, AuthoredVersaTargets.forArt(Rac1ArtLevel.RILGAR_RACE_COURSE));
        assertNull(AuthoredVersaTargets.forProfile(RilgarCollisionProfile.DISTRICT));
        var targets = catalog.targets();
        assertEquals(List.of(Kind.PULL, Kind.SWING, Kind.SWING), targets.stream().map(t -> t.kind()).toList());
        assertEquals(List.of(1029L, 1030L, 1031L),
                targets.stream().map(t -> t.identity().placement().getLeastSignificantBits()).toList());
        assertEquals(List.of(0x72696c6761720002L, 0x72696c6761720002L, 0x72696c6761720002L),
                targets.stream().map(t -> t.identity().placement().getMostSignificantBits()).toList());
        assertEquals(List.of(new Vec3(20.032958984375, 61.85522651672363, 87.17570877075195),
                new Vec3(40.27973175048828, 60.88250160217285, 97.46394729614258),
                new Vec3(53.460784912109375, 60.88250160217285, 106.7831802368164)),
                targets.stream().map(t -> t.anchor()).toList());
    }

    @Test
    void alteredPlacementOrUnverifiedEligibilityCannotEnroll() {
        var missing = level();
        missing.rows.putInt(1031 * Rac1LevelMobys.STRIDE + 0x18, 0);
        assertRefused(missing);

        var wrongAnchor = level();
        wrongAnchor.rows.putFloat(1029 * Rac1LevelMobys.STRIDE + 0x38, 72f);
        assertRefused(wrongAnchor);

        var gated = level();
        gated.gameplay.putInt(PARAM_DATA + PARAM_SIZE + 0x30, 42);
        assertRefused(gated);

        var linked = level();
        linked.gameplay.putInt(PARAM_DATA + PARAM_SIZE + 0x3c, 42);
        assertRefused(linked);

        var wrongUid = level();
        wrongUid.rows.putInt(1030 * Rac1LevelMobys.STRIDE + 0x0c, 58);
        assertRefused(wrongUid);

        var wrongIndex = level();
        wrongIndex.rows.putInt(1030 * Rac1LevelMobys.STRIDE + 0x58, 1068);
        assertRefused(wrongIndex);

        var extraTarget = level();
        extraTarget.rows.putInt(1032 * Rac1LevelMobys.STRIDE + 0x18, 803);
        assertRefused(extraTarget);

        var extendedRecord = level();
        extendedRecord.gameplay.putInt(PARAM_TABLE + 1068 * 8 + 4, PARAM_SIZE + Integer.BYTES);
        assertRefused(extendedRecord);

        var spillsIntoNextSection = level();
        spillsIntoNextSection.gameplay.putInt(0x5c, PARAM_DATA + PARAM_SIZE * 3 - 1);
        assertRefused(spillsIntoNextSection);
    }

    @Test
    void rejectsAnotherEditionWithoutChangingTheDistrictProfile() throws Exception {
        var ntsc = "a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9";
        var pal = "10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1";
        RilgarSewerMedia.requireEdition(Rac1DiscRevision.NTSC_U_V1_00, ntsc);
        RilgarSewerMedia.requireEdition(Rac1DiscRevision.PAL_V2_00, pal);
        assertThrows(AssetFormatException.class, () -> RilgarSewerMedia.requireEdition(Rac1DiscRevision.PAL_V2_00, ntsc));
    }

    private static void assertRefused(Fixture fixture) {
        assertThrows(AssetFormatException.class,
                () -> RilgarSewerMedia.targets(Rac1Gameplay.decode(fixture.gameplay, MOBY_COUNT)));
    }

    private static Fixture level() {
        int stride = Rac1LevelMobys.STRIDE;
        var gameplay = buffer(MOBY_TABLE + 0x10 + MOBY_COUNT * stride);
        var rows = gameplay.slice(MOBY_TABLE + 0x10, MOBY_COUNT * stride).order(ByteOrder.LITTLE_ENDIAN);
        for (int at = 0; at < rows.capacity(); at += stride) rows.putInt(at, stride);
        gameplay.putInt(0x44, MOBY_TABLE).putInt(MOBY_TABLE, MOBY_COUNT)
                .putInt(0x54, PARAM_TABLE).putInt(0x58, PARAM_DATA);
        row(rows, gameplay, 0, 758, 273.043945f, 171.432388f, 71.806969f);
        row(rows, gameplay, 1, 803, 300.039642f, 157.714737f, 70.510002f);
        row(rows, gameplay, 2, 803, 317.61438f, 145.289093f, 70.510002f);
        return new Fixture(gameplay, rows);
    }

    private static void row(ByteBuffer rows, ByteBuffer gameplay, int index, int clazz, float x, float y, float z) {
        int at = (1029 + index) * Rac1LevelMobys.STRIDE;
        int parameter = 1066 + index;
        rows.putInt(at + 0xc, 58 + index).putInt(at + 0x18, clazz).putFloat(at + 0x1c, 1)
                .putFloat(at + 0x30, x).putFloat(at + 0x34, y).putFloat(at + 0x38, z)
                .putInt(at + 0x58, parameter);
        int entry = PARAM_TABLE + parameter * 8;
        int base = PARAM_DATA + index * PARAM_SIZE;
        gameplay.putInt(entry, index * PARAM_SIZE).putInt(entry + 4, PARAM_SIZE)
                .putInt(base, clazz == 803 ? 1 : 0).putInt(base + 0x1c, -1)
                .putInt(base + 0x30, -1).putInt(base + 0x3c, -1);
    }

    private static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private record Fixture(ByteBuffer gameplay, ByteBuffer rows) {}
}
