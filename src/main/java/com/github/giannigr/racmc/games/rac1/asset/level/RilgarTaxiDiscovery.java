package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Cuboid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Lookup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Parameters;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Path;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** Structural class-998 census and verified RaC1 archive-05 route resolution. Owns no live taxis. */
public final class RilgarTaxiDiscovery {
    public static final int CLASS_ID = 998;
    private static final int BRANCH_STOP = 2;
    private static final int STOP_COUNT = 5;
    private static final int MISSIONS_PER_LEVEL = 16;

    public record ServiceId(Rac1ArtLevel level, int ownerGroup) {}

    /** A placement row is source-scoped. Moby.identityWord() is not assumed to be a verified UID. */
    public record Dock(int stop, Moby placement, Cuboid cuboid, String parameterDigest, boolean visible) {}

    /** The source cab uses its own destination cuboid and its own path, in authored order. */
    public record Departure(Dock from, Dock to, Cuboid arrival, Path path) {}

    public record Scenario(List<Dock> docks, List<Departure> departures) {
        public Scenario {
            docks = List.copyOf(docks);
            departures = List.copyOf(departures);
        }
    }

    /** Members are in serialized owner-list order, even when the supplied scenario withholds the service. */
    public record Service(ServiceId id, List<Moby> members, Optional<Scenario> scenario, String detail) {
        public Service { members = List.copyOf(members); }
    }
    public record Unlinked(int row, String detail) {}

    public record Result(List<Service> services, List<Unlinked> unlinked) {
        public Result {
            services = List.copyOf(services);
            unlinked = List.copyOf(unlinked);
        }
    }

    /** All inputs are scoped to this source and a single visit/progression snapshot. Empty means unproven. */
    public interface Inputs {
        Optional<Boolean> spawned(Moby placement);
        Optional<Point> initializedPose(Moby placement);
        OptionalInt missionByte(ServiceId service, int operand);
    }

    private record Cab(Dock dock, Parameters parameters, Cuboid[] references, int destination) {}

    private RilgarTaxiDiscovery() {}

    /** Serialized owner lists can be checked before either edition's visit and route behavior is admitted. */
    public static Result censusOwners(Rac1Gameplay gameplay) {
        return discover(gameplay, Optional.empty());
    }

    // Lombyte 5497cf4: L05 taxi.c:204–222,248–353 and taxi_path.c:72–91 provide the class semantics.
    // OpenRAC 84bd565 matches the US and PAL route callbacks; verified L05 tables bind class 998 in both.
    public static Result resolve(Rac1Gameplay gameplay, Inputs inputs) {
        return discover(gameplay, Optional.of(inputs));
    }

    private static Result discover(Rac1Gameplay gameplay, Optional<Inputs> inputs) {
        var candidates = new LinkedHashMap<Integer, List<Integer>>();
        var unlinked = new ArrayList<Unlinked>();
        for (Moby moby : gameplay.mobys()) {
            if (moby.classId() != CLASS_ID) continue;
            if (moby.groupIndex() < 0) {
                unlinked.add(new Unlinked(moby.row(), moby.groupIndex() == -1
                        ? "Owner group: authored none" : "Owner group: invalid index"));
            } else {
                candidates.computeIfAbsent(moby.groupIndex(), group -> new ArrayList<>()).add(moby.row());
            }
        }

        var services = new ArrayList<Service>();
        for (var entry : candidates.entrySet()) {
            var id = new ServiceId(Rac1ArtLevel.RILGAR_RACE_COURSE, entry.getKey());
            List<Moby> members = List.of();
            try {
                members = members(gameplay, id, entry.getValue());
                if (inputs.isEmpty()) {
                    services.add(new Service(id, members, Optional.empty(),
                            "Serialized owner list verified; callback and live visit evidence still required"));
                    continue;
                }
                var scenario = resolve(gameplay, id, members, inputs.orElseThrow());
                services.add(new Service(id, members, Optional.of(scenario), scenario.departures().isEmpty()
                        ? "No departures in this placement/mission scenario" : "Source departures resolved for this scenario"));
            } catch (AssetFormatException invalid) {
                services.add(new Service(id, members, Optional.empty(), invalid.getMessage()));
            }
        }
        return new Result(services, unlinked);
    }

    private static List<Moby> members(Rac1Gameplay gameplay, ServiceId id, List<Integer> expected)
            throws AssetFormatException {
        var rows = linked(gameplay.mobyGroup(id.ownerGroup()), "Owner group " + id.ownerGroup());
        var seen = new HashSet<Integer>();
        var members = new ArrayList<Moby>();
        for (int row : rows) {
            var moby = gameplay.mobys().get(row);
            require(seen.add(row), "Duplicate owner-list row " + row);
            require(moby.groupIndex() == id.ownerGroup(), "Cross-group owner-list row " + row);
            members.add(moby);
        }
        require(seen.containsAll(expected), "Class-998 placement missing from its authored owner list");
        return members;
    }

