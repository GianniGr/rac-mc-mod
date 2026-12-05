package com.github.giannigr.racmc.levels.loading;

import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Immutable boundary between verified source members, behavior, and the server encounter owner. */
public final class EnemyEncounterContract {
    private EnemyEncounterContract() {}

    /** Use the edition identity from verified media admission; never include a media lease generation. */
    public record SourceNamespace(LevelId level, String verifiedEdition) {
        public SourceNamespace {
            Objects.requireNonNull(level);
            if (verifiedEdition.isBlank()) throw new IllegalArgumentException("Blank edition namespace");
        }

        public SourceKey placement(int row) { return new SourceKey(1, this, row); }
    }

    public record SourceKey(int version, SourceNamespace namespace, int row) {
        public SourceKey {
            Objects.requireNonNull(namespace);
            if (version != 1 || row < 0) throw new IllegalArgumentException("Invalid placement key");
        }
    }

    /** Class and raw spawn identity are rechecked with the row when binding an authored member. */
    public record MemberSpec(SourceKey source, int classId, int spawnIdentityWord) {
        public MemberSpec {
            Objects.requireNonNull(source);
        }
    }

    public enum AuthoredKind { GROUP, MISSION }

    /** Independent authored identity; a group and a mission may share a label without sharing a key. */
    public record AuthoredKey(LevelId level, AuthoredKind kind, String id) {
        public AuthoredKey {
            Objects.requireNonNull(level);
            Objects.requireNonNull(kind);
            if (id.isBlank()) throw new IllegalArgumentException("Blank authored identity");
        }
    }

    /** Transient identity. Advance incarnation on replacement; installation and attempt are server-owned. */
    public record MemberInstance(MemberSpec member, UUID installation, long attempt, long incarnation) {
        public MemberInstance {
            Objects.requireNonNull(member);
            Objects.requireNonNull(installation);
            if (attempt < 0 || incarnation < 0) throw new IllegalArgumentException("Negative runtime identity");
        }

        public boolean sameAttempt(MemberInstance other) {
            return installation.equals(other.installation) && attempt == other.attempt;
        }
    }

    public enum Retirement { ACCEPTED_COMBAT, SPLIT, UNLOAD, DESPAWN }

    /** Server-only report, emitted after applying a transition; the owner decides what counts for completion. */
    public record MemberRetired(MemberInstance instance, Retirement reason, Optional<UUID> attacker) {
        public MemberRetired {
            Objects.requireNonNull(instance);
            Objects.requireNonNull(reason);
            Objects.requireNonNull(attacker);
            if (attacker.isPresent() && (reason == Retirement.UNLOAD || reason == Retirement.DESPAWN)) {
                throw new IllegalArgumentException("Administrative retirement cannot have a combat attacker");
            }
        }
    }
}
