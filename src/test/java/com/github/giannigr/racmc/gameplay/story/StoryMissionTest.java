package com.github.giannigr.racmc.gameplay.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class StoryMissionTest {
    private static final ResourceLocation MISSION = ResourceLocation.parse("fixture:mission");
    private static final ResourceLocation FIRST = ResourceLocation.parse("fixture:first");
    private static final ResourceLocation SECOND = ResourceLocation.parse("fixture:second");

    @Test
    void missionKeepsImmutableOrderedObjectivesAndPersonalGrantIds() {
        var objectives = new ArrayList<>(List.of(new StoryMission.Objective(FIRST, 2),
                new StoryMission.Objective(SECOND, 1)));
        var ids = new HashSet<>(Set.of(FIRST));
        var mission = new StoryMission(MISSION, ids, objectives, ids, ids);
        objectives.clear();
        ids.clear();
        assertEquals(List.of(FIRST, SECOND), mission.objectives().stream().map(StoryMission.Objective::id).toList());
        assertEquals(Set.of(FIRST), mission.prerequisites());
        assertEquals(Set.of(FIRST), mission.unlocks());
        assertEquals(Set.of(FIRST), mission.rewards());
    }

    @Test
    void rejectsAmbiguousOrUnreachableSingleMissionDefinitions() {
        var objective = new StoryMission.Objective(FIRST, 1);
        assertThrows(IllegalArgumentException.class, () -> new StoryMission.Objective(FIRST, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new StoryMission(MISSION, Set.of(), List.of(), Set.of(), Set.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new StoryMission(MISSION, Set.of(MISSION), List.of(objective), Set.of(), Set.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new StoryMission(MISSION, Set.of(), List.of(objective, objective), Set.of(), Set.of()));
    }

    @Test
    void receiptIsAnImmutableSnapshotOfTheCommittedGrant() {
        var ids = new HashSet<>(Set.of(FIRST));
        var receipt = new StoryServer.Receipt(UUID.randomUUID(), ids, ids, ids);
        ids.add(SECOND);
        assertEquals(Set.of(FIRST), receipt.objectives());
        assertEquals(Set.of(FIRST), receipt.unlocks());
        assertEquals(Set.of(FIRST), receipt.rewards());
        assertThrows(UnsupportedOperationException.class, () -> receipt.rewards().clear());
    }
}
