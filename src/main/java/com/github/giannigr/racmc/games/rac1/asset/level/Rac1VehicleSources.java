package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Cuboid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Lookup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Parameters;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Path;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/** Class-specific structural evidence from an existing gameplay snapshot. A candidate grants no admission. */
public final class Rac1VehicleSources {
    public static final int JET_CLASS = 1242;
    public static final int CONVOY_CLASS = 1264;
    public static final int STATION_CLASS = 1267;
    public static final int CARRIER_CLASS = 1274;
    private static final int GUN_CLASS = 1278;
    private static final int ESCORT_CLASS = 1319;

    private Rac1VehicleSources() {}

    public sealed interface Candidate permits Fighter, Station {
        MemberSpec vehicle();
    }

    public record Fighter(MemberSpec vehicle, Cuboid exit, Cuboid park, Cuboid flightArea,
                          int convoyGroup, List<Convoy> convoys, FighterGroup ambush) implements Candidate {
        public Fighter { convoys = List.copyOf(convoys); }
    }

    public record Convoy(MemberSpec head, Path approach, Path battle, Optional<FighterGroup> escorts) {}

    public record FighterGroup(int index, List<MemberSpec> members) {
        public FighterGroup { members = List.copyOf(members); }
    }

    public record Station(MemberSpec vehicle, MemberSpec carrier, Path carrierPath, List<Gun> guns,
                          Cuboid deathCameraStart, Cuboid deathCameraEnd) implements Candidate {
        public Station { guns = List.copyOf(guns); }
    }

    public record Gun(int carrierChildSlot, MemberSpec child) {}

    /** Unsupported rows return empty; absent required or malformed operands reject only the selected candidate. */
    public static Optional<Candidate> inspect(Rac1Gameplay data, SourceNamespace source, int row)
            throws AssetFormatException {
        var vehicle = data.mobys().get(row);
        if (source.level().game() != Game.RAC1) return Optional.empty();
        return switch (source.level().number()) {
            case 11 -> vehicle.classId() == JET_CLASS ? Optional.of(fighter(data, source, vehicle)) : Optional.empty();
            case 12 -> vehicle.classId() == STATION_CLASS ? Optional.of(station(data, source, vehicle)) : Optional.empty();
            default -> Optional.empty();
        };
    }

    // ReRAC ae1e343, pokitaru_jet.rs and pokitaru_convoy.rs. Ignore live counts, locks and visual car slots.
    private static Fighter fighter(Rac1Gameplay data, SourceNamespace source, Moby jet) throws AssetFormatException {
        var pvar = parameters(data, jet);
        var exit = cuboid(data, pvar, 0xfc, "jet exit");
        // This candidate requires an authored park; the original's restore-start fallback is unbound here.
        var park = cuboid(data, pvar, 0x100, "jet park");
        var area = cuboid(data, pvar, 0x104, "flight area");
        int convoyGroup = (short) pvar.word(0x108);
        int ambushGroup = pvar.word(0x10c);
        var targets = required(data.mobyGroup(convoyGroup), "convoy group");
        var ambush = fighters(data, source, ambushGroup, required(data.mobyGroup(ambushGroup), "ambush group"));
        var convoys = new ArrayList<Convoy>();
        for (var head : exactGroup(data, convoyGroup, targets, CONVOY_CLASS)) {
            var headPvar = parameters(data, head);
            int escortGroup = (short) headPvar.word(0xe4);
            var escorts = data.mobyGroup(escortGroup);
            Optional<FighterGroup> escortBinding = Optional.empty();
            if (escorts.state() != LinkState.AUTHORED_NONE) {
                escortBinding = Optional.of(fighters(data, source, escortGroup, required(escorts, "convoy escort group")));
            }
            convoys.add(new Convoy(member(source, head), path(data, headPvar, 0xec, "convoy approach path"),
                    path(data, headPvar, 0x60, "convoy battle path"), escortBinding));
        }
        return new Fighter(member(source, jet), exit, park, area, convoyGroup, convoys, ambush);
    }

