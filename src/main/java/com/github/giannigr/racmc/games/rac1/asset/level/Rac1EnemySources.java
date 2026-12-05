package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.SpawnOperands;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Source evidence from the caller's already-admitted gameplay snapshot, with no I/O.
 * Operand meanings: ReRAC ae1e343, amoeboid.rs and moby_spawn.rs.
 */
public final class Rac1EnemySources {
    private Rac1EnemySources() {}

    public enum LinkState { NONE, RESOLVED, MISSING, INVALID }

    public record Link<T>(int operand, LinkState state, Optional<T> value) {
        public Link {
            Objects.requireNonNull(state);
            if ((state == LinkState.RESOLVED) != value.isPresent()) {
                throw new IllegalArgumentException("Invalid enemy source link");
            }
        }

        private boolean unresolved() { return state == LinkState.MISSING || state == LinkState.INVALID; }
    }

    /** In 0x48 table order, with class/spawn evidence for each member (including other families). */
    public record MobyGroup(SourceNamespace namespace, int index, List<MemberSpec> orderedMembers) {
        public MobyGroup { orderedMembers = List.copyOf(orderedMembers); }
    }

    public enum Problem {
        CLASS_133_UNSUPPORTED, OTHER_CLASS_UNSUPPORTED, PVAR_UNRESOLVED, GROUP_UNRESOLVED,
        CUBOID_UNRESOLVED, GATE_UNRESOLVED, ARENA_LINK_UNRESOLVED, ALT_GROUP_UNRESOLVED,
        ALT_TARGETS_UNSUPPORTED, RIPPLE_FALL_UNSUPPORTED;

        public Support support() {
            return switch (this) {
                case CLASS_133_UNSUPPORTED, OTHER_CLASS_UNSUPPORTED,
                     ALT_TARGETS_UNSUPPORTED, RIPPLE_FALL_UNSUPPORTED -> Support.UNSUPPORTED;
                default -> Support.UNRESOLVED;
            };
        }
    }

    public record AmoeboidOperands(int awakeWord, int ripplePatchWord, float sourceRange, float sourceSpeed,
            Link<Rac1Gameplay.Cuboid> wakeCuboid, Link<MemberSpec> targetGate, Link<MobyGroup> alternateTargets,
            Link<Rac1Gameplay.Path> arena, Link<Rac1Gameplay.Path> waypoints, Link<Rac1Gameplay.Path> targetPolygon) {}

    public record Inspection(MemberSpec member, Rac1Gameplay.Moby placement, SpawnOperands spawn,
            Link<MobyGroup> placementGroup, Optional<AmoeboidOperands> amoeboid, List<Problem> problems) {
        public Inspection { problems = List.copyOf(problems); }

        /** The bounded initial mode; spawn eligibility and world geometry are separate owner checks. */
        public Optional<AmoeboidFamily.Start> start() {
            if (!problems.isEmpty() || amoeboid.isEmpty()) return Optional.empty();
            var input = amoeboid.orElseThrow();
            if (input.awakeWord() != 0) return Optional.of(AmoeboidFamily.Start.AWAKE);
            return Optional.of(input.wakeCuboid().state() == LinkState.RESOLVED
                    ? AmoeboidFamily.Start.CUBOID_WAIT : AmoeboidFamily.Start.SPLIT_DORMANT);
        }
    }

    public static MemberSpec member(Rac1Gameplay data, SourceNamespace namespace, int row) {
        if (namespace.level().game() != Game.RAC1) throw new IllegalArgumentException("Expected RaC1 source");
        var moby = data.mobys().get(row);
        return new MemberSpec(namespace.placement(row), moby.classId(), data.spawnOperands(row).spawnIdentityWord());
    }

