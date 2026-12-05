package com.github.giannigr.racmc.gameplay.encounter;

import static com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Role.REQUIRED;
import static com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Role.SPLIT_SLOT;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Binding;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Definition;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Group;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Link;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.MobyGroup;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnStatus;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberRetired;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class AuthoredEncountersTest {
    private static final LevelId LEVEL = new LevelId(Game.RAC1, 1);
    private static final SourceNamespace SOURCE = new SourceNamespace(LEVEL, "fixture-edition");
    private static final Group GROUP = new Group(SOURCE, new AuthoredKey(LEVEL, AuthoredKind.GROUP, "mixed"));
    private static final UUID INSTALL = new UUID(0, 1);
    private static final UUID PLAYER = new UUID(0, 2);
    private static final UUID BYSTANDER = new UUID(0, 3);
    private static final MemberInstance PARENT = member(0, 572);
    private static final MemberInstance OTHER = member(1, 900);
    private static final MemberInstance FIRST = member(2, 865);
    private static final MemberInstance SECOND = member(3, 865);
    private static final MemberInstance FOREIGN = member(4, 865);
    private static final MemberInstance BLOCKED = member(5, 865);
    private static final Optional<AABB> VOLUME = Optional.of(new AABB(-1, -2, -3, 2, 3, 4));
    private static final List<Binding> MIXED = List.of(new Binding(PARENT, REQUIRED), new Binding(OTHER, REQUIRED),
            new Binding(FIRST, SPLIT_SLOT), new Binding(SECOND, SPLIT_SLOT), new Binding(BLOCKED, SPLIT_SLOT));

    @Test
    void requiresAnExactAdmittedGroupInsideFullVolume() {
        var live = new Live(GROUP, MIXED);
        assertTrue(AuthoredEncounters.activate(definition(GROUP, MIXED, Optional.empty()), live,
                INSTALL, 1, Vec3.ZERO, MIXED).isEmpty());
        var definition = definition(GROUP, MIXED, VOLUME);
        assertThrows(IllegalArgumentException.class, () -> definition(GROUP, MIXED,
                Optional.of(new AABB(1, 1, 1, 2, 1, 2))));
        assertTrue(AuthoredEncounters.activate(definition, live, INSTALL, 1, new Vec3(0, 3, 0), MIXED).isEmpty());
        assertTrue(AuthoredEncounters.activate(definition, live, INSTALL, 1, Vec3.ZERO, MIXED.subList(1, 5)).isEmpty());
        var wrongEdition = new SourceNamespace(LEVEL, "different-edition");
        var otherEdition = new Group(wrongEdition, GROUP.key());
        assertThrows(IllegalArgumentException.class, () -> definition(otherEdition, MIXED, VOLUME));
        var altered = new MemberInstance(new MemberSpec(PARENT.member().source(), 572, 123), INSTALL, 1, 1);
        live.loaded.put(altered, SpawnStatus.ELIGIBLE);
        var changed = new ArrayList<>(MIXED);
        changed.set(0, new Binding(altered, REQUIRED));
        assertTrue(AuthoredEncounters.activate(definition, live, INSTALL, 1, Vec3.ZERO, changed).isEmpty());
        live.loaded.put(OTHER, SpawnStatus.UNRESOLVED);
        assertTrue(AuthoredEncounters.activate(definition, live, INSTALL, 1, Vec3.ZERO, MIXED).isEmpty());
        live.loaded.put(OTHER, SpawnStatus.ELIGIBLE);
        live.owned = false;
        assertTrue(AuthoredEncounters.activate(definition, live, INSTALL, 1, Vec3.ZERO, MIXED).isEmpty());
        live.owned = true;
        assertTrue(AuthoredEncounters.activate(definition, live, INSTALL, 1, Vec3.ZERO, MIXED).isPresent());
    }

    @Test
    void reservesOrderedSourceSlotsBeforeConsideringMixedGroupDefeated() {
        var live = new Live(GROUP, MIXED);
        var encounter = activate(GROUP, MIXED, live);
        var foreignGroup = new Group(SOURCE, new AuthoredKey(LEVEL, AuthoredKind.GROUP, "other"));
        var foreign = List.of(new Binding(FOREIGN, REQUIRED));
        var foreignLive = new Live(foreignGroup, foreign);
        var otherEncounter = activate(foreignGroup, foreign, foreignLive);

        assertTrue(encounter.retire(terminal(FOREIGN)).isEmpty());
        assertTrue(otherEncounter.retire(terminal(PARENT)).isEmpty());
        assertTrue(encounter.retire(terminal(OTHER)).orElseThrow().completion().isEmpty());
        assertTrue(encounter.retire(terminal(OTHER)).isEmpty());
        live.loaded.put(FOREIGN, SpawnStatus.ELIGIBLE);
        live.loaded.put(BLOCKED, SpawnStatus.SUPPRESSED);
        // Family and source share an installation with another encounter. Neither that slot nor a
        // source-local suppressed slot can displace an eligible child.
        var bodies = Map.of(PARENT, body(PARENT, 2, false), FIRST, body(FIRST, 1, true),
                SECOND, body(SECOND, 1, true), FOREIGN, body(FOREIGN, 1, true), BLOCKED, body(BLOCKED, 1, true));
        var order = order(PARENT, FOREIGN, BLOCKED, SECOND, FIRST);
        var result = encounter.damage(hit(PARENT), order, bodies).orElseThrow();
        assertEquals(Retirement.SPLIT, result.family().parent().event().reason());
        assertEquals(List.of(SECOND, FIRST), result.family().launches().stream().map(launch ->
                launch.next().instance()).toList());
        assertTrue(result.family().drop().isPresent());
        assertTrue(result.encounter().completion().isEmpty());
        assertTrue(encounter.damage(hit(PARENT), order, bodies).isEmpty());
        for (var launch : result.family().launches()) {
            var child = launch.next().instance();
            var active = AmoeboidFamily.landed(launch.next(), child, Vec3.ZERO);
            var end = encounter.damage(hit(child), order, Map.of(child, active)).orElseThrow();
            assertTrue(end.family().launches().isEmpty());
            assertTrue(end.family().drop().isEmpty());
            assertEquals(child.equals(FIRST), end.encounter().completion().isPresent());
        }
        assertEquals(foreignGroup, otherEncounter.retire(terminal(FOREIGN)).orElseThrow()
                .completion().orElseThrow().group());
    }

    @Test
    void ignoresUnavailableSlotsAndNeverUsesMissingOrDisconnectedSplitEvidence() {
        var live = new Live(GROUP, MIXED);
        var encounter = activate(GROUP, MIXED, live);
        var bodies = Map.of(PARENT, body(PARENT, 2, false), FIRST, body(FIRST, 1, true));
        assertTrue(encounter.damage(hit(PARENT), new Link<>(22, LinkState.MISSING, Optional.empty()),
                bodies).isEmpty());
        assertTrue(encounter.damage(hit(PARENT), order(FIRST), bodies).isEmpty());
        assertTrue(encounter.damage(hit(PARENT), order(PARENT, FIRST, FIRST), bodies).isEmpty());
        assertTrue(encounter.retire(new MemberRetired(PARENT, Retirement.SPLIT, Optional.of(PLAYER))).isEmpty());
        live.loaded.remove(FIRST);
        var hit = encounter.damage(hit(PARENT), order(PARENT, FIRST), bodies).orElseThrow();
        assertTrue(hit.family().launches().isEmpty());
        assertTrue(hit.family().drop().isPresent());
        assertTrue(hit.encounter().completion().isEmpty());
        assertTrue(encounter.retire(terminal(OTHER)).orElseThrow().completion().isPresent());
    }

    @Test
    void unloadAndDespawnPreserveObligationsAndReloadRequiresANewIncarnation() {
        var live = new Live(GROUP, MIXED);
        var encounter = activate(GROUP, MIXED, live);
        live.loaded.remove(OTHER);
        assertTrue(encounter.retire(terminal(OTHER)).isEmpty());
        assertTrue(encounter.retire(new MemberRetired(OTHER, Retirement.UNLOAD, Optional.empty()))
                .orElseThrow().completion().isEmpty());
        var body = body(PARENT, 1, false);
        var killed = encounter.damage(hit(PARENT), order(PARENT, FIRST), Map.of(PARENT, body)).orElseThrow();
        assertTrue(killed.family().launches().isEmpty());
        assertTrue(killed.encounter().completion().isEmpty());
        live.loaded.put(OTHER, SpawnStatus.ELIGIBLE);
        assertFalse(encounter.rebind(OTHER));
        var replacement = new MemberInstance(OTHER.member(), INSTALL, 1, 2);
        assertFalse(encounter.rebind(replacement));
        live.loaded.put(replacement, SpawnStatus.ELIGIBLE);
        assertTrue(encounter.rebind(replacement));
        assertTrue(encounter.retire(terminal(OTHER)).isEmpty());
        assertTrue(encounter.retire(terminal(new MemberInstance(OTHER.member(), INSTALL, 2, 2))).isEmpty());
        assertTrue(encounter.retire(terminal(new MemberInstance(OTHER.member(), PLAYER, 1, 2))).isEmpty());
        assertTrue(encounter.retire(new MemberRetired(replacement, Retirement.DESPAWN, Optional.empty()))
                .orElseThrow().completion().isEmpty());
        assertTrue(encounter.retire(terminal(replacement)).isEmpty());
        var last = new MemberInstance(OTHER.member(), INSTALL, 1, 3);
        live.loaded.put(last, SpawnStatus.ELIGIBLE);
        assertTrue(encounter.rebind(last));
        assertEquals(GROUP, encounter.retire(terminal(last)).orElseThrow().completion().orElseThrow().group());
        assertTrue(encounter.retire(terminal(last)).isEmpty());
    }

    @Test
    void lostInstallationCannotAcceptOrResumeAnAttempt() {
        var live = new Live(GROUP, MIXED);
        var encounter = activate(GROUP, MIXED, live);
        live.owned = false;
        assertTrue(encounter.retire(terminal(OTHER)).isEmpty());
        live.owned = true;
        assertTrue(encounter.retire(terminal(OTHER)).isEmpty());
    }

    @Test
    void progressRoundTripsAndSeparatesAuthorizedSharedCompletionFromPersonalReceipt() {
        var proof = completeOtherMember();
        var mission = mission(GROUP, "fixture-grant");
        var fresh = EncounterProgress.newLedger();
        assertTrue(fresh.completeMission(mission, () -> true).isEmpty());
        var groupDone = reopen(fresh.recordGroup(proof));
        assertSame(groupDone, groupDone.recordGroup(proof));
        assertTrue(groupDone.completeMission(mission, () -> false).isEmpty());
        assertTrue(groupDone.claim(mission, PLAYER, PLAYER::equals).isEmpty());
        var wrongGroup = new Group(SOURCE, new AuthoredKey(LEVEL, AuthoredKind.GROUP, "unrelated"));
        assertTrue(groupDone.completeMission(mission(wrongGroup, mission.grant()), () -> true).isEmpty());
        var wrongEdition = new Group(new SourceNamespace(LEVEL, "other-edition"), GROUP.key());
        assertTrue(groupDone.completeMission(mission(wrongEdition, mission.grant()), () -> true).isEmpty());
        var missionDone = reopen(groupDone.completeMission(mission, () -> true).orElseThrow());
        assertTrue(missionDone.completeMission(mission, () -> fail("Shared effect would repeat")).isEmpty());
        var wrongGrant = mission(GROUP, "other-grant");
        assertTrue(missionDone.completeMission(wrongGrant, () -> true).isEmpty());
        assertTrue(missionDone.claim(wrongGrant, PLAYER, PLAYER::equals).isEmpty());
        assertTrue(missionDone.claim(mission, BYSTANDER, PLAYER::equals).isEmpty());
        var claimed = reopen(missionDone.claim(mission, PLAYER, PLAYER::equals).orElseThrow());
        assertTrue(claimed.claim(mission, PLAYER, id -> fail("Receipt would repeat")).isEmpty());
        assertTrue(claimed.claim(mission, BYSTANDER, PLAYER::equals).isEmpty());
    }

    @Test
    void legacyMissingUnknownAndDisconnectedSaveDataCannotSupplyReceipts() {
        var optional = EncounterProgress.CODEC.optionalFieldOf("encounters").codec();
        var legacy = new JsonObject();
        legacy.addProperty("story_complete", true);
        assertEquals(Optional.empty(), optional.parse(JsonOps.INSTANCE, legacy).getOrThrow());
        var mission = mission(GROUP, "fixture-grant");
        var recorded = EncounterProgress.newLedger().recordGroup(completeOtherMember())
                .completeMission(mission, () -> true).orElseThrow().claim(mission, PLAYER, PLAYER::equals).orElseThrow();
        var payload = EncounterProgress.CODEC.encodeStart(JsonOps.INSTANCE, recorded).getOrThrow().getAsJsonObject();
        var unknown = payload.deepCopy();
        unknown.addProperty("version", 2);
        assertTrue(EncounterProgress.CODEC.parse(JsonOps.INSTANCE, unknown).result().isEmpty());
        var missing = payload.deepCopy();
        missing.remove("receipts");
        legacy.add("encounters", missing);
        assertTrue(optional.parse(JsonOps.INSTANCE, legacy).result().isEmpty());
        payload.getAsJsonArray("completed_missions").remove(0);
        assertTrue(EncounterProgress.CODEC.parse(JsonOps.INSTANCE, payload).result().isEmpty());
    }

    private static AuthoredEncounters.Completion completeOtherMember() {
        var single = List.of(new Binding(OTHER, REQUIRED));
        var live = new Live(GROUP, single);
        return activate(GROUP, single, live).retire(terminal(OTHER)).orElseThrow().completion().orElseThrow();
    }

    private static EncounterProgress.Mission mission(Group group, String grant) {
        return new EncounterProgress.Mission(group, new AuthoredKey(LEVEL, AuthoredKind.MISSION, "fixture-mission"), grant);
    }

    private static EncounterProgress reopen(EncounterProgress progress) {
        var serialized = EncounterProgress.CODEC.encodeStart(JsonOps.INSTANCE, progress).getOrThrow();
        return EncounterProgress.CODEC.parse(JsonOps.INSTANCE, serialized).getOrThrow();
    }

    private static MemberInstance member(int row, int classId) {
        return new MemberInstance(new MemberSpec(SOURCE.placement(row), classId, row + 10), INSTALL, 1, 1);
    }

    private static MemberRetired terminal(MemberInstance instance) {
        return new MemberRetired(instance, Retirement.ACCEPTED_COMBAT, Optional.of(PLAYER));
    }

    private static AmoeboidFamily.AcceptedHit hit(MemberInstance victim) {
        return new AmoeboidFamily.AcceptedHit(victim, Optional.of(PLAYER), Vec3.ZERO, Vec3.ZERO, 0);
    }

    private static Link<MobyGroup> order(MemberInstance... instances) {
        var ordered = Arrays.stream(instances).map(MemberInstance::member).toList();
        return new Link<>(22, LinkState.RESOLVED, Optional.of(new MobyGroup(SOURCE, 22, ordered)));
    }

    private static AmoeboidFamily.Body body(MemberInstance member, int health, boolean dormant) {
        var size = AmoeboidFamily.Size.forClass(member.member().classId()).orElseThrow();
        var parameters = new AmoeboidFamily.Parameters(size, health, 0.2, 0.5, 1, 1, 2, 4, 1, 0.5, 0.2);
        return AmoeboidFamily.start(member, parameters, dormant ? AmoeboidFamily.Start.SPLIT_DORMANT
                : AmoeboidFamily.Start.AWAKE, Optional.empty(), Vec3.ZERO, 9);
    }

    private static Definition definition(Group group, List<Binding> bindings, Optional<AABB> volume) {
        return new Definition(group, bindings.stream().map(binding -> binding.instance().member()).toList(), volume);
    }

    private static AuthoredEncounters.Attempt activate(Group group, List<Binding> bindings, Live live) {
        return AuthoredEncounters.activate(definition(group, bindings, VOLUME), live, INSTALL, 1, Vec3.ZERO, bindings)
                .orElseThrow();
    }

    private static final class Live implements AuthoredEncounters.Live {
        private final Group group;
        private final Map<MemberInstance, SpawnStatus> loaded = new HashMap<>();
        private boolean owned = true;

        private Live(Group group, List<Binding> bindings) {
            this.group = group;
            bindings.forEach(binding -> loaded.put(binding.instance(), SpawnStatus.ELIGIBLE));
        }

        @Override public boolean owns(Group candidate, UUID installation, long attempt) {
            return owned && group.equals(candidate) && INSTALL.equals(installation) && attempt == 1;
        }

        @Override public Optional<SpawnStatus> loadedAndClear(Group candidate, MemberInstance instance) {
            return group.equals(candidate) ? Optional.ofNullable(loaded.get(instance)) : Optional.empty();
        }
    }
}
