package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Cylinder;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Parameters;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.SpawnOperands;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import com.google.common.hash.HashCode;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Lift census of an already verified RaC1 gameplay snapshot. No media or world access. */
public final class Rac1LiftSources {
    private static final double AXIS_TOLERANCE = 1e-6;

    private Rac1LiftSources() {}

    public enum Family {
        CYLINDER_651(null, 0xa8, 2),
        ROTATING_877(Problem.ROTATING_CONTROL, 0x70, 5),
        PATH_PLATFORM(Problem.PATH_PLATFORM_CONTROL, 0xd0, 1, 3, 10, 13),
        CYCLIC_PISTON(Problem.CYCLIC_PISTON_CONTROL, 0, 1),
        CRANK_JOINT(Problem.CRANK_JOINT_CONTROL, 0x10, 4),
        CRANK_FOLLOWER(Problem.CRANK_FOLLOWER_CONTROL, 8, 4),
        FERRY(Problem.FERRY_CONTROL, 0x9c, 8),
        HOVER_PLATFORM(Problem.HOVER_PLATFORM_CONTROL, 0x100, 12);

        private final Problem heldControl;
        private final int minimumBytes;
        private final Set<Integer> archives;

        Family(Problem heldControl, int minimumBytes, Integer... archives) {
            this.heldControl = heldControl;
            this.minimumBytes = minimumBytes;
            this.archives = Set.of(archives);
        }
    }

    /** Fixed diagnostic codes; no raw parse errors, disc paths, or authored strings in coverage. */
    public enum Problem {
        ARCHIVE_HANDLER_UNVERIFIED(Support.UNSUPPORTED),
        VISIT_FLAGS_UNSUPPORTED(Support.UNSUPPORTED),
        ROOTED_PLACEMENT(Support.UNSUPPORTED),
        PLACEMENT_TRANSFORM_UNSUPPORTED(Support.UNSUPPORTED),
        PLACEMENT_MODE_UNSUPPORTED(Support.UNSUPPORTED),
        ROTATING_CONTROL(Support.UNSUPPORTED),
        PATH_PLATFORM_CONTROL(Support.UNSUPPORTED),
        CYCLIC_PISTON_CONTROL(Support.UNSUPPORTED),
        CRANK_JOINT_CONTROL(Support.UNSUPPORTED),
        CRANK_FOLLOWER_CONTROL(Support.UNSUPPORTED),
        FERRY_CONTROL(Support.UNSUPPORTED),
        HOVER_PLATFORM_CONTROL(Support.UNSUPPORTED),
        SPECIAL_START_CONTROL(Support.UNSUPPORTED),
        TILTED_CYLINDER(Support.UNSUPPORTED),
        CYLINDER_SHAPE_UNSUPPORTED(Support.UNSUPPORTED),
        OUTSIDE_AREA(Support.UNRESOLVED),
        NO_TRAVEL_PATH(Support.SCENERY_ONLY),
        STATIC_HOVER_MODE(Support.SCENERY_ONLY),
        GROUP_UNRESOLVED(Support.UNRESOLVED),
        PARAMETERS_UNRESOLVED(Support.UNRESOLVED),
        CYLINDER_UNRESOLVED(Support.UNRESOLVED),
        LINKED_WITNESS_UNRESOLVED(Support.UNRESOLVED),
        AREA_BOUNDARY(Support.UNRESOLVED);

        private final Support support;

        Problem(Support support) { this.support = support; }

        public Support support() { return support; }
    }

    /** Raw PVAR operands and bounded link evidence; native rider work words are not world state. */
    public record CylinderControl(int cylinderWord, int startupWord, List<Integer> riderWords,
                                  LinkState linkState, Optional<Cylinder> cylinder, String parameterDigest) {
        public CylinderControl { riderWords = List.copyOf(riderWords); }
    }