    private static Scenario resolve(Rac1Gameplay gameplay, ServiceId id, List<Moby> members, Inputs inputs)
            throws AssetFormatException {
        var cabs = new LinkedHashMap<Integer, Cab>();
        for (Moby moby : members) {
            var spawned = inputs.spawned(moby);
            require(spawned.isPresent(), "Unknown placement spawn eligibility at row " + moby.row());
            if (!spawned.orElseThrow()) continue;
            require(moby.classId() == CLASS_ID, "Spawned owner-list row " + moby.row() + " is not class 998");
            var cab = cab(gameplay, id, moby, inputs);
            int stop = cab.dock().stop();
            require(cabs.putIfAbsent(stop, cab) == null, "Duplicate initialized stop " + stop);
        }

        var departures = new ArrayList<Departure>();
        for (var cab : cabs.values()) {
            // The mission gate hides stop 2's cab, but the actor remains in the live owner list.
            if (cab.dock().visible()) addDeparture(gameplay, cabs, cab, departures);
        }
        return new Scenario(cabs.values().stream().map(Cab::dock).toList(), departures);
    }

    private static Cab cab(Rac1Gameplay gameplay, ServiceId id, Moby moby, Inputs inputs)
            throws AssetFormatException {
        var pose = inputs.initializedPose(moby).orElseThrow(() ->
                new AssetFormatException("Unknown initialized source pose at row " + moby.row()));
        require(Float.isFinite(pose.x()) && Float.isFinite(pose.y()) && Float.isFinite(pose.z()),
                "Nonfinite initialized source pose at row " + moby.row());
        var pvar = linked(gameplay.parameters(moby.parameterIndex()), "PVAR at row " + moby.row());
        // A shared PVAR is legal. The runtime scratch at 0xb4 does not identify this actor's initial stop.
        require(pvar.size() >= 0xc0, "Short class-998 PVAR at row " + moby.row());
        var references = new Cuboid[STOP_COUNT];
        int stop = -1;
        for (int slot = 0; slot < STOP_COUNT; slot++) {
            var lookup = gameplay.cuboid(pvar.word(0x80 + slot * Integer.BYTES));
            if (lookup.state() == LinkState.AUTHORED_NONE) continue;
            references[slot] = linked(lookup, "Cuboid slot " + slot + " at row " + moby.row());
            if (distanceSquared(pose, references[slot].centre()) < 1.0) {
                require(stop < 0, "Ambiguous initialized stop at row " + moby.row());
                stop = slot;
            }
        }
        require(stop >= 0, "No cuboid within the initialized stop radius at row " + moby.row());
        int destination = switch (stop) {
            case 0 -> 1;
            case 1 -> 0;
            case BRANCH_STOP -> chooseBranch(id, pvar, inputs);
            case 3, 4 -> BRANCH_STOP;
            default -> throw new IllegalStateException("Unexpected taxi stop " + stop);
        };
        return new Cab(new Dock(stop, moby, references[stop], pvar.sha256(), destination >= 0),
                pvar, references, destination);
    }

    private static int chooseBranch(ServiceId id, Parameters pvar, Inputs inputs) throws AssetFormatException {
        if (missionComplete(id, pvar.word(0xb8), inputs)) return 4;
        return missionComplete(id, pvar.word(0xbc), inputs) ? 3 : -1;
    }

    private static boolean missionComplete(ServiceId id, int operand, Inputs inputs) throws AssetFormatException {
        require(operand >= 0 && operand < MISSIONS_PER_LEVEL,
                operand == -1 ? "Mission operand: authored none" : "Invalid mission operand " + operand);
        var value = inputs.missionByte(id, operand);
        require(value.isPresent(), "Unresolved mission operand " + operand);
        int missionByte = value.getAsInt();
        require(missionByte >= 0 && missionByte <= 0xff, "Invalid mission byte for operand " + operand);
        return missionByte == 0xff;
    }

    private static void addDeparture(Rac1Gameplay gameplay, Map<Integer, Cab> cabs, Cab from,
                                     List<Departure> departures) throws AssetFormatException {
        int destination = from.destination();
        var to = cabs.get(destination);
        require(to != null, "No spawned counterpart at stop " + destination + " for stop " + from.dock().stop());

        var arrival = from.references()[destination];
        require(arrival != null, "Destination cuboid: authored none at stop " + destination);
        int offset = switch (from.dock().stop()) {
            case 0 -> 0x94;
            case 1 -> 0x98;
            case BRANCH_STOP -> destination == 3 ? 0x9c : 0xa4;
            case 3 -> 0xa0;
            case 4 -> 0xa8;
            default -> throw new IllegalStateException("Unexpected taxi stop " + from.dock().stop());
        };
        var path = linked(gameplay.path(from.parameters().word(offset)), "Directed path slot 0x"
                + Integer.toHexString(offset) + " at row " + from.dock().placement().row());
        require(path.points().size() >= 2
                        && distanceSquared(path.points().get(0).source(), path.points().get(1).source()) > 0,
                "Degenerate taxi path " + path.index());
        departures.add(new Departure(from.dock(), to.dock(), arrival, path));
    }

    private static double distanceSquared(Point a, Point b) {
        double x = (double) a.x() - b.x();
        double y = (double) a.y() - b.y();
        double z = (double) a.z() - b.z();
        return x * x + y * y + z * z;
    }

    private static <T> T linked(Lookup<T> lookup, String what) throws AssetFormatException {
        return switch (lookup.state()) {
            case PRESENT -> lookup.value().orElseThrow();
            case AUTHORED_NONE -> throw new AssetFormatException(what + ": authored none");
            case MISSING -> throw new AssetFormatException(what + ": missing gameplay block");
        };
    }
}
