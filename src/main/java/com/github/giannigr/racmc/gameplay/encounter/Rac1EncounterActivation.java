package com.github.giannigr.racmc.gameplay.encounter;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.AmoeboidState;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Attempt;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Binding;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Definition;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Group;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Role;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EncounterSources.ActivationLink;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EncounterSources.GroupCandidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.SpawnStatus;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Staged handoff for a fitted RaC1 activation link. No registration, block/chunk loads, or spawning. */
public final class Rac1EncounterActivation {
    public record Room(UUID installation, String id, long incarnation, NovalisCollisionIdentity profile) {
        public Room {
            Objects.requireNonNull(installation);
            Objects.requireNonNull(profile);
            if (id.isBlank() || incarnation < 0) throw new IllegalArgumentException("Invalid loaded room identity");
        }
    }

    /** Full bounds in world coordinates from independent fit verification for this exact link and profile. */
    public record FittedVolume(ActivationLink link, NovalisCollisionIdentity profile, AABB bounds) {
        public FittedVolume {
            Objects.requireNonNull(link);
            Objects.requireNonNull(profile);
            Objects.requireNonNull(bounds);
        }
    }

    public interface Live extends AuthoredEncounters.Live {
        Optional<Room> currentRoom();

        /** Return the owner's accepted fit only while its full volume is loaded and clear. */
        Optional<FittedVolume> loadedClearFit(ActivationLink link);

        /** Current loaded, admitted 0x260 MOBY actor, independently of the activation observation. */
        Optional<MemberInstance> linkedActor(MemberSpec member);
    }

    /** Apply the woken snapshot to the owner before processing damage or another event. */
    public record Activated(Attempt encounter, AmoeboidFamily.Body woken) {}

    private final GroupCandidate candidate;
    private final Room room;
    private final Live live;
    private final Thread owner = Thread.currentThread();
    private long lastActivated = -1;

    /** Retain one adapter per loaded room incarnation and group; allocate increasing attempt IDs. */
    public Rac1EncounterActivation(GroupCandidate candidate, Room room, Live live) {
        this.candidate = Objects.requireNonNull(candidate);
        this.room = Objects.requireNonNull(room);
        this.live = Objects.requireNonNull(live);
    }

    public Optional<Activated> activate(Optional<FittedVolume> verifiedFit, long attempt, Vec3 verifiedFeet,
            List<MemberInstance> observedMembers, Map<MemberSpec, MemberInstance> observedLinks) {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Activation used off its owner thread");
        var link = candidate.activation().orElse(null);
        var fit = verifiedFit.orElse(null);
        var group = candidate.group();
        if (link == null || fit == null || attempt <= lastActivated || !owns(group, room.installation(), attempt)
                || !room.profile().original() || !room.profile().equals(fit.profile())
                || !link.equals(fit.link()) || live.loadedClearFit(link).filter(fit::equals).isEmpty()) {
            return Optional.empty();
        }

        Definition definition;
        try {
            definition = new Definition(group, candidate.members().stream().map(member -> member.member()).toList(),
                    Optional.of(fit.bounds()));
        } catch (IllegalArgumentException invalidFit) {
            return Optional.empty();
        }

        var instances = new HashMap<MemberSpec, MemberInstance>();
        for (var instance : observedMembers) {
            if (instances.putIfAbsent(instance.member(), instance) != null) return Optional.empty();
        }
        if (instances.size() != definition.members().size()) return Optional.empty();

        var bindings = new ArrayList<Binding>();
        var linkedMembers = new HashSet<MemberSpec>();
        AmoeboidFamily.Body waiting = null;
        for (var member : candidate.members()) {
            var instance = instances.get(member.member());
            if (instance == null) return Optional.empty();
            var state = live.amoeboid(group, instance).orElse(null);
            var gate = member.amoeboid().orElseThrow().targetGate().value();
            boolean wakes = member.member().equals(link.waiter());
            var phase = wakes ? AmoeboidFamily.Phase.CUBOID_WAIT : AmoeboidFamily.Phase.SPLIT_DORMANT;
            if (state == null || !state.body().instance().equals(instance) || state.body().phase() != phase
                    || !state.placementGroup().equals(member.placementGroup()) || !state.body().targetGate().equals(gate)) {
                return Optional.empty();
            }
            if (gate.isPresent()) {
                var target = gate.orElseThrow();
                var observed = observedLinks.get(target);
                if (observed == null || target.equals(member.member()) || !target.equals(observed.member())
                        || !observed.sameAttempt(instance) || live.linkedActor(target).filter(observed::equals).isEmpty()) {
                    return Optional.empty();
                }
                linkedMembers.add(target);
            }
            if (wakes) waiting = state.body();
            bindings.add(new Binding(instance, wakes ? Role.REQUIRED : Role.SPLIT_SLOT));
        }
        if (waiting == null || !linkedMembers.equals(observedLinks.keySet())) return Optional.empty();

        var encounter = AuthoredEncounters.activate(definition, roomOwner(), room.installation(), attempt,
                verifiedFeet, bindings).orElse(null);
        if (encounter == null) return Optional.empty();
        lastActivated = attempt;
        return Optional.of(new Activated(encounter, AmoeboidFamily.wakeCuboid(waiting, waiting.instance())));
    }

    private boolean owns(Group group, UUID installation, long attempt) {
        return attempt >= lastActivated && live.currentRoom().filter(room::equals).isPresent()
                && live.owns(group, installation, attempt);
    }

    private AuthoredEncounters.Live roomOwner() {
        var authoredOrder = candidate.members().getFirst().placementGroup();
        return new AuthoredEncounters.Live() {
            @Override
            public boolean owns(Group group, UUID installation, long attempt) {
                return Rac1EncounterActivation.this.owns(group, installation, attempt);
            }

            @Override
            public Optional<SpawnStatus> loadedAndClear(Group group, MemberInstance instance) {
                return live.loadedAndClear(group, instance);
            }

            @Override
            public Optional<AmoeboidState> amoeboid(Group group, MemberInstance instance) {
                return live.amoeboid(group, instance).filter(state -> authoredOrder.equals(state.placementGroup()));
            }
        };
    }
}