    public enum LinkState { PRESENT, AUTHORED_NONE, MISSING, INVALID, WRONG_CLASS, CONDITIONAL_TARGET }
    public enum WitnessKind { TRAVEL_PATH, WALL_SPLINE, YAW_CUBOID, ACTIVATE_CUBOID, APPEAR_CUBOID, CRANK, CARRIED_MOBY,
                              HOLD_GROUP, HOLD_MOBY }
    public record LinkedWitness(WitnessKind kind, int operand, LinkState state) {}

    /** A row's full source evidence, even when it cannot supply a motion candidate. */
    public record Row(MemberSpec source, Family family, Moby placement, SpawnOperands spawn, int rootedOperand,
                      List<MemberSpec> groupMembers, Optional<CylinderControl> cylinderControl, List<LinkedWitness> links,
                      Extent observedExtent, List<Problem> problems, Optional<LiftImportSpec> candidate) {
        public Row {
            groupMembers = List.copyOf(groupMembers);
            links = List.copyOf(links);
            problems = List.copyOf(problems);
        }
    }

    /** Immutable census in authored row order. A candidate is not a playable or installed route. */
    public static final class LiftScan {
        private final SourceNamespace namespace;
        private final Extent area;
        private final List<Row> rows;

        private LiftScan(SourceNamespace namespace, Extent area, List<Row> rows) {
            this.namespace = namespace;
            this.area = area;
            this.rows = List.copyOf(rows);
        }

        public SourceNamespace namespace() { return namespace; }
        public Extent area() { return area; }
        public List<Row> rows() { return rows; }

        public List<LiftImportSpec> candidates() {
            return rows.stream().flatMap(row -> row.candidate().stream()).toList();
        }

        public List<Coverage> coverage() {
            return rows.stream().map(row -> {
                var scope = "lift row " + row.placement().row() + " class " + row.placement().classId();
                if (row.candidate().isPresent()) return new Coverage(scope, Support.UNRESOLVED, "EXACT_FIT_PENDING");
                var support = row.problems().stream().map(Problem::support).filter(value -> value == Support.UNRESOLVED)
                        .findFirst().orElseGet(() -> row.problems().stream().map(Problem::support)
                                .filter(value -> value == Support.SCENERY_ONLY).findFirst().orElse(Support.UNSUPPORTED));
                var detail = String.join(", ", row.problems().stream().map(Problem::name).toList());
                return new Coverage(scope, support, detail);
            }).toList();
        }

        /**
         * Offer only the exact selected row/class/identity and scan area to the owner's fit check,
         * with the immutable authored evidence from this scan.
         * The exact source sweep must enclose both dock pivots and stay in the selected area.
         */
        public <T> Optional<T> admit(MemberSpec selected, Extent selectedArea, Extent exactSweep,
                                     LiftImportSpec.ExactFit<T> fit) {
            if (!namespace.equals(selected.source().namespace()) || !area.equals(selectedArea)
                    || !area.contains(exactSweep)) return Optional.empty();
            return candidates().stream().filter(candidate -> candidate.source().equals(selected))
                    .filter(candidate -> exactSweep.contains(candidate.lower()) && exactSweep.contains(candidate.upper()))
                    .findFirst().flatMap(candidate -> fit.verify(candidate, exactSweep));
        }
    }

    /**
     * Visit the entire placement table for registered families. An outside pivot may still belong
     * to this census when a verified linked witness or route touches the area.
     */
    public static LiftScan scan(Rac1Gameplay gameplay, SourceNamespace namespace, Extent area) {
        if (namespace.level().game() != Game.RAC1) throw new IllegalArgumentException("Expected RaC1 source");
        var rows = new ArrayList<Row>();
        for (var moby : gameplay.mobys()) {
            var family = family(moby.classId());
            if (family.isEmpty()) continue;
            rows.add(inspect(gameplay, namespace, area, moby, family.orElseThrow()));
        }
        return new LiftScan(namespace, area, rows);
    }

