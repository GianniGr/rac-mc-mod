package com.github.giannigr.racmc.collision;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Common lookup for immutable, world-space collision geometry on a loaded level instance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class LevelTriangleMeshes {
    private static final Map<Level, TriangleMesh> MESHES = new IdentityHashMap<>();

    private LevelTriangleMeshes() {}

    /** Returns the mesh for this exact level instance, or empty when it has not opted in. */
    public static synchronized Optional<TriangleMesh> get(Level level) {
        return Optional.ofNullable(MESHES.get(level));
    }

    /**
     * Attaches one mesh for the lifetime of a loaded level. Call on the owning game thread
     * from level setup, before simulation starts. The common geometry provider must install
     * identical authored data on both logical sides; no network input is consumed here.
     * Unload removes the binding. Installing again on the same live instance is an error.
     */
    public static synchronized void register(Level level, TriangleMesh mesh) {
        if (MESHES.putIfAbsent(Objects.requireNonNull(level), Objects.requireNonNull(mesh)) != null) {
            throw new IllegalStateException("Triangle mesh already registered for level " + level.dimension().location());
        }
    }

    @SubscribeEvent
    private static synchronized void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            MESHES.remove(level);
        }
    }
}