    public static Inspection inspect(Rac1Gameplay data, SourceNamespace namespace, int row) {
        var member = member(data, namespace, row);
        var placement = data.mobys().get(row);
        var group = group(data, namespace, placement.groupIndex());
        var problems = new ArrayList<Problem>();
        if (group.unresolved() || (group.state() == LinkState.RESOLVED
                && !group.value().orElseThrow().orderedMembers().contains(member))) {
            problems.add(Problem.GROUP_UNRESOLVED);
        }
        Optional<AmoeboidOperands> operands = Optional.empty();
        if (AmoeboidFamily.Size.forClass(member.classId()).isEmpty()) {
            problems.add(member.classId() == 133 ? Problem.CLASS_133_UNSUPPORTED : Problem.OTHER_CLASS_UNSUPPORTED);
        } else {
            try {
                var parameters = data.parameters(placement.parameterIndex()).value();
                if (parameters.isPresent()) {
                    operands = Optional.of(readAmoeboid(data, namespace, placement, parameters.orElseThrow(), problems));
                } else {
                    problems.add(Problem.PVAR_UNRESOLVED);
                }
            } catch (AssetFormatException invalid) {
                problems.add(Problem.PVAR_UNRESOLVED);
            }
        }
        return new Inspection(member, placement, data.spawnOperands(row), group, operands, problems);
    }

    private static AmoeboidOperands readAmoeboid(Rac1Gameplay data, SourceNamespace namespace,
            Rac1Gameplay.Moby placement, Rac1Gameplay.Parameters parameters, List<Problem> problems)
            throws AssetFormatException {
        int awake = parameters.word(0x230);
        int ripple = parameters.word(0x258);
        if (ripple != 0) problems.add(Problem.RIPPLE_FALL_UNSUPPORTED);
        float range = parameters.floatWord(0x224);
        float speed = parameters.floatWord(0x23c);
        int cuboidWord = parameters.word(0x25c);
        int gateWord = parameters.word(0x260);
        var cuboid = link(cuboidWord, () -> data.cuboid(cuboidWord));
        var gateLookup = link(gateWord, () -> data.parameterMobyLink(placement.parameterIndex(), 0x260, gateWord));
        var gate = new Link<>(gateWord, gateLookup.state(),
                gateLookup.value().map(moby -> member(data, namespace, moby.row())));
        var alternate = group(data, namespace, parameters.word(0x248));
        var arena = path(data, parameters.word(0x240));
        var waypoints = path(data, parameters.word(0x244));
        var polygon = path(data, parameters.word(0x24c));
        if (!Float.isFinite(range) || range < 0 || !Float.isFinite(speed) || speed < 0) {
            problems.add(Problem.PVAR_UNRESOLVED);
        }
        if (cuboid.unresolved()) problems.add(Problem.CUBOID_UNRESOLVED);
        if (gate.unresolved()) problems.add(Problem.GATE_UNRESOLVED);
        if (alternate.unresolved()) problems.add(Problem.ALT_GROUP_UNRESOLVED);
        if (alternate.state() == LinkState.RESOLVED) problems.add(Problem.ALT_TARGETS_UNSUPPORTED);
        if (arena.unresolved() || waypoints.unresolved() || polygon.unresolved()) {
            problems.add(Problem.ARENA_LINK_UNRESOLVED);
        }
        return new AmoeboidOperands(awake, ripple, range, speed, cuboid, gate, alternate, arena, waypoints, polygon);
    }

    private static Link<Rac1Gameplay.Path> path(Rac1Gameplay data, int index) {
        return link(index, () -> data.path(index));
    }

    private static Link<MobyGroup> group(Rac1Gameplay data, SourceNamespace namespace, int index) {
        var list = link(index, () -> data.mobyGroup(index));
        if (list.state() != LinkState.RESOLVED) return new Link<>(index, list.state(), Optional.empty());
        var rows = list.value().orElseThrow();
        if (new HashSet<>(rows).size() != rows.size()) {
            return new Link<>(index, LinkState.INVALID, Optional.empty());
        }
        var members = rows.stream().map(row -> member(data, namespace, row)).toList();
        return new Link<>(index, LinkState.RESOLVED, Optional.of(new MobyGroup(namespace, index, members)));
    }

    @FunctionalInterface
    private interface Lookup<T> { Rac1Gameplay.Lookup<T> read() throws AssetFormatException; }