    private static Optional<Family> family(int classId) {
        return switch (classId) {
            case 651 -> Optional.of(Family.CYLINDER_651);
            case 877 -> Optional.of(Family.ROTATING_877);
            case 726, 1141 -> Optional.of(Family.PATH_PLATFORM);
            case 703, 715 -> Optional.of(Family.CYCLIC_PISTON);
            case 434 -> Optional.of(Family.CRANK_JOINT);
            case 432, 1052 -> Optional.of(Family.CRANK_FOLLOWER);
            case 424 -> Optional.of(Family.FERRY);
            case 240 -> Optional.of(Family.HOVER_PLATFORM);
            default -> Optional.empty();
        };
    }

    private static Row inspect(Rac1Gameplay data, SourceNamespace namespace, Extent area, Moby placement,
                               Family family) {
        var source = member(namespace, placement);
        var spawn = data.spawnOperands(placement.row());
        int rootedOperand = data.rootedOperand(placement.row());
        var pivot = point(placement.pivot());
        var witnesses = new ArrayList<Extent>();
        witnesses.add(new Extent(pivot, pivot));
        var links = new ArrayList<LinkedWitness>();
        var problems = new ArrayList<Problem>();
        var group = group(data, namespace, placement, problems);
        if (spawn.flags() != 0) problems.add(Problem.VISIT_FLAGS_UNSUPPORTED);
        Optional<CylinderControl> control = Optional.empty();
        Optional<LiftImportSpec> candidate = Optional.empty();

        if (family.heldControl != null) problems.add(family.heldControl);
        if (!family.archives.contains(namespace.level().number())) {
            problems.add(Problem.ARCHIVE_HANDLER_UNVERIFIED);
        } else if (family == Family.CYLINDER_651) {
            checkTransform(placement, problems);
            control = cylinderControl(data, placement.parameterIndex(), problems);
            candidate = control.flatMap(value -> vertical(source, placement, spawn, rootedOperand,
                    value, witnesses, problems));
        } else if (family.minimumBytes != 0) {
            var collector = new Witnesses(data, witnesses, links);
            inspectOtherControl(data, placement, family, collector, problems);
        }

        if (witnesses.stream().noneMatch(area::intersects)) {
            problems.add(Problem.OUTSIDE_AREA);
        } else if (witnesses.stream().anyMatch(witness -> !area.contains(witness))) {
            problems.add(Problem.AREA_BOUNDARY);
        }
        var observed = witnesses.stream().reduce(Extent::union).orElseThrow();
        if (!problems.isEmpty()) candidate = Optional.empty();
        return new Row(source, family, placement, spawn, rootedOperand, group, control, links,
                observed, problems, candidate);
    }

    private static MemberSpec member(SourceNamespace namespace, Moby placement) {
        return new MemberSpec(namespace.placement(placement.row()), placement.classId(), placement.identityWord());
    }

    private static List<MemberSpec> group(Rac1Gameplay data, SourceNamespace namespace, Moby placement,
                                          List<Problem> problems) {
        if (placement.groupIndex() == -1) return List.of();
        try {
            var rows = data.mobyGroup(placement.groupIndex()).value().orElseThrow(
                    () -> new AssetFormatException("Missing declared lift group"));
            var listed = new HashSet<>(rows);
            if (listed.size() == rows.size() && listed.contains(placement.row()) && data.mobys().stream().allMatch(
                    moby -> (moby.groupIndex() == placement.groupIndex()) == listed.contains(moby.row()))) {
                return rows.stream().map(row -> member(namespace, data.mobys().get(row))).toList();
            }
        } catch (AssetFormatException invalid) {
            // Same public reason for missing and malformed group evidence.
        }
        problems.add(Problem.GROUP_UNRESOLVED);
        return List.of();
    }

    private static void checkTransform(Moby placement, List<Problem> problems) {
        if (placement.rootedWord() != 0) problems.add(Problem.ROOTED_PLACEMENT);
        // Exact Aridia class-651 mode 0x20 enables sub-PVAR link access without changing the pose
        // or establishing a valid carry link. Check the full serialized word, including high bits.
        int mode = placement.mode();
        if (mode != 0 && mode != 0x20) problems.add(Problem.PLACEMENT_MODE_UNSUPPORTED);
        if (placement.scale() <= 0 || !nearZero(placement.rotation().x()) || !nearZero(placement.rotation().y())) {
            problems.add(Problem.PLACEMENT_TRANSFORM_UNSUPPORTED);
        }
    }

