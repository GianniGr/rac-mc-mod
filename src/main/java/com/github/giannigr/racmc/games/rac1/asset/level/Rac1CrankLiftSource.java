package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.SpawnOperands;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** Class 434 only; ReRAC ae1e343, eudora_crank_lift.rs (L04, 0x2c6bb8). No media or world access. */
public final class Rac1CrankLiftSource {
    public static final int CLASS_ID = 434;
    public static final int SEQUENCE = 1;
    public static final int JOINT = 0;
    private static final int CRANK_FIELD = 0x00;
    private static final int CARRIED_FIELD = 0x04;
    private static final int TURNS_FIELD = 0x30;

    private Rac1CrankLiftSource() {}

    public enum LinkState { PRESENT, AUTHORED_NONE, UNMARKED, MALFORMED, WRONG_CLASS, ALIASED, CONDITIONAL }

    public enum Problem {
        ARCHIVE_HANDLER_UNVERIFIED, PARAMETERS_UNRESOLVED, CONDITIONAL_LIFT, CRANK_UNRESOLVED,
        CARRIED_MOBY_UNRESOLVED, CRANK_TURNS_UNRESOLVED, SHARED_ENDPOINT, OUTSIDE_WITNESSES, AREA_BOUNDARY
    }

    /** Row/class/raw spawn word and transform operands; the raw word is not presumed to be a UID. */
    public record Placement(MemberSpec member, Moby moby, SpawnOperands spawn, int rootedOperand) {}

    public record Link(int word, LinkState state, Optional<Placement> target) {}

    /** +0x08 is observable source evidence only; it is a runtime voice slot, not a third link. */
    public record Control(Link crank, Link carried, int voiceSlotWord, int inhibitSelfReturnWord) {}

    /** Binds both exact links and all three placements without mixing runtime voice into fit identity. */
    public record Identity(Placement lift, Placement crank, Placement carried, int turnsWord,
                           int inhibitSelfReturnWord) {
        public float turns() { return Float.intBitsToFloat(turnsWord); }
    }

    /** Source-only input to independent joint and collision verification. */
    public static final class Candidate {
        private final Identity identity;
        private final Extent area;
        private final Extent witnesses;

        private Candidate(Identity identity, Extent area, Extent witnesses) {
            this.identity = identity;
            this.area = area;
            this.witnesses = witnesses;
        }

        public Identity identity() { return identity; }
        public Extent area() { return area; }
        public Extent witnesses() { return witnesses; }
    }

    public record Row(Placement lift, Optional<Control> control, OptionalInt crankTurnsWord, Extent witnesses,
                      List<Problem> problems, Optional<Candidate> candidate) {
        public Row { problems = List.copyOf(problems); }

        public Coverage coverage() {
            String scope = "crank lift row " + lift.moby().row() + " class " + CLASS_ID;
            if (candidate.isPresent()) return new Coverage(scope, Support.UNRESOLVED, "JOINT_AND_COLLISION_FIT_PENDING");
            Support support = problems.contains(Problem.ARCHIVE_HANDLER_UNVERIFIED) ? Support.UNSUPPORTED
                    : problems.equals(List.of(Problem.OUTSIDE_WITNESSES)) ? Support.SCENERY_ONLY : Support.UNRESOLVED;
            return new Coverage(scope, support, String.join(", ", problems.stream().map(Problem::name).toList()));
        }
    }

    /** Visit every class-434 row in the bounded gameplay table, even when it cannot supply a fit. */
    public static List<Row> scan(Rac1Gameplay gameplay, SourceNamespace namespace, Extent area) {
        if (namespace.level().game() != Game.RAC1) throw new IllegalArgumentException("Expected RaC1 source");
        var scanned = new ArrayList<Row>();
        var endpointUses = new HashMap<Integer, Integer>();
        for (var moby : gameplay.mobys()) {
            if (moby.classId() != CLASS_ID) continue;
            var row = inspect(gameplay, namespace, area, moby);
            scanned.add(row);
            endpointUses.merge(moby.row(), 1, Integer::sum);
            row.control().ifPresent(control -> {
                for (var link : List.of(control.crank(), control.carried())) {
                    if (link.state() == LinkState.PRESENT) {
                        endpointUses.merge(link.word(), 1, Integer::sum);
                    }
                }
            });
        }
        return scanned.stream().map(row -> {
            boolean sharedTarget = row.control().stream()
                    .flatMap(control -> List.of(control.crank(), control.carried()).stream())
                    .anyMatch(link -> link.state() == LinkState.PRESENT && endpointUses.get(link.word()) > 1);
            if (endpointUses.get(row.lift().moby().row()) <= 1 && !sharedTarget) return row;
            var problems = new ArrayList<>(row.problems());
            problems.add(Problem.SHARED_ENDPOINT);
            return new Row(row.lift(), row.control(), row.crankTurnsWord(), row.witnesses(), problems, Optional.empty());
        }).toList();
    }

