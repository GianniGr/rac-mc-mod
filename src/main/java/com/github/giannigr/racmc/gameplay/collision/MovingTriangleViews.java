package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** Read-only accepted geometry. The moving mechanism owns its pose, readiness and lifecycle. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class MovingTriangleViews {
    public record Identity(int placement, long generation, long revision) {}

    /** A null mesh reserves this query region while the authoritative frame is unavailable. */
    public record Surface(Identity identity, AABB bounds, @Nullable TriangleMesh mesh) {}

    public record Ray(Optional<TriangleMesh.RayHit> hit, @Nullable Identity mover) {}

    public record Query(boolean ready, @Nullable TriangleMesh mesh) {}

    private static final Map<Level, List<Supplier<List<Surface>>>> PROVIDERS = new IdentityHashMap<>();

    private MovingTriangleViews() {}

    public static synchronized void attach(Level level, Supplier<List<Surface>> provider) {
        var providers = PROVIDERS.computeIfAbsent(level, key -> new ArrayList<>());
        if (providers.contains(provider)) throw new IllegalStateException("Duplicate moving triangle provider");
        providers.add(provider);
    }

    public static synchronized void detach(Level level, Supplier<List<Surface>> provider) {
        var providers = PROVIDERS.get(level);
        if (providers != null && providers.remove(provider) && providers.isEmpty()) PROVIDERS.remove(level);
    }

    @SubscribeEvent
    private static synchronized void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) PROVIDERS.remove(level);
    }

    public static List<Surface> candidates(Level level, AABB area) {
        List<Supplier<List<Surface>>> providers;
        synchronized (MovingTriangleViews.class) {
            providers = List.copyOf(PROVIDERS.getOrDefault(level, List.of()));
        }
        return providers.stream().flatMap(provider -> provider.get().stream())
                .filter(surface -> surface.bounds.inflate(1e-4).intersects(area)).toList();
    }

    public static Query movement(Level level, AABB area) {
        return movement(level, area, null);
    }

    public static Query movement(Level level, AABB area, @Nullable AABB start) {
        var base = start == null ? LevelTriangleMeshes.get(level).orElse(null) : LevelTriangleMeshes.forMotion(level, start);
        var candidates = candidates(level, area);
        if (candidates.isEmpty()) return new Query(true, base);
        if (!ready(level, area, candidates)) return new Query(false, null);
        var faces = new ArrayList<TriangleMesh.Triangle>();
        if (base != null) faces.addAll(base.triangles(area));
        for (Surface surface : candidates) faces.addAll(surface.mesh.triangles(area));
        return new Query(true, new TriangleMesh(faces));
    }

    /** World-first triangle ray; empty outer result means unavailable, not miss. */
    public static Optional<Ray> ray(Level level, Vec3 from, Vec3 to) {
        AABB area = new AABB(from, to).inflate(1e-4);
        var candidates = candidates(level, area);
        if (!ready(level, area, candidates)) return Optional.empty();
        var hit = LevelTriangleMeshes.get(level).flatMap(mesh -> mesh.clip(from, to)).orElse(null);
        Identity mover = null;
        for (Surface surface : candidates) {
            var next = surface.mesh.clip(from, to).orElse(null);
            if (next != null && (hit == null || next.fraction() < hit.fraction())) {
                hit = next;
                mover = surface.identity;
            }
        }
        return Optional.of(new Ray(Optional.ofNullable(hit), mover));
    }

    private static boolean ready(Level level, AABB area, List<Surface> candidates) {
        if (candidates.stream().anyMatch(surface -> surface.mesh == null)) return false;
        AABB halo = area.inflate(1);
        int minX = SectionPos.blockToSectionCoord(halo.minX), maxX = SectionPos.blockToSectionCoord(halo.maxX);
        int minZ = SectionPos.blockToSectionCoord(halo.minZ), maxZ = SectionPos.blockToSectionCoord(halo.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (level.getChunkForCollisions(x, z) == null) return false;
            }
        }
        return true;
    }
}