    // L02 US 0x2dbd38 / PAL 0x2dd170: ReRAC ae1e343 aridia_lift.rs; Lombyte 5497cf4 elevator.c.
    private static Optional<CylinderControl> cylinderControl(Rac1Gameplay data, int index, List<Problem> problems) {
        try {
            var pvar = data.parameters(index).value().orElseThrow(() -> new AssetFormatException("Missing lift PVAR"));
            if (pvar.size() < Family.CYLINDER_651.minimumBytes) {
                problems.add(Problem.PARAMETERS_UNRESOLVED);
                return Optional.empty();
            }
            int link = pvar.word(0xa0);
            int startup = pvar.word(0xa4);
            var rider = new ArrayList<Integer>();
            for (int field = 0x60; field < 0xa0; field += Integer.BYTES) rider.add(pvar.word(field));
            Optional<Cylinder> cylinder = Optional.empty();
            LinkState state;
            try {
                var lookup = data.cylinder(link);
                cylinder = lookup.value();
                state = linkState(lookup);
            } catch (AssetFormatException invalid) {
                state = LinkState.INVALID;
            }
            if (cylinder.isEmpty()) problems.add(Problem.CYLINDER_UNRESOLVED);
            if (startup == 0) problems.add(Problem.SPECIAL_START_CONTROL);
            return Optional.of(new CylinderControl(link, startup, rider, state, cylinder, pvar.sha256()));
        } catch (AssetFormatException invalid) {
            problems.add(Problem.PARAMETERS_UNRESOLVED);
            return Optional.empty();
        }
    }

    private static Optional<LiftImportSpec> vertical(MemberSpec source, Moby placement, SpawnOperands spawn,
                                                      int rootedOperand, CylinderControl control,
                                                      List<Extent> witnesses, List<Problem> problems) {
        if (control.cylinder().isEmpty()) return Optional.empty();
        var cylinder = control.cylinder().orElseThrow();
        var axes = cylinder.axes();
        var centre = cylinder.centre();
        var x = axes.x();
        var y = axes.y();
        var z = axes.z();
        witnesses.add(around(centre, Math.hypot(x.x(), y.x()) + Math.abs(z.x()),
                Math.hypot(x.y(), y.y()) + Math.abs(z.y()), Math.hypot(x.z(), y.z()) + Math.abs(z.z())));

        double radius = Math.hypot(x.x(), x.y());
        double otherRadius = Math.hypot(y.x(), y.y());
        double heightAxis = length(z);
        if (radius > 0 && otherRadius > 0 && heightAxis > 0
                && (!nearZero(x.z() / radius) || !nearZero(y.z() / otherRadius)
                    || !nearZero(z.x() / heightAxis) || !nearZero(z.y() / heightAxis))) {
            problems.add(Problem.TILTED_CYLINDER);
            return Optional.empty();
        }
        if (radius == 0 || otherRadius == 0 || z.z() <= 0
                || !nearZero((radius - otherRadius) / Math.max(radius, otherRadius))
                || !nearZero(((double) x.x() * y.x() + (double) x.y() * y.y()) / (radius * otherRadius))
                || !nonsingular(axes) || !inverseMatches(axes, cylinder.inverseAxes())) {
            problems.add(Problem.CYLINDER_SHAPE_UNSUPPORTED);
            return Optional.empty();
        }
        float lowZ = centre.z() - z.z() + 0.5f;
        float highZ = centre.z() + z.z() + 0.5f;
        if (!Float.isFinite(lowZ) || !Float.isFinite(highZ) || lowZ >= highZ) {
            problems.add(Problem.CYLINDER_SHAPE_UNSUPPORTED);
            return Optional.empty();
        }
        var lower = new Point(placement.pivot().x(), placement.pivot().y(), lowZ);
        var upper = new Point(placement.pivot().x(), placement.pivot().y(), highZ);
        witnesses.add(new Extent(lower, upper));
        var observed = witnesses.stream().reduce(Extent::union).orElseThrow();
        return Optional.of(new LiftImportSpec(source, lower, upper, LiftImportSpec.Dock.UPPER,
                LiftImportSpec.Departure.RIDER_OR_OPPOSITE_DOCK, observed,
                authoredFitDigest(placement, spawn, rootedOperand, control, cylinder)));
    }

