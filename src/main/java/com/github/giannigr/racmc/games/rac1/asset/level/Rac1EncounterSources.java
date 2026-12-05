package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Group;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Start;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Inspection;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Problem;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Bounded structural candidates and coverage from an already verified RaC1 source. No enrollment. */
public final class Rac1EncounterSources {
    private static final int NOVALIS_GROUP = 22;
    private static final List<Integer> NOVALIS_CLASSES = List.of(572, 865, 865, 866, 866, 866, 866);
    private static final int CONTROLLER_LIMIT = 8;
    private static final String PREFIX = "novalis-encounters/";

    private Rac1EncounterSources() {}

    public enum GroupIssue {
        ABSENT(Support.UNRESOLVED, "Group list absent"),
        DISCONNECTED(Support.UNRESOLVED, "Duplicate or disconnected group membership"),
        PATTERN(Support.UNSUPPORTED, "Group does not match the documented Amoeboid pattern"),
        MALFORMED(Support.UNRESOLVED, "Malformed group list");

        private final Support support;
        private final String detail;

        GroupIssue(Support support, String detail) {
            this.support = support;
            this.detail = detail;
        }
    }

    /** Exact 0x25c link: source/group, linking placement and PVAR, and destination cuboid bytes. */
    public record ActivationLink(Group group, MemberSpec waiter, int parameterIndex, int cuboidIndex,
                                 String cuboidDigest) {}

    public static final class GroupCandidate {
        private final Group group;
        private final Optional<GroupIssue> issue;
        private final List<Inspection> members;

        private GroupCandidate(Group group, Optional<GroupIssue> issue, List<Inspection> members) {
            this.group = group;
            this.issue = issue;
            this.members = List.copyOf(members);
        }

        public Group group() { return group; }
        public Optional<GroupIssue> issue() { return issue; }
        public List<Inspection> members() { return members; }

        public List<Problem> memberProblems() {
            return members.stream().flatMap(member -> member.problems().stream()).distinct().toList();
        }

        /** The bounded staged route is one cuboid waiter and zero or more dormant split slots. */
        public Optional<ActivationLink> activation() {
            return soleStarter(Start.CUBOID_WAIT).map(waiter -> {
                var cuboid = waiter.amoeboid().orElseThrow().wakeCuboid().value().orElseThrow();
                return new ActivationLink(group, waiter.member(), waiter.placement().parameterIndex(),
                        cuboid.index(), cuboid.sha256());
            });
        }

        /** One authored awake member with only unlinked, split-dormant peers. */
        public Optional<MemberSpec> awakeParent() {
            return soleStarter(Start.AWAKE).filter(parent -> members.stream().allMatch(member -> {
                var operands = member.amoeboid().orElseThrow();
                return operands.wakeCuboid().state() == LinkState.NONE && operands.targetGate().state() == LinkState.NONE;
            })).map(Inspection::member);
        }

        private Optional<Inspection> soleStarter(Start initial) {
            if (issue.isPresent()) return Optional.empty();
            Inspection starter = null;
            for (var member : members) {
                var start = member.start().orElse(null);
                if (start == Start.SPLIT_DORMANT) continue;
                if (start != initial || starter != null) return Optional.empty();
                starter = member;
            }
            return Optional.ofNullable(starter);
        }

        private Coverage coverage(String scope) {
            if (issue.isPresent()) {
                var problem = issue.orElseThrow();
                return new Coverage(scope, problem.support, problem.detail);
            }
            var rows = members.stream().map(member -> member.member().source().row()).toList();
            var problems = memberProblems();
            if (!problems.isEmpty()) {
                var support = problems.stream().anyMatch(problem -> problem.support() == Support.UNRESOLVED)
                        ? Support.UNRESOLVED : Support.UNSUPPORTED;
                return new Coverage(scope, support, "Ordered rows " + rows + "; " + problems);
            }
            var awake = awakeParent();
            if (awake.isPresent()) {
                return new Coverage(scope, Support.UNRESOLVED, "Ordered rows " + rows + "; authored awake row "
                        + awake.orElseThrow().source().row() + "; live enrollment, spawn and clearance not verified");
            }
            return new Coverage(scope, Support.UNRESOLVED, "Ordered rows " + rows
                    + (activation().isEmpty() ? "; no supported authored activation link" : "")
                    + "; exact enrollment, spawn and activation volume not verified");
        }
    }

    // ReRAC ae1e343, creatures.md: public G22 pattern, not an edition-specific admission list.
    public static GroupCandidate novalisGroup(Rac1Gameplay data, SourceNamespace source) {
        if (!source.level().equals(LevelId.rac1(Rac1ArtLevel.NOVALIS))) {
            throw new IllegalArgumentException("Expected Novalis encounter source");
        }
        return group(data, source, NOVALIS_GROUP);
    }

    public static List<Coverage> novalis(Rac1Gameplay data, SourceNamespace source) {
        var report = new ArrayList<Coverage>();
        report.add(novalisGroup(data, source).coverage(PREFIX + "g22"));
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

    public static GroupCandidate group(Rac1Gameplay data, SourceNamespace source, int index) {
        if (source.level().game() != Game.RAC1 || index < 0) {
            throw new IllegalArgumentException("Expected RaC1 group source");
        }
        var group = new Group(source, new AuthoredKey(source.level(), AuthoredKind.GROUP, "moby-group-" + index));
        try {
            var rows = data.mobyGroup(index).value().orElse(List.of());
            if (rows.isEmpty()) return rejected(group, GroupIssue.ABSENT);
            var rowSet = new HashSet<>(rows);
            if (rowSet.size() != rows.size()
                    || data.mobys().stream().anyMatch(moby -> (moby.groupIndex() == index) != rowSet.contains(moby.row()))) {
                return rejected(group, GroupIssue.DISCONNECTED);
            }
            if (index == NOVALIS_GROUP && source.level().equals(LevelId.rac1(Rac1ArtLevel.NOVALIS))) {
                var classes = rows.stream().map(row -> data.mobys().get(row).classId()).sorted().toList();
                if (!classes.equals(NOVALIS_CLASSES)) return rejected(group, GroupIssue.PATTERN);
            }
            var members = rows.stream().map(row -> Rac1EnemySources.inspect(data, source, row)).toList();
            return new GroupCandidate(group, Optional.empty(), members);
        } catch (AssetFormatException malformed) {
            return rejected(group, GroupIssue.MALFORMED);
        }
    }

    private static GroupCandidate rejected(Group group, GroupIssue issue) {
        return new GroupCandidate(group, Optional.of(issue), List.of());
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
