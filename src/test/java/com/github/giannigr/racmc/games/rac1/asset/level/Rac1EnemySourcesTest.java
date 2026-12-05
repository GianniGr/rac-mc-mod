package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.LinkState.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnStatus.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Body;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Phase;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Inspection;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Problem;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnBranch;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnFacts;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.SpawnOperands;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1EnemySourcesTest {
    private static final SourceNamespace SOURCE = new SourceNamespace(new LevelId(Game.RAC1, 1), "fixture-edition");
    private static final UUID INSTALLATION = new UUID(0, 1);
    private static final UUID ATTACKER = new UUID(0, 2);
    private static final int PLACEMENTS = 0x90;
    private static final int GROUP = 0x460;
    private static final int FIXUPS = 0x4e0;
    private static final int PVAR_TABLE = 0x500;
    private static final int PVAR_DATA = 0x540;
    private static final int PVAR_BYTES = 0x270;
    private static final int CUBOID = PVAR_DATA + 7 * PVAR_BYTES;
    private static final int PATHS = CUBOID + 0x90;
    private static final int[] CLASSES = {572, 865, 865, 866, 866, 866, 866, 133};
    private static final int[] GROUP_ORDER = {0, 2, 1, 6, 3, 5, 4, 7};
    private static final SpawnFacts UNKNOWN = new SpawnFacts(OptionalInt.empty(), OptionalInt.empty(),
            Optional.empty(), Optional.empty(), Optional.empty());

    @Test
    void groupShapedFixtureRunsFromBoundedPlacementsThroughSharedSplitPool() throws Exception {
        var bytes = fixture();
        // Class 133 is deliberately outside this family and has no authored association.
        bytes.putShort(GROUP + 0x10 + 23 * 4 + 6 * 2, (short) 0x8004);
        bytes.putInt(placement(2) + 4, 15).putInt(placement(2) + 8, 2).putInt(placement(2) + 0x14, 81);
        var data = Rac1Gameplay.decode(bytes, CLASSES.length);
        var owner = new HashMap<Integer, Body>();
        for (int row = 0; row < 7; row++) {
            var input = Rac1EnemySources.inspect(data, SOURCE, row);
            assertTrue(input.problems().isEmpty());
            if (row == 2) {
                assertEquals(UNRESOLVED, Rac1EnemySources.spawn(input.spawn(), UNKNOWN).status());
                assertEquals(SUPPRESSED, Rac1EnemySources.spawn(input.spawn(), facts(0, 0, false, false, false)).status());
                var accepted = Rac1EnemySources.spawn(input.spawn(), facts(0xff, 0, false, false, false));
                assertEquals(new SpawnBranch(81, false), accepted.branch().orElseThrow());
            } else {
                assertEquals(ELIGIBLE, Rac1EnemySources.spawn(input.spawn(), UNKNOWN).status());
            }
            owner.put(row, create(input));
        }
        assertEquals(Phase.ACTIVE, owner.get(0).phase());
        assertEquals(Phase.SPLIT_DORMANT, owner.get(1).phase());
        var first = hit(data, owner, 0);
        assertEquals(List.of(2, 1), rows(first));
        assertEquals(Retirement.SPLIT, first.parent().event().reason());
        assertEquals(Optional.of(ATTACKER), first.drop().orElseThrow().attacker());
        assertEquals(2, owner.get(2).health());
        assertEquals(9, owner.get(2).range());
        assertEquals(-first.launches().getFirst().velocity().z, first.launches().getLast().velocity().z, 1e-8);

        assertEquals(List.of(6, 3), rows(hit(data, owner, 1)));
        assertEquals(List.of(5, 4), rows(hit(data, owner, 2)));
        for (int row : List.of(3, 4, 5, 6)) {
            assertEquals(1, owner.get(row).health());
            var last = hit(data, owner, row);
            assertEquals(Retirement.ACCEPTED_COMBAT, last.parent().event().reason());
            assertTrue(last.launches().isEmpty());
            assertTrue(last.drop().isEmpty());
            assertEquals(new Vec3(1, 0, 2), last.burstPosition());
        }
        assertTrue(owner.values().stream().allMatch(body -> body.phase() == Phase.RETIRED));
    }

    @Test
    void forcedLinksAreTypedAndCuboidCannotBeUsedAsASplitSlot() throws Exception {
        var bytes = fixture();
        bytes.putInt(0x50, FIXUPS).putInt(FIXUPS, 0).putInt(FIXUPS + 4, 0x260).putInt(FIXUPS + 8, -1);
        bytes.putInt(pvar(0) + 0x260, 7).putInt(pvar(0) + 0x240, 0)
                .putInt(pvar(2) + 0x25c, 0);
        var data = Rac1Gameplay.decode(bytes, CLASSES.length);
        var root = Rac1EnemySources.inspect(data, SOURCE, 0);
        var dormant = Rac1EnemySources.inspect(data, SOURCE, 2);
        var gate = root.amoeboid().orElseThrow().targetGate().value().orElseThrow();
        assertEquals(Rac1EnemySources.member(data, SOURCE, 7), gate);
        assertEquals(0, root.amoeboid().orElseThrow().arena().value().orElseThrow().index());
        assertEquals(0, dormant.amoeboid().orElseThrow().wakeCuboid().value().orElseThrow().index());
        assertEquals(AmoeboidFamily.Start.CUBOID_WAIT, dormant.start().orElseThrow());
        var owner = new HashMap<Integer, Body>();
        owner.put(0, create(root));
        owner.put(2, create(dormant));
        owner.put(1, create(Rac1EnemySources.inspect(data, SOURCE, 1)));
        var target = new AmoeboidFamily.Target(ATTACKER, new Vec3(1, 0, 0), true, true);
        var missing = new AmoeboidFamily.Frame(Vec3.ZERO, Optional.empty(), Optional.empty(), List.of(target));
        assertEquals(Phase.ACTIVE, AmoeboidFamily.tick(owner.get(0), missing).next().phase());
        var live = new MemberInstance(gate, INSTALLATION, 0, 2);
        var staleCommand = new AmoeboidFamily.GateCommand(new MemberInstance(gate, INSTALLATION, 0, 1), true);
        var stale = new AmoeboidFamily.Frame(Vec3.ZERO, Optional.of(live), Optional.of(staleCommand), List.of(target));
        assertEquals(Phase.ACTIVE, AmoeboidFamily.tick(owner.get(0), stale).next().phase());
        var command = new AmoeboidFamily.GateCommand(live, true);
        var open = new AmoeboidFamily.Frame(Vec3.ZERO, Optional.of(live), Optional.of(command), List.of(target));
        assertEquals(Phase.WINDUP, AmoeboidFamily.tick(owner.get(0), open).next().phase());
        assertEquals(List.of(1), rows(hit(data, owner, 0)));
        assertEquals(Phase.CUBOID_WAIT, owner.get(2).phase());
        var waiting = owner.get(2);
        assertEquals(Phase.ACTIVE, AmoeboidFamily.wakeCuboid(waiting, waiting.instance()).phase());
    }

    @Test
    void missingAndMalformedLinksNeverProduceAnUngatedStart() throws Exception {
        var bytes = fixture().putInt(pvar(0) + 0x260, 0);
        var input = inspect(bytes, 0);
        assertEquals(MISSING, input.amoeboid().orElseThrow().targetGate().state());
        assertEquals(Support.UNRESOLVED, input.problems().getFirst().support());
        assertTrue(input.start().isEmpty());
        bytes.putInt(0x50, FIXUPS).putInt(FIXUPS, 0).putInt(FIXUPS + 4, 0x260)
                .putInt(FIXUPS + 8, 0).putInt(FIXUPS + 12, 0x260).putInt(FIXUPS + 16, -1);
        assertEquals(INVALID, inspect(bytes, 0).amoeboid().orElseThrow().targetGate().state());
        bytes.putInt(FIXUPS + 8, -1).putInt(pvar(0) + 0x260, 500);
        assertEquals(INVALID, inspect(bytes, 0).amoeboid().orElseThrow().targetGate().state());

        bytes = fixture().putInt(0x48, 0).putInt(0x60, 0).putInt(0x70, 0)
                .putInt(pvar(1) + 0x25c, 0).putInt(pvar(1) + 0x244, 0);
        input = inspect(bytes, 1);
        assertEquals(MISSING, input.placementGroup().state());
        assertEquals(MISSING, input.amoeboid().orElseThrow().wakeCuboid().state());
        assertEquals(MISSING, input.amoeboid().orElseThrow().waypoints().state());
        assertTrue(input.start().isEmpty());
        assertTrue(inspect(fixture().putInt(0x58, 0), 0).problems().contains(Problem.PVAR_UNRESOLVED));
        assertTrue(inspect(fixture().putInt(PVAR_TABLE + 4, 0x260), 0).start().isEmpty());
    }

    @Test
    void unsupportedMechanicsAreClassifiedEvenThoughTheRecordsDecode() throws Exception {
        var bytes = fixture().putInt(pvar(1) + 0x258, 3).putInt(pvar(2) + 0x248, 22);
        var ripple = inspect(bytes, 1);
        assertEquals(0, ripple.amoeboid().orElseThrow().awakeWord());
        assertEquals(3, ripple.amoeboid().orElseThrow().ripplePatchWord());
        assertEquals(List.of(Problem.RIPPLE_FALL_UNSUPPORTED), ripple.problems());
        assertEquals(Support.UNSUPPORTED, ripple.problems().getFirst().support());
        assertTrue(ripple.start().isEmpty());
        var alternate = inspect(bytes, 2);
        assertEquals(RESOLVED, alternate.amoeboid().orElseThrow().alternateTargets().state());
        assertEquals(List.of(Problem.ALT_TARGETS_UNSUPPORTED), alternate.problems());
        assertTrue(alternate.start().isEmpty());
        assertEquals(List.of(Problem.CLASS_133_UNSUPPORTED), inspect(bytes, 7).problems());
        assertTrue(AmoeboidFamily.Size.forClass(133).isEmpty());
    }

    @Test
    void optionalMembershipDistinguishesExplicitNoneFromFailedGroupEvidence() throws Exception {
        var ungrouped = inspect(fixture().putInt(placement(0) + 0x48, -1), 0);
        assertEquals(NONE, ungrouped.placementGroup().state());
        assertEquals(AmoeboidFamily.Start.AWAKE, ungrouped.start().orElseThrow());
        var emptyGroup = inspect(fixture().putInt(placement(0) + 0x48, 21), 0);
        assertEquals(MISSING, emptyGroup.placementGroup().state());
        assertTrue(emptyGroup.start().isEmpty());
        var duplicate = inspect(fixture().putShort(GROUP + 0x10 + 23 * 4 + 2, (short) 0), 0);
        assertEquals(INVALID, duplicate.placementGroup().state());
        var mismatched = inspect(fixture().putShort(GROUP + 0x10 + 23 * 4, (short) 0x8001), 0);
        assertTrue(mismatched.problems().contains(Problem.GROUP_UNRESOLVED));
        assertTrue(mismatched.start().isEmpty());
    }

    @Test
    void spawnDecisionsDistinguishRawBranchesAndMissingVisitFacts() {
        assertEquals(new SpawnBranch(-17, false), Rac1EnemySources.spawn(spawn(0, -1, -2), UNKNOWN)
                .branch().orElseThrow());
        var open = facts(0xfe, 63, false, false, true);
        var done = facts(0xff, 0, false, true, false);
        assertEquals(new SpawnBranch(-17, true), Rac1EnemySources.spawn(spawn(0x13, 15, 9), open)
                .branch().orElseThrow());
        assertEquals(new SpawnBranch(99, true), Rac1EnemySources.spawn(spawn(0x13, 0, 9), done)
                .branch().orElseThrow());
        assertEquals(SUPPRESSED, Rac1EnemySources.spawn(spawn(1, 0, 9), done).status());
        assertEquals(SUPPRESSED, Rac1EnemySources.spawn(spawn(2, 0, 9), open).status());
        assertEquals(ELIGIBLE, Rac1EnemySources.spawn(spawn(0xc, -1, 9), open).status());
        assertEquals(SUPPRESSED, Rac1EnemySources.spawn(spawn(0xc, -1, 9), done).status());
        assertEquals(SUPPRESSED, Rac1EnemySources.spawn(spawn(4, -1, 9), open).status());
        assertEquals(ELIGIBLE, Rac1EnemySources.spawn(spawn(4, -1, 9), done).status());
        assertEquals(SUPPRESSED, Rac1EnemySources.spawn(spawn(0x20, -1, 9),
                facts(0, 0, true, false, false)).status());
        assertEquals(UNRESOLVED, Rac1EnemySources.spawn(spawn(0x10, -1, 9),
                facts(0, -1, false, false, false)).status());
        assertEquals(UNRESOLVED, Rac1EnemySources.spawn(spawn(1, -1, 9), open).status());
        assertEquals(UNRESOLVED, Rac1EnemySources.spawn(spawn(1, 16, 9), open).status());
        assertEquals(UNRESOLVED, Rac1EnemySources.spawn(spawn(4, -1, 2048), open).status());
        assertEquals(UNRESOLVED, Rac1EnemySources.spawn(spawn(0x20, -1, -2), open).status());
        assertEquals(UNRESOLVED, Rac1EnemySources.spawn(spawn(1, 0, 9), UNKNOWN).status());
        assertEquals(UNSUPPORTED, Rac1EnemySources.spawn(spawn(0x40, -1, 9), open).status());
    }

    private static Inspection inspect(ByteBuffer bytes, int row) throws Exception {
        return Rac1EnemySources.inspect(Rac1Gameplay.decode(bytes, CLASSES.length), SOURCE, row);
    }

    private static Body create(Inspection input) {
        var size = AmoeboidFamily.Size.forClass(input.member().classId()).orElseThrow();
        var tuning = new AmoeboidFamily.Parameters(size, 3, 0.2, 0.5, 1, 1, 2, 4, 1, 0.5, 0.2);
        return AmoeboidFamily.start(new MemberInstance(input.member(), INSTALLATION, 0, 1), tuning,
                input.start().orElseThrow(), input.amoeboid().orElseThrow().targetGate().value(), Vec3.ZERO, 9);
    }

    private static AmoeboidFamily.HitResult hit(Rac1Gameplay data, Map<Integer, Body> owner, int row) {
        var body = owner.get(row);
        var sourceGroup = Rac1EnemySources.inspect(data, SOURCE, row).placementGroup().value().orElseThrow();
        var pool = sourceGroup.orderedMembers().stream().map(member -> owner.get(member.source().row()))
                .filter(candidate -> candidate != null && candidate.phase() == Phase.SPLIT_DORMANT).toList();
        var position = new Vec3(1, 0, 2);
        var hit = new AmoeboidFamily.AcceptedHit(body.instance(), Optional.of(ATTACKER), position, new Vec3(1, 0, 0), 0);
        var result = AmoeboidFamily.damage(body, hit, pool).orElseThrow();
        owner.put(row, result.parent().next());
        for (var launch : result.launches()) {
            var child = launch.next();
            owner.put(child.instance().member().source().row(), AmoeboidFamily.landed(child, child.instance(), position));
        }
        return result;
    }

    private static List<Integer> rows(AmoeboidFamily.HitResult result) {
        return result.launches().stream().map(launch -> launch.next().instance().member().source().row()).toList();
    }

    private static SpawnOperands spawn(int flags, int mission, int id) {
        return new SpawnOperands(mission, flags, id, -17, 99);
    }

    private static SpawnFacts facts(int mission, int slot, boolean never, boolean visit, boolean killed) {
        return new SpawnFacts(OptionalInt.of(mission), OptionalInt.of(slot), Optional.of(never), Optional.of(visit),
                Optional.of(killed));
    }

    private static int placement(int row) { return PLACEMENTS + 0x10 + 0x78 * row; }
    private static int pvar(int row) { return PVAR_DATA + PVAR_BYTES * row; }

    private static ByteBuffer fixture() {
        var bytes = ByteBuffer.allocate(PATHS + 0x30).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, PLACEMENTS).putInt(0x48, GROUP).putInt(0x54, PVAR_TABLE)
                .putInt(0x58, PVAR_DATA).putInt(0x60, CUBOID).putInt(0x70, PATHS);
        bytes.putInt(PLACEMENTS, CLASSES.length);
        for (int row = 0; row < CLASSES.length; row++) {
            int at = placement(row);
            bytes.putInt(at, 0x78).putInt(at + 4, -1).putInt(at + 0xc, 100 + row).putInt(at + 0x18, CLASSES[row])
                    .putInt(at + 0x48, row == 7 ? -1 : 22).putInt(at + 0x58, row == 7 ? -1 : row);
            if (row == 7) continue;
            bytes.putInt(PVAR_TABLE + row * 8, row * PVAR_BYTES).putInt(PVAR_TABLE + row * 8 + 4, PVAR_BYTES);
            int pvar = pvar(row);
            bytes.putInt(pvar + 0x230, row == 0 ? 1 : 0).putInt(pvar + 0x240, -1).putInt(pvar + 0x244, -1)
                    .putInt(pvar + 0x248, -1).putInt(pvar + 0x24c, -1).putInt(pvar + 0x25c, -1)
                    .putInt(pvar + 0x260, -1);
        }
        bytes.putInt(GROUP, 23).putInt(GROUP + 4, GROUP_ORDER.length * 2);
        for (int index = 0; index < 22; index++) bytes.putInt(GROUP + 0x10 + 4 * index, -1);
        for (int index = 0; index < GROUP_ORDER.length; index++) {
            int marker = index == GROUP_ORDER.length - 1 ? 0x8000 : 0;
            bytes.putShort(GROUP + 0x10 + 23 * 4 + index * 2, (short) (marker | GROUP_ORDER[index]));
        }
        bytes.putInt(CUBOID, 1);
        bytes.putInt(PATHS, 1).putInt(PATHS + 4, 0x20).putInt(PATHS + 8, 0x10);
        return bytes;
    }
}