    private static String authoredFitDigest(Moby placement, SpawnOperands spawn, int rootedOperand,
                                            CylinderControl control, Cylinder cylinder) {
        var hash = Hashing.sha256().newHasher().putUnencodedChars("rac1-lift-651-authored-v1")
                .putFloat(placement.scale()).putInt(placement.mode()).putInt(placement.rootedWord())
                .putInt(rootedOperand).putInt(placement.groupIndex()).putInt(placement.parameterIndex())
                .putInt(spawn.missionWord()).putInt(spawn.flags()).putInt(spawn.beforeBranchWord())
                .putInt(spawn.afterBranchWord());
        hashPoint(hash, placement.pivot());
        hashPoint(hash, placement.rotation());
        // Bind the index even when both referenced records have identical bytes. PVAR bytes
        // include all serialized control operands; they are evidence, never runtime rider state.
        return hash.putInt(control.cylinderWord()).putInt(control.startupWord())
                .putBytes(HashCode.fromString(control.parameterDigest()).asBytes())
                .putBytes(HashCode.fromString(cylinder.sha256()).asBytes()).hash().toString();
    }

    private static void hashPoint(Hasher hash, Rac1Gameplay.Point point) {
        hash.putFloat(point.x()).putFloat(point.y()).putFloat(point.z());
    }

    private static boolean nonsingular(Rac1Gameplay.Axes axes) {
        var x = axes.x();
        var y = axes.y();
        var z = axes.z();
        double determinant = x.x() * ((double) y.y() * z.z() - (double) y.z() * z.y())
                - x.y() * ((double) y.x() * z.z() - (double) y.z() * z.x())
                + x.z() * ((double) y.x() * z.y() - (double) y.y() * z.x());
        return Math.abs(determinant) > AXIS_TOLERANCE * length(x) * length(y) * length(z);
    }

    private static boolean inverseMatches(Rac1Gameplay.Axes axes, Rac1Gameplay.Axes inverse) {
        return inverseRowMatches(axes.x(), inverse, 1, 0, 0) && inverseRowMatches(axes.y(), inverse, 0, 1, 0)
                && inverseRowMatches(axes.z(), inverse, 0, 0, 1);
    }

    private static boolean inverseRowMatches(Rac1Gameplay.Point row, Rac1Gameplay.Axes inverse,
                                             int expectedX, int expectedY, int expectedZ) {
        var x = inverse.x();
        var y = inverse.y();
        var z = inverse.z();
        return nearZero((double) row.x() * x.x() + (double) row.y() * y.x() + (double) row.z() * z.x() - expectedX)
                && nearZero((double) row.x() * x.y() + (double) row.y() * y.y() + (double) row.z() * z.y() - expectedY)
                && nearZero((double) row.x() * x.z() + (double) row.y() * y.z() + (double) row.z() * z.z() - expectedZ);
    }

    private static double length(Rac1Gameplay.Point p) { return Math.hypot(Math.hypot(p.x(), p.y()), p.z()); }

    private static Extent around(Rac1Gameplay.Point p, double dx, double dy, double dz) {
        return new Extent(new Point(p.x() - dx, p.y() - dy, p.z() - dz), new Point(p.x() + dx, p.y() + dy, p.z() + dz));
    }

