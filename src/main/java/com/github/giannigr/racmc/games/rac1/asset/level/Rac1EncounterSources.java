package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bounded structural report from an already verified Novalis source. No enrollment. */
public final class Rac1EncounterSources {
    private static final int GROUP = 22;
    private static final int CONTROLLER_LIMIT = 8;
    private static final String PREFIX = "novalis-encounters/";

    private Rac1EncounterSources() {}

    public static List<Coverage> novalis(Rac1Gameplay data, SourceNamespace source) {
        if (!source.level().equals(LevelId.rac1(Rac1ArtLevel.NOVALIS))) {
            throw new IllegalArgumentException("Expected Novalis encounter source");
        }
        var report = new ArrayList<Coverage>();
        report.add(group(data, source));
        int controllers = 0;
        for (var placement : data.mobys()) {
            if (placement.classId() != 730 && placement.classId() != 790) continue;
            if (++controllers > CONTROLLER_LIMIT) {
                report.add(new Coverage(PREFIX + "more", Support.UNRESOLVED, "Additional controller rows omitted"));
                break;
            }
            report.add(controller(data, placement));
        }
        if (controllers == 0) {
            report.add(new Coverage(PREFIX + "controllers", Support.UNRESOLVED, "No 730/790 controller placement"));
        }
        return List.copyOf(report);
    }

    // ReRAC ae1e343, creatures.md: public G22 pattern, not an edition-specific admission list.
    private static Coverage group(Rac1Gameplay data, SourceNamespace source) {
        String scope = PREFIX + "g22";
        try {
            var rows = data.mobyGroup(GROUP).value().orElse(List.of());
            if (rows.isEmpty()) return new Coverage(scope, Support.UNRESOLVED, "Group list absent");
            var rowSet = new HashSet<>(rows);
            if (rowSet.size() != rows.size()
                    || data.mobys().stream().anyMatch(moby -> (moby.groupIndex() == GROUP) != rowSet.contains(moby.row()))) {
                return new Coverage(scope, Support.UNRESOLVED, "Duplicate or disconnected group membership");
            }
            var classes = rows.stream().map(row -> data.mobys().get(row).classId()).sorted().toList();
            if (!classes.equals(List.of(572, 865, 865, 866, 866, 866, 866))) {
                return new Coverage(scope, Support.UNSUPPORTED, "Group does not match the documented Amoeboid pattern");
            }
            var ordered = Rac1EnemySources.inspect(data, source, rows.getFirst()).placementGroup().value().orElseThrow();
            var problems = ordered.orderedMembers().stream()
                    .flatMap(member -> Rac1EnemySources.inspect(data, source, member.source().row()).problems().stream())
                    .distinct().toList();
            if (!problems.isEmpty()) {
                var support = problems.stream().anyMatch(problem -> problem.support() == Support.UNRESOLVED)
                        ? Support.UNRESOLVED : Support.UNSUPPORTED;
                return new Coverage(scope, support, "Ordered rows " + rows + "; " + problems);
            }
            return new Coverage(scope, Support.UNRESOLVED, "Ordered rows " + rows
                    + "; exact enrollment, spawn and activation volume not verified");
        } catch (AssetFormatException malformed) {
            return new Coverage(scope, Support.UNRESOLVED, "Malformed group list");
        }
    }

    // ReRAC ae1e343, mission_npc.rs: these are individual links; none proves a group dependency.
    private static Coverage controller(Rac1Gameplay data, Rac1Gameplay.Moby controller) {
        String scope = PREFIX + "controller-" + controller.row();
        try {
            var parameters = data.parameters(controller.parameterIndex()).value();
            if (parameters.isEmpty() || parameters.orElseThrow().size() < 0x40) {
                return new Coverage(scope, Support.UNRESOLVED, "Controller parameters absent or truncated");
            }
            var pvar = parameters.orElseThrow();
            var links = new ArrayList<String>();
            links.add(cuboid(data, pvar, 0x10, "activation cuboid"));
            if (controller.classId() == 730) {
                return new Coverage(scope, Support.UNSUPPORTED, String.join("; ", links) + "; class 730 has no mission");
            }
            var targets = new HashSet<Integer>();
            links.add(moby(data, controller, pvar, 0x14, "target 1", 0, targets));
            links.add(moby(data, controller, pvar, 0x18, "target 2", 0, targets));
            links.add(moby(data, controller, pvar, 0x1c, "target 3", 0, targets));
            links.add(cuboid(data, pvar, 0x30, "checkpoint cuboid"));
            var bridge = new HashSet<Integer>();
            links.add(moby(data, controller, pvar, 0x34, "bridge half 1", 746, bridge));
            links.add(moby(data, controller, pvar, 0x38, "bridge half 2", 746, bridge));
            links.add(moby(data, controller, pvar, 0x3c, "bridge camera", 737, new HashSet<>()));
            links.add("No admitted mission binding or full activation volume");
            return new Coverage(scope, Support.UNRESOLVED, String.join("; ", links));
        } catch (AssetFormatException malformed) {
            return new Coverage(scope, Support.UNRESOLVED, "Malformed controller parameters");
        }
    }

    private static String cuboid(Rac1Gameplay data, Rac1Gameplay.Parameters parameters, int offset, String name)
            throws AssetFormatException {
        int index = parameters.word(offset);
        try {
            var cuboid = data.cuboid(index);
            return name + cuboid.value().map(value -> " #" + value.index() + " (transform evidence only)")
                    .orElse(": " + cuboid.state());
        } catch (AssetFormatException invalid) {
            return name + ": malformed";
        }
    }

    private static String moby(Rac1Gameplay data, Rac1Gameplay.Moby controller, Rac1Gameplay.Parameters parameters,
            int offset, String name, int expectedClass, Set<Integer> seen) throws AssetFormatException {
        int row = parameters.word(offset);
        try {
            var link = data.parameterMobyLink(controller.parameterIndex(), offset, row);
            if (link.value().isEmpty()) return name + ": " + link.state();
            var placement = link.value().orElseThrow();
            if (placement.row() == controller.row() || !seen.add(placement.row())) return name + ": disconnected";
            if (expectedClass != 0 && placement.classId() != expectedClass) return name + ": unsupported class";
            return name + " MOBY row " + placement.row();
        } catch (AssetFormatException invalid) {
            return name + ": malformed";
        }
    }
}
