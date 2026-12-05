package com.github.giannigr.racmc.gameplay.crank;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCrankWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Level startup registration; one owner supplies the installed targets and their validator. */
public final class CrankRegistry {
    record Installation(List<CrankPlacement> placements, CrankMechanism mechanism) {}

    private static final Map<ResourceLocation, Installation> LEVELS = new HashMap<>();

    private CrankRegistry() {}

    public static synchronized void register(ResourceLocation level, List<CrankPlacement> placements,
            CrankMechanism mechanism) {
        var profiles = List.copyOf(placements);
        if (profiles.isEmpty() || profiles.stream().anyMatch(placement -> !level.equals(placement.level()))
                || profiles.stream().map(CrankPlacement::id).distinct().count() != profiles.size()) {
            throw new IllegalArgumentException("Invalid crank profiles for " + level);
        }
        if (LEVELS.putIfAbsent(level, new Installation(profiles, Objects.requireNonNull(mechanism))) != null) {
            throw new IllegalStateException("Cranks already registered for " + level);
        }
    }

    static synchronized Installation get(ServerLevel level) {
        if (level.dimension().equals(NovalisLevel.LEVEL) && !NovalisCrankWorld.active(level.getServer())) return null;
        return LEVELS.get(level.dimension().location());
    }
}
