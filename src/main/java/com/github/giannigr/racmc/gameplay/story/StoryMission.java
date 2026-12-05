package com.github.giannigr.racmc.gameplay.story;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * Server-authored definition. IDs are stable across saves; a mission ID identifies one
 * completion and its one-time grant per player. Prerequisites refer to other mission IDs.
 */
public record StoryMission(ResourceLocation id, Set<ResourceLocation> prerequisites,
                           List<Objective> objectives, Set<ResourceLocation> unlocks,
                           Set<ResourceLocation> rewards) {
    public StoryMission {
        Objects.requireNonNull(id);
        prerequisites = Set.copyOf(prerequisites);
        objectives = List.copyOf(objectives);
        unlocks = Set.copyOf(unlocks);
        rewards = Set.copyOf(rewards);
        var ids = new HashSet<ResourceLocation>();
        if (prerequisites.contains(id) || objectives.isEmpty()
                || !objectives.stream().allMatch(objective -> ids.add(objective.id()))) {
            throw new IllegalArgumentException("Invalid prerequisites or objective sequence for " + id);
        }
    }

    public record Objective(ResourceLocation id, int acceptedActions) {
        public Objective {
            Objects.requireNonNull(id);
            if (acceptedActions < 1) throw new IllegalArgumentException("An objective needs at least one action");
        }
    }
}
