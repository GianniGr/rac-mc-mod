package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Common lookup for immutable, world-space collision geometry on a loaded level instance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class LevelTriangleMeshes {
    private record Binding(TriangleMesh baked, Supplier<TriangleMesh> current, AABB additionBounds,
                           Supplier<TriangleMesh> escape) {}
    private static final Map<Level, Binding> MESHES = new IdentityHashMap<>();

    private LevelTriangleMeshes() {}

    /** Returns the mesh for this exact level instance, or empty when it has not opted in. */
    public static synchronized Optional<TriangleMesh> get(Level level) {
        var binding = MESHES.get(level);
        return binding == null ? Optional.empty() : Optional.of(binding.current().get());
    }

    public static synchronized TriangleMesh baked(Level level) {
        var binding = MESHES.get(level);
        return binding == null ? null : binding.baked();
    }

    /** A body saved before an owned addition may escape it using the baked and native colliders. */
    public static synchronized TriangleMesh forMotion(Level level, AABB start) {
        var binding = MESHES.get(level);
        if (binding == null) return null;
        var mesh = binding.current().get();
        if (mesh != binding.baked() && binding.additionBounds() != null && binding.additionBounds().intersects(start)
                && TriangleMovement.hasVolume(start) && mesh.overlaps(start)) {
            var escape = binding.escape().get();
            if (mesh != escape && !escape.overlaps(start)) return escape;
        }
        return mesh;
    }

    /**
     * Attaches one mesh for the lifetime of a loaded level. Call on the owning game thread
     * from level setup, before simulation starts. The common geometry provider must install
     * identical authored data on both logical sides; no network input is consumed here.
     * Unload removes the binding. Installing again on the same live instance is an error.
     */
    public static synchronized void register(Level level, TriangleMesh mesh) {
        register(level, mesh, () -> mesh, null);
    }

    /** Select a complete immutable view of the same admitted base geometry. */
    public static synchronized void register(Level level, TriangleMesh baked, Supplier<TriangleMesh> current,
                                              AABB additionBounds) {
        register(level, baked, current, additionBounds, () -> baked);
    }

    /** A local escape can remove its own addition while keeping independent accepted geometry. */
    public static synchronized void register(Level level, TriangleMesh baked, Supplier<TriangleMesh> current,
                                              AABB additionBounds, Supplier<TriangleMesh> escape) {
        var binding = new Binding(Objects.requireNonNull(baked), Objects.requireNonNull(current), additionBounds,
                Objects.requireNonNull(escape));
        if (MESHES.putIfAbsent(Objects.requireNonNull(level), binding) != null) {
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
