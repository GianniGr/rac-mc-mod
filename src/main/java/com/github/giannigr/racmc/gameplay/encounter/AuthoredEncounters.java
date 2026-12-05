package com.github.giannigr.racmc.gameplay.encounter;

import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily;
import com.github.giannigr.racmc.gameplay.enemy.AmoeboidFamily.Phase;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EncounterSources.GroupCandidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EnemySources.Inspection;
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

/** Server-thread encounter transitions. No staging report is an admitted definition. */
public final class AuthoredEncounters {
    private AuthoredEncounters() {}

    public record Group(SourceNamespace source, AuthoredKey key) {
        public Group {
            if (key.kind() != AuthoredKind.GROUP || !key.level().equals(source.level())) {
                throw new IllegalArgumentException("Invalid authored group scope");
            }
        }
    }

    /** A full, fitted volume supplied by the admitted profile, in server world coordinates. */
    public record Definition(Group group, List<MemberSpec> members, Optional<AABB> verifiedVolume) {
        public Definition {
            members = List.copyOf(members);
            if (members.isEmpty() || members.stream().anyMatch(member ->
                    !member.source().namespace().equals(group.source()))
                    || members.stream().map(MemberSpec::source).distinct().count() != members.size()) {
                throw new IllegalArgumentException("Invalid authored membership");
            }
            verifiedVolume.ifPresent(volume -> {
                if (!finite(volume.minX, volume.minY, volume.minZ, volume.maxX, volume.maxY, volume.maxZ)
                        || volume.minX >= volume.maxX || volume.minY >= volume.maxY || volume.minZ >= volume.maxZ) {
                    throw new IllegalArgumentException("Invalid activation volume");
                }
            });
        }
    }

    public enum Role { REQUIRED, SPLIT_SLOT }

    public record Binding(MemberInstance instance, Role role) {
        public Binding {
            Objects.requireNonNull(instance);
            Objects.requireNonNull(role);
        }
    }

    /**
     * Live observations from the server owner. A member is usable only with exact loaded
     * ownership, normal clearance and a current ELIGIBLE spawn decision. Never load a chunk here.
     */
    public interface Live {
        boolean owns(Group group, UUID installation, long attempt);
        Optional<SpawnStatus> loadedAndClear(Group group, MemberInstance instance);

        /** Read the exact current body and source link from the server owner, independently of the hit request. */
        default Optional<AmoeboidState> amoeboid(Group group, MemberInstance instance) { return Optional.empty(); }
    }

    public record AmoeboidState(AmoeboidFamily.Body body, Link<MobyGroup> placementGroup) {
        public AmoeboidState {
            Objects.requireNonNull(body);
            Objects.requireNonNull(placementGroup);
        }
    }

    public static Optional<Attempt> activate(Definition definition, Live live, UUID installation, long attempt,
            Vec3 verifiedFeet, List<Binding> loaded) {
        if (!finite(verifiedFeet.x, verifiedFeet.y, verifiedFeet.z)
                || definition.verifiedVolume().filter(volume -> volume.contains(verifiedFeet)).isEmpty()) {
            return Optional.empty();
        }
        return begin(definition.group(), definition.members(), live, installation, attempt, loaded);
    }

    /** The staged RaC1 awake route requires sourced membership and a room-scoped live owner. */
    static Optional<Attempt> admitAwake(GroupCandidate candidate, Live live, UUID installation, long attempt,
            List<MemberInstance> observed) {
        var parent = candidate.awakeParent().orElse(null);
        if (parent == null) return Optional.empty();
        var checked = checkedAmoeboids(candidate, live, parent, Phase.ACTIVE, observed).orElse(null);
        if (checked == null) return Optional.empty();
        return begin(candidate.group(), candidate.members().stream().map(Inspection::member).toList(),
                live, installation, attempt, checked.bindings());
    }

    record AmoeboidBindings(List<Binding> bindings, AmoeboidFamily.Body parent, Map<MemberInstance, MemberSpec> gates) {}