    private static void inspectOtherControl(Rac1Gameplay data, Moby placement, Family family,
                                            Witnesses collector, List<Problem> problems) {
        try {
            var pvar = data.parameters(placement.parameterIndex()).value()
                    .orElseThrow(() -> new AssetFormatException("Missing lift PVAR"));
            if (pvar.size() < family.minimumBytes) {
                problems.add(Problem.PARAMETERS_UNRESOLVED);
                return;
            }
            switch (family) {
                case ROTATING_877 -> rilgarWitnesses(pvar, point(placement.pivot()), collector, problems);
                case PATH_PLATFORM -> pathPlatformWitnesses(pvar, collector, problems);
                case CRANK_JOINT -> {
                    collector.moby(WitnessKind.CRANK, placement, 0, pvar.word(0), 280);
                    collector.moby(WitnessKind.CARRIED_MOBY, placement, 4, pvar.word(4), -1);
                }
                // In class 432/1052, +0x04 is a runtime voice slot, not a carried moby.
                case CRANK_FOLLOWER -> collector.moby(WitnessKind.CRANK, placement, 0, pvar.word(0), 280);
                case FERRY -> ferryWitnesses(pvar, collector, problems);
                case HOVER_PLATFORM -> hoverWitnesses(pvar, placement, collector, problems);
                default -> throw new IllegalArgumentException("Expected a linked lift family");
            }
            if (collector.unresolved) problems.add(Problem.LINKED_WITNESS_UNRESOLVED);
        } catch (AssetFormatException invalid) {
            problems.add(Problem.PARAMETERS_UNRESOLVED);
        }
    }

    // ReRAC ae1e343, rilgar_lift_pad.rs: only the absolute heights are travel stops.
    private static void rilgarWitnesses(Parameters pvar, Point pivot, Witnesses witnesses, List<Problem> problems)
            throws AssetFormatException {
        float upper = pvar.floatWord(0x60);
        float lower = pvar.floatWord(0x64);
        if (Float.isFinite(lower) && Float.isFinite(upper) && lower < upper) {
            witnesses.extents.add(new Extent(new Point(pivot.x(), pivot.y(), lower), new Point(pivot.x(), pivot.y(), upper)));
        } else {
            problems.add(Problem.PARAMETERS_UNRESOLVED);
        }
        witnesses.path(WitnessKind.WALL_SPLINE, pvar.word(0x68), false);
        witnesses.cuboid(WitnessKind.YAW_CUBOID, pvar.word(0x6c), true);
    }

    // ReRAC path_platform.rs and Lombyte novalis_elevator.c: the spline supplies authored XYZ
    // at relative progress, and the optional cuboids have different activation/appearance effects.
    private static void pathPlatformWitnesses(Parameters pvar, Witnesses witnesses, List<Problem> problems)
            throws AssetFormatException {
        int path = pvar.word(0xb4);
        witnesses.path(WitnessKind.TRAVEL_PATH, path, false);
        if (path == -1) {
            problems.add(Problem.NO_TRAVEL_PATH);
            return;
        }
        witnesses.cuboid(WitnessKind.ACTIVATE_CUBOID, pvar.word(0xc0), false);
        witnesses.cuboid(WitnessKind.APPEAR_CUBOID, pvar.word(0xcc), false);
    }

    // ReRAC batalia_ferry.rs: only a missing primary path has a verified scenery meaning.
    private static void ferryWitnesses(Parameters pvar, Witnesses witnesses, List<Problem> problems)
            throws AssetFormatException {
        int primary = pvar.word(0x80);
        witnesses.path(WitnessKind.TRAVEL_PATH, primary, false);
        if (primary == -1) {
            problems.add(Problem.NO_TRAVEL_PATH);
            return;
        }
        witnesses.path(WitnessKind.TRAVEL_PATH, pvar.word(0x84), true);
        witnesses.path(WitnessKind.TRAVEL_PATH, pvar.word(0x88), true);
        witnesses.path(WitnessKind.WALL_SPLINE, pvar.word(0x8c), true);
    }

    // ReRAC hoven_platform.rs: group/actor gates and mode-specific travel, never a dock call.
    private static void hoverWitnesses(Parameters pvar, Moby placement, Witnesses witnesses, List<Problem> problems)
            throws AssetFormatException {
        int mode = pvar.word(0xe4);
        if (mode == 3) problems.add(Problem.STATIC_HOVER_MODE);
        if (mode >= 0 && mode <= 2) witnesses.path(WitnessKind.TRAVEL_PATH, pvar.word(0xb4), true);
        witnesses.group(pvar.word(0xdc));
        witnesses.moby(WitnessKind.HOLD_MOBY, placement, 0xfc, pvar.word(0xfc), -1);
    }