    private static <T> Link<T> link(int raw, Lookup<T> lookup) {
        try {
            var link = lookup.read();
            var state = switch (link.state()) {
                case PRESENT -> LinkState.RESOLVED;
                case AUTHORED_NONE -> raw == -1 ? LinkState.NONE : LinkState.MISSING;
                case MISSING -> LinkState.MISSING;
            };
            return new Link<>(raw, state, link.value());
        } catch (AssetFormatException invalid) {
            return new Link<>(raw, LinkState.INVALID, Optional.empty());
        }
    }

    /** Facts for this row's raw spawn identity / mission, supplied by the visit owner. Empty means unknown. */
    public record SpawnFacts(OptionalInt missionByte, OptionalInt spawnerSlot, Optional<Boolean> neverAgain,
            Optional<Boolean> visitDeath, Optional<Boolean> persistentKilled) {
        public SpawnFacts {
            Objects.requireNonNull(neverAgain);
            Objects.requireNonNull(visitDeath);
            Objects.requireNonNull(persistentKilled);
            if (missionByte.orElse(0) < 0 || missionByte.orElse(0) > 0xff
                    || spawnerSlot.orElse(0) < -1 || spawnerSlot.orElse(0) >= 64) {
                throw new IllegalArgumentException("Invalid spawn facts");
            }
        }
    }

    public enum SpawnStatus { ELIGIBLE, SUPPRESSED, UNRESOLVED, UNSUPPORTED }

    /** A raw branch word and the authored reduction condition; neither identifies a resolved reward or link. */
    public record SpawnBranch(int rawWord, boolean reduced) {}

    public record SpawnDecision(SpawnStatus status, Optional<SpawnBranch> branch) {}

    /** Evaluate staged eligibility without reading or mutating a save or allocating a retail spawner slot. */
    public static SpawnDecision spawn(SpawnOperands input, SpawnFacts facts) {
        int flags = input.flags();
        if (flags == 0) return eligible(input.beforeBranchWord(), false);
        if ((flags & ~0x3f) != 0) return decision(SpawnStatus.UNSUPPORTED);
        boolean mission = (flags & 3) != 0;
        if (mission && (input.missionWord() < 0 || input.missionWord() >= 16)) {
            return decision(SpawnStatus.UNRESOLVED);
        }
        int id = input.spawnIdentityWord();
        if (id < 0 || id > Short.MAX_VALUE || facts.neverAgain().isEmpty()) {
            return decision(SpawnStatus.UNRESOLVED);
        }
        if (facts.neverAgain().orElseThrow()) return decision(SpawnStatus.SUPPRESSED);
        if ((flags & 0x10) != 0 && (id == Short.MAX_VALUE || facts.spawnerSlot().orElse(-1) < 0)) {
            return decision(SpawnStatus.UNRESOLVED);
        }
        if (mission) {
            if (facts.missionByte().isEmpty()) return decision(SpawnStatus.UNRESOLVED);
            boolean done = facts.missionByte().getAsInt() == 0xff;
            if ((flags & (done ? 2 : 1)) == 0) return decision(SpawnStatus.SUPPRESSED);
            var priorDeath = done ? facts.visitDeath() : killedFact(id, facts);
            int rawBranch = done ? input.afterBranchWord() : input.beforeBranchWord();
            return priorDeath.map(reduced -> eligible(rawBranch, reduced))
                    .orElseGet(() -> decision(SpawnStatus.UNRESOLVED));
        }
        Optional<Boolean> blocked = Optional.of(false);
        if ((flags & 8) != 0) blocked = facts.visitDeath();
        else if ((flags & 4) != 0) blocked = killedFact(id, facts);
        return blocked.map(dead -> dead ? decision(SpawnStatus.SUPPRESSED) : eligible(input.beforeBranchWord(), false))
                .orElseGet(() -> decision(SpawnStatus.UNRESOLVED));
    }

    private static Optional<Boolean> killedFact(int id, SpawnFacts facts) {
        return id < 2048 ? facts.persistentKilled() : Optional.empty();
    }

    private static SpawnDecision eligible(int word, boolean reduced) {
        return new SpawnDecision(SpawnStatus.ELIGIBLE, Optional.of(new SpawnBranch(word, reduced)));
    }

    private static SpawnDecision decision(SpawnStatus status) {
        return new SpawnDecision(status, Optional.empty());
    }
}