    /** Match candidate roles to independently read owner bodies. Linked actors are checked by the cuboid adapter. */
    static Optional<AmoeboidBindings> checkedAmoeboids(GroupCandidate candidate, Live live, MemberSpec parent,
            Phase parentPhase, List<MemberInstance> observed) {
        var instances = new HashMap<MemberSpec, MemberInstance>();
        for (var instance : observed) {
            if (instances.putIfAbsent(instance.member(), instance) != null) return Optional.empty();
        }
        if (instances.size() != candidate.members().size()) return Optional.empty();

        var bindings = new ArrayList<Binding>();
        var gates = new HashMap<MemberInstance, MemberSpec>();
        AmoeboidFamily.Body parentBody = null;
        for (var member : candidate.members()) {
            var instance = instances.get(member.member());
            if (instance == null) return Optional.empty();
            var state = live.amoeboid(candidate.group(), instance).orElse(null);
            var gate = member.amoeboid().orElseThrow().targetGate().value();
            boolean required = member.member().equals(parent);
            var phase = required ? parentPhase : Phase.SPLIT_DORMANT;
            if (state == null || !state.body().instance().equals(instance) || state.body().phase() != phase
                    || !state.placementGroup().equals(member.placementGroup()) || !state.body().targetGate().equals(gate)) {
                return Optional.empty();
            }
            gate.ifPresent(target -> gates.put(instance, target));
            if (required) parentBody = state.body();
            bindings.add(new Binding(instance, required ? Role.REQUIRED : Role.SPLIT_SLOT));
        }
        return parentBody == null ? Optional.empty()
                : Optional.of(new AmoeboidBindings(List.copyOf(bindings), parentBody, Map.copyOf(gates)));
    }

    private static Optional<Attempt> begin(Group group, List<MemberSpec> members, Live live,
            UUID installation, long attempt, List<Binding> loaded) {
        Objects.requireNonNull(installation);
        if (attempt < 0 || !live.owns(group, installation, attempt)) return Optional.empty();
        var slots = new HashMap<MemberSpec, Slot>();
        for (var binding : loaded) {
            var instance = binding.instance();
            var state = binding.role() == Role.REQUIRED ? State.REQUIRED : State.DORMANT;
            if (!installation.equals(instance.installation()) || attempt != instance.attempt()
                    || !admitted(live, group, instance)
                    || slots.putIfAbsent(instance.member(), new Slot(instance, state, true)) != null) {
                return Optional.empty();
            }
        }
        if (!slots.keySet().equals(new HashSet<>(members))
                || slots.values().stream().noneMatch(slot -> slot.state() == State.REQUIRED)) {
            return Optional.empty();
        }
        return Optional.of(new Attempt(group, installation, attempt, slots, live));
    }

    private enum State { REQUIRED, DORMANT, DEFEATED }
    private record Slot(MemberInstance instance, State state, boolean bound) {}

    /** Proof emitted only by an accepted final combat transition. */
    public static final class Completion {
        private final Group group;

        private Completion(Group group) { this.group = group; }

        public Group group() { return group; }
    }

    public record Transition(Optional<Completion> completion) {}
    public record Hit(AmoeboidFamily.HitResult family, Transition encounter) {}

    /** One server-owned attempt. The caller allocates unique attempt IDs for the group within the installation. */
    public static final class Attempt {
        private final Group group;
        private final UUID installation;
        private final long attempt;
        private final Map<MemberSpec, Slot> slots;
        private final Live live;
        private final Thread owner = Thread.currentThread();
        private boolean complete;
        private boolean retired;

        private Attempt(Group group, UUID installation, long attempt, Map<MemberSpec, Slot> slots, Live live) {
            this.group = group;
            this.installation = installation;
            this.attempt = attempt;
            this.slots = slots;
            this.live = live;
        }

        /** Rebind a lost slot through ordinary loading. This preserves any outstanding obligation. */
        public boolean rebind(MemberInstance instance) {
            if (!current()) return false;
            var slot = slots.get(instance.member());
            if (slot == null || slot.bound() || slot.state() == State.DEFEATED
                    || !installation.equals(instance.installation()) || attempt != instance.attempt()
                    || instance.incarnation() <= slot.instance().incarnation() || !admitted(live, group, instance)) {
                return false;
            }
            slots.put(instance.member(), new Slot(instance, slot.state(), true));
            return true;
        }

        /** Administrative retirement for any member; Amoeboid combat must go through damage. */
        public Optional<Transition> retire(MemberRetired event) {
            if (!current()) return Optional.empty();
            var instance = event.instance();
            var slot = exactBound(instance);
            if (slot == null || event.reason() == Retirement.SPLIT) return Optional.empty();
            if (event.reason() == Retirement.UNLOAD || event.reason() == Retirement.DESPAWN) {
                slots.put(instance.member(), new Slot(instance, slot.state(), false));
                return Optional.of(new Transition(Optional.empty()));
            }
            if (slot.state() != State.REQUIRED || AmoeboidFamily.Size.forClass(instance.member().classId()).isPresent()
                    || !admitted(live, group, instance)) return Optional.empty();
            return Optional.of(finish(instance, List.of()));
        }