    private static LinkState linkState(Rac1Gameplay.Lookup<?> lookup) {
        return switch (lookup.state()) {
            case PRESENT -> LinkState.PRESENT;
            case AUTHORED_NONE -> LinkState.AUTHORED_NONE;
            case MISSING -> LinkState.MISSING;
        };
    }

    /** Partial evidence survives a malformed neighbouring link. No witness is itself a fit. */
    private static final class Witnesses {
        private final Rac1Gameplay data;
        private final List<Extent> extents;
        private final List<LinkedWitness> links;
        private boolean unresolved;

        private Witnesses(Rac1Gameplay data, List<Extent> extents, List<LinkedWitness> links) {
            this.data = data;
            this.extents = extents;
            this.links = links;
        }

        private void add(WitnessKind kind, int raw, LinkState state, boolean required) {
            links.add(new LinkedWitness(kind, raw, state));
            unresolved |= state != LinkState.PRESENT && (required || state != LinkState.AUTHORED_NONE);
        }

        private void path(WitnessKind kind, int index, boolean required) {
            LinkState state;
            try {
                var lookup = data.path(index);
                state = linkState(lookup);
                if (lookup.value().isPresent()) {
                    var points = lookup.value().orElseThrow().points();
                    if (points.size() < 2) state = LinkState.INVALID;
                    for (int i = 0; i < points.size(); i++) {
                        var next = at(points.get(i).source());
                        extents.add(i == 0 ? next : at(points.get(i - 1).source()).union(next));
                    }
                }
            } catch (AssetFormatException invalid) {
                state = LinkState.INVALID;
            }
            add(kind, index, state, required);
        }

        private void cuboid(WitnessKind kind, int index, boolean required) {
            LinkState state;
            try {
                var lookup = data.cuboid(index);
                lookup.value().ifPresent(value -> extents.add(at(value.centre())));
                state = linkState(lookup);
            } catch (AssetFormatException invalid) {
                state = LinkState.INVALID;
            }
            add(kind, index, state, required);
        }

        private void moby(WitnessKind kind, Moby placement, int field, int raw, int expectedClass) {
            LinkState state;
            try {
                var lookup = data.parameterMobyLink(placement.parameterIndex(), field, raw);
                state = linkState(lookup);
                if (lookup.value().isPresent()) {
                    var target = lookup.value().orElseThrow();
                    extents.add(at(target.pivot()));
                    if (target.row() == placement.row() || (expectedClass >= 0 && target.classId() != expectedClass)) {
                        state = LinkState.WRONG_CLASS;
                    } else if (target.visitFlags() != 0) {
                        state = LinkState.CONDITIONAL_TARGET;
                    }
                }
            } catch (AssetFormatException invalid) {
                state = LinkState.INVALID;
            }
            add(kind, raw, state, false);
        }

        private void group(int index) {
            LinkState state;
            try {
                var lookup = data.mobyGroup(index);
                state = linkState(lookup);
                if (lookup.value().isPresent()) {
                    var rows = lookup.value().orElseThrow();
                    if (new HashSet<>(rows).size() != rows.size()) state = LinkState.INVALID;
                    for (int row : rows) extents.add(at(data.mobys().get(row).pivot()));
                } else if (index >= 0) {
                    state = LinkState.MISSING;
                }
            } catch (AssetFormatException invalid) {
                state = LinkState.INVALID;
            }
            add(WitnessKind.HOLD_GROUP, index, state, false);
        }
    }

    private static boolean nearZero(double value) { return Math.abs(value) <= AXIS_TOLERANCE; }

    private static Point point(Rac1Gameplay.Point point) { return new Point(point.x(), point.y(), point.z()); }

    private static Extent at(Rac1Gameplay.Point point) {
        var position = point(point);
        return new Extent(position, position);
    }
}
