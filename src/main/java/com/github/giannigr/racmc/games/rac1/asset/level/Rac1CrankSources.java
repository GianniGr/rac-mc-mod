package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Cuboid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Lookup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Parameters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Static class evidence only. ReRAC ae1e343, bolt_crank.rs: classes 280, 641 and 665.
 * The census covers those classes; it cannot establish that a crank has no other consumers.
 */
public final class Rac1CrankSources {
    public static final int CRANK = 280;
    public static final int ROTATOR = 641;
    public static final int SLIDER = 665;

    public enum Problem {
        NO_PARAMETERS, MISSING_PARAMETERS, MALFORMED_PARAMETERS, SHORT_RECORD, SHARED_PARAMETERS,
        AUTHORED_NONE, MISSING_MOBY_FIXUP, MALFORMED_MOBY_LINK, WRONG_TARGET_CLASS,
        NONFINITE_FIELD, INVALID_TURNS, INACTIVE_ENDPOINT, MALFORMED_CUBOID
    }

    public record CuboidLink(int index, Lookup<Cuboid> lookup) {}
    public record Settings(float turns, CuboidLink checkpoint, int rearm,
                           CuboidLink camera, float cameraStartSlope, float cameraEndSlope) {}

    public sealed interface Motion permits Translation, EulerX {}
    /** Absolute destination in source coordinates; start XY and unchanged Z come from the placed pivot. */
    public record Translation(float endX, float endY) implements Motion {}
    /** Absolute target Euler X in degrees, separate from the receiver's crank link. */
    public record EulerX(float endDegrees) implements Motion {}

    public record Crank(Moby placement, Optional<Settings> settings, Optional<Problem> problem) {}
    public record Receiver(Moby placement, OptionalInt crankRow, Optional<Motion> motion, Optional<Problem> problem) {}
    public record Group(Crank crank, List<Receiver> receivers) {
        public Group { receivers = List.copyOf(receivers); }
    }
    public record Census(List<Group> groups, List<Receiver> unlinked) {
        public Census {
            groups = List.copyOf(groups);
            unlinked = List.copyOf(unlinked);
        }
    }

    private Rac1CrankSources() {}

    public static Census inspect(Rac1Gameplay gameplay) {
        var users = new HashMap<Integer, Integer>();
        for (var moby : gameplay.mobys()) {
            if (moby.parameterIndex() >= 0) users.merge(moby.parameterIndex(), 1, Integer::sum);
        }

        var cranks = new ArrayList<Crank>();
        var linked = new HashMap<Integer, List<Receiver>>();
        var unlinked = new ArrayList<Receiver>();
        for (var moby : gameplay.mobys()) {
            if (moby.classId() == CRANK) {
                var parameters = parameters(gameplay, moby);
                var problem = parameters.problem().orElse(null);
                if (problem == null && shared(users, moby)) problem = Problem.SHARED_PARAMETERS;
                cranks.add(problem == null ? crank(gameplay, moby, parameters.value().orElseThrow())
                        : crankProblem(moby, problem));
            } else if (moby.classId() == ROTATOR || moby.classId() == SLIDER) {
                var parameters = parameters(gameplay, moby);
                var receiver = parameters.value().isPresent()
                        ? receiver(gameplay, moby, parameters.value().orElseThrow(), shared(users, moby))
                        : receiverProblem(moby, OptionalInt.empty(), parameters.problem().orElseThrow());
                if (receiver.crankRow().isPresent()) {
                    linked.computeIfAbsent(receiver.crankRow().getAsInt(), row -> new ArrayList<>()).add(receiver);
                } else {
                    unlinked.add(receiver);
                }
            }
        }
        return new Census(cranks.stream().map(crank ->
                new Group(crank, linked.getOrDefault(crank.placement().row(), List.of()))).toList(), unlinked);
    }

    private static boolean shared(Map<Integer, Integer> users, Moby moby) {
        return users.getOrDefault(moby.parameterIndex(), 0) > 1;
    }

    private record ParameterResult(Optional<Parameters> value, Optional<Problem> problem) {}