        /**
         * Check the supplied snapshots against the server owner, then compute the admitted pool in source order.
         * Apply the returned family snapshots before processing another event or publishing intents.
         */
        public Optional<Hit> damage(AmoeboidFamily.AcceptedHit hit, Link<MobyGroup> sourceGroup,
                Map<MemberInstance, AmoeboidFamily.Body> bodies) {
            if (!current()) return Optional.empty();
            var victim = hit.victim();
            var slot = exactBound(victim);
            if (slot == null || slot.state() != State.REQUIRED || !admitted(live, group, victim)) return Optional.empty();
            var parentState = checkedAmoeboid(victim, bodies);
            if (parentState == null || !parentState.placementGroup().equals(sourceGroup)) return Optional.empty();
            var parent = parentState.body();
            var ordered = splitOrder(parentState.placementGroup(), victim.member());
            if (ordered.isEmpty()) return Optional.empty();
            var pool = new ArrayList<AmoeboidFamily.Body>();
            // Identify which missing records could affect P203's next-size selection.
            var childSize = switch (parent.parameters().size()) {
                case LARGE -> AmoeboidFamily.Size.MEDIUM;
                case MEDIUM -> AmoeboidFamily.Size.SMALL;
                case SMALL -> null;
            };
            if (parent.health() > 1 && childSize != null) {
                for (var member : ordered.orElseThrow()) {
                    var child = slots.get(member);
                    if (member.classId() != childSize.classId() || child == null
                            || child.state() != State.DORMANT || !child.bound()
                            || !admitted(live, group, child.instance())) continue;
                    var candidate = checkedAmoeboid(child.instance(), bodies);
                    if (candidate == null || candidate.body().phase() != AmoeboidFamily.Phase.SPLIT_DORMANT) {
                        return Optional.empty();
                    }
                    pool.add(candidate.body());
                }
            }
            return AmoeboidFamily.damage(parent, hit, pool).map(result -> {
                var children = result.launches().stream().map(launch -> launch.next().instance()).toList();
                return new Hit(result, finish(result.parent().event().instance(), children));
            });
        }

        private AmoeboidState checkedAmoeboid(MemberInstance instance, Map<MemberInstance, AmoeboidFamily.Body> bodies) {
            var state = live.amoeboid(group, instance).orElse(null);
            return state != null && instance.equals(state.body().instance()) && state.body().equals(bodies.get(instance))
                    ? state : null;
        }

        private Transition finish(MemberInstance parent, List<MemberInstance> children) {
            slots.put(parent.member(), new Slot(parent, State.DEFEATED, false));
            for (var child : children) {
                slots.put(child.member(), new Slot(child, State.REQUIRED, true));
            }
            complete = slots.values().stream().noneMatch(slot -> slot.state() == State.REQUIRED);
            return new Transition(complete ? Optional.of(new Completion(group)) : Optional.empty());
        }

        private Slot exactBound(MemberInstance instance) {
            var slot = slots.get(instance.member());
            return slot != null && slot.bound() && slot.instance().equals(instance) ? slot : null;
        }

        private boolean current() {
            if (Thread.currentThread() != owner) throw new IllegalStateException("Encounter used off its owner thread");
            if (complete || retired) return false;
            if (live.owns(group, installation, attempt)) return true;
            retired = true;
            return false;
        }
    }

    private static Optional<List<MemberSpec>> splitOrder(Link<MobyGroup> sourceGroup, MemberSpec parent) {
        if (sourceGroup.state() == LinkState.NONE && sourceGroup.operand() == -1) return Optional.of(List.of());
        return sourceGroup.value().filter(group -> group.index() >= 0 && group.index() == sourceGroup.operand()
                        && group.namespace().equals(parent.source().namespace()) && group.orderedMembers().contains(parent)
                        && group.orderedMembers().stream().allMatch(member -> member.source().namespace().equals(group.namespace()))
                        && group.orderedMembers().stream().map(MemberSpec::source).distinct().count() == group.orderedMembers().size())
                .map(MobyGroup::orderedMembers);
    }

    private static boolean admitted(Live live, Group group, MemberInstance instance) {
        return live.loadedAndClear(group, instance).filter(status -> status == SpawnStatus.ELIGIBLE).isPresent();
    }

    private static boolean finite(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value)) return false;
        }
        return true;
    }
}
