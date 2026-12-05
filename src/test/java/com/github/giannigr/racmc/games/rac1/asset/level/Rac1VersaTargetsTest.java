package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1VersaTargets.Gate.LINKED_OBJECT;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1VersaTargets.Gate.MISSION;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1VersaTargets.GateState.BLOCKED;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1VersaTargets.GateState.SATISFIED;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.PLAYABLE;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.SCENERY_ONLY;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.UNRESOLVED;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.UNSUPPORTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VersaTargets.GateEvidence;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets.Entry;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1VersaTargetsTest {
    private static final int MOBYS = 0x90;
    private static final int PARAM_TABLE = 0x300;
    private static final int PARAM_DATA = 0x320;
    private static final long NAMESPACE = 0x7654L;

    @Test
    void discoversSupportedRowsWithoutAPlanetAllowlistOrUidGuess() throws Exception {
        var source = level(758, 999, 803);
        double extraPrecision = Math.scalb(1.0, -24);
        var pin = new Entry(0, 400, Kind.PULL, 2.25 + extraPrecision, 3, 4);
        var result = Rac1VersaTargets.discover(decode(source), binding(List.of(pin)), (moby, gate, operand) -> {
            throw new AssertionError("Authored -1 must not be resolved as a link");
        });
        assertEquals(List.of("versa-target:0", "versa-target:2"), result.coverage().stream().map(Coverage::scope).toList());
        assertEquals(List.of(PLAYABLE, PLAYABLE), result.coverage().stream().map(Coverage::support).toList());
        var catalog = result.value();
        assertEquals(pin, catalog.entries().getFirst());
        assertTrue(catalog.entryAt(2).uid().isEmpty());
        var targets = catalog.targets();
        assertEquals(List.of(Kind.PULL, Kind.SWING), targets.stream().map(target -> target.kind()).toList());
        assertEquals(new Vec3(12.25 + extraPrecision, 63, 24), targets.getFirst().anchor());
        assertEquals(new Vec3(14.25, 63, 24), targets.getLast().anchor());
        assertEquals(new UUID(NAMESPACE, 2), targets.getLast().identity().placement());
        assertEquals(new BlockPos(14, 63, 24), targets.getLast().identity().pos());
        assertEquals(catalog.profile().level(), targets.getLast().identity().dimension());
    }

    @Test
    void distinguishesProvenGatesFromUnresolvedLinksAndAcceptsProvenRemoval() throws Exception {
        var source = level(758, 803, 803, 758);
        source.putInt(params(0) + 0x30, 5);
        source.putInt(params(1) + 0x3c, 20);
        source.putInt(params(2) + 0x30, 6).putInt(params(2) + 0x3c, 21);
        source.putInt(params(3) + 0x30, 7).putInt(params(3) + 0x3c, 22);
        var gameplay = decode(source);
        var binding = binding(List.of());
        var unresolved = Rac1VersaTargets.discover(gameplay, binding, GateEvidence.NONE);
        assertTrue(unresolved.value().entries().isEmpty());
        assertTrue(unresolved.coverage().stream().allMatch(report -> report.support() == UNRESOLVED));

        var staged = Rac1VersaTargets.discover(gameplay, binding, (moby, gate, operand) -> switch (moby.row()) {
            case 0 -> {
                assertEquals(MISSION, gate);
                assertEquals(5, operand);
                yield BLOCKED;
            }
            case 1 -> {
                assertEquals(LINKED_OBJECT, gate);
                assertEquals(20, operand);
                yield BLOCKED;
            }
            case 2 -> {
                assertEquals(LINKED_OBJECT, gate);
                assertEquals(21, operand);
                yield SATISFIED;
            }
            default -> Rac1VersaTargets.GateState.UNRESOLVED;
        });
        assertEquals(List.of(SCENERY_ONLY, SCENERY_ONLY, PLAYABLE, UNRESOLVED),
                staged.coverage().stream().map(Coverage::support).toList());
        assertEquals(List.of(2), staged.value().entries().stream().map(Entry::row).toList());

        var missionOnly = Rac1VersaTargets.discover(gameplay, binding,
                (moby, gate, operand) -> gate == MISSION ? SATISFIED : Rac1VersaTargets.GateState.UNRESOLVED);
        assertEquals(List.of(0), missionOnly.value().entries().stream().map(Entry::row).toList());
    }

    @Test
    void refusesMalformedMissingAndUnsupportedParametersWithoutEnrollingThem() throws Exception {
        var source = level(758, 803, 758, 803);
        source.putInt(PARAM_TABLE + 4, 60);
        source.putInt(PARAM_TABLE + 8, Integer.MAX_VALUE);
        source.putInt(moby(2) + 0x58, -1);
        source.putInt(params(3), 0);
        var staged = Rac1VersaTargets.discover(decode(source), binding(List.of()), GateEvidence.NONE);
        assertEquals(List.of(UNRESOLVED, UNRESOLVED, UNRESOLVED, UNSUPPORTED),
                staged.coverage().stream().map(Coverage::support).toList());
        assertTrue(staged.value().entries().isEmpty());

        var missing = level(758);
        missing.putInt(0x58, 0);
        var unresolved = Rac1VersaTargets.discover(decode(missing), binding(List.of()), GateEvidence.NONE);
        assertEquals(UNRESOLVED, unresolved.coverage().getFirst().support());
        assertTrue(unresolved.value().entries().isEmpty());

        var nonfinite = level(803);
        nonfinite.putFloat(moby(0) + 0x30, Float.NaN);
        assertThrows(AssetFormatException.class, () -> decode(nonfinite));
    }

    @Test
    void refusesUnknownPinsInvalidOperandsUnsupportedFlagsAndOutOfProfileAnchors() throws Exception {
        var source = level(758, 803, 803, 803);
        source.putFloat(moby(1) + 0x30, 10_000);
        source.putInt(params(2) + 0x3c, -2);
        source.putInt(moby(3) + 0x60, 0x100);
        var pins = List.of(new Entry(0, 999, Kind.PULL, 2.25, 3, 4), new Entry(6, Kind.PULL, 2, 3, 4));
        var staged = Rac1VersaTargets.discover(decode(source), binding(pins), (moby, gate, operand) -> {
            throw new AssertionError("An invalid operand must not be resolved");
        });
        assertEquals(List.of(UNRESOLVED, SCENERY_ONLY, UNRESOLVED, UNSUPPORTED, UNRESOLVED),
                staged.coverage().stream().map(Coverage::support).toList());
        assertTrue(staged.value().entries().isEmpty());
    }

    @Test
    void doesNotEnrollTargetsThatNeedAnExclusionOrCustomReachAdapter() throws Exception {
        var source = level(758, 803);
        source.putInt(params(0) + 0x1c, 0).putFloat(params(1) + 0x20, 12);
        var staged = Rac1VersaTargets.discover(decode(source), binding(List.of()), GateEvidence.NONE);
        assertEquals(List.of(UNSUPPORTED, UNSUPPORTED),
                staged.coverage().stream().map(Coverage::support).toList());
        assertTrue(staged.value().entries().isEmpty());
    }

    private static AuthoredVersaTargets binding(List<Entry> pins) {
        return new AuthoredVersaTargets(Rac1ArtLevel.RILGAR_RACE_COURSE, RilgarCollisionProfile.DISTRICT,
                NAMESPACE, (x, y, z) -> new Vec3(x + 10, y + 60, z + 20), pins);
    }

    private static ByteBuffer level(int... classes) {
        var data = ByteBuffer.allocate(PARAM_DATA + 64 * classes.length).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x44, MOBYS).putInt(MOBYS, classes.length).putInt(0x54, PARAM_TABLE).putInt(0x58, PARAM_DATA);
        for (int row = 0; row < classes.length; row++) {
            int at = moby(row);
            data.putInt(at, Rac1LevelMobys.STRIDE).putInt(at + 0x0c, 400).putInt(at + 0x18, classes[row])
                    .putFloat(at + 0x1c, 1).putFloat(at + 0x30, 2.25f + row).putFloat(at + 0x34, 3)
                    .putFloat(at + 0x38, 4).putInt(at + 0x58, row);
            int table = PARAM_TABLE + row * 8;
            data.putInt(table, row * 64).putInt(table + 4, 64).putInt(params(row), classes[row] == 803 ? 1 : 0)
                    .putInt(params(row) + 0x1c, -1).putInt(params(row) + 0x30, -1).putInt(params(row) + 0x3c, -1);
        }
        return data;
    }

    private static Rac1Gameplay decode(ByteBuffer source) throws AssetFormatException {
        return Rac1Gameplay.decode(source, source.getInt(MOBYS));
    }

    private static int moby(int row) {
        return MOBYS + 0x10 + row * Rac1LevelMobys.STRIDE;
    }

    private static int params(int row) {
        return PARAM_DATA + row * 64;
    }
}
