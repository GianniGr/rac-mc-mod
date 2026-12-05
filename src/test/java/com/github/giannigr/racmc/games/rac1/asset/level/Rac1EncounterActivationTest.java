package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.AmoeboidState;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Attempt;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Group;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Hit;
import com.github.giannigr.racmc.gameplay.encounter.EncounterProgress;
import com.github.giannigr.racmc.gameplay.encounter.Rac1EncounterActivation;
import com.github.giannigr.racmc.gameplay.encounter.Rac1EncounterActivation.Activated;
import com.github.giannigr.racmc.gameplay.encounter.Rac1EncounterActivation.FittedVolume;
import com.github.giannigr.racmc.gameplay.encounter.Rac1EncounterActivation.Room;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Body;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Phase;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Start;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EncounterSources.ActivationLink;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EncounterSources.GroupCandidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Link;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.MobyGroup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Problem;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnFacts;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnStatus;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.mojang.serialization.JsonOps;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1EncounterActivationTest {
    private static final int PLACEMENTS = 0x90;
    private static final int GROUPS = 0x900;
    private static final int FIXUPS = 0xa00;
    private static final int PARAMETERS = 0xb00;
    private static final int DATA = 0xc00;
    private static final int PARAMETER_SIZE = 0x264;
    private static final int CUBOIDS = DATA + 7 * PARAMETER_SIZE;
    private static final int PLACEMENT_COUNT = 13;
    private static final int AWAKE_PLACEMENTS = CUBOIDS + 0x10 + 3 * 0x80;
    // Both editions observed this order and these raw identities. Only the fixture uses those IDs.
    private static final List<Integer> AWAKE_ROWS = List.of(574, 916, 917, 926, 927, 928, 929);
    private static final List<Integer> AWAKE_SPAWN_IDS = List.of(652, 653, 654, 745, 746, 747, 748);
    private static final int AWAKE_PLACEMENT_COUNT = AWAKE_ROWS.getLast() + 1;
    private static final long ATTEMPT = 4;
    private static final UUID INSTALLATION = new UUID(0, 40);
    private static final UUID OTHER_INSTALLATION = new UUID(0, 41);
    private static final UUID ATTACKER = new UUID(0, 50);
    private static final NovalisCollisionIdentity PROFILE = new NovalisCollisionIdentity(3, "a".repeat(64));
    private static final NovalisCollisionIdentity OTHER_PROFILE = new NovalisCollisionIdentity(3, "b".repeat(64));
    private static final NovalisCollisionIdentity PROFILE_V4 = new NovalisCollisionIdentity(
            NovalisExteriorProfile.CHAIRMAN_BRIDGE.version(),
            NovalisExteriorProfile.CHAIRMAN_BRIDGE.digests().iterator().next());
    private static final String EMPTY_CUBOID_DIGEST =
            "38723a2e5e8a17aa7950dc008209944e898f69a7bd10a23c839d341e935fd5ca";
    private static final SpawnFacts UNKNOWN = new SpawnFacts(OptionalInt.empty(), OptionalInt.empty(),
            Optional.empty(), Optional.empty(), Optional.empty());
    private static final SpawnFacts BEFORE_MISSION = new SpawnFacts(OptionalInt.of(0), OptionalInt.empty(),
            Optional.of(false), Optional.empty(), Optional.of(false));
    private static final SpawnFacts AFTER_MISSION = new SpawnFacts(OptionalInt.of(0xff), OptionalInt.empty(),
            Optional.of(false), Optional.of(false), Optional.empty());
    private static final Route G22 = new Route(new SourceNamespace(LevelId.rac1(Rac1ArtLevel.NOVALIS), "fixture-a"),
            22, List.of(5, 7, 6, 11, 9, 8, 10), List.of(572, 865, 865, 866, 866, 866, 866), 1, 1);
    private static final Route OTHER = new Route(new SourceNamespace(new LevelId(Game.RAC1, 200), "fixture-b"),
            9, List.of(2), List.of(866), 2, -1);
    // Independent fit specs: neither comes from the source cuboid's zero centre or rotation.
    private static final FittedVolume G22_FIT = new FittedVolume(link(G22), PROFILE,
            new AABB(101, 63, -51, 107, 67, -42));
    private static final FittedVolume OTHER_FIT = new FittedVolume(link(OTHER), OTHER_PROFILE,
            new AABB(-43, 76, 195, -39, 78, 198));
    private static final Vec3 G22_FEET = new Vec3(102, 64, -43);
    private static final Vec3 OTHER_FEET = new Vec3(-42, 77, 196);

    @Test
    void bothRoutesUseOneTransitionAndOnlyTheOffsetG22FixtureSplits() throws Exception {
        var first = new Fixture(G22, G22_FIT, INSTALLATION);
        var other = new Fixture(OTHER, OTHER_FIT, OTHER_INSTALLATION);
        assertEquals(G22_FIT.link(), first.candidate.activation().orElseThrow());
        assertEquals(OTHER_FIT.link(), other.candidate.activation().orElseThrow());
        assertEquals(G22.order(), first.candidate.members().stream().map(member -> member.member().source().row()).toList());
        assertEquals(1, first.gate().member().source().row());
        assertEquals(1, G22_FIT.link().cuboidIndex());
        assertTrue(first.activate(G22_FIT, OTHER_FEET).isEmpty());
        assertTrue(other.activate(G22_FIT, OTHER_FEET).isEmpty());
        assertTrue(other.activate(OTHER_FIT, G22_FEET).isEmpty());

        var activated = first.activate(G22_FIT, G22_FEET).orElseThrow();
        assertTrue(first.activate(G22_FIT, G22_FEET).isEmpty(), "even before the owner applies the wake snapshot");
        var group = first.accept(activated);
        var second = other.accept(other.activate(OTHER_FIT, OTHER_FEET).orElseThrow());
        assertEquals(Phase.ACTIVE, first.body(5).phase());
        assertEquals(Optional.of(first.gate().member()), first.body(5).targetGate());
        assertTrue(first.activate(G22_FIT, G22_FEET).isEmpty());
        assertTrue(first.damage(second, 5).isEmpty());

        var split = first.damage(group, 5).orElseThrow();
        assertEquals(List.of(7, 6), first.apply(split));
        assertTrue(split.encounter().completion().isEmpty());
        assertTrue(first.damage(group, 5).isEmpty());
        assertEquals(List.of(11, 9), first.apply(first.damage(group, 6).orElseThrow()));
        assertEquals(List.of(8, 10), first.apply(first.damage(group, 7).orElseThrow()));
        for (int row : List.of(8, 9, 11)) {
            var hit = first.damage(group, row).orElseThrow();
            assertTrue(first.apply(hit).isEmpty());
            assertTrue(hit.encounter().completion().isEmpty());
        }
        var last = first.damage(group, 10).orElseThrow();
        assertTrue(first.apply(last).isEmpty());
        assertTrue(first.damage(group, 10).isEmpty());
        assertTrue(first.activate(G22_FIT, G22_FEET).isEmpty());
        var firstCompletion = last.encounter().completion().orElseThrow();
        assertEquals(first.candidate.group(), firstCompletion.group());

        var secondEnd = other.damage(second, 2).orElseThrow();
        assertTrue(other.apply(secondEnd).isEmpty());
        var secondCompletion = secondEnd.encounter().completion().orElseThrow();
        assertEquals(other.candidate.group(), secondCompletion.group());
        var ledger = EncounterProgress.newLedger().recordGroup(firstCompletion);
        assertSame(ledger, ledger.recordGroup(firstCompletion));
        var both = ledger.recordGroup(secondCompletion);
        var encoded = EncounterProgress.CODEC.encodeStart(JsonOps.INSTANCE, both).getOrThrow();
        var reopened = EncounterProgress.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(2, encoded.getAsJsonObject().getAsJsonArray("completed_groups").size());
        assertSame(reopened, reopened.recordGroup(firstCompletion));
        assertSame(reopened, reopened.recordGroup(secondCompletion));
    }

    @Test
    void fitMustMatchTheFullIndependentOwnerFitAndAllAxes() throws Exception {
        var fixture = new Fixture(G22, G22_FIT, INSTALLATION);
        var link = G22_FIT.link();
        assertTrue(fixture.activate(null, G22_FEET).isEmpty());
        assertTrue(fixture.activate(new FittedVolume(link, OTHER_PROFILE, G22_FIT.bounds()), G22_FEET).isEmpty());
        assertTrue(fixture.activate(new FittedVolume(link, PROFILE, G22_FIT.bounds().inflate(1)), G22_FEET).isEmpty());
        var otherCuboid = new ActivationLink(link.group(), link.waiter(), link.parameterIndex(), 0, link.cuboidDigest());
        assertTrue(fixture.activate(new FittedVolume(otherCuboid, PROFILE, G22_FIT.bounds()), G22_FEET).isEmpty());
        var actorInstead = new ActivationLink(link.group(), fixture.gate().member(), link.parameterIndex(),
                link.cuboidIndex(), link.cuboidDigest());
        assertTrue(fixture.activate(new FittedVolume(actorInstead, PROFILE, G22_FIT.bounds()), G22_FEET).isEmpty());
        for (var feet : List.of(Vec3.ZERO, new Vec3(108, 64, -43), new Vec3(102, 67, -43),
                new Vec3(102, 64, -52), new Vec3(102, Double.NaN, -43))) {
            assertTrue(fixture.activate(G22_FIT, feet).isEmpty());
        }
        fixture.live.fit = new FittedVolume(link, PROFILE, new AABB(101, 64, -51, 107, 64, -42));
        assertTrue(fixture.activate(fixture.live.fit, G22_FEET).isEmpty());
        fixture.live.fit = null; // No loaded, clear full fit; a valid offline fit cannot substitute.
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty());
        fixture.live.fit = G22_FIT;
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isPresent());
    }

    @Test
    void malformedOrMissingSourceLinksCannotBorrowAFit() throws Exception {
        for (var bytes : List.of(bytes(G22).putInt(DATA + 0x25c, 5), bytes(G22).putInt(0x60, 0))) {
            var fixture = new Fixture(G22, G22_FIT, INSTALLATION, bytes);
            assertEquals(List.of(Problem.CUBOID_UNRESOLVED), fixture.candidate.memberProblems());
            assertTrue(fixture.candidate.activation().isEmpty());
            assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty());
        }
        for (var bytes : List.of(bytes(G22).putInt(DATA + 0x260, PLACEMENT_COUNT), bytes(G22).putInt(0x50, 0))) {
            var fixture = new Fixture(G22, G22_FIT, INSTALLATION, bytes);
            assertEquals(List.of(Problem.GATE_UNRESOLVED), fixture.candidate.memberProblems());
            assertTrue(fixture.candidate.activation().isEmpty());
            assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty());
        }
        var differentRecord = bytes(G22).put(CUBOIDS + 0x10 + 0x80 + 4, (byte) 1);
        var changed = new Fixture(G22, G22_FIT, INSTALLATION, differentRecord);
        assertNotEquals(G22_FIT.link().cuboidDigest(), changed.candidate.activation().orElseThrow().cuboidDigest());
        assertTrue(changed.activate(G22_FIT, G22_FEET).isEmpty());
    }

    @Test
    void exactCurrentSlotsActorsAndRoomAreRequired() throws Exception {
        var fixture = new Fixture(G22, G22_FIT, INSTALLATION);
        var gate = fixture.gate();
        fixture.live.gate = new MemberInstance(gate.member(), INSTALLATION, ATTEMPT, 2);
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty(), "stale linked actor");
        fixture.live.gate = null;
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty(), "unloaded linked actor");
        fixture.live.gate = gate;
        assertTrue(fixture.adapter.activate(Optional.of(G22_FIT), ATTEMPT, G22_FEET, fixture.observed, Map.of()).isEmpty());
        var slot = fixture.instance(9);
        var foreign = new MemberInstance(slot.member(), OTHER_INSTALLATION, ATTEMPT, slot.incarnation());
        var loaded = new ArrayList<>(fixture.observed);
        loaded.set(loaded.indexOf(slot), foreign);
        var slotBody = fixture.body(9);
        var foreignBody = AmoeboidFamily.start(foreign, slotBody.parameters(), AmoeboidFamily.Start.SPLIT_DORMANT,
                slotBody.targetGate(), slotBody.home(), slotBody.range());
        fixture.live.bodies.put(foreign, new AmoeboidState(foreignBody, fixture.order()));
        fixture.live.loaded.put(foreign, SpawnStatus.ELIGIBLE);
        assertTrue(fixture.adapter.activate(Optional.of(G22_FIT), ATTEMPT, G22_FEET, loaded, fixture.links).isEmpty());
        loaded.set(loaded.indexOf(foreign), fixture.instance(6));
        assertTrue(fixture.adapter.activate(Optional.of(G22_FIT), ATTEMPT, G22_FEET, loaded, fixture.links).isEmpty());
        loaded = new ArrayList<>(fixture.observed);
        loaded.remove(slot);
        assertTrue(fixture.adapter.activate(Optional.of(G22_FIT), ATTEMPT, G22_FEET, loaded, fixture.links).isEmpty());
        fixture.live.loaded.remove(slot);
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty(), "unloaded dormant slot");
        fixture.live.loaded.put(slot, SpawnStatus.SUPPRESSED);
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty(), "ineligible dormant slot");
        fixture.live.loaded.put(slot, SpawnStatus.ELIGIBLE);
        var room = fixture.live.room;
        var staleRoom = new Room(room.installation(), room.id(), room.incarnation() + 1, room.profile());
        fixture.live.room = staleRoom;
        assertTrue(fixture.activate(G22_FIT, G22_FEET).isEmpty());
        fixture.live.room = room;
        var attempt = fixture.accept(fixture.activate(G22_FIT, G22_FEET).orElseThrow());
        fixture.live.room = staleRoom;
        assertTrue(fixture.damage(attempt, 5).isEmpty());
        fixture.live.room = room;
        assertTrue(fixture.damage(attempt, 5).isEmpty(), "lost room cannot resume a retired attempt");
    }

    @Test
    void bothEditionShapesAdmitAnAlreadyAwakeParentAndCompleteInSourceOrder() throws Exception {
        for (var disc : Rac1DiscCatalog.supported().profiles()) {
            var route = awakeRoute(disc);
            var bytes = awakeBytes(route);
            var fixture = awakeFixture(route, bytes);
            var members = fixture.candidate.members();
            assertEquals(AWAKE_ROWS, members.stream().map(member -> member.member().source().row()).toList());
            assertEquals(AWAKE_SPAWN_IDS, members.stream().map(member -> member.member().spawnIdentityWord()).toList());
            assertEquals(fixture.instance(574).member(), fixture.candidate.awakeParent().orElseThrow());
            assertTrue(fixture.candidate.activation().isEmpty());
            var coverage = Rac1EncounterSources.novalis(Rac1Gameplay.decode(bytes, AWAKE_PLACEMENT_COUNT),
                    route.source()).getFirst();
            assertEquals(Support.UNRESOLVED, coverage.support());
            assertTrue(coverage.detail().contains("authored awake row 574; live enrollment, spawn and clearance not verified"));
            assertTrue(fixture.live.loaded.values().stream().allMatch(status -> status == SpawnStatus.UNRESOLVED));
            assertTrue(fixture.admitAwake().isEmpty(), "mission byte 6 has no visit facts");
            fixture.setSpawnFacts(disc.revision() == Rac1DiscRevision.NTSC_U_V1_00 ? BEFORE_MISSION : AFTER_MISSION);
            assertTrue(fixture.activate(null, Vec3.ZERO).isEmpty(), "the player-trigger contract still needs a fit");

            var awake = fixture.body(574);
            assertEquals(Phase.ACTIVE, awake.phase());
            var attempt = fixture.admitAwake().orElseThrow();
            assertSame(awake, fixture.body(574), "the owner has no wake snapshot to apply");
            assertTrue(fixture.admitAwake().isEmpty(), "same attempt is accepted only once");
            assertTrue(fixture.damage(attempt, 916).isEmpty(), "dormant slots are not required until launched");
            var parent = fixture.damage(attempt, 574).orElseThrow();
            assertEquals(List.of(916, 917), fixture.apply(parent));
            assertTrue(parent.encounter().completion().isEmpty());
            assertEquals(List.of(926, 927), fixture.apply(fixture.damage(attempt, 917).orElseThrow()));
            assertEquals(List.of(928, 929), fixture.apply(fixture.damage(attempt, 916).orElseThrow()));
            for (int row : List.of(926, 927, 928)) {
                var hit = fixture.damage(attempt, row).orElseThrow();
                fixture.apply(hit);
                assertTrue(hit.encounter().completion().isEmpty());
            }
            var last = fixture.damage(attempt, 929).orElseThrow();
            fixture.apply(last);
            assertEquals(fixture.candidate.group(), last.encounter().completion().orElseThrow().group());
            assertTrue(fixture.damage(attempt, 929).isEmpty());
            assertTrue(fixture.admitAwake().isEmpty());
            assertEquals(0, fixture.live.fitRequests, "awake admission must never consult the fit owner");
        }
    }

    @Test
    void awakeAdmissionCanRetryOnlyWithCurrentOwnerBodiesAndEligibleSlots() throws Exception {
        var profiles = Rac1DiscCatalog.supported().profiles();
        var route = awakeRoute(profiles.getFirst());
        var fixture = awakeFixture(route, awakeBytes(route));
        var otherRoute = awakeRoute(profiles.getLast());
        var otherEdition = awakeFixture(otherRoute, awakeBytes(otherRoute));
        fixture.setSpawnFacts(BEFORE_MISSION);
        assertTrue(fixture.adapter.admitAwake(ATTEMPT, otherEdition.observed).isEmpty());
        var wrongSourceOwner = new Rac1EncounterActivation(otherEdition.candidate, fixture.live.room, fixture.live);
        assertTrue(wrongSourceOwner.admitAwake(ATTEMPT, otherEdition.observed).isEmpty());
        assertTrue(fixture.adapter.admitAwake(ATTEMPT + 1, fixture.observed).isEmpty());

        var parent = fixture.instance(574);
        var slot = fixture.instance(916);
        var order = fixture.order().value().orElseThrow();
        var exact = fixture.live.bodies.get(parent);
        var body = exact.body();
        fixture.live.bodies.remove(parent);
        assertTrue(fixture.admitAwake().isEmpty(), "no current parent body");
        var newIncarnation = new MemberInstance(parent.member(), parent.installation(), parent.attempt(),
                parent.incarnation() + 1);
        var replacementBody = AmoeboidFamily.start(newIncarnation, body.parameters(), Start.AWAKE, Optional.empty(),
                body.home(), body.range());
        fixture.live.bodies.put(parent, new AmoeboidState(replacementBody, fixture.order()));
        assertTrue(fixture.admitAwake().isEmpty(), "the observed parent incarnation is stale");
        var waiting = AmoeboidFamily.start(parent, body.parameters(), Start.CUBOID_WAIT, Optional.empty(),
                body.home(), body.range());
        fixture.put(waiting);
        assertTrue(fixture.admitAwake().isEmpty(), "an awake source cannot admit a waiting body");
        var gated = AmoeboidFamily.start(parent, body.parameters(), Start.AWAKE, Optional.of(slot.member()),
                body.home(), body.range());
        fixture.put(gated);
        assertTrue(fixture.admitAwake().isEmpty(), "the owner cannot supply a gate absent from the source");
        var reordered = new MobyGroup(order.namespace(), order.index(), order.orderedMembers().reversed());
        fixture.live.bodies.put(parent, new AmoeboidState(body, new Link<>(order.index(), fixture.order().state(),
                Optional.of(reordered))));
        assertTrue(fixture.admitAwake().isEmpty(), "the live split order must match exact authored membership");
        fixture.live.bodies.put(parent, exact);

        var dormant = fixture.body(916);
        fixture.put(AmoeboidFamily.start(slot, dormant.parameters(), Start.AWAKE, Optional.empty(),
                dormant.home(), dormant.range()));
        assertTrue(fixture.admitAwake().isEmpty(), "a split slot must still be dormant at admission");
        fixture.put(dormant);
        var incomplete = new ArrayList<>(fixture.observed);
        incomplete.remove(slot);
        assertTrue(fixture.adapter.admitAwake(ATTEMPT, incomplete).isEmpty());
        incomplete.add(parent);
        assertTrue(fixture.adapter.admitAwake(ATTEMPT, incomplete).isEmpty(), "duplicate observations cannot replace a slot");
        fixture.live.loaded.remove(slot);
        assertTrue(fixture.admitAwake().isEmpty(), "no loaded and clear split slot");
        for (var status : List.of(SpawnStatus.SUPPRESSED, SpawnStatus.UNRESOLVED, SpawnStatus.UNSUPPORTED)) {
            fixture.live.loaded.put(slot, status);
            assertTrue(fixture.admitAwake().isEmpty(), "split slot status " + status);
        }
        fixture.live.loaded.put(slot, SpawnStatus.ELIGIBLE);
        var room = fixture.live.room;
        var wrongProfile = new NovalisCollisionIdentity(3, room.profile().digest());
        fixture.live.room = new Room(room.installation(), room.id(), room.incarnation(), wrongProfile);
        assertTrue(fixture.admitAwake().isEmpty(), "same digest is not the same visit profile");
        var replacement = new Room(room.installation(), room.id(), room.incarnation() + 1, room.profile());
        fixture.live.room = replacement;
        assertTrue(fixture.admitAwake().isEmpty(), "same profile is not the same loaded room");
        fixture.live.room = room;
        var admitted = fixture.admitAwake().orElseThrow();
        fixture.live.room = replacement;
        assertTrue(fixture.damage(admitted, 574).isEmpty());
        fixture.live.room = room;
        assertTrue(fixture.damage(admitted, 574).isEmpty(), "lost room retirement cannot be undone");
        assertTrue(fixture.admitAwake().isEmpty(), "a retired attempt still cannot be replayed");
    }

    @Test
    void awakeAdmissionDoesNotReplaceCuboidOrOtherUnsupportedSourceShapes() throws Exception {
        var cuboid = new Fixture(G22, G22_FIT, INSTALLATION);
        assertTrue(cuboid.admitAwake().isEmpty());
        assertTrue(cuboid.activate(G22_FIT, G22_FEET).isPresent());
        var route = awakeRoute(Rac1DiscCatalog.supported().profiles().getFirst());
        for (var changed : List.of(
                awakeBytes(route).putInt(DATA + 0x230, 0), // All dormant.
                awakeBytes(route).putInt(DATA + PARAMETER_SIZE + 0x230, 1), // Two awake members.
                awakeBytes(route).putInt(DATA + PARAMETER_SIZE + 0x25c, 0), // Awake plus a cuboid waiter.
                awakeBytes(route).putInt(DATA + 0x25c, 0), // Awake with an explicit cuboid operand.
                awakeBytes(route).putInt(DATA + 0x260, 916).putInt(0x50, FIXUPS)
                        .putInt(FIXUPS, 0).putInt(FIXUPS + 4, 0x260).putInt(FIXUPS + 8, -1), // Resolved gate.
                awakeBytes(route).putInt(DATA + 0x260, 916), // Missing gate fixup.
                awakeBytes(route).putInt(0x48, 0))) { // Missing group table.
            var fixture = awakeFixture(route, changed);
            fixture.setSpawnFacts(BEFORE_MISSION);
            assertTrue(fixture.candidate.awakeParent().isEmpty());
            assertTrue(fixture.admitAwake().isEmpty());
        }
    }

    private record Route(SourceNamespace source, int index, List<Integer> order, List<Integer> classes,
                         int cuboid, int gate) {
        int waiter() { return order.getFirst(); }
    }

    private static ActivationLink link(Route route) {
        var group = new Group(route.source(), new AuthoredKey(route.source().level(), AuthoredKind.GROUP,
                "moby-group-" + route.index()));
        return new ActivationLink(group, spec(route, route.waiter(), route.classes().getFirst()),
                0, route.cuboid(), EMPTY_CUBOID_DIGEST);
    }

    private static MemberSpec spec(Route route, int row, int classId) {
        return new MemberSpec(route.source().placement(row), classId, 100 + row);
    }

    private static Route awakeRoute(DiscProfile disc) {
        return new Route(new SourceNamespace(G22.source().level(), Rac1DiscIdentity.key(disc.revision(), disc)),
                G22.index(), AWAKE_ROWS, G22.classes(), -1, -1);
    }

    private static Fixture awakeFixture(Route route, ByteBuffer bytes) throws Exception {
        return new Fixture(route, new Room(INSTALLATION, "awake-fixture", 1, PROFILE_V4),
                null, bytes, AWAKE_PLACEMENT_COUNT);
    }

    private static final class Fixture {
        private final GroupCandidate candidate;
        private final Rac1EncounterActivation adapter;
        private final List<MemberInstance> observed = new ArrayList<>();
        private final Map<MemberSpec, MemberInstance> links;
        private final LoadedOwner live;

        private Fixture(Route route, FittedVolume fit, UUID installation) throws Exception {
            this(route, fit, installation, bytes(route));
        }

        private Fixture(Route route, FittedVolume fit, UUID installation, ByteBuffer bytes) throws Exception {
            this(route, new Room(installation, "route-" + route.index(), 1, fit.profile()), fit, bytes, PLACEMENT_COUNT);
        }

        private Fixture(Route route, Room room, FittedVolume fit, ByteBuffer bytes, int placementCount) throws Exception {
            var data = Rac1Gameplay.decode(bytes, placementCount);
            candidate = route.source().level().equals(G22.source().level()) && route.index() == G22.index()
                    ? Rac1EncounterSources.novalisGroup(data, route.source())
                    : Rac1EncounterSources.group(data, route.source(), route.index());
            live = new LoadedOwner(candidate.group(), room, fit);
            adapter = new Rac1EncounterActivation(candidate, room, live);
            if (route.gate() < 0) {
                links = Map.of();
            } else {
                var member = spec(route, route.gate(), 740);
                live.gate = new MemberInstance(member, room.installation(), ATTEMPT, 1);
                links = Map.of(member, live.gate);
            }
            var home = fit == null ? Vec3.ZERO : fit.bounds().getCenter();
            for (var member : candidate.members().reversed()) {
                var instance = new MemberInstance(member.member(), room.installation(), ATTEMPT, 1);
                observed.add(instance);
                member.start().ifPresent(start -> {
                    var size = AmoeboidFamily.Size.forClass(member.member().classId()).orElseThrow();
                    int health = size == AmoeboidFamily.Size.LARGE ? 3 : 1;
                    var parameters = new AmoeboidFamily.Parameters(size, health, 0.2, 0.5, 1, 1, 2, 4, 1, 0.5, 0.2);
                    var body = AmoeboidFamily.start(instance, parameters, start,
                            member.amoeboid().orElseThrow().targetGate().value(), home, 9);
                    live.bodies.put(instance, new AmoeboidState(body, member.placementGroup()));
                });
            }
            setSpawnFacts(UNKNOWN);
        }

        private void setSpawnFacts(SpawnFacts visit) {
            for (var member : candidate.members()) {
                live.loaded.put(instance(member.member().source().row()), Rac1EnemySources.spawn(member.spawn(), visit).status());
            }
        }

        private Optional<Attempt> admitAwake() {
            return adapter.admitAwake(ATTEMPT, observed);
        }

        private Optional<Activated> activate(FittedVolume fit, Vec3 feet) {
            return adapter.activate(Optional.ofNullable(fit), ATTEMPT, feet, observed, links);
        }

        private Attempt accept(Activated activated) {
            put(activated.woken());
            return activated.encounter();
        }

        private MemberInstance instance(int row) {
            return observed.stream().filter(instance -> instance.member().source().row() == row).findFirst().orElseThrow();
        }

        private MemberInstance gate() { return links.values().iterator().next(); }
        private Body body(int row) { return live.bodies.get(instance(row)).body(); }
        private Rac1EnemySources.Link<Rac1EnemySources.MobyGroup> order() {
            return candidate.members().getFirst().placementGroup();
        }

        private Optional<Hit> damage(Attempt encounter, int row) {
            var body = body(row);
            var bodies = new HashMap<MemberInstance, Body>();
            live.bodies.forEach((instance, state) -> bodies.put(instance, state.body()));
            return encounter.damage(new AmoeboidFamily.AcceptedHit(body.instance(), Optional.of(ATTACKER),
                    body.home(), new Vec3(1, 0, 0), 0), order(), bodies);
        }

        private List<Integer> apply(Hit hit) {
            put(hit.family().parent().next());
            var rows = new ArrayList<Integer>();
            for (var launch : hit.family().launches()) {
                var child = launch.next();
                put(AmoeboidFamily.landed(child, child.instance(), launch.position()));
                rows.add(child.instance().member().source().row());
            }
            return rows;
        }

        private void put(Body body) { live.bodies.put(body.instance(), new AmoeboidState(body, order())); }
    }

    private static final class LoadedOwner implements Rac1EncounterActivation.Live {
        private final Group group;
        private final Map<MemberInstance, SpawnStatus> loaded = new HashMap<>();
        private final Map<MemberInstance, AmoeboidState> bodies = new HashMap<>();
        private Room room;
        private FittedVolume fit;
        private MemberInstance gate;
        private int fitRequests;

        private LoadedOwner(Group group, Room room, FittedVolume fit) {
            this.group = group;
            this.room = room;
            this.fit = fit;
        }

        @Override public Optional<Room> currentRoom() { return Optional.ofNullable(room); }

        @Override public Optional<FittedVolume> loadedClearFit(ActivationLink link) {
            fitRequests++;
            return Optional.ofNullable(fit).filter(value -> link.equals(value.link()));
        }

        @Override public Optional<MemberInstance> linkedActor(MemberSpec member) {
            return Optional.ofNullable(gate).filter(actor -> member.equals(actor.member()));
        }

        @Override public boolean owns(Group candidate, UUID installation, long attempt) {
            return group.equals(candidate) && room.installation().equals(installation) && attempt == ATTEMPT;
        }

        @Override public Optional<SpawnStatus> loadedAndClear(Group candidate, MemberInstance instance) {
            return group.equals(candidate) ? Optional.ofNullable(loaded.get(instance)) : Optional.empty();
        }

        @Override public Optional<AmoeboidState> amoeboid(Group candidate, MemberInstance instance) {
            return group.equals(candidate) ? Optional.ofNullable(bodies.get(instance)) : Optional.empty();
        }
    }

    private static ByteBuffer bytes(Route route) {
        return bytes(route, PLACEMENTS, PLACEMENT_COUNT);
    }

    private static ByteBuffer awakeBytes(Route route) {
        var bytes = bytes(route, AWAKE_PLACEMENTS, AWAKE_PLACEMENT_COUNT);
        bytes.putInt(DATA + 0x230, 1); // Only the observed parent is authored awake.
        for (int index = 0; index < AWAKE_ROWS.size(); index++) {
            int at = AWAKE_PLACEMENTS + 0x10 + 0x78 * AWAKE_ROWS.get(index);
            bytes.putInt(at + 4, 6).putInt(at + 8, 3).putInt(at + 0xc, AWAKE_SPAWN_IDS.get(index));
        }
        int parent = AWAKE_PLACEMENTS + 0x10 + 0x78 * AWAKE_ROWS.getFirst();
        return bytes.putInt(parent + 0x10, 55).putInt(parent + 0x14, 39);
    }

    private static ByteBuffer bytes(Route route, int placements, int placementCount) {
        int size = Math.max(AWAKE_PLACEMENTS, placements + 0x10 + 0x78 * placementCount);
        var bytes = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x44, placements).putInt(0x48, GROUPS).putInt(0x54, PARAMETERS)
                .putInt(0x58, DATA).putInt(0x60, CUBOIDS);
        bytes.putInt(placements, placementCount);
        for (int row = 0; row < placementCount; row++) {
            int at = placements + 0x10 + 0x78 * row;
            int pvar = route.order().indexOf(row);
            int classId = pvar >= 0 ? route.classes().get(pvar) : row == route.gate() ? 740 : 123;
            bytes.putInt(at, 0x78).putInt(at + 0xc, 100 + row).putInt(at + 0x18, classId)
                    .putInt(at + 0x48, pvar >= 0 ? route.index() : -1).putInt(at + 0x58, pvar);
            if (pvar < 0) continue;
            int offset = pvar * PARAMETER_SIZE;
            bytes.putInt(PARAMETERS + pvar * 8, offset).putInt(PARAMETERS + pvar * 8 + 4, PARAMETER_SIZE);
            for (int field : new int[]{0x240, 0x244, 0x248, 0x24c, 0x25c, 0x260}) {
                bytes.putInt(DATA + offset + field, -1);
            }
        }
        int entries = route.index() + 1;
        bytes.putInt(GROUPS, entries).putInt(GROUPS + 4, route.order().size() * 2);
        for (int index = 0; index < route.index(); index++) bytes.putInt(GROUPS + 0x10 + 4 * index, -1);
        for (int index = 0; index < route.order().size(); index++) {
            int marker = index == route.order().size() - 1 ? 0x8000 : 0;
            bytes.putShort(GROUPS + 0x10 + entries * 4 + index * 2, (short) (marker | route.order().get(index)));
        }
        bytes.putInt(DATA + 0x25c, route.cuboid()).putInt(DATA + 0x260, route.gate()).putInt(CUBOIDS, 3);
        if (route.gate() >= 0) {
            bytes.putInt(0x50, FIXUPS).putInt(FIXUPS, 0).putInt(FIXUPS + 4, 0x260).putInt(FIXUPS + 8, -1);
        }
        return bytes;
    }
}