    private static Row inspect(Rac1Gameplay data, SourceNamespace namespace, Extent area, Moby moby) {
        var lift = placement(data, namespace, moby);
        var pivot = point(moby.pivot());
        if (namespace.level().number() != 4) {
            return new Row(lift, Optional.empty(), OptionalInt.empty(), new Extent(pivot, pivot),
                    List.of(Problem.ARCHIVE_HANDLER_UNVERIFIED), Optional.empty());
        }
        var problems = new ArrayList<Problem>();
        if (moby.visitFlags() != 0) problems.add(Problem.CONDITIONAL_LIFT);
        var control = control(data, namespace, moby);
        var turns = OptionalInt.empty();
        var pivots = new ArrayList<Point>();
        pivots.add(pivot);
        if (control.isEmpty()) {
            problems.add(Problem.PARAMETERS_UNRESOLVED);
        } else {
            var links = control.orElseThrow();
            links.crank().target().ifPresent(target -> pivots.add(point(target.moby().pivot())));
            links.carried().target().ifPresent(target -> pivots.add(point(target.moby().pivot())));
            if (links.crank().state() != LinkState.PRESENT) {
                problems.add(Problem.CRANK_UNRESOLVED);
            } else {
                turns = turns(data, links.crank().target().orElseThrow());
                if (turns.isEmpty() || !validTurns(turns.getAsInt())) problems.add(Problem.CRANK_TURNS_UNRESOLVED);
            }
            if (links.carried().state() != LinkState.PRESENT) problems.add(Problem.CARRIED_MOBY_UNRESOLVED);
        }
        if (pivots.stream().noneMatch(area::contains)) problems.add(Problem.OUTSIDE_WITNESSES);
        else if (!pivots.stream().allMatch(area::contains)) problems.add(Problem.AREA_BOUNDARY);
        var witnesses = pivots.stream().map(p -> new Extent(p, p)).reduce(Extent::union).orElseThrow();

        Optional<Candidate> candidate = Optional.empty();
        if (problems.isEmpty()) {
            var links = control.orElseThrow();
            var identity = new Identity(lift, links.crank().target().orElseThrow(), links.carried().target().orElseThrow(),
                    turns.orElseThrow(), links.inhibitSelfReturnWord());
            candidate = Optional.of(new Candidate(identity, area, witnesses));
        }
        return new Row(lift, control, turns, witnesses, problems, candidate);
    }

    private static Optional<Control> control(Rac1Gameplay data, SourceNamespace namespace, Moby lift) {
        try {
            var pvar = data.parameters(lift.parameterIndex()).value();
            if (pvar.isEmpty() || pvar.orElseThrow().size() < 0x10) return Optional.empty();
            var words = pvar.orElseThrow();
            var crank = link(data, namespace, lift, CRANK_FIELD, words.word(CRANK_FIELD));
            var carried = link(data, namespace, lift, CARRIED_FIELD, words.word(CARRIED_FIELD));
            if (crank.target().isPresent() && carried.target().isPresent() && crank.word() == carried.word()) {
                carried = new Link(carried.word(), LinkState.ALIASED, carried.target());
            }
            return Optional.of(new Control(crank, carried, words.word(0x08), words.word(0x0c)));
        } catch (AssetFormatException malformed) {
            return Optional.empty();
        }
    }

    private static Link link(Rac1Gameplay data, SourceNamespace namespace, Moby lift, int field, int raw) {
        try {
            var lookup = data.parameterMobyLink(lift.parameterIndex(), field, raw);
            if (lookup.value().isEmpty()) {
                var state = lookup.state() == Rac1Gameplay.LinkState.AUTHORED_NONE ? LinkState.AUTHORED_NONE
                        : LinkState.UNMARKED;
                return new Link(raw, state, Optional.empty());
            }
            var target = lookup.value().orElseThrow();
            var state = LinkState.PRESENT;
            if (target.row() == lift.row()) state = LinkState.ALIASED;
            else if (field == CRANK_FIELD && target.classId() != Rac1CrankSources.CRANK) state = LinkState.WRONG_CLASS;
            else if (target.visitFlags() != 0) state = LinkState.CONDITIONAL;
            return new Link(raw, state, Optional.of(placement(data, namespace, target)));
        } catch (AssetFormatException malformed) {
            return new Link(raw, LinkState.MALFORMED, Optional.empty());
        }
    }

    private static OptionalInt turns(Rac1Gameplay data, Placement crank) {
        try {
            var parameters = data.parameters(crank.moby().parameterIndex()).value();
            if (parameters.isPresent() && parameters.orElseThrow().size() >= TURNS_FIELD + Integer.BYTES) {
                return OptionalInt.of(parameters.orElseThrow().word(TURNS_FIELD));
            }
        } catch (AssetFormatException malformed) {
            // Same held result as a missing or short crank block.
        }
        return OptionalInt.empty();
    }

    private static boolean validTurns(int word) {
        float turns = Float.intBitsToFloat(word);
        return Float.isFinite(turns) && turns > 0 && Float.isFinite(turns * (float) Math.TAU);
    }

    private static Placement placement(Rac1Gameplay data, SourceNamespace namespace, Moby moby) {
        return new Placement(new MemberSpec(namespace.placement(moby.row()), moby.classId(), moby.identityWord()),
                moby, data.spawnOperands(moby.row()), data.rootedOperand(moby.row()));
    }

    private static Point point(Rac1Gameplay.Point p) { return new Point(p.x(), p.y(), p.z()); }
}
