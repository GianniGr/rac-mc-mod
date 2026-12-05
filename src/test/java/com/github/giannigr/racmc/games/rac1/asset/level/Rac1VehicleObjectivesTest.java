package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.Aborted;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.Binding;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.CarrierTerminal;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.Context;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.ConvoyRetired;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.Entry;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.JetEntry;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.JetLanded;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.Session;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.StationEntry;
import com.github.giannigr.racmc.gameplay.vehicle.AuthoredVehicleObjectives.StationExited;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources.Candidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources.Fighter;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1VehicleSources.Station;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberRetired;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class Rac1VehicleObjectivesTest {
    private static final SourceNamespace POKITARU = new SourceNamespace(new LevelId(Game.RAC1, 11), "fixture-a");
    private static final SourceNamespace HOVEN = new SourceNamespace(new LevelId(Game.RAC1, 12), "fixture-b");
    private static final int MOBYS = 0xa0;
    private static final int GROUPS = 0x620;
    private static final int FIXUPS = 0x6a0;
    private static final int PARAMETERS = 0x720;
    private static final int DATA = 0x760;
    private static final int CUBOIDS = 0x1000;
    private static final int PATHS = 0x1300;
    private static final int CARRIER_PVAR = DATA + 0x100;
    private static final List<Integer> CHILD_SLOTS = List.of(16, 11, 5, 9, 3);

    @Test
    void decodesSignedConvoyGroupAndKeepsEscortAmbushVisualAndPathsSeparate() throws Exception {
        var source = Rac1Gameplay.decode(jetArchive(), 7);
        var jet = assertInstanceOf(Fighter.class, Rac1VehicleSources.inspect(source, POKITARU, 0).orElseThrow());
        assertEquals(new MemberSpec(POKITARU.placement(0), 1242, 100), jet.vehicle());
        assertEquals(List.of(0, 1, 2), List.of(jet.exit().index(), jet.park().index(), jet.flightArea().index()));
        assertEquals(0, jet.convoyGroup());
        assertEquals(List.of(2, 1), jet.convoys().stream().map(convoy -> convoy.head().source().row()).toList());
        assertEquals(2, jet.convoys().getFirst().battle().index());
        assertEquals(1, jet.convoys().getFirst().approach().index());
        assertTrue(jet.convoys().getFirst().escorts().isEmpty());
        assertEquals(List.of(new MemberSpec(POKITARU.placement(4), 1319, 104)),
                jet.convoys().getLast().escorts().orElseThrow().members());
        assertEquals(List.of(new MemberSpec(POKITARU.placement(3), 1319, 103)), jet.ambush().members());
        assertTrue(Rac1VehicleSources.inspect(source, HOVEN, 0).isEmpty());
        assertTrue(Rac1VehicleSources.inspect(source, POKITARU, 5).isEmpty());
    }

    @Test
    void rejectsMissingOrMalformedFlightReferencesAndInexactConvoyGroups() {
        var invalid = List.of(
                jetArchive().putShort(DATA + 0x108, (short) -1),
                jetArchive().putShort(DATA + 0x108, (short) -2),
                jetArchive().putInt(GROUPS + 0x10, -1),                 // absent group table entry
                jetArchive().putShort(GROUPS + 0x1e, (short) 0x8002),  // duplicate head
                jetArchive().putShort(GROUPS + 0x1e, (short) 0x8005),  // visual car
                jetArchive().putShort(GROUPS + 0x1e, (short) 0x8004),  // escort
                jetArchive().putShort(GROUPS + 0x1e, (short) 0x8006),  // same class in a different group
                jetArchive().putInt(moby(6) + 0x48, 0),               // unlisted member
                jetArchive().putInt(DATA + 0x10c, 0),                 // convoy group substituted for ambush
                jetArchive().putInt(DATA + 0x104, 3),
                jetArchive().putInt(DATA + 0x100, -1),
                jetArchive().putInt(DATA + 0x140 + 0x60, 3),
                jetArchive().putInt(PARAMETERS + 4, 0x10c));
        for (var bytes : invalid) {
            assertThrows(AssetFormatException.class, () -> Rac1VehicleSources.inspect(
                    Rac1Gameplay.decode(bytes, 7), POKITARU, 0));
        }
    }

    @Test
    void usesMarkedCarrierAndChildRecordLinksWithoutInterpretingSelectorsAsMobyRows() throws Exception {
        var source = Rac1Gameplay.decode(stationArchive(), 8);
        var station = assertInstanceOf(Station.class, Rac1VehicleSources.inspect(source, HOVEN, 0).orElseThrow());
        assertEquals(new MemberSpec(HOVEN.placement(0), 1267, 100), station.vehicle());
        assertEquals(new MemberSpec(HOVEN.placement(1), 1274, 101), station.carrier());
        assertEquals(CHILD_SLOTS, station.guns().stream().map(Rac1VehicleSources.Gun::carrierChildSlot).toList());
        assertEquals(List.of(3, 4, 5, 6, 7), station.guns().stream().map(gun -> gun.child().source().row()).toList());
        assertEquals(0, station.carrierPath().index());
        assertEquals(1, station.deathCameraStart().index());
        assertEquals(2, station.deathCameraEnd().index());
        assertTrue(Rac1VehicleSources.inspect(source, POKITARU, 0).isEmpty());
        assertTrue(Rac1VehicleSources.inspect(source, new SourceNamespace(new LevelId(Game.RAC2, 12), "b"), 0).isEmpty());
    }

    @Test
    void rejectsMissingWrongClassOrMalformedCarrierAndGunLinksEvenWithAimTargetsPresent() {
        var invalid = List.of(
                stationArchive().putInt(FIXUPS + 12, 0x44), // aim slot remains valid; no fixup at +0x94
                stationArchive().putInt(DATA + 0x94, -1),
                stationArchive().putInt(DATA + 0x94, 3),
                stationArchive().putInt(DATA + 0x94, 8),
                stationArchive().putInt(CARRIER_PVAR + 0x5d0, 17),
                stationArchive().putInt(CARRIER_PVAR + 0x5d0, CHILD_SLOTS.get(1)),
                stationArchive().putInt(CARRIER_PVAR + 0x20 + 0x30 * CHILD_SLOTS.getFirst(), 4),
                stationArchive().putInt(FIXUPS + 20, 0x5d0), // selector marked instead of its actual child link
                stationArchive().putInt(CARRIER_PVAR + 0x608, -1),
                stationArchive().putInt(PARAMETERS + 12, 0x608));
        for (var bytes : invalid) {
            assertThrows(AssetFormatException.class, () -> Rac1VehicleSources.inspect(
                    Rac1Gameplay.decode(bytes, 8), HOVEN, 0));
        }
    }

    @Test
    void flyRequiresOwnedItemSevenContactAndApprovedAction() throws Exception {
        var fighter = flight();
        for (var invalid : List.of(new JetEntry(Set.of(6, 8), true, true),
                new JetEntry(Set.of(7), false, true), new JetEntry(Set.of(7), true, false),
                new StationEntry(1.0, 16, 15))) {
            fighter.live.entry = invalid;
            assertFalse(fighter.boundary.begin(fighter.context));
        }
        fighter.live.entry = new JetEntry(Set.of(7), true, true);
        assertTrue(fighter.boundary.begin(fighter.context));
        assertFalse(fighter.boundary.begin(fighter.context));
    }

    @Test
    void stationHasNoEquipmentOrActionGateAndUsesStrictHorizontalAndScaledGroundedBounds() throws Exception {
        var fixed = mounted();
        for (var invalid : List.of(new StationEntry(1.3, 19, 18), new StationEntry(1.299, 18, 18),
                new StationEntry(0, 19, 0), new StationEntry(Double.NaN, 19, 18),
                new StationEntry(-1.0, 19, 18), new JetEntry(Set.of(7), true, true))) {
            fixed.live.entry = invalid;
            assertFalse(fixed.boundary.begin(fixed.context));
        }
        fixed.live.entry = new StationEntry(1.299, 19, 18);
        assertTrue(fixed.boundary.begin(fixed.context));
    }

    @Test
    void mixedFlightEventsFinishOnlyAfterAllExactHeadsAndTheAuthoredLandingAndExit() throws Exception {
        var jet = flight();
        var other = mounted();
        assertTrue(jet.boundary.begin(jet.context));
        assertTrue(other.boundary.begin(other.context));
        var exit = new JetLanded(1, 0, true, true);
        assertTrue(jet.boundary.accept(jet.context, exit).isEmpty()); // serialized/HUD count is zero
        assertTrue(jet.boundary.accept(jet.context, new CarrierTerminal(other.member(1, 1274))).isEmpty());
        assertTrue(other.boundary.accept(jet.context, exit).isEmpty());
        var firstHead = jet.member(2, 1264);
        var lastHead = jet.member(1, 1264);
        assertTrue(jet.boundary.accept(other.context, combat(jet, firstHead)).isEmpty());
        for (var nonObjective : List.of(jet.member(3, 1319), jet.member(4, 1319),
                jet.member(5, 1265), jet.member(6, 1264))) {
            assertTrue(jet.boundary.accept(jet.context, combat(jet, nonObjective)).isEmpty());
        }
        assertTrue(jet.boundary.accept(jet.context,
                new ConvoyRetired(new MemberRetired(firstHead, Retirement.DESPAWN, Optional.empty()))).isEmpty());
        assertTrue(jet.boundary.accept(jet.context,
                new ConvoyRetired(new MemberRetired(firstHead, Retirement.UNLOAD, Optional.empty()))).isEmpty());
        assertTrue(jet.boundary.accept(jet.context,
                new ConvoyRetired(new MemberRetired(firstHead, Retirement.ACCEPTED_COMBAT, Optional.of(id())))).isEmpty());
        assertTrue(jet.boundary.accept(jet.context, combat(jet, lastHead)).isEmpty());
        assertTrue(jet.boundary.accept(jet.context, combat(jet, lastHead)).isEmpty());
        assertTrue(jet.boundary.accept(jet.context, exit).isEmpty());
        var replacement = new MemberInstance(firstHead.member(), firstHead.installation(), firstHead.attempt(), 2);
        jet.live.members.put(firstHead.member(), replacement);
        assertTrue(jet.boundary.accept(jet.context, combat(jet, firstHead)).isEmpty());
        assertTrue(jet.boundary.accept(jet.context, exit).isEmpty());
        assertTrue(jet.boundary.accept(jet.context, combat(jet, replacement)).isEmpty());
        for (var invalid : List.of(new JetLanded(2, 0, true, true), new JetLanded(1, 2, true, true),
                new JetLanded(1, 0, false, true), new JetLanded(1, 0, true, false))) {
            assertTrue(jet.boundary.accept(jet.context, invalid).isEmpty());
        }
        assertEquals(jet.context, jet.boundary.accept(jet.context, exit).orElseThrow().context());
        assertTrue(jet.boundary.accept(jet.context, exit).isEmpty());
        assertFalse(jet.boundary.begin(jet.context));
    }

    @Test
    void mixedStationEventsRequireLinkedCarrierTerminalAndItsCinematicAndExit() throws Exception {
        var fixed = mounted();
        var other = flight();
        assertTrue(fixed.boundary.begin(fixed.context));
        assertTrue(other.boundary.begin(other.context));
        var carrier = fixed.member(1, 1274);
        var decoy = fixed.member(2, 1274);
        var exit = new StationExited(carrier, true, true);
        assertTrue(fixed.boundary.accept(fixed.context, new JetLanded(1, 0, true, true)).isEmpty());
        assertTrue(other.boundary.accept(other.context, exit).isEmpty());
        assertTrue(fixed.boundary.accept(other.context, new CarrierTerminal(carrier)).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, new CarrierTerminal(decoy)).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, new CarrierTerminal(fixed.member(3, 1278))).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, combat(fixed, carrier)).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context,
                new ConvoyRetired(new MemberRetired(carrier, Retirement.DESPAWN, Optional.empty()))).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, exit).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, new CarrierTerminal(carrier)).isEmpty());
        fixed.live.members.remove(carrier.member()); // normal cleanup follows the accepted terminal event
        assertTrue(fixed.boundary.accept(fixed.context, new StationExited(decoy, true, true)).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, new StationExited(carrier, false, true)).isEmpty());
        assertTrue(fixed.boundary.accept(fixed.context, new StationExited(carrier, true, false)).isEmpty());
        assertEquals(fixed.context, fixed.boundary.accept(fixed.context, exit).orElseThrow().context());
        assertTrue(fixed.boundary.accept(fixed.context, exit).isEmpty());
    }

    @Test
    void requiresLiveAuthoredObjectiveScopeAndCurrentActorIncarnations() throws Exception {
        var run = mounted();
        var scope = run.context.session();
        var vehicle = scope.vehicle();
        var carrier = run.member(1, 1274);
        var alternate = new Binding(new AuthoredKey(HOVEN.level(), AuthoredKind.MISSION, "different"),
                run.context.binding().candidate());
        var otherEdition = new SourceNamespace(HOVEN.level(), "other-edition");
        var wrongSource = instance(new MemberSpec(otherEdition.placement(0), 1267, 100), vehicle.installation(), 1);
        var wrongContexts = List.of(new Context(alternate, scope),
                new Context(run.context.binding(), new Session(id(), scope.rider(), scope.rideSession(), vehicle)),
                new Context(run.context.binding(), new Session(scope.world(), id(), scope.rideSession(), vehicle)),
                new Context(run.context.binding(), new Session(scope.world(), scope.rider(), id(), vehicle)),
                sameRider(run, instance(vehicle.member(), id(), vehicle.attempt())),
                sameRider(run, instance(vehicle.member(), vehicle.installation(), vehicle.attempt() + 1)),
                sameRider(run, wrongSource));
        for (var wrong : wrongContexts) {
            assertFalse(run.boundary.begin(wrong));
        }
        run.live.members.remove(carrier.member());
        assertFalse(run.boundary.begin(run.context));
        run.live.members.put(carrier.member(), carrier);
        assertTrue(run.boundary.begin(run.context));
        for (var wrong : wrongContexts) {
            assertTrue(run.boundary.accept(wrong, new CarrierTerminal(carrier)).isEmpty());
        }
        assertTrue(run.boundary.accept(run.context,
                new CarrierTerminal(instance(carrier.member(), id(), carrier.attempt()))).isEmpty());
        assertTrue(run.boundary.accept(run.context,
                new CarrierTerminal(instance(carrier.member(), carrier.installation(), carrier.attempt() + 1))).isEmpty());
        var replacement = new MemberInstance(carrier.member(), carrier.installation(), carrier.attempt(), 2);
        run.live.members.put(carrier.member(), replacement);
        assertTrue(run.boundary.accept(run.context, new CarrierTerminal(carrier)).isEmpty());
        assertTrue(run.boundary.accept(run.context, new StationExited(carrier, true, true)).isEmpty());
        run.live.current = new Context(alternate, scope);
        assertTrue(run.boundary.accept(run.context, new CarrierTerminal(replacement)).isEmpty());
        run.live.current = run.context;
        assertTrue(run.boundary.accept(run.context, new CarrierTerminal(replacement)).isEmpty());
        assertTrue(run.boundary.accept(run.context, new StationExited(replacement, true, true)).isEmpty());
    }

    @Test
    void abortAndLostVehicleOwnershipCannotBeTurnedIntoCompletion() throws Exception {
        var quit = flight();
        assertTrue(quit.boundary.begin(quit.context));
        assertTrue(quit.boundary.accept(quit.context, combat(quit, quit.member(1, 1264))).isEmpty());
        assertTrue(quit.boundary.accept(quit.context, combat(quit, quit.member(2, 1264))).isEmpty());
        assertTrue(quit.boundary.accept(quit.context, Aborted.QUIT).isEmpty());
        assertTrue(quit.boundary.accept(quit.context, new JetLanded(1, 0, true, true)).isEmpty());

        var lost = mounted();
        assertTrue(lost.boundary.begin(lost.context));
        var carrier = lost.member(1, 1274);
        assertTrue(lost.boundary.accept(lost.context, new CarrierTerminal(carrier)).isEmpty());
        lost.live.members.remove(lost.context.session().vehicle().member());
        assertTrue(lost.boundary.accept(lost.context, new StationExited(carrier, true, true)).isEmpty());
    }

    @Test
    void emptyOrDuplicateConvoysCannotBecomeAuthoredBindings() throws Exception {
        var run = flight();
        var jet = (Fighter) run.context.binding().candidate();
        for (var members : List.of(List.<Rac1VehicleSources.Convoy>of(),
                List.of(jet.convoys().getFirst(), jet.convoys().getFirst()))) {
            var invalid = new Fighter(jet.vehicle(), jet.exit(), jet.park(), jet.flightArea(), jet.convoyGroup(),
                    members, jet.ambush());
            assertThrows(IllegalArgumentException.class, () -> new Binding(run.context.binding().objective(), invalid));
        }
    }

    private static Run flight() throws Exception {
        return run(jetArchive(), 7, POKITARU, "fixture-convoy", new JetEntry(Set.of(7), true, true));
    }

    private static Run mounted() throws Exception {
        return run(stationArchive(), 8, HOVEN, "fixture-carrier", new StationEntry(1.0, 16, 15));
    }

    private static Run run(ByteBuffer bytes, int rows, SourceNamespace source, String objective, Entry entry)
            throws Exception {
        var gameplay = Rac1Gameplay.decode(bytes, rows);
        Candidate candidate = Rac1VehicleSources.inspect(gameplay, source, 0).orElseThrow();
        var binding = new Binding(new AuthoredKey(source.level(), AuthoredKind.MISSION, objective), candidate);
        var installation = id();
        var vehicle = instance(candidate.vehicle(), installation, 1);
        var context = new Context(binding, new Session(id(), id(), id(), vehicle));
        var live = new FixtureOwner(context, entry);
        for (var moby : gameplay.mobys()) {
            var spec = new MemberSpec(source.placement(moby.row()), moby.classId(), moby.identityWord());
            live.members.put(spec, instance(spec, installation, 1));
        }
        return new Run(context, live, new AuthoredVehicleObjectives(live));
    }

    private static Context sameRider(Run run, MemberInstance vehicle) {
        var session = run.context.session();
        return new Context(run.context.binding(), new Session(session.world(), session.rider(), session.rideSession(), vehicle));
    }

    private static ConvoyRetired combat(Run run, MemberInstance actor) {
        return new ConvoyRetired(new MemberRetired(actor, Retirement.ACCEPTED_COMBAT,
                Optional.of(run.context.session().rider())));
    }

    private static UUID id() { return UUID.randomUUID(); }

    private static MemberInstance instance(MemberSpec spec, UUID installation, long attempt) {
        return new MemberInstance(spec, installation, attempt, 1);
    }

    private record Run(Context context, FixtureOwner live, AuthoredVehicleObjectives boundary) {
        MemberInstance member(int row, int classId) {
            var source = context.session().vehicle().member().source().namespace();
            return live.members.get(new MemberSpec(source.placement(row), classId, 100 + row));
        }
    }

    private static final class FixtureOwner implements AuthoredVehicleObjectives.Live {
        private final Map<MemberSpec, MemberInstance> members = new HashMap<>();
        private Context current;
        private Entry entry;

        FixtureOwner(Context current, Entry entry) {
            this.current = current;
            this.entry = entry;
        }

        @Override public Optional<Context> current() { return Optional.ofNullable(current); }
        @Override public Optional<Entry> entry() { return Optional.ofNullable(entry); }
        @Override public Optional<MemberInstance> currentMember(MemberSpec member) {
            return Optional.ofNullable(members.get(member));
        }
    }

    private static ByteBuffer jetArchive() {
        var bytes = archive(List.of(1242, 1264, 1264, 1319, 1319, 1265, 1264));
        bytes.putInt(0x48, GROUPS);
        bytes.putInt(GROUPS, 3).putInt(GROUPS + 4, 8);
        bytes.putInt(GROUPS + 0x10, 0).putInt(GROUPS + 0x14, 4).putInt(GROUPS + 0x18, 6);
        bytes.putShort(GROUPS + 0x1c, (short) 2).putShort(GROUPS + 0x1e, (short) 0x8001)
                .putShort(GROUPS + 0x20, (short) 0x8003).putShort(GROUPS + 0x22, (short) 0x8004);
        bytes.putInt(moby(1) + 0x48, 0).putInt(moby(2) + 0x48, 0)
                .putInt(moby(3) + 0x48, 1).putInt(moby(4) + 0x48, 2);
        parameters(bytes, 0, 0, 0x134);
        parameters(bytes, 1, 0x140, 0xf8);
        parameters(bytes, 2, 0x240, 0xf8);
        bytes.putInt(DATA + 0xfc, 0).putInt(DATA + 0x100, 1).putInt(DATA + 0x104, 2)
                .putInt(DATA + 0x108, 0x6bbc0000).putInt(DATA + 0x10c, 1);
        bytes.putInt(DATA + 0x140 + 0x60, 1).putShort(DATA + 0x140 + 0xe4, (short) 2);
        bytes.putInt(DATA + 0x240 + 0x60, 2).putShort(DATA + 0x240 + 0xe4, (short) -1)
                .putInt(DATA + 0x240 + 0xec, 1);
        return bytes;
    }

    private static ByteBuffer stationArchive() {
        var bytes = archive(List.of(1267, 1274, 1274, 1278, 1278, 1278, 1278, 1278));
        parameters(bytes, 0, 0, 0xb0);
        parameters(bytes, 1, 0x100, 0x630);
        bytes.putInt(DATA + 0x40, 2).putInt(DATA + 0x94, 1);
        bytes.putInt(CARRIER_PVAR + 0x608, 1).putInt(CARRIER_PVAR + 0x60c, 2);
        bytes.putInt(0x50, FIXUPS);
        bytes.putInt(FIXUPS, 0).putInt(FIXUPS + 4, 0x40);
        bytes.putInt(FIXUPS + 8, 0).putInt(FIXUPS + 12, 0x94);
        for (int gun = 0; gun < CHILD_SLOTS.size(); gun++) {
            int slot = CHILD_SLOTS.get(gun);
            int field = 0x20 + 0x30 * slot;
            bytes.putInt(CARRIER_PVAR + 0x5d0 + 4 * gun, slot).putInt(CARRIER_PVAR + field, 3 + gun);
            bytes.putInt(FIXUPS + 16 + 8 * gun, 1).putInt(FIXUPS + 20 + 8 * gun, field);
        }
        bytes.putInt(FIXUPS + 56, -1);
        return bytes;
    }

    private static ByteBuffer archive(List<Integer> classes) {
        var bytes = ByteBuffer.allocate(0x1400).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, MOBYS).putInt(0x54, PARAMETERS).putInt(0x58, DATA)
                .putInt(0x60, CUBOIDS).putInt(0x70, PATHS);
        bytes.putInt(MOBYS, classes.size());
        for (int row = 0; row < classes.size(); row++) {
            int at = moby(row);
            bytes.putInt(at, 0x78).putInt(at + 0x0c, 100 + row).putInt(at + 0x18, classes.get(row))
                    .putInt(at + 0x48, -1).putInt(at + 0x58, -1);
        }
        bytes.putInt(CUBOIDS, 3);
        bytes.putInt(PATHS, 3).putInt(PATHS + 4, 0x20).putInt(PATHS + 8, 3 * 0x30);
        for (int index = 0; index < 3; index++) {
            int offset = 0x30 * index;
            bytes.putInt(PATHS + 0x10 + 4 * index, offset);
            bytes.putInt(PATHS + 0x20 + offset, 2).putFloat(PATHS + 0x40 + offset, 10 + index);
        }
        return bytes;
    }

    private static int moby(int row) { return MOBYS + 0x10 + 0x78 * row; }

    private static void parameters(ByteBuffer bytes, int row, int offset, int size) {
        bytes.putInt(moby(row) + 0x58, row);
        bytes.putInt(PARAMETERS + 8 * row, offset).putInt(PARAMETERS + 8 * row + 4, size);
    }
}