    private static ParameterResult parameters(Rac1Gameplay gameplay, Moby moby) {
        try {
            var lookup = gameplay.parameters(moby.parameterIndex());
            return switch (lookup.state()) {
                case PRESENT -> new ParameterResult(lookup.value(), Optional.empty());
                case AUTHORED_NONE -> new ParameterResult(Optional.empty(), Optional.of(Problem.NO_PARAMETERS));
                case MISSING -> new ParameterResult(Optional.empty(), Optional.of(Problem.MISSING_PARAMETERS));
            };
        } catch (AssetFormatException malformed) {
            return new ParameterResult(Optional.empty(), Optional.of(Problem.MALFORMED_PARAMETERS));
        }
    }

    private static Crank crank(Rac1Gameplay gameplay, Moby moby, Parameters parameters) {
        if (parameters.size() < 0x40) return crankProblem(moby, Problem.SHORT_RECORD);
        try {
            float turns = parameters.floatWord(0x30);
            float startSlope = parameters.floatWord(0x28);
            float endSlope = parameters.floatWord(0x2c);
            if (!Float.isFinite(turns) || !Float.isFinite(startSlope) || !Float.isFinite(endSlope)) {
                return crankProblem(moby, Problem.NONFINITE_FIELD);
            }
            if (turns <= 0) return crankProblem(moby, Problem.INVALID_TURNS);
            int checkpoint = parameters.word(0x34);
            int camera = parameters.word(0x20);
            return new Crank(moby, Optional.of(new Settings(turns,
                    new CuboidLink(checkpoint, gameplay.cuboid(checkpoint)), parameters.word(0x38),
                    new CuboidLink(camera, gameplay.cuboid(camera)), startSlope, endSlope)), Optional.empty());
        } catch (AssetFormatException malformed) {
            return crankProblem(moby, Problem.MALFORMED_CUBOID);
        }
    }

    private static Receiver receiver(Rac1Gameplay gameplay, Moby moby, Parameters parameters, boolean shared) {
        var noOwner = OptionalInt.empty();
        if (parameters.size() < Integer.BYTES) return receiverProblem(moby, noOwner, Problem.SHORT_RECORD);
        try {
            // Only +0x00 has the crank MOBY role; no offset search or fallback to an unmarked row.
            var link = gameplay.parameterMobyLink(moby.parameterIndex(), 0, parameters.word(0));
            if (link.value().isEmpty()) {
                return receiverProblem(moby, noOwner, link.state() == Rac1Gameplay.LinkState.AUTHORED_NONE
                        ? Problem.AUTHORED_NONE : Problem.MISSING_MOBY_FIXUP);
            }
            Moby target = link.value().orElseThrow();
            if (target.classId() != CRANK) return receiverProblem(moby, noOwner, Problem.WRONG_TARGET_CLASS);
            var crankRow = OptionalInt.of(target.row());
            // Keep the receiver in its typed group even when its motion cannot be decoded.
            if (shared) return receiverProblem(moby, crankRow, Problem.SHARED_PARAMETERS);
            if (moby.classId() == ROTATOR) {
                if (parameters.size() < 0x0c) return receiverProblem(moby, crankRow, Problem.SHORT_RECORD);
                float end = parameters.floatWord(8);
                return Float.isFinite(end) ? resolved(moby, crankRow, new EulerX(end))
                        : receiverProblem(moby, crankRow, Problem.NONFINITE_FIELD);
            }
            if (parameters.size() < 0x1c) return receiverProblem(moby, crankRow, Problem.SHORT_RECORD);
            float x = parameters.floatWord(0x0c);
            float y = parameters.floatWord(0x10);
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                return receiverProblem(moby, crankRow, Problem.NONFINITE_FIELD);
            }
            if (x == 0 || y == 0) return receiverProblem(moby, crankRow, Problem.INACTIVE_ENDPOINT);
            return resolved(moby, crankRow, new Translation(x, y));
        } catch (AssetFormatException malformed) {
            return receiverProblem(moby, noOwner, Problem.MALFORMED_MOBY_LINK);
        }
    }

    private static Crank crankProblem(Moby moby, Problem problem) {
        return new Crank(moby, Optional.empty(), Optional.of(problem));
    }

    private static Receiver receiverProblem(Moby moby, OptionalInt crankRow, Problem problem) {
        return new Receiver(moby, crankRow, Optional.empty(), Optional.of(problem));
    }

    private static Receiver resolved(Moby moby, OptionalInt crankRow, Motion motion) {
        return new Receiver(moby, crankRow, Optional.of(motion), Optional.empty());
    }
}
