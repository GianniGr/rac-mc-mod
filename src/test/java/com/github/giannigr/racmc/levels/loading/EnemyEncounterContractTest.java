package com.github.giannigr.racmc.levels.loading;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberInstance;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberRetired;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.Retirement;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EnemyEncounterContractTest {
    @Test
    void stableSourceIdentityDistinguishesEditionGameArchiveAndRowAndChecksEvidence() {
        var level = new LevelId(Game.RAC1, 1);
        var source = new SourceNamespace(level, "fixture:A");
        var key = source.placement(22);
        assertEquals(new SourceKey(1, source, 22), key);
        assertEquals(key, new SourceNamespace(level, "fixture:A").placement(22));
        assertNotEquals(key, new SourceNamespace(level, "fixture:B").placement(22));
        assertNotEquals(key, new SourceNamespace(new LevelId(Game.RAC2, 1), "fixture:A").placement(22));
        assertNotEquals(key, new SourceNamespace(new LevelId(Game.RAC1, 5), "fixture:A").placement(22));
        assertNotEquals(key, source.placement(23));
        assertThrows(IllegalArgumentException.class, () -> new SourceKey(2, source, 22));
        assertThrows(IllegalArgumentException.class, () -> source.placement(-1));
        assertNotEquals(new MemberSpec(key, 865, 5), new MemberSpec(key, 865, 6));
        assertNotEquals(new MemberSpec(key, 865, 5), new MemberSpec(key, 866, 5));
        assertNotEquals(new AuthoredKey(level, AuthoredKind.GROUP, "22"),
                new AuthoredKey(level, AuthoredKind.MISSION, "22"));
    }

    @Test
    void installationAttemptAndIncarnationSeparateEventsWithoutChangingStableMember() {
        var member = new MemberSpec(new SourceNamespace(new LevelId(Game.RAC1, 1), "fixture").placement(3), 572, 91);
        var installation = new UUID(0, 1);
        var first = new MemberInstance(member, installation, 1, 1);
        var replacement = new MemberInstance(member, installation, 1, 2);
        assertEquals(first.member().source(), replacement.member().source());
        assertNotEquals(first, replacement);
        assertTrue(first.sameAttempt(replacement));
        assertFalse(first.sameAttempt(new MemberInstance(member, installation, 2, 1)));
        assertFalse(first.sameAttempt(new MemberInstance(member, new UUID(0, 2), 1, 1)));
        var unload = new MemberRetired(first, Retirement.UNLOAD, Optional.empty());
        assertNotEquals(unload, new MemberRetired(first, Retirement.DESPAWN, Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> new MemberRetired(first, Retirement.UNLOAD, Optional.of(installation)));
    }
}