    // OpenRAC 84bd565, L12 turret: +0x94 is Planetbuster; +0x40..+0x64 are aiming slots.
    // ReRAC ae1e343, hoven_carrier.rs: the five gun fields select child records, whose +0x20 fields are links.
    private static Station station(Rac1Gameplay data, SourceNamespace source, Moby turret) throws AssetFormatException {
        var carrier = mobyLink(data, turret, parameters(data, turret), 0x94, CARRIER_CLASS, "turret carrier");
        var pvar = parameters(data, carrier);
        var gunSlots = new HashSet<Integer>();
        var gunRows = new HashSet<Integer>();
        var guns = new ArrayList<Gun>();
        for (int gun = 0; gun < 5; gun++) {
            int slot = pvar.word(0x5d0 + 4 * gun);
            require(slot >= 0 && slot < 17 && gunSlots.add(slot), "Invalid carrier gun child slot");
            var child = mobyLink(data, carrier, pvar, 0x20 + 0x30 * slot, GUN_CLASS, "carrier gun child");
            require(gunRows.add(child.row()), "Duplicate carrier gun child");
            guns.add(new Gun(slot, member(source, child)));
        }
        return new Station(member(source, turret), member(source, carrier), path(data, pvar, 0x5c0, "carrier path"),
                guns, cuboid(data, pvar, 0x608, "carrier death camera start"),
                cuboid(data, pvar, 0x60c, "carrier death camera end"));
    }

    private static FighterGroup fighters(Rac1Gameplay data, SourceNamespace source, int group, List<Integer> rows)
            throws AssetFormatException {
        return new FighterGroup(group, exactGroup(data, group, rows, ESCORT_CLASS).stream()
                .map(placement -> member(source, placement)).toList());
    }

    private static List<Moby> exactGroup(Rac1Gameplay data, int group, List<Integer> rows, int classId)
            throws AssetFormatException {
        var members = new HashSet<>(rows);
        require(!rows.isEmpty() && members.size() == rows.size(), "Empty or duplicate vehicle group " + group);
        var placements = rows.stream().map(data.mobys()::get).toList();
        require(placements.stream().allMatch(moby -> moby.classId() == classId && moby.groupIndex() == group)
                        && data.mobys().stream().noneMatch(moby -> moby.groupIndex() == group && !members.contains(moby.row())),
                "Disconnected or wrong-class vehicle group " + group);
        return placements;
    }

    private static MemberSpec member(SourceNamespace source, Moby moby) {
        return new MemberSpec(source.placement(moby.row()), moby.classId(), moby.identityWord());
    }

    private static Parameters parameters(Rac1Gameplay data, Moby placement) throws AssetFormatException {
        return required(data.parameters(placement.parameterIndex()), "vehicle parameters at row " + placement.row());
    }

    private static Moby mobyLink(Rac1Gameplay data, Moby owner, Parameters pvar, int offset, int classId, String name)
            throws AssetFormatException {
        var target = required(data.parameterMobyLink(owner.parameterIndex(), offset, pvar.word(offset)), name);
        require(target.classId() == classId, "Wrong class for " + name);
        return target;
    }

    private static Cuboid cuboid(Rac1Gameplay data, Parameters pvar, int offset, String name) throws AssetFormatException {
        return required(data.cuboid(pvar.word(offset)), name);
    }

    private static Path path(Rac1Gameplay data, Parameters pvar, int offset, String name) throws AssetFormatException {
        var path = required(data.path(pvar.word(offset)), name);
        require(path.points().size() >= 2, "Too few points for " + name);
        return path;
    }

    private static <T> T required(Lookup<T> lookup, String name) throws AssetFormatException {
        return lookup.value().orElseThrow(() -> new AssetFormatException("RaC1 level: " + name + " is " + lookup.state()));
    }
}
